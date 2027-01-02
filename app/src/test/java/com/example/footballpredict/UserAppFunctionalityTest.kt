package com.example.footballpredict

import android.app.Application
import android.os.Looper
import android.util.Base64
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.footballpredict.data.activation.ActivationManager
import com.example.footballpredict.data.db.FixtureEntity
import com.example.footballpredict.data.db.FootballDatabase
import com.example.footballpredict.data.db.LeaderboardEntity
import com.example.footballpredict.data.db.ParticipantPredictionEntity
import com.example.footballpredict.data.db.TeamEntity
import com.example.footballpredict.data.scoring.ScoringCalculator
import com.example.footballpredict.data.settings.AppSettings
import com.example.footballpredict.ui.navigation.AppNavigation
import com.example.footballpredict.ui.picks.MyPicksScreen
import com.example.footballpredict.ui.picks.MyPicksViewModel
import com.example.footballpredict.ui.predictions.PredictionsScreen
import com.example.footballpredict.ui.predictions.PredictionsViewModel
import com.example.footballpredict.ui.standings.StandingsScreen
import com.example.footballpredict.ui.standings.StandingsViewModel
import com.example.footballpredict.util.PayloadSigner
import com.example.footballpredict.util.UsernameUtils
import com.example.footballpredict.util.WifiDirectTransferHelper
import com.example.footballpredict.util.showAutoDismissSnackbar
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UserAppFunctionalityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: FootballDatabase

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        db = FootballDatabase.getDatabase(app)
        AppSettings.init(app)
        AppSettings.resetForTesting()
        runCatching {
            val field = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            (field.get(null) as? MutableMap<*, *>)?.clear()
        }
        runBlocking(Dispatchers.IO) {
            db.clearAllTables()
        }
    }

    private fun waitUntil(timeoutMs: Long = 5000, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition()) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() - start > timeoutMs) {
                throw AssertionError("Timed out waiting for condition after ${timeoutMs}ms")
            }
            Thread.sleep(30)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun signAsAdminForTest(json: JSONObject): JSONObject {
        json.remove(PayloadSigner.SIGNATURE_FIELD)
        fun canonical(value: Any?): String = when (value) {
            null, JSONObject.NULL -> "null"
            is JSONObject -> {
                value.keys().asSequence().toList().sorted().joinToString(prefix = "{", postfix = "}", separator = ",") { k ->
                    JSONObject.quote(k) + ":" + canonical(value.opt(k))
                }
            }
            is JSONArray -> {
                (0 until value.length()).joinToString(prefix = "[", postfix = "]", separator = ",") { idx ->
                    canonical(value.opt(idx))
                }
            }
            is String -> JSONObject.quote(value)
            is Int, is Long, is Short, is Byte -> value.toString()
            is Number -> {
                val d = value.toDouble()
                val bd = java.math.BigDecimal.valueOf(d).stripTrailingZeros()
                if (bd.compareTo(java.math.BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
            }
            is Boolean -> value.toString()
            else -> JSONObject.quote(value.toString())
        }
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec("Unbeaten-Admin-Official-Signing-Key-2026-v1".toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(("ADMIN_V1|" + canonical(json)).toByteArray(Charsets.UTF_8))
        json.put(PayloadSigner.SIGNATURE_FIELD, digest.joinToString("") { "%02x".format(it) })
        return json
    }

    private fun sampleFixturesJson(matchweek: Int = 11, batchId: String = "mw_11_batch_a"): String {
        return signAsAdminForTest(JSONObject().apply {
            put("type", "FP_GAMEWEEK_FIXTURES_EXPORT")
            put("fromAdmin", true)
            put("matchweek", matchweek)
            put("batchId", batchId)
            put("fixtures", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", matchweek * 100 + 1)
                    put("matchweek", matchweek)
                    put("homeTeamId", 1001)
                    put("homeTeamName", "Arsenal")
                    put("homeTeamShort", "ARS")
                    put("awayTeamId", 1002)
                    put("awayTeamName", "Chelsea")
                    put("awayTeamShort", "CHE")
                    put("league", "Premier League")
                    put("kickoffTimestamp", System.currentTimeMillis() + 86_400_000L)
                })
                put(JSONObject().apply {
                    put("id", matchweek * 100 + 2)
                    put("matchweek", matchweek)
                    put("homeTeamId", 1003)
                    put("homeTeamName", "Real Madrid")
                    put("homeTeamShort", "RMA")
                    put("awayTeamId", 1004)
                    put("awayTeamName", "FC Barcelona")
                    put("awayTeamShort", "FCB")
                    put("league", "LaLiga")
                    put("kickoffTimestamp", System.currentTimeMillis() + 90_000_000L)
                })
            })
        }).toString()
    }

    @Test
    fun scoringCalculator_canceledMatchGivesZeroPoints() {
        assertEquals(0, ScoringCalculator.calculatePoints(0, 0, 0, 0, isCanceled = true))
        assertEquals(ScoringCalculator.AccuracyType.CANCELED, ScoringCalculator.getAccuracyType(0, 0, 0, 0, isCanceled = true))
        assertEquals(3, ScoringCalculator.calculatePoints(0, 0, 0, 0, isCanceled = false))
    }

    @Test
    fun endToEnd_multiUsernameDuplicateBlockSharingLockCanceledStandingsAndNextWeekUnlock() = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        val standingsVm = StandingsViewModel(app)
        val myPicksVm = MyPicksViewModel(app)

        // 1. Load dummy fixtures via QR / JSON
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(11, "mw_11_batch_a"))
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().size == 2 }
        }

        val loadedFixtures = db.footballDao().getFixturesForMatchweek(11).first()
        predictionsVm.updatePredictorIdentity("Alice")
        predictionsVm.submitPrediction(loadedFixtures[0], 0, 0) // 0-0 on 1101
        predictionsVm.submitPrediction(loadedFixtures[1], 2, 1) // 2-1 on 1102

        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.footballDao().getFixturesForMatchweek(11).first().count { it.predictedHomeScore != null } == 2
            }
        }

        // 2. Lock predictions for Alice -> sends to All Picks & clears draft for next username
        predictionsVm.lockAndSavePredictions()
        waitUntil {
            predictionsVm.lastSubmissionPayloadJson.value != null &&
                runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 1 }
        }

        val subJson = predictionsVm.lastSubmissionPayloadJson.value!!
        assertTrue(subJson.contains("FP_SUB"))
        assertTrue(subJson.contains("Alice"))

        // Duplicate username ("Alice" or "alice") MUST NOT be allowed even on the same device!
        predictionsVm.updatePredictorIdentity("alice")
        predictionsVm.submitPrediction(loadedFixtures[0], 1, 0)
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().any { it.predictedHomeScore == 1 } }
        }
        predictionsVm.lockAndSavePredictions()
        waitUntil { predictionsVm.predictionError.value?.contains("already used", ignoreCase = true) == true }
        assertEquals(1, db.footballDao().getParticipantPredictions(11).first().size)

        // Different username ("Bob") on the SAME device MUST be allowed and MUST NOT delete Alice!
        predictionsVm.updatePredictorIdentity("Bob")
        predictionsVm.submitPrediction(loadedFixtures[0], 1, 1)
        predictionsVm.submitPrediction(loadedFixtures[1], 1, 0)
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().first { it.fixtureId == 1102 }.predictedHomeScore == 1 }
        }
        predictionsVm.lockAndSavePredictions()
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 2 }
        }

        val picksBeforeShare = db.footballDao().getParticipantPredictions(11).first()
        val alicePick = picksBeforeShare.first { it.username == "Alice" }
        val bobPick = picksBeforeShare.first { it.username == "Bob" }
        assertFalse(alicePick.isSharedToAdmin)
        assertFalse(bobPick.isSharedToAdmin)

        // 3. Before Admin All Picks lock, all device picks stay editable & deletable (no per-pick lock!)
        myPicksVm.deletePrediction(bobPick.id)
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 1 }
        }

        // Re-add Bob cleanly using a different username still works after sharing Alice
        predictionsVm.updatePredictorIdentity("Bob")
        predictionsVm.submitPrediction(loadedFixtures[0], 1, 1)
        predictionsVm.submitPrediction(loadedFixtures[1], 1, 0)
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().count { it.predictedHomeScore != null } == 2 }
        }
        predictionsVm.lockAndSavePredictions()
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 2 }
        }

        // 4. Calculate local standings with match 1101 CANCELED and 1102 = 2-1
        standingsVm.saveMatchScoresAndCalculateStandingsLocally(
            resultMap = mapOf(1101 to (0 to 0), 1102 to (2 to 1)),
            statusMap = mapOf(1101 to false, 1102 to true),
            canceledMap = mapOf(1101 to true, 1102 to false)
        )
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getOverallLeaderboard().first().size == 2 }
        }

        // Recalculate a second time -> NO duplicate leaderboard rows!
        standingsVm.saveMatchScoresAndCalculateStandingsLocally(
            resultMap = mapOf(1101 to (0 to 0), 1102 to (2 to 1)),
            statusMap = mapOf(1101 to false, 1102 to true),
            canceledMap = mapOf(1101 to true, 1102 to false)
        )
        waitUntil { standingsVm.scanMessage.value != null }

        val leaderboard = db.footballDao().getOverallLeaderboard().first()
        assertEquals(2, leaderboard.size)
        val aliceScore = leaderboard.first { it.username == "Alice" }
        val bobScore = leaderboard.first { it.username == "Bob" }
        assertEquals(3, aliceScore.points) // 0 canceled + 3 exact
        assertEquals(2, bobScore.points)   // 0 canceled + 2 margin (1-0 vs 2-1)

        // Verify Peer Standings Share (.fnc + JSON + PDF) is peer-scoped & user-signed
        val shareJson = standingsVm.buildStandingsShareJson()
        val shareObj = JSONObject(shareJson)
        assertEquals("FP_PEER_STANDINGS_SHARE", shareObj.getString("type"))
        assertFalse(shareObj.getBoolean("fromAdmin"))
        assertTrue(PayloadSigner.verifyUserPayload(shareObj))
        assertTrue(shareJson.contains("Alice"))
        val pdfUri = standingsVm.exportStandingsPdfUri(app, leaderboard.mapIndexed { i, e -> (i + 1) to e })
        assertNotNull(pdfUri)

        // 5a. Receive Admin Standings/Results sync (even without allPredictions) -> updates results/standings AND locks predictions!
        val adminResultsOnlyJson = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_STANDINGS_RESULTS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("isStandingsShare", true)
            put("batchId", "mw_11_batch_a")
            put("matchweek", 11)
            put("results", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 0); put("awayScore", 0); put("isCanceled", true) })
                put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 3); put("awayScore", 1); put("isCanceled", false) })
            })
            put("leaderboard", JSONArray().apply {
                put(JSONObject().apply { put("username", "Alice"); put("deviceId", alicePick.deviceId); put("points", 1); put("exact", 0); put("margin", 0); put("outcome", 1) })
                put(JSONObject().apply { put("username", "Bob"); put("deviceId", alicePick.deviceId); put("points", 1); put("exact", 0); put("margin", 0); put("outcome", 1) })
            })
        }).toString()
        val encodedResultsOnlyFnc = Base64.encodeToString(adminResultsOnlyJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        standingsVm.processScannedAdminResultsQr(encodedResultsOnlyFnc)
        waitUntil { AppSettings.isAdminLocked.value }
        assertTrue("Admin Standings sync MUST lock predictions", AppSettings.isAdminLocked.value)

        // Reset lock briefly to also verify Admin All-Picks export locks GW 11
        AppSettings.setAdminLocked(false)
        assertFalse(AppSettings.isAdminLocked.value)

        // 5b. Receive Admin All-Picks export -> permanently locks GW 11 on user app
        val adminAllPicksExportJson = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("isAllPicksShare", true)
            put("batchId", "mw_11_batch_a")
            put("matchweek", 11)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "Alice"); put("deviceId", alicePick.deviceId)
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 1); put("awayScore", 1) })
                        put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 2); put("awayScore", 1) })
                    })
                })
                put(JSONObject().apply {
                    put("username", "Bob"); put("deviceId", alicePick.deviceId)
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 0); put("awayScore", 0) })
                        put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 1); put("awayScore", 0) })
                    })
                })
            })
        }).toString()
        val encodedFnc = Base64.encodeToString(adminAllPicksExportJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        standingsVm.processScannedAdminResultsQr(encodedFnc)
        waitUntil { AppSettings.isAdminLocked.value }

        // Cannot place or delete picks when Admin locked
        predictionsVm.updatePredictorIdentity("Charlie")
        predictionsVm.lockAndSavePredictions()
        waitUntil { predictionsVm.predictionError.value?.contains("locked", ignoreCase = true) == true }

        myPicksVm.deletePrediction(db.footballDao().getParticipantPredictions(11).first().first().id)
        waitUntil { myPicksVm.scanMessage.value?.contains("locked", ignoreCase = true) == true }

        // Re-importing the SAME locked GW 11 batch MUST NOT unlock!
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(11, "mw_11_batch_a"))
        waitUntil { predictionsVm.predictionError.value?.contains("Wait for the next game", ignoreCase = true) == true }
        assertTrue(AppSettings.isAdminLocked.value)

        // Importing NEXT matchweek (GW 12) fixtures MUST unlock for the new matchweek!
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(12, "mw_12_batch_new"))
        waitUntil { !AppSettings.isAdminLocked.value && AppSettings.activeMatchweek.value == 12 }
        assertEquals(2, db.footballDao().getFixturesForMatchweek(12).first().size)
    }

    @Test
    fun wifiDirectTransfer_receivesFixturesOverTcpAndLoadsIntoDb() = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        val boundPort = CompletableDeferred<Int>()
        val payloadReceived = CompletableDeferred<String>()

        val serverJob = launch(Dispatchers.IO) {
            WifiDirectTransferHelper.startServer(
                port = 0,
                onServerStarted = { port -> boundPort.complete(port) },
                onDataReceived = { data -> payloadReceived.complete(data) }
            )
        }

        val port = withTimeout(5000) { boundPort.await() }
        val payload = sampleFixturesJson(11, "mw_11_wifi")
        val transferResult = WifiDirectTransferHelper.sendDataToIpWithStatus("127.0.0.1", port, payload)
        assertTrue(transferResult.success)

        val received = withTimeout(5000) { payloadReceived.await() }
        predictionsVm.updateFixturesFromQr(received)

        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().size == 2 }
        }
        val fixtures = db.footballDao().getFixturesForMatchweek(11).first()
        assertEquals("Arsenal", fixtures[0].homeTeamName)
        assertEquals("Real Madrid", fixtures[1].homeTeamName)

        serverJob.cancelAndJoin()
    }

    @Test
    fun composeUi_standingsMatchCanceledExportAndWifiDirectButtonsWork() {
        runBlocking(Dispatchers.IO) {
            db.footballDao().insertTeams(
                listOf(
                    TeamEntity(1001, "Arsenal", "ARS", ""),
                    TeamEntity(1002, "Chelsea", "CHE", "")
                )
            )
            db.footballDao().insertFixtures(
                listOf(
                    FixtureEntity(
                        id = 1101,
                        matchweek = 11,
                        homeTeamId = 1001,
                        awayTeamId = 1002,
                        kickoffTimestamp = System.currentTimeMillis() + 3_600_000L
                    )
                )
            )
        }

        val standingsVm = StandingsViewModel(app)

        composeTestRule.setContent {
            MaterialTheme {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        waitUntil { standingsVm.fixturesForStandings.value.isNotEmpty() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("standings_scores_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("match_canceled_button_1101").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("CANCELED (0 PTS)").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("standings_calculate_button").performClick()
        composeTestRule.waitForIdle()

        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.footballDao().getFixturesForMatchweek(11).first().firstOrNull()?.isCanceled == true
            }
        }

        composeTestRule.onNodeWithTag("standings_scan_qr_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_wifi_direct_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Close").performClick()
        composeTestRule.waitForIdle()

        // Verify Export & Share dialog opens with PDF, .fnc, and Wi-Fi Direct options
        composeTestRule.onNodeWithTag("standings_export_button").performClick()
        waitUntil {
            composeTestRule.onAllNodesWithTag("standings_export_pdf_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("standings_export_pdf_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_export_fnc_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("wifi_send_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun composeUi_predictionsShowsWifiDirectControlsAndLockBanner() {
        val predictionsVm = PredictionsViewModel(app)

        composeTestRule.setContent {
            MaterialTheme {
                PredictionsScreen(viewModel = predictionsVm, onNavigateToStandings = {})
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("predictions_header_wifi_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("predictions_matches_list")
            .performScrollToNode(hasTestTag("predictions_empty_wifi_button"))
        composeTestRule.onNodeWithTag("predictions_empty_wifi_button").assertIsDisplayed()

        AppSettings.setAdminLocked(true, System.currentTimeMillis(), "mw_11")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("predictions_matches_list")
            .performScrollToNode(hasTestTag("predictions_admin_lock_banner"))
        composeTestRule.onNodeWithTag("predictions_admin_lock_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("predictions_matches_list")
            .performScrollToNode(hasTestTag("predictions_lock_button"))
        composeTestRule.onNodeWithTag("predictions_lock_button").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test
    fun composeUi_myPicksShowsSearchThisDeviceBadgeAndShareControls() {
        val localDeviceId = ActivationManager(app).getDeviceId()
        runBlocking(Dispatchers.IO) {
            db.footballDao().insertParticipantPredictions(
                listOf(
                    ParticipantPredictionEntity(
                        id = 1,
                        matchweek = 11,
                        username = "LocalHero",
                        deviceId = localDeviceId,
                        predictionsJson = "[]",
                        isSharedToAdmin = false
                    ),
                    ParticipantPredictionEntity(
                        id = 2,
                        matchweek = 11,
                        username = "RemoteStar",
                        deviceId = "remote-device-99",
                        predictionsJson = "[]",
                        isSharedToAdmin = true
                    )
                )
            )
        }

        val myPicksVm = MyPicksViewModel(app)

        composeTestRule.setContent {
            MaterialTheme {
                MyPicksScreen(viewModel = myPicksVm)
            }
        }
        waitUntil { myPicksVm.participantPredictions.value.size == 2 }
        composeTestRule.waitForIdle()

        // Verify THIS DEVICE badge and delete button for unshared pick
        composeTestRule.onNodeWithText("THIS DEVICE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mypicks_delete_button_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mypicks_delete_button_2").assertDoesNotExist()

        // Filter with Search bar
        composeTestRule.onNodeWithTag("mypicks_search_input").performTextInput("Local")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("@LocalHero").assertIsDisplayed()
        composeTestRule.onNodeWithText("@RemoteStar").assertDoesNotExist()

        composeTestRule.onNodeWithTag("mypicks_receive_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mypicks_receive_wifi_button").assertIsDisplayed()
    }

    @Test
    fun securityAndIntegrity_rejectsTamperedAdminPayloadsAndIsolatesPeerShares() = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        val myPicksVm = MyPicksViewModel(app)
        val standingsVm = StandingsViewModel(app)

        // Tampered fixtures JSON must be rejected
        val tamperedFixtures = JSONObject(sampleFixturesJson(11, "mw_11_tamper"))
        tamperedFixtures.put("matchweek", 99)
        predictionsVm.updateFixturesFromQr(tamperedFixtures.toString())
        waitUntil { predictionsVm.predictionError.value?.contains("signature", ignoreCase = true) == true }
        assertTrue(db.footballDao().getFixturesForMatchweek(11).first().isEmpty())

        // Load genuine GW 11 fixtures and save local pick for Alice
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(11, "mw_11_ok"))
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().size == 2 } }
        val loaded = db.footballDao().getFixturesForMatchweek(11).first()
        predictionsVm.updatePredictorIdentity("Alice")
        predictionsVm.submitPrediction(loaded[0], 1, 0)
        predictionsVm.submitPrediction(loaded[1], 2, 1)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().count { it.predictedHomeScore != null } == 2 } }
        predictionsVm.lockAndSavePredictions()
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 1 } }

        // User-signed peer share (fromAdmin=false) merges remote peer WITHOUT locking or wiping Alice
        val peerShare = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_PEER_PICKS_SHARE")
            put("fromAdmin", false)
            put("matchweek", 11)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "PeerBob")
                    put("deviceId", "peer-device-77")
                    put("predictionsJson", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", 0); put("awayScore", 1) })
                    }.toString())
                })
            })
        }).toString()

        myPicksVm.processAdminSyncQr(peerShare)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 2 } }
        assertFalse(AppSettings.isAdminLocked.value)

        // Tampered Admin results sync must NEVER set isAdminLocked = true
        val tamperedResults = JSONObject().apply {
            put("type", "FP_STANDINGS_RESULTS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("matchweek", 11)
            put("results", JSONArray())
            put("leaderboard", JSONArray())
            put("sig", "0000deadbeef")
        }.toString()
        standingsVm.processScannedAdminResultsQr(tamperedResults)
        waitUntil { standingsVm.scanMessage.value?.contains("signature", ignoreCase = true) == true }
        assertFalse(AppSettings.isAdminLocked.value)
    }

    @Test
    fun noThreeHourDeadlineLock_predictionsStayOpenNearKickoffAndLockOnlyViaAllPicks() {
        runBlocking {
            val nearKickoffMillis = System.currentTimeMillis() + 60 * 60 * 1000L // 1 hour from now
            db.footballDao().insertTeams(
                listOf(
                    TeamEntity(1001, "Arsenal", "ARS", ""),
                    TeamEntity(1002, "Chelsea", "CHE", "")
                )
            )
            db.footballDao().insertFixtures(
                listOf(
                    FixtureEntity(
                        id = 1101,
                        matchweek = 11,
                        homeTeamId = 1001,
                        awayTeamId = 1002,
                        kickoffTimestamp = nearKickoffMillis,
                        league = "Premier League"
                    )
                )
            )

            val predictionsVm = PredictionsViewModel(app)
            waitUntil {
                runBlocking(Dispatchers.IO) {
                    db.footballDao().getFixturesForMatchweek(11).first().isNotEmpty()
                }
            }
            assertFalse(predictionsVm.isGameweekLocked())

            val fixture = runBlocking(Dispatchers.IO) {
                db.footballDao().getFixturesForMatchweek(11).first().first()
            }
            predictionsVm.updatePredictorIdentity("NearKickoffHero")
            predictionsVm.submitPrediction(fixture, 2, 1)
            waitUntil {
                runBlocking(Dispatchers.IO) {
                    db.footballDao().getFixturesForMatchweek(11).first().first().predictedHomeScore == 2
                }
            }
            predictionsVm.lockAndSavePredictions()
            waitUntil {
                predictionsVm.lastSubmissionSmsText.value.isNotEmpty() &&
                    runBlocking(Dispatchers.IO) {
                        db.footballDao().getParticipantPredictions(11).first().size == 1
                    }
            }
            assertEquals("UNB GN11 NearKickoffHero 2-1", predictionsVm.lastSubmissionSmsText.value)

            composeTestRule.setContent {
                MaterialTheme {
                    PredictionsScreen(viewModel = predictionsVm, onNavigateToStandings = {})
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("predictions_deadline_lock_banner").assertDoesNotExist()
        }
    }

    @Test
    fun fixtureUpdateAfterEarlyPrediction_updatesMatchesAutoSyncsWeekAndPreservesSortOrder() = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(11, "mw_11_v1"))
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().size == 2 } }

        // User submits first prediction before Admin updates fixtures
        val firstLoad = db.footballDao().getFixturesForMatchweek(11).first()
        predictionsVm.updatePredictorIdentity("EarlyBird")
        predictionsVm.submitPrediction(firstLoad[0], 1, 0)
        predictionsVm.submitPrediction(firstLoad[1], 2, 0)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().count { it.predictedHomeScore != null } == 2 } }
        predictionsVm.lockAndSavePredictions()
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 1 } }

        // Admin shares reordered & expanded fixtures (3 matches across 2 animated frames of 2 matches each) while All Picks NOT locked
        val updatedJson = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_GAMEWEEK_FIXTURES_EXPORT")
            put("fromAdmin", true)
            put("matchweek", 14)
            put("batchId", "mw_14_reordered")
            put("fixtures", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1402); put("matchweek", 14); put("sortOrder", 0)
                    put("homeTeamName", "Real Madrid"); put("homeTeamShort", "RMA")
                    put("awayTeamName", "FC Barcelona"); put("awayTeamShort", "FCB")
                    put("league", "LaLiga"); put("kickoffTimestamp", System.currentTimeMillis() + 90_000_000L)
                })
                put(JSONObject().apply {
                    put("id", 1401); put("matchweek", 14); put("sortOrder", 1)
                    put("homeTeamName", "Arsenal"); put("homeTeamShort", "ARS")
                    put("awayTeamName", "Chelsea"); put("awayTeamShort", "CHE")
                    put("league", "Premier League"); put("kickoffTimestamp", System.currentTimeMillis() + 86_400_000L)
                })
                put(JSONObject().apply {
                    put("id", 1403); put("matchweek", 14); put("sortOrder", 2)
                    put("homeTeamName", "Liverpool"); put("homeTeamShort", "LIV")
                    put("awayTeamName", "Inter Milan"); put("awayTeamShort", "INT")
                    put("league", "Champions League"); put("kickoffTimestamp", System.currentTimeMillis() + 95_000_000L)
                })
            })
        }).toString()

        predictionsVm.updateFixturesFromQr(updatedJson)
        waitUntil {
            AppSettings.activeMatchweek.value == 14 &&
                runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(14).first().size == 3 }
        }
        val mw14 = db.footballDao().getFixturesForMatchweek(14).first()
        assertEquals(listOf(1402, 1401, 1403), mw14.map { it.fixtureId })

        // Lock 3 picks -> verify animated QR uses 1 match per frame (3 bitmaps for 3 matches)
        predictionsVm.updatePredictorIdentity("SecondUser")
        predictionsVm.submitPrediction(mw14[0], 1, 1)
        predictionsVm.submitPrediction(mw14[1], 2, 0)
        predictionsVm.submitPrediction(mw14[2], 3, 1)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(14).first().count { it.predictedHomeScore != null } == 3 } }
        predictionsVm.lockAndSavePredictions()
        waitUntil { predictionsVm.animatedQrBitmaps.value.size == 3 }
        assertEquals("UNB GN14 SecondUser 1-1 2-0 3-1", predictionsVm.lastSubmissionSmsText.value)
    }

    @Test
    fun composeUi_compactNavEnlargedScoresDialogAndFileTabWithoutQr() {
        runBlocking(Dispatchers.IO) {
            db.footballDao().insertTeams(
                listOf(
                    TeamEntity(1001, "Arsenal", "ARS", ""),
                    TeamEntity(1002, "Chelsea", "CHE", "")
                )
            )
            db.footballDao().insertFixtures(
                listOf(
                    FixtureEntity(
                        id = 1101,
                        matchweek = 11,
                        homeTeamId = 1001,
                        awayTeamId = 1002,
                        kickoffTimestamp = System.currentTimeMillis() + 3_600_000L
                    )
                )
            )
            db.footballDao().insertParticipantPredictions(
                listOf(
                    ParticipantPredictionEntity(
                        id = 1,
                        matchweek = 11,
                        username = "FileHero",
                        deviceId = ActivationManager(app).getDeviceId(),
                        predictionsJson = """[{"fixtureId":1101,"homeScore":2,"awayScore":1}]""",
                        isSharedToAdmin = false
                    )
                )
            )
        }

        val myPicksVm = MyPicksViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                MyPicksScreen(viewModel = myPicksVm)
            }
        }
        waitUntil { myPicksVm.participantPredictions.value.isNotEmpty() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("mypicks_share_all_lock_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mypicks_share_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mypicks_mark_shared_done").assertDoesNotExist()
        composeTestRule.onNodeWithText("File").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mypicks_file_tab_content").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("mypicks_file_export_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun composeUi_scoresDialogIsEnlargedAndPresetPillsRemoved() {
        runBlocking(Dispatchers.IO) {
            db.footballDao().insertTeams(
                listOf(
                    TeamEntity(1001, "Arsenal", "ARS", ""),
                    TeamEntity(1002, "Chelsea", "CHE", "")
                )
            )
            db.footballDao().insertFixtures(
                listOf(
                    FixtureEntity(
                        id = 1101,
                        matchweek = 11,
                        homeTeamId = 1001,
                        awayTeamId = 1002,
                        kickoffTimestamp = System.currentTimeMillis() + 3_600_000L
                    )
                )
            )
        }

        val standingsVm = StandingsViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        waitUntil { standingsVm.fixturesForStandings.value.isNotEmpty() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("standings_scores_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_scores_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("1 - 0").assertDoesNotExist()
        composeTestRule.onNodeWithText("1 - 1").assertDoesNotExist()
        composeTestRule.onNodeWithText("2 - 1").assertDoesNotExist()
    }

    @Test
    fun composeUi_navigationRendersCompactTopAndBottomBars() {
        composeTestRule.setContent {
            MaterialTheme {
                AppNavigation()
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_compact_top_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("app_compact_bottom_bar").assertIsDisplayed()
    }

    @Test
    fun composeUi_myPicksIsFullyScrollable() {
        runBlocking(Dispatchers.IO) {
            val manyPicks = (1..12).map { idx ->
                ParticipantPredictionEntity(
                    id = idx,
                    matchweek = 11,
                    username = "Picker$idx",
                    deviceId = "dev-$idx",
                    predictionsJson = "[]",
                    isSharedToAdmin = false
                )
            }
            db.footballDao().insertParticipantPredictions(manyPicks)
        }

        val myPicksVm = MyPicksViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                MyPicksScreen(viewModel = myPicksVm)
            }
        }
        waitUntil { myPicksVm.participantPredictions.value.size == 12 }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("my_picks_list").performScrollToNode(hasText("@Picker12"))
        composeTestRule.onNodeWithText("@Picker12").assertIsDisplayed()
    }

    @Test
    fun composeUi_standingsIsFullyScrollableAndRendersPrizes() {
        runBlocking(Dispatchers.IO) {
            val manyStandings = (1..12).map { idx ->
                LeaderboardEntity(
                    username = "Champion$idx",
                    deviceId = "dev-$idx",
                    matchweek = 11,
                    points = 20 - idx,
                    exactScores = if (idx == 1) 4 else 1,
                    marginScores = 1,
                    outcomeScores = 2,
                    prizeText = if (idx == 1) "50%" else "",
                    prizeAmount = 0
                )
            }
            db.footballDao().insertLeaderboardEntries(manyStandings)
        }
        AppSettings.setActiveMatchweek(11)
        AppSettings.setPrizePoolForMatchweek(
            11,
            com.example.footballpredict.data.scoring.PrizePools.fromPercentages(50.0, 30.0, 20.0)
        )

        val standingsVm = StandingsViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        waitUntil { standingsVm.participantLeaderboard.value.size == 12 }
        composeTestRule.waitForIdle()
        // No separate Prize Shares tab; Admin base Prize Shares sit at top of Standings
        composeTestRule.onNodeWithTag("standings_mode_tabs").assertDoesNotExist()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_prize_shares_card"))
        composeTestRule.onNodeWithTag("standings_prize_shares_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_1", useUnmergedTree = true)
            .assertTextEquals("50%")
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_2", useUnmergedTree = true)
            .assertTextEquals("30%")
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_3", useUnmergedTree = true)
            .assertTextEquals("20%")

        // Winner in ranks 1..5 shows their percentage share next to points
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_Champion1"))
        composeTestRule.onNodeWithTag("standings_prize_Champion1", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("50%")
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_Champion12"))
        composeTestRule.onNodeWithTag("standings_row_Champion12").assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_prize_Champion12", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun allPicksTransfer_locksBothSenderAndReceiverDevicesWithAllParticipants() = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        val myPicksVm = MyPicksViewModel(app)

        // Load GW 11 fixtures and create 1 local prediction + 1 remote peer prediction
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(11, "mw_11_allpicks"))
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().size == 2 } }

        val loaded = db.footballDao().getFixturesForMatchweek(11).first()
        predictionsVm.updatePredictorIdentity("LocalAlice")
        predictionsVm.submitPrediction(loaded[0], 2, 1)
        predictionsVm.submitPrediction(loaded[1], 0, 0)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().count { it.predictedHomeScore != null } == 2 } }
        predictionsVm.lockAndSavePredictions()
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 1 } }

        db.footballDao().insertParticipantPredictions(
            listOf(
                ParticipantPredictionEntity(
                    matchweek = 11,
                    username = "RemoteBob",
                    deviceId = "dev-remote-bob",
                    predictionsJson = JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 1); put("awayScore", 1) })
                        put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 3); put("awayScore", 0) })
                    }.toString(),
                    isSharedToAdmin = false
                )
            )
        )
        waitUntil { myPicksVm.participantPredictions.value.size == 2 || runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 2 } }

        // Before Admin locks, calling generateAllPicksQrData(shareAllUsers = true) MUST NOT emit a locking payload or lock the sender!
        myPicksVm.generateAllPicksQrData(shareAllUsers = true)
        waitUntil { myPicksVm.allPicksPayloadJson.value != null }
        val unlockedShareJson = JSONObject(myPicksVm.allPicksPayloadJson.value!!)
        assertEquals("FP_PEER_PICKS_SHARE", unlockedShareJson.getString("type"))
        assertFalse(unlockedShareJson.getBoolean("isAllPicksShare"))
        assertFalse(unlockedShareJson.getBoolean("isLocked"))
        assertFalse(AppSettings.isAdminLocked.value)

        // Official Admin All-Picks export locks the sender device
        val adminAllPicksJson = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("isAllPicksShare", true)
            put("matchweek", 11)
            put("batchId", "mw_11_allpicks")
            put("lockedAt", System.currentTimeMillis())
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "LocalAlice"); put("deviceId", myPicksVm.localDeviceId)
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 2); put("awayScore", 1) })
                        put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 0); put("awayScore", 0) })
                    })
                })
                put(JSONObject().apply {
                    put("username", "RemoteBob"); put("deviceId", "dev-remote-bob")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 1); put("awayScore", 1) })
                        put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 3); put("awayScore", 0) })
                    })
                })
            })
        }).toString()
        myPicksVm.processAdminSyncQr(adminAllPicksJson)
        waitUntil { AppSettings.isAdminLocked.value }

        // Now that sender is Admin-locked, Share All Picks to Peers emits FP_ALL_PICKS_EXPORT with isLocked = true
        myPicksVm.generateAllPicksQrData(shareAllUsers = true)
        waitUntil { myPicksVm.allPicksPayloadJson.value?.contains("FP_ALL_PICKS_EXPORT") == true }
        val sharedPayloadStr = myPicksVm.allPicksPayloadJson.value!!
        val sharedPayloadJson = JSONObject(sharedPayloadStr)
        assertEquals("FP_ALL_PICKS_EXPORT", sharedPayloadJson.getString("type"))
        assertTrue(sharedPayloadJson.getBoolean("isAllPicksShare"))
        assertTrue(sharedPayloadJson.getBoolean("isLocked"))
        assertTrue(PayloadSigner.verifyUserPayload(sharedPayloadJson))
        assertEquals(2, sharedPayloadJson.getJSONArray("allPredictions").length())

        // Sender cannot add/edit/delete after Admin All Picks lock
        predictionsVm.updatePredictorIdentity("LateUser")
        predictionsVm.lockAndSavePredictions()
        waitUntil { predictionsVm.predictionError.value?.contains("locked", ignoreCase = true) == true }

        // Simulate Receiver User device importing that peer-relayed locked All Picks payload via Matches/Predictions flow
        AppSettings.resetForTesting()
        db.footballDao().deleteParticipantPredictionsForMatchweek(11)
        predictionsVm.submitPrediction(loaded[0], 9, 9) // existing draft score on receiver
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().first().predictedHomeScore == 9 } }

        predictionsVm.updateFixturesFromQr(sharedPayloadStr)
        waitUntil { AppSettings.isAdminLocked.value && runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 2 } }
        assertTrue(db.footballDao().getParticipantPredictions(11).first().all { it.isSharedToAdmin })
        assertTrue(db.footballDao().getFixturesForMatchweek(11).first().all { it.predictedHomeScore == null })

        // Verify receiver via MyPicksViewModel also locks on sliced locked peer-relayed All Picks QR import (max 2 picks per slice)
        AppSettings.resetForTesting()
        db.footballDao().deleteParticipantPredictionsForMatchweek(11)
        val slicedFrame1 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT"); put("fromAdmin", false); put("isLocked", true); put("isAllPicksShare", true)
            put("matchweek", 11); put("batchId", "mw11_slices"); put("f", 1); put("total", 2)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "SlicePeer"); put("deviceId", "dev-slice-peer")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 2); put("awayScore", 1) })
                    })
                })
            })
        }).toString()
        val slicedFrame2 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT"); put("fromAdmin", false); put("isLocked", true); put("isAllPicksShare", true)
            put("matchweek", 11); put("batchId", "mw11_slices"); put("f", 2); put("total", 2)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "SlicePeer"); put("deviceId", "dev-slice-peer")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 0); put("awayScore", 0) })
                    })
                })
            })
        }).toString()

        myPicksVm.processAdminSyncQr(slicedFrame1)
        waitUntil { myPicksVm.scanMessage.value?.contains("Frame 1 of 2", ignoreCase = true) == true }
        myPicksVm.processAdminSyncQr(slicedFrame2)
        waitUntil { AppSettings.isAdminLocked.value && runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 1 } }
        val mergedPeer = db.footballDao().getParticipantPredictions(11).first().first()
        assertEquals("SlicePeer", mergedPeer.username)
        assertEquals(2, JSONArray(mergedPeer.predictionsJson).length())

        myPicksVm.deletePrediction(mergedPeer.id)
        waitUntil { myPicksVm.scanMessage.value?.contains("locked", ignoreCase = true) == true }
    }

    @Test
    fun smsTextTransfer_buildsOrderedUnbStringAndPerPickQrSmsWifiButtonsWorkWithoutLocking() {
        val predictionsVm = PredictionsViewModel(app)
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(11, "mw_11_sms"))
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().size == 2 } }

        val loaded = runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().sortedBy { it.fixtureId } }
        predictionsVm.updatePredictorIdentity("Coach Sam")
        predictionsVm.submitPrediction(loaded[0], 2, 1)
        predictionsVm.submitPrediction(loaded[1], 0, 0)
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.footballDao().getFixturesForMatchweek(11).first().count { it.predictedHomeScore != null } == 2
            }
        }

        predictionsVm.lockAndSavePredictions()
        waitUntil { predictionsVm.lastSubmissionSmsText.value.isNotBlank() }
        assertEquals("UNB GN11 Coach_Sam 2-1 0-0", predictionsVm.lastSubmissionSmsText.value)

        val myPicksVm = MyPicksViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                MyPicksScreen(viewModel = myPicksVm)
            }
        }
        waitUntil { myPicksVm.participantPredictions.value.isNotEmpty() }
        composeTestRule.waitForIdle()
        val pickId = myPicksVm.participantPredictions.value.first().id
        assertEquals("UNB GN11 Coach_Sam 2-1 0-0", myPicksVm.buildSmsPredictionText())

        // Per-pick QR, SMS, and Wi-Fi buttons appear right on top of the user's pick card
        composeTestRule.onNodeWithTag("mypicks_pick_qr_button_$pickId").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("mypicks_pick_sms_button_$pickId").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("mypicks_pick_wifi_button_$pickId").performScrollTo().assertIsDisplayed()

        // Tap per-pick SMS button -> opens modal directly on SMS tab with exact UNB string; Copy Text does NOT lock pick!
        composeTestRule.onNodeWithTag("mypicks_pick_sms_button_$pickId").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mypicks_sms_text").performScrollTo().assertTextContains("UNB GN11 Coach_Sam 2-1 0-0")
        composeTestRule.onNodeWithTag("mypicks_copy_sms_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mypicks_mark_shared_done").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mypicks_transfer_close_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Tap per-pick Wi-Fi button -> opens modal directly on Wi-Fi Direct panel without locking
        composeTestRule.onNodeWithTag("mypicks_pick_wifi_button_$pickId").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mypicks_transfer_close_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Tap per-pick QR button -> opens modal directly on QR display without locking
        composeTestRule.onNodeWithTag("mypicks_pick_qr_button_$pickId").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mypicks_transfer_close_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Neither the pick nor the app is locked!
        val afterSharing = runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictionById(pickId) }
        assertNotNull(afterSharing)
        assertFalse(afterSharing!!.isSharedToAdmin)
        assertFalse(AppSettings.isAdminLocked.value)
    }

    @Test
    fun animatedQrScanner_fixturesStaysOpenAcrossFramesUntilComplete() {
        val predictionsVm = PredictionsViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                PredictionsScreen(viewModel = predictionsVm, onNavigateToStandings = {})
            }
        }
        composeTestRule.waitForIdle()

        // Open Fixtures QR scanner on empty state
        composeTestRule.onNodeWithText("SCAN MATCHES QR FROM ADMIN").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("predictions_scan_dialog").assertIsDisplayed()

        // Scan Frame 1 of 2 for Fixtures -> recipient scanner MUST remain open!
        val fixFrame1 = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_GAMEWEEK_FIXTURES_EXPORT"); put("fromAdmin", true)
            put("matchweek", 11); put("batchId", "anim_fix_1"); put("f", 1); put("total", 2)
            put("fixtures", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1101); put("matchweek", 11); put("sortOrder", 0)
                    put("homeTeamName", "Arsenal"); put("awayTeamName", "Chelsea"); put("league", "Premier League")
                })
            })
        }).toString()
        val fixFrame2 = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_GAMEWEEK_FIXTURES_EXPORT"); put("fromAdmin", true)
            put("matchweek", 11); put("batchId", "anim_fix_1"); put("f", 2); put("total", 2)
            put("fixtures", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1102); put("matchweek", 11); put("sortOrder", 1)
                    put("homeTeamName", "Liverpool"); put("awayTeamName", "Everton"); put("league", "Premier League")
                })
            })
        }).toString()

        predictionsVm.updateFixturesFromQr(fixFrame1)
        waitUntil { predictionsVm.scanProgressText.value?.contains("1 of 2") == true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("predictions_scan_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("predictions_scan_progress").assertTextContains("1 of 2", substring = true)

        // Scan Frame 2 of 2 for Fixtures -> loads both matches & auto-closes scanner!
        predictionsVm.updateFixturesFromQr(fixFrame2)
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().size == 2 }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("predictions_scan_dialog").assertDoesNotExist()
    }

    @Test
    fun animatedQrScanner_allPicksStaysOpenAcrossFramesUntilComplete() {
        val myPicksVm = MyPicksViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                MyPicksScreen(viewModel = myPicksVm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("mypicks_receive_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Scan QR Code (Camera)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mypicks_scan_dialog").assertIsDisplayed()

        val picksFrame1 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT"); put("fromAdmin", false); put("isLocked", true); put("isAllPicksShare", true)
            put("matchweek", 11); put("batchId", "anim_all_1"); put("f", 1); put("total", 2)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "StayOpenUser"); put("deviceId", "dev-stay-open")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 2); put("awayScore", 1) })
                    })
                })
            })
        }).toString()
        val picksFrame2 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT"); put("fromAdmin", false); put("isLocked", true); put("isAllPicksShare", true)
            put("matchweek", 11); put("batchId", "anim_all_1"); put("f", 2); put("total", 2)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "StayOpenUser"); put("deviceId", "dev-stay-open")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 1); put("awayScore", 0) })
                    })
                })
            })
        }).toString()

        myPicksVm.processAdminSyncQr(picksFrame1)
        waitUntil { myPicksVm.scanProgressText.value?.contains("1 of 2") == true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mypicks_scan_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mypicks_scan_progress").assertTextContains("1 of 2", substring = true)

        myPicksVm.processAdminSyncQr(picksFrame2)
        waitUntil {
            AppSettings.isAdminLocked.value &&
                runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 1 }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mypicks_scan_dialog").assertDoesNotExist()
    }

    @Test
    fun usernameLimit_enforces15UnicodeCharactersAcrossEnglishArabicAndTigrigna() {
        // 1. Utility level: 15-char exact allowed, 16+ clipped cleanly in EN, AR (incl. diacritic), TI
        val en16 = "ABCDEFGHIJKLMNOP"
        assertEquals(15, UsernameUtils.characterCount(UsernameUtils.sanitize(en16)))
        assertEquals("ABCDEFGHIJKLMNO", UsernameUtils.sanitize(en16))

        val ar15 = "محمدعبداللهأحمد" // 15 Arabic letters
        val ar16 = "محمدعبداللهأحمدس" // 16 Arabic letters
        assertEquals(15, UsernameUtils.characterCount(ar15))
        assertEquals(ar15, UsernameUtils.sanitize(ar15))
        assertEquals(15, UsernameUtils.characterCount(UsernameUtils.sanitize(ar16)))
        assertEquals(ar15, UsernameUtils.sanitize(ar16))

        val ti15 = "ሰላምታንበያኩዕሶእግሪሃም" // 15 Tigrigna/Ethiopic characters
        val ti16 = "${ti15}ግ"
        assertEquals(15, UsernameUtils.characterCount(ti15))
        assertEquals(ti15, UsernameUtils.sanitize(ti15))
        assertEquals(15, UsernameUtils.characterCount(UsernameUtils.sanitize(ti16)))
        assertEquals(ti15, UsernameUtils.sanitize(ti16))

        // 2. ViewModel + Compose UI clamping in PredictionsScreen
        val predictionsVm = PredictionsViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                PredictionsScreen(viewModel = predictionsVm, onNavigateToStandings = {})
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("predictions_username_input").performTextInput(ar16)
        composeTestRule.waitForIdle()
        assertEquals(ar15, predictionsVm.predictorIdentity.value)
        composeTestRule.onNodeWithText("15/15 characters max").assertIsDisplayed()
    }

    @Test
    fun standingsImport_supports4thAnd5thPlacePrizesAndPdfExport(): Unit = runBlocking {
        val standingsVm = StandingsViewModel(app)
        val adminResultsJson = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_STANDINGS_RESULTS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("matchweek", 11)
            put("batchId", "mw11_top5_prizes")
            put("leaderboard", JSONArray().apply {
                listOf(
                    Triple("Winner1", 15, 1000 to "1000 Nakfa (1st Place Share)"),
                    Triple("Winner2", 12, 500 to "500 Nakfa (2nd Place Share)"),
                    Triple("Winner3", 9, 250 to "250 Nakfa (3rd Place Share)"),
                    Triple("Winner4", 6, 150 to "150 Nakfa (4th Place Share)"),
                    Triple("Winner5", 3, 100 to "100 Nakfa (5th Place Share)")
                ).forEachIndexed { idx, (name, pts, prizePair) ->
                    put(JSONObject().apply {
                        put("username", name)
                        put("deviceId", "dev-$idx")
                        put("points", pts)
                        put("exact", 5 - idx)
                        put("margin", 0)
                        put("outcome", 0)
                        put("prize", prizePair.second)
                        put("prizeAmount", prizePair.first)
                    })
                }
            })
        }).toString()

        standingsVm.processScannedAdminResultsQr(adminResultsJson)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getOverallLeaderboard().first().size == 5 } }

        val entries = db.footballDao().getOverallLeaderboard().first()
        val fourth = entries.first { it.username == "Winner4" }
        val fifth = entries.first { it.username == "Winner5" }
        assertEquals(150, fourth.prizeAmount)
        assertTrue(fourth.prizeText.contains("4th Place"))
        assertEquals(100, fifth.prizeAmount)
        assertTrue(fifth.prizeText.contains("5th Place"))

        val ranked = entries.mapIndexed { idx, e -> (idx + 1) to e }
        val pdfUri = standingsVm.exportStandingsPdfUri(app, ranked)
        assertNotNull(pdfUri)
    }

    @Test
    fun customGameNumber_switchesStrictlyAcrossFixturesAllPicksAndStandingsEvenLowerThanDefault(): Unit = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        val myPicksVm = MyPicksViewModel(app)
        val standingsVm = StandingsViewModel(app)

        // Lock default Game #11 first
        AppSettings.setActiveMatchweek(11, "mw_11_old")
        AppSettings.setAdminLocked(true, System.currentTimeMillis(), "mw_11_old")

        // 1. Admin posts Game #5 (LOWER than 11) -> MUST unlock and switch strictly to Game #5!
        val game5Fixtures = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_GAMEWEEK_FIXTURES_EXPORT")
            put("fromAdmin", true)
            put("matchweek", 5)
            put("batchId", "mw_5_new")
            put("fixtures", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 501); put("matchweek", 5); put("sortOrder", 0)
                    put("homeTeamName", "Real Madrid"); put("awayTeamName", "Barcelona"); put("league", "La Liga")
                })
            })
        }).toString()

        predictionsVm.updateFixturesFromQr(game5Fixtures)
        waitUntil { AppSettings.activeMatchweek.value == 5 && !AppSettings.isAdminLocked.value }
        assertEquals(5, AppSettings.activeMatchweek.value)
        assertFalse(AppSettings.isAdminLocked.value)

        // 2. Peer picks shared for custom Game #47 -> switches active Game Number to #47 so picks show up immediately!
        val peerGame47 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_PEER_PICKS_SHARE")
            put("fromAdmin", false)
            put("isLocked", false)
            put("matchweek", 47)
            put("batchId", "peer_47")
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "PeerUser47")
                    put("deviceId", "dev-peer-47")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 4701); put("home", "Inter"); put("away", "Milan"); put("homeScore", 2); put("awayScore", 2) })
                    })
                })
            })
        }).toString()
        myPicksVm.processAdminSyncQr(peerGame47)
        waitUntil { AppSettings.activeMatchweek.value == 47 }
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(47).first().any { it.username == "PeerUser47" } } }

        // 3. Standings must strictly reflect active Game Number (not sum Game #11 + Game #47!)
        db.footballDao().insertLeaderboardEntries(
            listOf(
                LeaderboardEntity(matchweek = 11, username = "OldWinner", deviceId = "d-old", points = 99, exactScores = 33, marginScores = 0, outcomeScores = 0),
                LeaderboardEntity(matchweek = 47, username = "Game47Winner", deviceId = "d-47", points = 6, exactScores = 2, marginScores = 0, outcomeScores = 0)
            )
        )
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getLeaderboardForMatchweek(47).first().size == 1 }
        }
        val activeStandings = db.footballDao().getLeaderboardForMatchweek(standingsVm.activeMatchweek.value).first()
        assertEquals(1, activeStandings.size)
        assertEquals("Game47Winner", activeStandings.first().username)
    }

    @Test
    fun allPicksQr_honestSingleQrAndMultiFrameAndFncFileRoundtrip(): Unit = runBlocking {
        val myPicksVm = MyPicksViewModel(app)
        AppSettings.setActiveMatchweek(25, "mw_25_b1")

        // Insert 6 participants with 6 matches each (>1600 chars total payload)
        val predsJson = JSONArray().apply {
            for (m in 1..6) {
                put(JSONObject().apply {
                    put("fixtureId", 2500 + m)
                    put("home", "TeamHome$m")
                    put("away", "TeamAway$m")
                    put("homeScore", m % 3)
                    put("awayScore", (m + 1) % 3)
                })
            }
        }.toString()

        db.footballDao().insertParticipantPredictions(
            (1..6).map { u ->
                ParticipantPredictionEntity(
                    matchweek = 25,
                    username = "Player$u",
                    deviceId = myPicksVm.localDeviceId,
                    predictionsJson = predsJson,
                    isSharedToAdmin = false
                )
            }
        )
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(25).first().size == 6 }
        }

        // Generate All Picks QR -> payload > 1600 chars so singleQrBitmap MUST be null (never Frame 1!) and animated frames non-empty
        myPicksVm.generateAllPicksQrData(shareAllUsers = true)
        waitUntil(timeoutMs = 8000) { !myPicksVm.isGeneratingQr.value && myPicksVm.animatedQrBitmaps.value.isNotEmpty() }
        assertNull(myPicksVm.singleQrBitmap.value)
        assertTrue(
            "Expected 6 users x 6 matches to pack into <= 10 compact crisp frames (was 36), got ${myPicksVm.animatedQrBitmaps.value.size}",
            myPicksVm.animatedQrBitmaps.value.size in 2..10
        )
        assertTrue(myPicksVm.animatedQrBitmaps.value.all { it.width == it.height && it.width >= 512 })

        // Export .fnc file in lockAll mode -> must NOT silently lock device before explicit confirmation!
        val uri = myPicksVm.exportAllPicksFileUri(app, shareAllUsers = true)
        assertNotNull(uri)
        assertFalse(AppSettings.isAdminLocked.value)

        // Test multi-frame FP_SUB scan inside MyPicksViewModel accumulates all frames instead of overwriting
        val sub1 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB"); put("d", "dev-sub"); put("u", "MultiSubUser"); put("mw", 25)
            put("batchId", "sub_batch_9"); put("f", 1); put("total", 2)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", 2501); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", 2); put("awayScore", 1) })
            })
        }).toString()
        val sub2 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB"); put("d", "dev-sub"); put("u", "MultiSubUser"); put("mw", 25)
            put("batchId", "sub_batch_9"); put("f", 2); put("total", 2)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", 2502); put("home", "Liverpool"); put("away", "Everton"); put("homeScore", 1); put("awayScore", 0) })
            })
        }).toString()
        myPicksVm.processAdminSyncQr(sub1)
        waitUntil { myPicksVm.scanProgressText.value?.contains("1 of 2") == true }
        myPicksVm.processAdminSyncQr(sub2)
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.footballDao().getParticipantPredictions(25).first().any { it.username == "MultiSubUser" }
            }
        }
        val importedSub = db.footballDao().getParticipantPredictions(25).first().first { it.username == "MultiSubUser" }
        assertEquals(2, JSONArray(importedSub.predictionsJson).length())
    }

    @Test
    fun noPrematureLocking_picksStayDirectlyEditableUntilAdminAllPicksReceived(): Unit = runBlocking {
        val myPicksVm = MyPicksViewModel(app)
        val predictionsVm = PredictionsViewModel(app)
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(11, "mw_11_rec"))
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().size == 2 }
        }
        db.footballDao().insertParticipantPredictions(
            listOf(
                ParticipantPredictionEntity(
                    matchweek = 11,
                    username = "MistakeUser",
                    deviceId = myPicksVm.localDeviceId,
                    predictionsJson = JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", 3); put("awayScore", 0) })
                    }.toString(),
                    isSharedToAdmin = false
                )
            )
        )
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().size == 1 }
        }
        val savedPick = db.footballDao().getParticipantPredictions(11).first().first()

        var navigatedToMatches = false
        composeTestRule.setContent {
            MaterialTheme {
                MyPicksScreen(
                    viewModel = myPicksVm,
                    onNavigateToMatches = { navigatedToMatches = true }
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithTag("mypicks_edit_button_${savedPick.id}").fetchSemanticsNodes().isNotEmpty()
        }

        // 1. Unlocked pick is directly editable even after exporting/sharing (no Shared & Done or Unlock needed)
        assertNotNull(myPicksVm.exportAllPicksFileUri(app, shareAllUsers = false, singleUsername = "MistakeUser"))
        assertFalse(AppSettings.isAdminLocked.value)

        composeTestRule.onNodeWithTag("mypicks_edit_button_${savedPick.id}").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        waitUntil { navigatedToMatches }
        assertEquals("MistakeUser", AppSettings.pendingEditUsername.value)
        predictionsVm.consumePendingEditUsername()
        assertEquals("MistakeUser", predictionsVm.predictorIdentity.value)
        assertNull(AppSettings.pendingEditUsername.value)
        assertNull(db.footballDao().getParticipantPredictionById(savedPick.id))
        val restoredFixture = db.footballDao().getFixturesForMatchweek(11).first().firstOrNull { it.fixtureId == 1101 }
        assertNotNull(restoredFixture)
        assertEquals(3, restoredFixture!!.predictedHomeScore)
        assertEquals(0, restoredFixture.predictedAwayScore)

        // 2. Receive official Admin All Picks -> locks app, blocks edits/deletes, and shows Share All Picks to Peers button!
        val adminLockPayload = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("isAllPicksShare", true)
            put("matchweek", 11)
            put("batchId", "mw_11_rec")
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "MistakeUser")
                    put("deviceId", myPicksVm.localDeviceId)
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 3); put("awayScore", 0) })
                    })
                })
            })
        }).toString()
        myPicksVm.processAdminSyncQr(adminLockPayload)
        waitUntil { AppSettings.isAdminLocked.value }
        composeTestRule.waitForIdle()

        val lockedPickId = db.footballDao().getParticipantPredictions(11).first().first().id
        composeTestRule.onNodeWithTag("mypicks_share_peers_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mypicks_edit_button_$lockedPickId").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mypicks_delete_button_$lockedPickId").assertDoesNotExist()
    }

    @Test
    fun settingsHowItWorks_showsWifiDirectStep4AndFullTimeCanceledStep5() {
        composeTestRule.setContent {
            MaterialTheme {
                com.example.footballpredict.ui.settings.SettingsScreen()
            }
        }
        composeTestRule.waitForIdle()

        // All Settings dropdowns start collapsed initially
        composeTestRule.onNodeWithText("How Wi-Fi Direct Offline Sharing Works").assertDoesNotExist()
        composeTestRule.onNodeWithTag("theme_mode_Dark").assertDoesNotExist()

        // Expand Rules & How It Works dropdown
        composeTestRule.onNodeWithTag("settings_rules_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Step 4 (Wi-Fi Direct) and Step 5 (Full-Time & Canceled Match Rules) exist
        composeTestRule.onNodeWithText("How Wi-Fi Direct Offline Sharing Works").assertExists()
        composeTestRule.onNodeWithText("Full-Time (90 Mins) & Canceled Match Rules").assertExists()
        // Replaced/removed cards must not exist
        composeTestRule.onNodeWithText("Unlimited Game Numbers (Multi-League)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Exact 1224 Ranking & Nakfa Prize Division").assertDoesNotExist()
        composeTestRule.onNodeWithText("When Each Screen Updates").assertDoesNotExist()
        composeTestRule.onNodeWithText("Real-World Scenarios").assertDoesNotExist()
    }

    @Test
    fun settingsThemes_showsDarkLightControlsAllSixThemesWithHighContrastAndPersistsSelection() {
        fun contrastRatio(fg: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color): Double {
            fun linearize(c: Float): Double =
                if (c <= 0.03928f) c / 12.92 else Math.pow(((c + 0.055) / 1.055), 2.4)
            fun lum(color: androidx.compose.ui.graphics.Color): Double =
                0.2126 * linearize(color.red) + 0.7152 * linearize(color.green) + 0.0722 * linearize(color.blue)
            val l1 = lum(fg)
            val l2 = lum(bg)
            return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
        }

        // Verify every theme's Dark and Light color schemes meet strict WCAG AA (>= 4.5:1) text readability
        val styles = com.example.footballpredict.ui.theme.AppThemeStyle.entries
        assertTrue("Expected at least 6 themes", styles.size >= 6)
        styles.forEach { style ->
            listOf("Dark" to style.darkScheme, "Light" to style.lightScheme).forEach { (variant, scheme) ->
                assertTrue("${style.id} $variant onBackground/background readable", contrastRatio(scheme.onBackground, scheme.background) >= 7.0)
                assertTrue("${style.id} $variant onSurface/surface readable", contrastRatio(scheme.onSurface, scheme.surface) >= 7.0)
                assertTrue("${style.id} $variant onSurfaceVariant/surface readable", contrastRatio(scheme.onSurfaceVariant, scheme.surface) >= 4.5)
                assertTrue("${style.id} $variant onPrimary/primary readable", contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5)
                assertTrue("${style.id} $variant onSecondary/secondary readable", contrastRatio(scheme.onSecondary, scheme.secondary) >= 4.5)
                assertTrue("${style.id} $variant onPrimaryContainer/primaryContainer readable", contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 7.0)
                assertTrue("${style.id} $variant primary/surface readable", contrastRatio(scheme.primary, scheme.surface) >= 4.2)
            }
        }

        composeTestRule.setContent {
            val mode by AppSettings.themeMode.collectAsState()
            val styleId by AppSettings.themeStyle.collectAsState()
            com.example.footballpredict.ui.theme.FootballPredictTheme(
                darkTheme = mode == "Dark",
                themeStyleId = styleId
            ) {
                com.example.footballpredict.ui.settings.SettingsScreen()
            }
        }
        composeTestRule.waitForIdle()

        // Theme dropdown starts collapsed initially
        composeTestRule.onNodeWithTag("theme_mode_Dark").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_theme_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Dark, Light, System buttons exist and are visible
        composeTestRule.onNodeWithTag("theme_mode_Dark").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("theme_mode_Light").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("theme_mode_System").performScrollTo().assertIsDisplayed()

        // All 6 themes + both their Dark and Light preview tiles exist
        styles.forEach { style ->
            composeTestRule.onNodeWithTag("theme_style_card_${style.id}").assertExists()
            composeTestRule.onNodeWithTag("theme_preview_dark_${style.id}").assertExists()
            composeTestRule.onNodeWithTag("theme_preview_light_${style.id}").assertExists()
        }

        // Tap Light preview of Pitch Emerald -> selects PitchEmerald + Light mode
        composeTestRule.onNodeWithTag("theme_preview_light_PitchEmerald").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("PitchEmerald", AppSettings.themeStyle.value)
        assertEquals("Light", AppSettings.themeMode.value)

        // Tap Dark preview of Champions Gold -> selects ChampionsGold + Dark mode
        composeTestRule.onNodeWithTag("theme_preview_dark_ChampionsGold").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("ChampionsGold", AppSettings.themeStyle.value)
        assertEquals("Dark", AppSettings.themeMode.value)

        // Tap global Light mode toggle -> keeps ChampionsGold and switches to Light
        composeTestRule.onNodeWithTag("theme_mode_Light").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("ChampionsGold", AppSettings.themeStyle.value)
        assertEquals("Light", AppSettings.themeMode.value)

        // Verify Nordic Teal duplicate was removed and Habesha theme can be selected in both Dark and Light modes
        assertTrue(styles.none { it.id.equals("NeonFloodlight", ignoreCase = true) || it.displayName.contains("Nordic", ignoreCase = true) })
        assertTrue(styles.any { it.id == "Habesha" && it.displayName == "Habesha" })
        assertEquals(
            com.example.footballpredict.ui.theme.AppThemeStyle.PITCH_EMERALD,
            com.example.footballpredict.ui.theme.AppThemeStyle.fromId("NeonFloodlight")
        )
        composeTestRule.onNodeWithTag("theme_preview_light_Habesha").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("Habesha", AppSettings.themeStyle.value)
        assertEquals("Light", AppSettings.themeMode.value)

        composeTestRule.onNodeWithTag("theme_preview_dark_Habesha").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("Habesha", AppSettings.themeStyle.value)
        assertEquals("Dark", AppSettings.themeMode.value)
    }

    @Test
    fun kickoffCountdown_rendersLiveBannerAndFiresOneLivelyNotificationTwoHoursAfterKickoff() {
        com.example.footballpredict.util.AllPicksReminderScheduler.resetForTesting(app)
        val now = System.currentTimeMillis()
        val twoHours = com.example.footballpredict.util.AllPicksReminderScheduler.TWO_HOURS_MS

        // 1. Pure state transitions: UPCOMING -> IN_WINDOW -> CLOSED_GET_ALL_PICKS -> ALL_PICKS_LOCKED
        val upcoming = com.example.footballpredict.util.AllPicksReminderScheduler.computeCountdownState(
            firstKickoffMillis = now + 3_600_000L,
            nowMillis = now,
            isAdminLocked = false,
            matchweek = 12
        )
        assertEquals(com.example.footballpredict.util.KickoffPhase.UPCOMING, upcoming.phase)
        assertTrue(upcoming.headline.contains("Kickoff Countdown"))

        val inWindow = com.example.footballpredict.util.AllPicksReminderScheduler.computeCountdownState(
            firstKickoffMillis = now - 30 * 60_000L,
            nowMillis = now,
            isAdminLocked = false,
            matchweek = 12
        )
        assertEquals(com.example.footballpredict.util.KickoffPhase.IN_WINDOW, inWindow.phase)
        assertTrue(inWindow.headline.contains("First Match Underway"))

        val closed = com.example.footballpredict.util.AllPicksReminderScheduler.computeCountdownState(
            firstKickoffMillis = now - twoHours - 60_000L,
            nowMillis = now,
            isAdminLocked = false,
            matchweek = 12
        )
        assertEquals(com.example.footballpredict.util.KickoffPhase.CLOSED_GET_ALL_PICKS, closed.phase)
        assertTrue(closed.headline.contains("Predictions Closed"))
        assertEquals("CLOSED", closed.timerText)

        // 2. Notification fires ONCE at >= 2h after kickoff and NEVER twice for the same matchweek
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val nm = app.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNm = org.robolectric.Shadows.shadowOf(nm)
        nm.cancelAll()

        com.example.footballpredict.util.AllPicksReminderScheduler.scheduleOrTrigger(
            context = app,
            matchweek = 12,
            firstKickoffMillis = now - twoHours - 5_000L,
            isAllPicksLocked = false,
            nowMillis = now
        )
        assertTrue(com.example.footballpredict.util.AllPicksReminderScheduler.hasNotificationBeenSent(app, 12))
        assertEquals(1, shadowNm.size())
        val posted = shadowNm.allNotifications.first()
        val postedTitle = posted.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
        val postedText = posted.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue(postedTitle.contains("All Picks", ignoreCase = true))
        assertTrue(postedText.contains("Game #12") && postedText.contains("closed", ignoreCase = true))

        // Second trigger for same matchweek MUST NOT send a duplicate notification
        com.example.footballpredict.util.AllPicksReminderScheduler.scheduleOrTrigger(
            context = app,
            matchweek = 12,
            firstKickoffMillis = now - twoHours - 5_000L,
            isAllPicksLocked = false,
            nowMillis = now + 60_000L
        )
        assertEquals(1, shadowNm.size())

        // If already locked (All Picks received), notification for new matchweek 13 MUST NOT fire
        AppSettings.setActiveMatchweek(13, "mw_13_locked")
        AppSettings.setAdminLocked(true, now, "mw_13_locked")
        com.example.footballpredict.util.AllPicksReminderScheduler.scheduleOrTrigger(
            context = app,
            matchweek = 13,
            firstKickoffMillis = now - twoHours - 5_000L,
            isAllPicksLocked = true,
            nowMillis = now
        )
        assertFalse(com.example.footballpredict.util.AllPicksReminderScheduler.hasNotificationBeenSent(app, 13))

        // 3. UI check: PredictionsScreen renders the live Kickoff Countdown Card when fixtures are loaded
        AppSettings.resetForTesting()
        com.example.footballpredict.util.AllPicksReminderScheduler.resetForTesting(app)
        val predictionsVm = PredictionsViewModel(app)
        val futureKickoff = System.currentTimeMillis() + 5_400_000L
        val upcomingFixturesJson = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_GAMEWEEK_FIXTURES_EXPORT")
            put("fromAdmin", true)
            put("matchweek", 14)
            put("batchId", "mw_14_countdown")
            put("fixtures", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1401); put("matchweek", 14); put("sortOrder", 0)
                    put("homeTeamName", "Arsenal"); put("awayTeamName", "Chelsea")
                    put("league", "Premier League"); put("kickoffTimestamp", futureKickoff)
                })
            })
        }).toString()
        predictionsVm.updateFixturesFromQr(upcomingFixturesJson)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(14).first().size == 1 } }

        composeTestRule.setContent {
            com.example.footballpredict.ui.theme.FootballPredictTheme(darkTheme = false, themeStyleId = "Classic") {
                PredictionsScreen(viewModel = predictionsVm, onNavigateToStandings = {})
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithTag("predictions_kickoff_countdown_card").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("predictions_kickoff_countdown_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("predictions_kickoff_countdown_headline", useUnmergedTree = true)
            .assertTextContains("Kickoff Countdown", substring = true)

        // 4. Background BroadcastReceiver & BootReceiver fire real system notification once 2h have passed
        com.example.footballpredict.util.AllPicksReminderScheduler.resetForTesting(app)
        nm.cancelAll()
        val pastKickoff = System.currentTimeMillis() - twoHours - 10_000L
        com.example.footballpredict.util.AllPicksReminderScheduler.scheduleOrTrigger(
            context = app,
            matchweek = 15,
            firstKickoffMillis = pastKickoff + twoHours + 60_000L, // first schedule in future so it persists
            isAllPicksLocked = false,
            nowMillis = System.currentTimeMillis()
        )
        assertFalse(com.example.footballpredict.util.AllPicksReminderScheduler.hasNotificationBeenSent(app, 15))
        // Simulate AlarmManager firing AllPicksReminderReceiver in background
        val receiver = com.example.footballpredict.util.AllPicksReminderReceiver()
        receiver.onReceive(
            app,
            android.content.Intent("com.example.footballpredict.ACTION_ALL_PICKS_REMINDER_15").apply {
                putExtra(com.example.footballpredict.util.AllPicksReminderScheduler.EXTRA_MATCHWEEK, 15)
            }
        )
        assertTrue(com.example.footballpredict.util.AllPicksReminderScheduler.hasNotificationBeenSent(app, 15))
        assertEquals(1, shadowNm.size())
    }

    @Test
    fun allPicksWithPrizes_showsZeroPointStandingsBeforeScoresAndExactSplitsAfterScores(): Unit = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        val picksVm = MyPicksViewModel(app)
        val standingsVm = StandingsViewModel(app)

        // 1. Load Game #21 fixture
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(21, "mw_21_prizes"))
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(21).first().size == 2 } }
        val fixtures = db.footballDao().getFixturesForMatchweek(21).first()
        val f1 = fixtures[0]

        // 2. Import Admin All Picks payload carrying prizePool [500, 300, 200, 100, 50] with NO scores entered yet
        val allPredsArr = JSONArray().apply {
            listOf(
                "T1A" to (2 to 1),
                "T1B" to (2 to 1),
                "T1C" to (2 to 1),
                "T4A" to (3 to 0),
                "T4B" to (3 to 0)
            ).forEachIndexed { idx, (uname, score) ->
                put(JSONObject().apply {
                    put("username", uname)
                    put("deviceId", "dev_p_$idx")
                    put("predictionsJson", JSONArray().apply {
                        put(JSONObject().apply {
                            put("fixtureId", f1.fixtureId)
                            put("home", f1.homeTeamName)
                            put("away", f1.awayTeamName)
                            put("homeScore", score.first)
                            put("awayScore", score.second)
                        })
                    }.toString())
                })
            }
        }
        val adminAllPicksWithPrizes = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT")
            put("fromAdmin", true)
            put("isAllPicksShare", true)
            put("isLocked", true)
            put("lockedAt", System.currentTimeMillis())
            put("batchId", "mw_21_prizes")
            put("matchweek", 21)
            put("prizePool", JSONObject().apply {
                put("first", 500)
                put("second", 300)
                put("third", 200)
                put("fourth", 100)
                put("fifth", 50)
            })
            put("allPredictions", allPredsArr)
        }).toString()

        picksVm.processAdminSyncQr(adminAllPicksWithPrizes)
        waitUntil {
            AppSettings.isAdminLocked.value &&
                AppSettings.activePrizePools.value.first == 500 &&
                runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(21).first().size == 5 }
        }

        // 3. Render StandingsScreen BEFORE any match scores are entered -> all 5 picks must appear with 0 points!
        composeTestRule.setContent {
            com.example.footballpredict.ui.theme.FootballPredictTheme(darkTheme = false, themeStyleId = "Classic") {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            standingsVm.participantLeaderboard.value.size == 5
        }
        assertTrue(standingsVm.participantLeaderboard.value.all { it.points == 0 })
        composeTestRule.onNodeWithTag("standings_prize_pool_summary").assertDoesNotExist()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_T1A"))
        composeTestRule.onNodeWithTag("standings_row_T1A").assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_T4B"))
        composeTestRule.onNodeWithTag("standings_row_T4B").assertIsDisplayed()

        // 4. Now enter match score 2-1 -> pools [500, 300, 200, 100, 50] total 1150 ->
        // T1A/T1B/T1C tie for 1st ((1000/1150)*100 / 3 = 28.98%) and T4A/T4B tie for 4th ((150/1150)*100 / 2 = 6.52%)
        standingsVm.saveMatchScoresAndCalculateStandingsLocally(
            resultMap = mapOf(f1.fixtureId to (2 to 1)),
            statusMap = mapOf(f1.fixtureId to true)
        )
        waitUntil {
            standingsVm.participantLeaderboard.value.any { it.username == "T1A" && it.points == 3 }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_prize_pool_summary").assertDoesNotExist()
        // Winners in ranks 1..5 display their exact earned % share right next to points
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_T1A"))
        composeTestRule.onNodeWithTag("standings_prize_T1A", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("28.98%")
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_T4A"))
        composeTestRule.onNodeWithTag("standings_prize_T4A", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("6.52%")

        // Top banner shows Admin's base 1st..5th shares (converted to % — NOT live divided shares)
        composeTestRule.onNodeWithTag("standings_mode_tabs").assertDoesNotExist()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_prize_shares_card"))
        composeTestRule.onNodeWithTag("standings_prize_shares_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_1", useUnmergedTree = true)
            .assertTextEquals("43.48%")
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_2", useUnmergedTree = true)
            .assertTextEquals("26.09%")
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_3", useUnmergedTree = true)
            .assertTextEquals("17.39%")
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_4", useUnmergedTree = true)
            .assertTextEquals("8.7%")
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_5", useUnmergedTree = true)
            .assertTextEquals("4.35%")
        composeTestRule.onNodeWithTag("standings_prize_tier_absorbed_2", useUnmergedTree = true)
            .assertDoesNotExist()
        // Never expose Nakfa totals to User app
        composeTestRule.onNodeWithText("1150", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Nfk", substring = true).assertDoesNotExist()
    }

    @Test
    fun usernameCheck_usesOnlyAllPicksAndResetsWhenMatchesAreUpdated(): Unit = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        val standingsVm = StandingsViewModel(app)

        // 1. Load Game #22 batch A and submit prediction for "RepeatUser"
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(22, "mw_22_batch_a"))
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(22).first().size == 2 } }
        val fixturesA = db.footballDao().getFixturesForMatchweek(22).first()

        predictionsVm.updatePredictorIdentity("RepeatUser")
        predictionsVm.submitPrediction(fixturesA[0], 2, 1)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(22).first().any { it.predictedHomeScore != null } } }
        predictionsVm.lockAndSavePredictions()
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(22).first().size == 1 } }

        // Save scores so RepeatUser also exists in participant_leaderboard
        standingsVm.saveMatchScoresAndCalculateStandingsLocally(
            resultMap = mapOf(fixturesA[0].fixtureId to (2 to 1)),
            statusMap = mapOf(fixturesA[0].fixtureId to true)
        )
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getLeaderboardForMatchweek(22).first().size == 1 } }

        // 2. Delete RepeatUser from All Picks while leaderboard still has RepeatUser -> MUST ALLOW reusing RepeatUser!
        val pickId = db.footballDao().getParticipantPredictions(22).first().first().id
        db.footballDao().deleteParticipantPrediction(pickId)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(22).first().isEmpty() } }

        predictionsVm.updatePredictorIdentity("RepeatUser")
        predictionsVm.submitPrediction(fixturesA[0], 1, 0)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(22).first().any { it.predictedHomeScore == 1 } } }
        predictionsVm.lockAndSavePredictions()
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(22).first().size == 1 } }

        // 3. Admin updates matches with a new batch on the SAME Game #22 -> old All Picks & Leaderboard MUST reset!
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(22, "mw_22_batch_b"))
        waitUntil {
            AppSettings.currentBatchId.value == "mw_22_batch_b" &&
                runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(22).first().isEmpty() } &&
                runBlocking(Dispatchers.IO) { db.footballDao().getLeaderboardForMatchweek(22).first().isEmpty() } &&
                runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(22).first().size == 2 }
        }

        // Now RepeatUser can immediately predict on the updated matches without "already used" error!
        val fixturesB = db.footballDao().getFixturesForMatchweek(22).first()
        predictionsVm.updatePredictorIdentity("RepeatUser")
        predictionsVm.submitPrediction(fixturesB[0], 3, 1)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(22).first().any { it.predictedHomeScore == 3 } } }
        predictionsVm.lockAndSavePredictions()
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(22).first().size == 1 } }
        assertEquals("RepeatUser", db.footballDao().getParticipantPredictions(22).first().first().username)
    }

    @Test
    fun enlargedScoreSteppers_andQrSpeedStepper_clampBetweenHalfAndDoubleSpeed() {
        val predictionsVm = PredictionsViewModel(app)
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(25, "mw_25_steppers"))
        waitUntil {
            runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(25).first().size == 2 }
        }
        val fixtures = runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(25).first() }
        val f1 = fixtures[0]
        val f2 = fixtures[1]

        composeTestRule.setContent {
            MaterialTheme {
                PredictionsScreen(viewModel = predictionsVm, onNavigateToStandings = {})
            }
        }
        waitUntil {
            composeTestRule.onAllNodesWithTag("home_stepper_${f1.fixtureId}_plus").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify enlarged score steppers increment & decrement cleanly
        composeTestRule.onNodeWithTag("predictions_matches_list")
            .performScrollToNode(hasTestTag("home_stepper_${f1.fixtureId}_plus"))
        composeTestRule.onNodeWithTag("home_stepper_${f1.fixtureId}_plus").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_stepper_${f1.fixtureId}_plus").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_stepper_${f1.fixtureId}_value").assertTextContains("2")
        composeTestRule.onNodeWithTag("home_stepper_${f1.fixtureId}_minus").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_stepper_${f1.fixtureId}_value").assertTextContains("1")

        // Submit both fixtures so all fixtures are predicted before locking
        predictionsVm.submitPrediction(f1, 1, 0)
        predictionsVm.submitPrediction(f2, 1, 0)
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.footballDao().getFixturesForMatchweek(25).first().count { it.predictedHomeScore != null } == 2
            }
        }

        // Lock prediction & open transfer modal to test QR speed stepper (0.5x .. 2.0x)
        predictionsVm.updatePredictorIdentity("StepperTester")
        composeTestRule.waitForIdle()
        predictionsVm.lockAndSavePredictions()
        waitUntil { predictionsVm.animatedQrBitmaps.value.isNotEmpty() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("qr_speed_value").performScrollTo().assertTextContains("1x", substring = true)
        // Decrease twice -> 0.5x (minimum)
        composeTestRule.onNodeWithTag("qr_speed_decrease").performClick()
        composeTestRule.onNodeWithTag("qr_speed_decrease").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("qr_speed_value").assertTextContains("0.5x", substring = true)
        composeTestRule.onNodeWithTag("qr_speed_decrease").assertIsNotEnabled()

        // Increase 6 times -> 2x (maximum)
        repeat(6) {
            composeTestRule.onNodeWithTag("qr_speed_increase").performClick()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("qr_speed_value").assertTextContains("2x", substring = true)
        composeTestRule.onNodeWithTag("qr_speed_increase").assertIsNotEnabled()
    }

    @Test
    fun hotspotQrTransfer_roundtripAndInitialDrawerClosed(): Unit = runBlocking {
        // 1. Verify Hotspot QR JSON encoding/decoding & live TCP pull roundtrip
        val payload = """{"type":"FP_PREDICTION_SUBMIT","username":"HotspotHero","matchweek":26}"""
        val token = "tok_test_1234"
        val server = java.net.ServerSocket(0)
        val port = server.localPort
        val serverJob = launch(Dispatchers.IO) {
            server.use { srv ->
                val client = srv.accept()
                client.use { sock ->
                    val line = java.io.BufferedReader(java.io.InputStreamReader(sock.getInputStream())).readLine()
                    val writer = java.io.BufferedWriter(java.io.OutputStreamWriter(sock.getOutputStream()))
                    if (line == "PULL $token") {
                        writer.write("$payload\n")
                    } else {
                        writer.write("ERR_TOKEN\n")
                    }
                    writer.flush()
                }
            }
        }

        val info = com.example.footballpredict.util.WifiQrInfo(
            ssid = "AndroidShare_1234",
            passphrase = "secretpass",
            host = "127.0.0.1",
            port = port,
            token = token,
            mode = "lan"
        )
        val parsed = com.example.footballpredict.util.WifiQrInfo.parse(info.toQrJson())
        assertNotNull(parsed)
        assertEquals("AndroidShare_1234", parsed!!.ssid)
        assertEquals(port, parsed.port)
        assertEquals(token, parsed.token)

        val fetched = com.example.footballpredict.util.WifiDirectTransferHelper.pullPayloadFromServer(
            host = parsed.host,
            port = parsed.port,
            token = parsed.token
        )
        assertTrue(fetched.success)
        assertEquals(payload, fetched.payload)
        serverJob.cancelAndJoin()

        // 2. Verify SettingsScreen starts with all dropdowns collapsed (not opened initially)
        composeTestRule.setContent {
            MaterialTheme {
                com.example.footballpredict.ui.settings.SettingsScreen()
            }
        }
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodesWithText("Tigrinya").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun standingsLiveTable_showsSingleLineLabelsStatsRowAndExpandedBreakdown() {
        runBlocking(Dispatchers.IO) {
            db.footballDao().insertTeams(
                listOf(
                    TeamEntity(3001, "Manchester United", "MUN", ""),
                    TeamEntity(3002, "Wolverhampton Wanderers", "WOL", "")
                )
            )
            db.footballDao().insertFixtures(
                listOf(
                    FixtureEntity(
                        id = 3101,
                        matchweek = 11,
                        homeTeamId = 3001,
                        awayTeamId = 3002,
                        kickoffTimestamp = System.currentTimeMillis() - 7_200_000L,
                        homeScore = 2,
                        awayScore = 1,
                        isFinished = true
                    )
                )
            )
            db.footballDao().insertParticipantPredictions(
                listOf(
                    ParticipantPredictionEntity(
                        id = 301,
                        matchweek = 11,
                        username = "LongPredictorName",
                        deviceId = "dev-live-table",
                        predictionsJson = JSONArray().apply {
                            put(JSONObject().apply {
                                put("fixtureId", 3101)
                                put("home", "Manchester United")
                                put("away", "Wolverhampton Wanderers")
                                put("homeScore", 2)
                                put("awayScore", 1)
                            })
                        }.toString()
                    )
                )
            )
            db.footballDao().insertLeaderboardEntries(
                listOf(
                    LeaderboardEntity(
                        id = 301,
                        matchweek = 11,
                        username = "LongPredictorName",
                        deviceId = "dev-live-table",
                        points = 3,
                        exactScores = 1,
                        marginScores = 0,
                        outcomeScores = 0
                    )
                )
            )
        }
        AppSettings.setPrizePoolForMatchweek(11, com.example.footballpredict.data.scoring.PrizePools(first = 500, second = 300, third = 200))

        val standingsVm = StandingsViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        waitUntil { standingsVm.participantLeaderboard.value.isNotEmpty() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("standings_summary_metrics_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_prize_pool_summary").assertDoesNotExist()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_LongPredictorName"))
        composeTestRule.onNodeWithTag("standings_row_LongPredictorName").assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_stats_row_LongPredictorName", useUnmergedTree = true)
            .assertIsDisplayed()
        // Rank 1 winner shows percentage share next to points
        composeTestRule.onNodeWithTag("standings_prize_LongPredictorName", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("50%")

        // Expand row and verify match breakdown card with styled pill badge (no circle fill)
        composeTestRule.onNodeWithTag("standings_row_LongPredictorName").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_LongPredictorName"))
        composeTestRule.onNodeWithTag("standings_breakdown_row_LongPredictorName_0", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_match_badge_LongPredictorName_0", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasContentDescription("+3 (Exact!)"))
        composeTestRule.onNodeWithTag("standings_accuracy_circle_LongPredictorName_0", useUnmergedTree = true)
            .assertDoesNotExist()

        // Verify top Admin Prize Share labels show base 50% / 30% / 20%
        composeTestRule.onNodeWithTag("standings_mode_tabs").assertDoesNotExist()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_prize_shares_card"))
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_1", useUnmergedTree = true)
            .assertTextEquals("50%")
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_2", useUnmergedTree = true)
            .assertTextEquals("30%")
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_3", useUnmergedTree = true)
            .assertTextEquals("20%")
    }

    @Test
    fun standingsLegendFindMeAndRankMovement_workCorrectly() {
        val localDeviceId = ActivationManager(app).getDeviceId()
        runBlocking(Dispatchers.IO) {
            db.footballDao().insertTeams(
                listOf(
                    TeamEntity(4001, "Arsenal", "ARS", ""),
                    TeamEntity(4002, "Chelsea", "CHE", ""),
                    TeamEntity(4003, "Liverpool", "LIV", ""),
                    TeamEntity(4004, "Man City", "MCI", "")
                )
            )
            db.footballDao().insertFixtures(
                listOf(
                    FixtureEntity(
                        id = 4101,
                        matchweek = 11,
                        homeTeamId = 4001,
                        awayTeamId = 4002,
                        kickoffTimestamp = System.currentTimeMillis() - 7_200_000L,
                        homeScore = 1,
                        awayScore = 0,
                        isFinished = true
                    ),
                    FixtureEntity(
                        id = 4102,
                        matchweek = 11,
                        homeTeamId = 4003,
                        awayTeamId = 4004,
                        kickoffTimestamp = System.currentTimeMillis() - 3_600_000L,
                        isFinished = false
                    )
                )
            )
            // Insert 20 participants: Player01 starts #1 (got match 1 exact 1-0, missed match 2),
            // LocalClimber (this device) starts lower (missed match 1, got match 2 exact 3-1)
            val preds = (1..20).map { i ->
                val isLocal = i == 20
                val name = if (isLocal) "LocalClimber" else "Player${i.toString().padStart(2, '0')}"
                val dev = if (isLocal) localDeviceId else "remote-dev-$i"
                val m1Score = if (i == 1) (1 to 0) else if (i <= 5) (2 to 1) else (0 to 2)
                val m2Score = if (isLocal) (3 to 1) else (0 to 0)
                ParticipantPredictionEntity(
                    id = 400 + i,
                    matchweek = 11,
                    username = name,
                    deviceId = dev,
                    predictionsJson = JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 4101); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", m1Score.first); put("awayScore", m1Score.second) })
                        put(JSONObject().apply { put("fixtureId", 4102); put("home", "Liverpool"); put("away", "Man City"); put("homeScore", m2Score.first); put("awayScore", m2Score.second) })
                    }.toString()
                )
            }
            db.footballDao().insertParticipantPredictions(preds)
        }

        val standingsVm = StandingsViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        waitUntil { standingsVm.participantLeaderboard.value.size == 20 }
        composeTestRule.waitForIdle()

        // 1. Compact Legend Bar visible
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_legend_bar"))
        composeTestRule.onNodeWithTag("standings_legend_bar").assertIsDisplayed()

        // 2. Floating "Find Me" pill visible for 20+ players & tapping scrolls to and expands user row
        composeTestRule.onNodeWithTag("standings_find_me_fab").assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_find_me_fab").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_LocalClimber"))
        composeTestRule.onNodeWithTag("standings_breakdown_row_LocalClimber_0", useUnmergedTree = true)
            .assertIsDisplayed()

        // 3. Enter match 2 final score (3-1) -> LocalClimber climbs up (▲) and Player02 drops down (▼)!
        standingsVm.saveMatchScoresAndCalculateStandingsLocally(
            resultMap = mapOf(4101 to (1 to 0), 4102 to (3 to 1)),
            statusMap = mapOf(4101 to true, 4102 to true)
        )
        waitUntil {
            val deltas = standingsVm.rankDeltas.value
            (deltas["localclimber"] ?: 0) > 0 && (deltas["player02"] ?: 0) < 0
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_LocalClimber"))
        composeTestRule.onNodeWithTag("standings_rank_delta_LocalClimber", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("▲", substring = true)
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_Player02"))
        composeTestRule.onNodeWithTag("standings_rank_delta_Player02", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("▼", substring = true)
    }

    @Test
    fun allPicksOnlyLockRule_onlyAdminAllPicksAndLockedPeerRelayLockPredictions() = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        val myPicksVm = MyPicksViewModel(app)
        val standingsVm = StandingsViewModel(app)

        // 1. Admin Fixtures sync MUST NOT lock
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(11, "mw_11_lock_rule"))
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(11).first().size == 2 } }
        assertFalse(AppSettings.isAdminLocked.value)

        // 2. Single-user pick share (even if flagged) MUST NOT lock
        val singlePickPayload = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_PARTICIPANT_PREDICTION_EXPORT")
            put("fromAdmin", false)
            put("isLocked", true)
            put("matchweek", 11)
            put("username", "SoloFriend")
            put("deviceId", "dev-solo-friend")
            put("predictions", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 2); put("awayScore", 0) })
                put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 1); put("awayScore", 1) })
            })
        }).toString()
        myPicksVm.processAdminSyncQr(singlePickPayload)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().any { it.username == "SoloFriend" } } }
        assertFalse("Single pick import must NOT lock", AppSettings.isAdminLocked.value)

        // 3. Unlocked peer picks share MUST NOT lock
        val unlockedPeerPayload = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_PEER_PICKS_SHARE")
            put("fromAdmin", false)
            put("isLocked", false)
            put("isAllPicksShare", false)
            put("matchweek", 11)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "PeerUnlocked"); put("deviceId", "dev-peer-unlocked")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 1); put("awayScore", 0) })
                        put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 2); put("awayScore", 2) })
                    })
                })
            })
        }).toString()
        myPicksVm.processAdminSyncQr(unlockedPeerPayload)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(11).first().any { it.username == "PeerUnlocked" } } }
        assertFalse("Unlocked peer share must NOT lock", AppSettings.isAdminLocked.value)

        // 4. Unlocked peer standings share MUST NOT lock
        val unlockedPeerStandings = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_PEER_STANDINGS_SHARE")
            put("fromAdmin", false)
            put("isLocked", false)
            put("isStandingsShare", true)
            put("matchweek", 11)
            put("results", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 2); put("awayScore", 0); put("isCanceled", false) })
            })
        }).toString()
        standingsVm.clearScanMessage()
        standingsVm.processScannedAdminResultsQr(unlockedPeerStandings)
        waitUntil { standingsVm.scanMessage.value != null }
        assertFalse("Unlocked peer standings share must NOT lock", AppSettings.isAdminLocked.value)

        // 5. Admin Standings/Results sync (even without All Picks first) DOES lock!
        val adminStandingsPayload = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_STANDINGS_RESULTS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("isStandingsShare", true)
            put("batchId", "mw_11_standings_lock")
            put("matchweek", 11)
            put("results", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 2); put("awayScore", 0); put("isCanceled", false) })
            })
            put("leaderboard", JSONArray().apply {
                put(JSONObject().apply { put("username", "OfficialPlayer"); put("deviceId", "dev-official"); put("points", 3); put("exact", 1); put("margin", 0); put("outcome", 0) })
            })
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "OfficialPlayer"); put("deviceId", "dev-official")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 2); put("awayScore", 0) })
                        put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 1); put("awayScore", 1) })
                    })
                })
            })
        }).toString()
        standingsVm.clearScanMessage()
        standingsVm.processScannedAdminResultsQr(adminStandingsPayload)
        waitUntil { AppSettings.isAdminLocked.value }
        assertTrue("Admin Standings export MUST lock predictions", AppSettings.isAdminLocked.value)

        // 5b. Locked user relays Standings to another user -> receiver DOES lock (works on Standings, MyPicks, AND Predictions tabs)
        val peerLockedStandingsPayload = standingsVm.buildStandingsShareJson()
        val peerLockedStandingsObj = JSONObject(peerLockedStandingsPayload)
        assertTrue(peerLockedStandingsObj.getBoolean("isLocked"))
        assertTrue(peerLockedStandingsObj.getBoolean("isStandingsShare"))

        AppSettings.resetForTesting()
        assertFalse(AppSettings.isAdminLocked.value)
        standingsVm.clearScanMessage()
        standingsVm.processScannedAdminResultsQr(peerLockedStandingsPayload)
        waitUntil { AppSettings.isAdminLocked.value }
        assertTrue("Peer-relayed locked Standings MUST lock receiver via Standings tab", AppSettings.isAdminLocked.value)

        // Also verify importing Admin Standings from MyPicks tab locks & imports leaderboard + predictions
        AppSettings.resetForTesting()
        assertFalse(AppSettings.isAdminLocked.value)
        myPicksVm.processAdminSyncQr(adminStandingsPayload)
        waitUntil { AppSettings.isAdminLocked.value }
        assertTrue("Admin Standings imported on MyPicks tab MUST lock", AppSettings.isAdminLocked.value)
        val lbAfterMyPicksImport = runBlocking(Dispatchers.IO) { db.footballDao().getLeaderboardForMatchweek(11).first() }
        assertTrue("Leaderboard must be imported even via MyPicks tab", lbAfterMyPicksImport.any { it.username == "OfficialPlayer" })

        // Also verify importing Admin Standings from Predictions tab locks & imports leaderboard + predictions
        AppSettings.resetForTesting()
        assertFalse(AppSettings.isAdminLocked.value)
        predictionsVm.updateFixturesFromQr(adminStandingsPayload)
        waitUntil { AppSettings.isAdminLocked.value }
        assertTrue("Admin Standings imported on Predictions tab MUST lock", AppSettings.isAdminLocked.value)

        // 6. Admin All Picks export also locks & locked user relay locks receiver
        AppSettings.resetForTesting()
        val adminAllPicksPayload = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("isAllPicksShare", true)
            put("matchweek", 11)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "OfficialPlayer"); put("deviceId", "dev-official")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1101); put("homeScore", 2); put("awayScore", 0) })
                        put(JSONObject().apply { put("fixtureId", 1102); put("homeScore", 1); put("awayScore", 1) })
                    })
                })
            })
        }).toString()
        myPicksVm.processAdminSyncQr(adminAllPicksPayload)
        waitUntil { AppSettings.isAdminLocked.value }
        assertTrue("Admin All Picks export MUST lock predictions", AppSettings.isAdminLocked.value)

        myPicksVm.generateAllPicksQrData(shareAllUsers = true)
        waitUntil { myPicksVm.allPicksPayloadJson.value?.contains("FP_ALL_PICKS_EXPORT") == true }
        val peerRelayPayload = myPicksVm.allPicksPayloadJson.value!!

        // Reset to simulate a fresh receiver device
        AppSettings.resetForTesting()
        assertFalse(AppSettings.isAdminLocked.value)
        standingsVm.processScannedAdminResultsQr(peerRelayPayload)
        waitUntil { AppSettings.isAdminLocked.value }
        assertTrue("Peer-relayed locked All Picks MUST lock receiver", AppSettings.isAdminLocked.value)
    }

    @Test
    fun wifiDirectHotspotQr_autoServerMultiClientAndGatewayFallbackWorks() = runBlocking {
        val samplePayload = """{"type":"FP_ALL_PICKS_EXPORT","matchweek":11,"isLocked":true,"allPredictions":[]}"""
        val readyState = CompletableDeferred<com.example.footballpredict.util.HotspotQrSessionState>()
        val deliveredCounts = mutableListOf<Int>()

        val serverJob = launch(Dispatchers.IO) {
            WifiDirectTransferHelper.startHotspotQrTransferServer(
                context = app,
                payloadJson = samplePayload,
                onStateChanged = { state ->
                    if (!state.isStarting && !state.qrJson.isNullOrBlank() && !readyState.isCompleted) {
                        readyState.complete(state)
                    }
                    if (state.transferredCount > 0) {
                        synchronized(deliveredCounts) { deliveredCounts.add(state.transferredCount) }
                    }
                },
                onClientTransferred = { count ->
                    synchronized(deliveredCounts) { deliveredCounts.add(count) }
                }
            )
        }

        val session = withTimeout(5000L) { readyState.await() }
        val qrJson = session.qrJson!!
        assertTrue(com.example.footballpredict.util.WifiQrInfo.isWifiQrPayload(qrJson))
        val parsedQr = com.example.footballpredict.util.WifiQrInfo.parse(qrJson)
        assertNotNull(parsedQr)
        assertTrue(parsedQr!!.port > 0)

        // 1. Direct download via 127.0.0.1 succeeds
        val client1 = WifiDirectTransferHelper.pullPayloadFromServer(
            host = "127.0.0.1",
            port = parsedQr.port,
            token = parsedQr.token
        )
        assertTrue("First client pull should succeed: ${client1.message}", client1.success)
        assertEquals(samplePayload, client1.payload)

        // 2. Gateway fallback: unreachable first host ("192.0.2.1") falls back to valid gateway ("127.0.0.1")!
        val client2 = WifiDirectTransferHelper.pullPayloadFromCandidates(
            hosts = listOf("192.0.2.1", "127.0.0.1"),
            port = parsedQr.port,
            token = parsedQr.token,
            rounds = 1
        )
        assertTrue("Candidate fallback pull should succeed: ${client2.message}", client2.success)
        assertEquals(samplePayload, client2.payload)

        // 3. Invalid token is cleanly rejected
        val rejected = WifiDirectTransferHelper.pullPayloadFromServer(
            host = "127.0.0.1",
            port = parsedQr.port,
            token = "wrong-token"
        )
        assertFalse("Invalid token must be rejected", rejected.success)

        // Verify both successful clients were counted
        waitUntil { synchronized(deliveredCounts) { deliveredCounts.any { it >= 2 } } }
        serverJob.cancelAndJoin()
    }

    @Test
    fun multiPredictionDevice_showsYouLabelOnAllOwnPicksAndHeadToHeadComparisonSwitchesEntries() {
        val myPicksVm = MyPicksViewModel(app)
        val localDeviceId = myPicksVm.localDeviceId

        runBlocking(Dispatchers.IO) {
            db.footballDao().insertTeams(
                listOf(
                    TeamEntity(id = 5001, name = "Arsenal", shortName = "ARS", logoUrl = ""),
                    TeamEntity(id = 5002, name = "Chelsea", shortName = "CHE", logoUrl = ""),
                    TeamEntity(id = 5003, name = "Liverpool", shortName = "LIV", logoUrl = ""),
                    TeamEntity(id = 5004, name = "Man City", shortName = "MCI", logoUrl = "")
                )
            )
            db.footballDao().insertFixtures(
                listOf(
                    FixtureEntity(
                        id = 5101,
                        matchweek = 11,
                        homeTeamId = 5001,
                        awayTeamId = 5002,
                        kickoffTimestamp = System.currentTimeMillis() - 7_200_000L,
                        homeScore = 2,
                        awayScore = 1,
                        isFinished = true
                    ),
                    FixtureEntity(
                        id = 5102,
                        matchweek = 11,
                        homeTeamId = 5003,
                        awayTeamId = 5004,
                        kickoffTimestamp = System.currentTimeMillis() - 3_600_000L,
                        homeScore = 1,
                        awayScore = 1,
                        isFinished = true
                    )
                )
            )
            // Device placed TWO predictions (MyTicketA & MyTicketB) + 1 opponent (RivalPro)
            // Match 5101 (FT 2-1): MyTicketA=2-1 (Exact +3), MyTicketB=0-2 (Miss 0), RivalPro=2-1 (Exact +3) -> A matches Rival, B differs!
            // Match 5102 (FT 1-1): MyTicketA=1-1 (Exact +3), MyTicketB=1-1 (Exact +3), RivalPro=2-0 (Miss 0) -> Both A & B differ from Rival!
            db.footballDao().insertParticipantPredictions(
                listOf(
                    ParticipantPredictionEntity(
                        id = 501,
                        matchweek = 11,
                        username = "MyTicketA",
                        deviceId = localDeviceId,
                        predictionsJson = JSONArray().apply {
                            put(JSONObject().apply { put("fixtureId", 5101); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", 2); put("awayScore", 1) })
                            put(JSONObject().apply { put("fixtureId", 5102); put("home", "Liverpool"); put("away", "Man City"); put("homeScore", 1); put("awayScore", 1) })
                        }.toString()
                    ),
                    ParticipantPredictionEntity(
                        id = 502,
                        matchweek = 11,
                        username = "MyTicketB",
                        deviceId = localDeviceId,
                        predictionsJson = JSONArray().apply {
                            put(JSONObject().apply { put("fixtureId", 5101); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", 0); put("awayScore", 2) })
                            put(JSONObject().apply { put("fixtureId", 5102); put("home", "Liverpool"); put("away", "Man City"); put("homeScore", 1); put("awayScore", 1) })
                        }.toString()
                    ),
                    ParticipantPredictionEntity(
                        id = 503,
                        matchweek = 11,
                        username = "RivalPro",
                        deviceId = "remote-rival-device",
                        predictionsJson = JSONArray().apply {
                            put(JSONObject().apply { put("fixtureId", 5101); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", 2); put("awayScore", 1) })
                            put(JSONObject().apply { put("fixtureId", 5102); put("home", "Liverpool"); put("away", "Man City"); put("homeScore", 2); put("awayScore", 0) })
                        }.toString()
                    )
                )
            )
        }

        // Part 1: Verify BOTH device predictions display the "You" badge in All Picks screen
        val standingsVm = StandingsViewModel(app)
        val showStandings = androidx.compose.runtime.mutableStateOf(false)
        composeTestRule.setContent {
            MaterialTheme {
                if (!showStandings.value) {
                    MyPicksScreen(viewModel = myPicksVm)
                } else {
                    StandingsScreen(viewModel = standingsVm)
                }
            }
        }
        waitUntil { myPicksVm.participantPredictions.value.size == 3 }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("my_picks_list")
            .performScrollToNode(hasText("@MyTicketA"))
        composeTestRule.onNodeWithTag("mypicks_you_badge_MyTicketA", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("my_picks_list")
            .performScrollToNode(hasText("@MyTicketB"))
        composeTestRule.onNodeWithTag("mypicks_you_badge_MyTicketB", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("mypicks_you_badge_RivalPro", useUnmergedTree = true).assertDoesNotExist()

        // Part 2: Switch to Standings (Live Table) -> verify BOTH device entries show the "You" badge!
        composeTestRule.runOnUiThread { showStandings.value = true }
        composeTestRule.waitForIdle()
        waitUntil { standingsVm.participantLeaderboard.value.size == 3 }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_MyTicketA"))
        composeTestRule.onNodeWithTag("standings_you_badge_MyTicketA", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_MyTicketB"))
        composeTestRule.onNodeWithTag("standings_you_badge_MyTicketB", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_RivalPro"))
        composeTestRule.onNodeWithTag("standings_you_badge_RivalPro", useUnmergedTree = true).assertDoesNotExist()

        // Part 3: Open Head-to-Head comparison against RivalPro
        composeTestRule.onNodeWithTag("standings_compare_button_RivalPro", useUnmergedTree = true)
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("h2h_comparison_dialog").assertIsDisplayed()
        // Multi-prediction switcher shows BOTH of this device's tickets
        composeTestRule.onNodeWithTag("h2h_my_entry_chip_MyTicketA").assertIsDisplayed()
        composeTestRule.onNodeWithTag("h2h_my_entry_chip_MyTicketB").assertIsDisplayed()
        // Default left entry is best-ranked MyTicketA (6 pts) vs RivalPro (3 pts) -> +3 gap, 1 Same (5101), 1 Different (5102)
        composeTestRule.onNodeWithTag("h2h_left_username").assertTextEquals("@MyTicketA")
        composeTestRule.onNodeWithTag("h2h_right_username").assertTextEquals("@RivalPro")
        composeTestRule.onNodeWithTag("h2h_same_count").assertTextContains("1 Same", substring = true)
        composeTestRule.onNodeWithTag("h2h_diff_count").assertTextContains("1 Different", substring = true)
        composeTestRule.onNodeWithTag("h2h_match_row_5101").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("h2h_match_row_5102").performScrollTo().assertIsDisplayed()

        // Toggle "Diffs Only" -> hides identical match 5101 and keeps differing match 5102
        composeTestRule.onNodeWithTag("h2h_diffs_only_chip").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("h2h_match_row_5101").assertDoesNotExist()
        composeTestRule.onNodeWithTag("h2h_match_row_5102").performScrollTo().assertIsDisplayed()

        // Switch active device ticket to MyTicketB -> differs on BOTH 5101 and 5102 (0 Same, 2 Different)!
        composeTestRule.onNodeWithText("Your Entry", substring = true).performScrollTo()
        composeTestRule.onNodeWithTag("h2h_my_entry_chip_MyTicketB").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("h2h_left_username").performScrollTo().assertTextEquals("@MyTicketB")
        composeTestRule.onNodeWithTag("h2h_same_count").performScrollTo().assertTextContains("0 Same", substring = true)
        composeTestRule.onNodeWithTag("h2h_diff_count").performScrollTo().assertTextContains("2 Different", substring = true)
        composeTestRule.onNodeWithTag("h2h_match_row_5101").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("h2h_match_row_5102").performScrollTo().assertIsDisplayed()

        // Close dialog and test comparing one of your OWN entries (MyTicketA) -> compares MyTicketB vs MyTicketA!
        composeTestRule.onNodeWithTag("h2h_close_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_MyTicketA"))
        composeTestRule.onNodeWithTag("standings_compare_button_MyTicketA", useUnmergedTree = true)
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("h2h_left_username").assertTextEquals("@MyTicketB")
        composeTestRule.onNodeWithTag("h2h_right_username").assertTextEquals("@MyTicketA")
    }

    @Test
    fun newFixturesClearPreviousMatchweekPicksAndStandings_andAutoConnectStatusCheckWorks(): Unit = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        val standingsVm = StandingsViewModel(app)

        // 1. Seed Game #12 fixtures, participant picks, and leaderboard entries
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(12, "mw_12_old"))
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(12).first().size == 2 } }
        val oldFixtures = db.footballDao().getFixturesForMatchweek(12).first()
        predictionsVm.updatePredictorIdentity("OldWeekPlayer")
        predictionsVm.submitPrediction(oldFixtures[0], 2, 1)
        predictionsVm.submitPrediction(oldFixtures[1], 1, 0)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(12).first().count { it.predictedHomeScore != null } == 2 } }
        predictionsVm.lockAndSavePredictions()
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(12).first().size == 1 } }
        standingsVm.saveMatchScoresAndCalculateStandingsLocally(
            resultMap = mapOf(oldFixtures[0].fixtureId to (2 to 1)),
            statusMap = mapOf(oldFixtures[0].fixtureId to true)
        )
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getLeaderboardForMatchweek(12).first().size == 1 } }

        // 2. Import fresh Game #13 fixtures -> ALL previous Game #12 picks and standings MUST be cleared!
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(13, "mw_13_new"))
        waitUntil {
            AppSettings.activeMatchweek.value == 13 &&
                runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(12).first().isEmpty() } &&
                runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(13).first().isEmpty() } &&
                runBlocking(Dispatchers.IO) { db.footballDao().getLeaderboardForMatchweek(12).first().isEmpty() } &&
                runBlocking(Dispatchers.IO) { db.footballDao().getLeaderboardForMatchweek(13).first().isEmpty() }
        }
        assertTrue(db.footballDao().getParticipantPredictions(12).first().isEmpty())
        assertTrue(db.footballDao().getLeaderboardForMatchweek(12).first().isEmpty())

        // 3. Verify Wi-Fi auto-connect status check runs cleanly
        val autoStatus = WifiDirectTransferHelper.checkAutoConnectStatus(app)
        assertNotNull(autoStatus)
        if (!autoStatus.isReadyForAutoConnect) {
            assertTrue(autoStatus.missingRequirementsSummary().isNotBlank())
        }
    }

    @Test
    fun userAppUpdater_downloadsVerifiesSha256AndPromptsUnknownAppsPermissionInSettings(): Unit = runBlocking {
        // 1. Verify QR JSON round-trip matches Admin's UNBEATEN_APK_UPDATE format
        val sampleBytes = ByteArray(150 * 1024) { idx -> ((idx * 17 + 3) and 0xFF).toByte() }
        val sourceFile = java.io.File(app.cacheDir, "mock_admin_source.apk").apply { writeBytes(sampleBytes) }
        val expectedSha = com.example.footballpredict.util.AppUpdateManager.computeSha256(sourceFile)
        val qrInfo = com.example.footballpredict.util.AppUpdateQrInfo(
            mode = "hotspot",
            ssid = "AndroidShare_Admin",
            passphrase = "pass1234",
            host = "127.0.0.1",
            port = 49152,
            token = "tok12345",
            packageName = app.packageName,
            versionCode = 9L,
            versionName = "3.0",
            sizeBytes = sampleBytes.size.toLong(),
            sha256 = expectedSha
        )
        val parsedQr = com.example.footballpredict.util.AppUpdateQrInfo.parse(qrInfo.toQrJson())
        assertNotNull(parsedQr)
        assertEquals(qrInfo, parsedQr)

        // 2. Start a local TCP server implementing Admin's PULL_APK binary protocol
        val server = kotlinx.coroutines.withContext(Dispatchers.IO) { java.net.ServerSocket(0) }
        val serverJob = launch(Dispatchers.IO) {
            repeat(2) {
                val client = server.accept()
                client.use { sock ->
                    val reader = java.io.BufferedReader(java.io.InputStreamReader(sock.getInputStream()))
                    val req = reader.readLine()?.trim()
                    val out = sock.getOutputStream()
                    if (req == "PULL_APK tok12345") {
                        out.write("OK ${sampleBytes.size} $expectedSha\n".toByteArray(Charsets.UTF_8))
                        out.write(sampleBytes)
                        out.flush()
                    } else {
                        out.write("ERR_UNAUTHORIZED\n".toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                }
            }
        }

        // Valid download with SHA-256 verification and progress callbacks
        val destFile = java.io.File(app.cacheDir, "downloaded_valid.apk")
        var maxProgressSeen = 0L
        val okRes = com.example.footballpredict.util.AppUpdateManager.downloadApkFromServer(
            host = "127.0.0.1",
            port = server.localPort,
            token = "tok12345",
            expectedSize = sampleBytes.size.toLong(),
            expectedSha256 = expectedSha,
            targetFile = destFile,
            onProgress = { read, _ -> if (read > maxProgressSeen) maxProgressSeen = read }
        )
        assertTrue(okRes.success)
        assertEquals(sampleBytes.size.toLong(), maxProgressSeen)
        assertTrue(sampleBytes.contentEquals(destFile.readBytes()))

        // Corrupted / mismatched SHA-256 must fail and delete the target file
        val badDestFile = java.io.File(app.cacheDir, "downloaded_corrupt.apk")
        val badRes = com.example.footballpredict.util.AppUpdateManager.downloadApkFromServer(
            host = "127.0.0.1",
            port = server.localPort,
            token = "tok12345",
            expectedSize = sampleBytes.size.toLong(),
            expectedSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
            targetFile = badDestFile
        )
        assertFalse(badRes.success)
        assertTrue(badRes.message.contains("checksum", ignoreCase = true))
        assertFalse(badDestFile.exists())

        serverJob.join()
        server.close()
        sourceFile.delete()
        destFile.delete()

        // 3. Verify SettingsScreen shows App Update card, version text, Unknown Apps prompt, and opens Update Dialog
        composeTestRule.setContent {
            MaterialTheme {
                com.example.footballpredict.ui.settings.SettingsScreen()
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_app_update_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_app_version_text").assertIsDisplayed()
        if (!com.example.footballpredict.util.AppUpdateManager.canRequestPackageInstalls(app)) {
            composeTestRule.onNodeWithTag("settings_unknown_apps_prompt").assertIsDisplayed()
            composeTestRule.onNodeWithTag("settings_enable_unknown_apps_button").assertIsDisplayed()
        }
        composeTestRule.onNodeWithTag("settings_receive_update_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("user_app_update_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("update_pick_apk_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun peerToPeerAppUpdate_autoLocatesInstalledApkStreamsToPeerAndRendersShareDialog(): Unit = runBlocking {
        // 1. Point ApplicationInfo.publicSourceDir to a staged binary file to simulate installed base.apk
        val fakeBaseApk = java.io.File(app.cacheDir, "simulated_base.apk")
        val apkBytes = ByteArray(140 * 1024) { idx -> ((idx * 29 + 11) and 0xFF).toByte() }
        fakeBaseApk.writeBytes(apkBytes)
        val originalPublicSourceDir = app.applicationInfo.publicSourceDir
        val originalSourceDir = app.applicationInfo.sourceDir
        app.applicationInfo.publicSourceDir = fakeBaseApk.absolutePath
        app.applicationInfo.sourceDir = fakeBaseApk.absolutePath

        try {
            // Auto-locate installed APK with zero manual file picking
            val located = com.example.footballpredict.util.AppUpdateManager.locateInstalledSelfApk(app).getOrThrow()
            assertEquals(app.packageName, located.packageName)
            assertEquals(apkBytes.size.toLong(), located.sizeBytes)
            assertEquals(fakeBaseApk.absolutePath, located.apkFile.absolutePath)
            assertEquals(com.example.footballpredict.util.AppUpdateManager.computeSha256(fakeBaseApk), located.sha256)

            // 2. Host the auto-located APK via User App's Hotspot Update Server
            val readyState = CompletableDeferred<com.example.footballpredict.util.HotspotQrSessionState>()
            val sharedCounts = mutableListOf<Int>()
            val serverJob = launch(Dispatchers.IO) {
                WifiDirectTransferHelper.startHotspotApkUpdateServer(
                    context = app,
                    apkMeta = located,
                    onStateChanged = { st ->
                        if (!st.isStarting && !st.qrJson.isNullOrBlank() && !readyState.isCompleted) {
                            readyState.complete(st)
                        }
                    },
                    onClientTransferred = { count ->
                        synchronized(sharedCounts) { sharedCounts.add(count) }
                    }
                )
            }

            val session = withTimeout(5000L) { readyState.await() }
            val qrInfo = com.example.footballpredict.util.AppUpdateQrInfo.parse(session.qrJson!!)!!
            assertEquals(located.sha256, qrInfo.sha256)
            assertEquals(located.sizeBytes, qrInfo.sizeBytes)

            // 3. Peer User App downloads and verifies the streamed APK byte-for-byte
            val receivedFile = java.io.File(app.cacheDir, "peer_received_update.apk")
            val downloadRes = com.example.footballpredict.util.AppUpdateManager.downloadApkFromServer(
                host = "127.0.0.1",
                port = qrInfo.port,
                token = qrInfo.token,
                expectedSize = qrInfo.sizeBytes,
                expectedSha256 = qrInfo.sha256,
                targetFile = receivedFile
            )
            assertTrue(downloadRes.success)
            assertTrue(apkBytes.contentEquals(receivedFile.readBytes()))
            waitUntil { synchronized(sharedCounts) { sharedCounts.any { it >= 1 } } }
            serverJob.cancelAndJoin()
            receivedFile.delete()

            // 4. Verify SettingsScreen has Share My App button and opens UserShareAppUpdateDialog with auto-located summary + QR
            composeTestRule.setContent {
                MaterialTheme {
                    com.example.footballpredict.ui.settings.SettingsScreen()
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("settings_share_app_update_button").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("user_share_app_update_dialog").assertIsDisplayed()
            waitUntil {
                runCatching {
                    composeTestRule.onNodeWithTag("user_share_apk_summary").assertExists()
                    true
                }.getOrDefault(false)
            }
            composeTestRule.onNodeWithTag("user_share_apk_summary").performScrollTo().assertIsDisplayed()
            waitUntil {
                runCatching {
                    composeTestRule.onNodeWithTag("user_share_apk_qr_image").assertExists()
                    true
                }.getOrDefault(false)
            }
            composeTestRule.onNodeWithTag("user_share_apk_qr_image").performScrollTo().assertIsDisplayed()
        } finally {
            app.applicationInfo.publicSourceDir = originalPublicSourceDir
            app.applicationInfo.sourceDir = originalSourceDir
            fakeBaseApk.delete()
        }
    }

    private fun extractPdfPageCount(pdfFile: java.io.File): Int {
        assertTrue("PDF file must exist and be non-empty", pdfFile.exists() && pdfFile.length() > 100L)
        val raw = pdfFile.readBytes().toString(Charsets.ISO_8859_1)
        assertTrue("File must begin with %PDF-", raw.startsWith("%PDF-"))
        val countMatch = Regex("/Type\\s*/Pages[\\s\\S]{0,200}?/Count\\s+(\\d+)").find(raw)
            ?: Regex("/Count\\s+(\\d+)").find(raw)
        if (countMatch != null) {
            return countMatch.groupValues[1].toInt()
        }
        return Regex("/Type\\s*/Page\\b").findAll(raw).count()
    }

    @Test
    fun multiPagePdfGeneration_paginatesLargeAllPicksAndStandingsAcrossMultiplePages(): Unit = runBlocking {
        // 1. All Picks PDF with 20 players x 6 matches must span multiple pages
        val samplePicksJson = JSONArray().apply {
            for (m in 1..6) {
                put(JSONObject().apply {
                    put("fixtureId", 4000 + m)
                    put("home", "Arsenal $m")
                    put("away", "Chelsea $m")
                    put("homeScore", m % 3)
                    put("awayScore", (m + 1) % 3)
                })
            }
        }.toString()
        val participants = (1..20).map { i ->
            ParticipantPredictionEntity(
                matchweek = 40,
                username = "Predictor_$i",
                deviceId = "dev_$i",
                predictionsJson = samplePicksJson,
                isSharedToAdmin = true
            )
        }
        val allPicksUri = com.example.footballpredict.util.AllPicksPdfGenerator.generateAllPicksPdf(
            context = app,
            matchweek = 40,
            predictions = participants
        )
        assertNotNull(allPicksUri)
        val allPicksFile = java.io.File(app.cacheDir, "Game_40_All_Picks.pdf")
        val allPicksPages = extractPdfPageCount(allPicksFile)
        assertTrue("Expected multi-page All Picks PDF for 20 players, got $allPicksPages page(s)", allPicksPages >= 2)

        // 2. Standings PDF with 60 players must span multiple pages (no 25-row cap)
        val ranked = (1..60).map { idx ->
            idx to LeaderboardEntity(
                matchweek = 40,
                username = "StandingPlayer_$idx",
                deviceId = "dev_$idx",
                points = (65 - idx).coerceAtLeast(0),
                exactScores = (60 - idx) / 10,
                marginScores = idx % 3,
                outcomeScores = idx % 4,
                prizeText = if (idx <= 3) "${40 - idx * 10}%" else ""
            )
        }
        val standingsUri = com.example.footballpredict.util.StandingsPdfGenerator.generateStandingsPdf(
            context = app,
            matchweek = 40,
            rankedLeaderboard = ranked
        )
        assertNotNull(standingsUri)
        val standingsFile = java.io.File(app.cacheDir, "Game_40_User_Standings.pdf")
        val standingsPages = extractPdfPageCount(standingsFile)
        assertTrue("Expected multi-page Standings PDF for 60 players, got $standingsPages page(s)", standingsPages >= 2)
    }

    @Test
    fun topThreeCelebration_triggersAfterEnteringScoresForTop3AndDismissesCleanly(): Unit = runBlocking {
        val standingsVm = StandingsViewModel(app)
        AppSettings.setActiveMatchweek(33, "mw_33_cel")
        AppSettings.setPrizePoolForMatchweek(
            33,
            com.example.footballpredict.data.scoring.PrizePools(first = 50, second = 30, third = 20)
        )

        val teams = listOf(
            TeamEntity(id = 3301, name = "Arsenal", shortName = "ARS", logoUrl = ""),
            TeamEntity(id = 3302, name = "Chelsea", shortName = "CHE", logoUrl = ""),
            TeamEntity(id = 3303, name = "Liverpool", shortName = "LIV", logoUrl = ""),
            TeamEntity(id = 3304, name = "Everton", shortName = "EVE", logoUrl = "")
        )
        db.footballDao().insertTeams(teams)
        db.footballDao().insertFixtures(
            listOf(
                FixtureEntity(id = 331, matchweek = 33, homeTeamId = 3301, awayTeamId = 3302, kickoffTimestamp = System.currentTimeMillis(), league = "Premier League", sortOrder = 0),
                FixtureEntity(id = 332, matchweek = 33, homeTeamId = 3303, awayTeamId = 3304, kickoffTimestamp = System.currentTimeMillis(), league = "Premier League", sortOrder = 1)
            )
        )

        fun picks(h1: Int, a1: Int, h2: Int, a2: Int): String = JSONArray().apply {
            put(JSONObject().apply { put("fixtureId", 331); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", h1); put("awayScore", a1) })
            put(JSONObject().apply { put("fixtureId", 332); put("home", "Liverpool"); put("away", "Everton"); put("homeScore", h2); put("awayScore", a2) })
        }.toString()

        db.footballDao().insertParticipantPredictions(
            listOf(
                ParticipantPredictionEntity(matchweek = 33, username = "ChampPlayer", deviceId = standingsVm.localDeviceId, predictionsJson = picks(2, 1, 3, 0), isSharedToAdmin = true),
                ParticipantPredictionEntity(matchweek = 33, username = "RivalA", deviceId = "dev_rival_a", predictionsJson = picks(0, 2, 0, 2), isSharedToAdmin = true),
                ParticipantPredictionEntity(matchweek = 33, username = "RivalB", deviceId = "dev_rival_b", predictionsJson = picks(0, 2, 0, 2), isSharedToAdmin = true),
                ParticipantPredictionEntity(matchweek = 33, username = "RivalC", deviceId = "dev_rival_c", predictionsJson = picks(0, 2, 0, 2), isSharedToAdmin = true)
            )
        )
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(33).first().size == 4 } }

        composeTestRule.setContent {
            MaterialTheme {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_top3_celebration_banner").assertDoesNotExist()

        // Enter scores where ChampPlayer gets 6 pts (#1) -> triggers Top 3 celebration
        standingsVm.saveMatchScoresAndCalculateStandingsLocally(
            resultMap = mapOf(331 to (2 to 1), 332 to (3 to 0)),
            statusMap = mapOf(331 to true, 332 to true)
        )
        waitUntil { standingsVm.topThreeCelebration.value != null }
        assertEquals(1, standingsVm.topThreeCelebration.value?.rank)
        assertEquals("ChampPlayer", standingsVm.topThreeCelebration.value?.username)
        assertEquals(6, standingsVm.topThreeCelebration.value?.points)

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_top3_celebration_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("1st Place! Leading the Table", useUnmergedTree = true).assertIsDisplayed()

        // Dismiss button clears celebration cleanly
        composeTestRule.onNodeWithTag("standings_top3_celebration_dismiss").performClick()
        composeTestRule.waitForIdle()
        assertNull(standingsVm.topThreeCelebration.value)
        composeTestRule.onNodeWithTag("standings_top3_celebration_banner").assertDoesNotExist()

        // Enter scores where all 3 rivals get 6 pts and ChampPlayer drops to 4th -> NO celebration
        standingsVm.saveMatchScoresAndCalculateStandingsLocally(
            resultMap = mapOf(331 to (0 to 2), 332 to (0 to 2)),
            statusMap = mapOf(331 to true, 332 to true)
        )
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.footballDao().getLeaderboardForMatchweek(33).first()
                    .firstOrNull { it.username == "ChampPlayer" }?.points == 0
            }
        }
        composeTestRule.waitForIdle()
        assertNull(standingsVm.topThreeCelebration.value)
        composeTestRule.onNodeWithTag("standings_top3_celebration_banner").assertDoesNotExist()
    }

    @Test
    fun userStandings_precomputesLarge250PlayerSnapshotAndRendersCleanly(): Unit = runBlocking {
        val standingsVm = StandingsViewModel(app)
        AppSettings.setActiveMatchweek(46, "mw_46_perf")
        AppSettings.setPrizePoolForMatchweek(
            46,
            com.example.footballpredict.data.scoring.PrizePools(first = 50, second = 30, third = 20)
        )

        db.footballDao().insertTeams(
            listOf(
                TeamEntity(id = 4601, name = "Arsenal", shortName = "ARS", logoUrl = ""),
                TeamEntity(id = 4602, name = "Chelsea", shortName = "CHE", logoUrl = "")
            )
        )
        db.footballDao().insertFixtures(
            listOf(
                FixtureEntity(
                    id = 461,
                    matchweek = 46,
                    homeTeamId = 4601,
                    awayTeamId = 4602,
                    kickoffTimestamp = System.currentTimeMillis(),
                    homeScore = 2,
                    awayScore = 1,
                    isFinished = true,
                    isCanceled = false,
                    league = "Premier League",
                    sortOrder = 0
                )
            )
        )

        val preds = (1..250).map { idx ->
            val h = if (idx == 1) 2 else idx % 4
            val a = if (idx == 1) 1 else (idx + 1) % 3
            val json = JSONArray().apply {
                put(JSONObject().apply {
                    put("fixtureId", 461)
                    put("home", "Arsenal")
                    put("away", "Chelsea")
                    put("homeScore", h)
                    put("awayScore", a)
                })
            }.toString()
            ParticipantPredictionEntity(
                matchweek = 46,
                username = "FastUser_$idx",
                deviceId = if (idx == 1) standingsVm.localDeviceId else "dev_fast_$idx",
                predictionsJson = json,
                isSharedToAdmin = true
            )
        }
        db.footballDao().insertParticipantPredictions(preds)

        waitUntil(timeoutMs = 8000) { standingsVm.standingsSnapshot.value.rankedLeaderboard.size == 250 }
        val snap = standingsVm.standingsSnapshot.value
        assertEquals(250, snap.rankedLeaderboard.size)
        assertEquals(250, snap.predictionsByName.size)
        assertEquals("FastUser_1", snap.rankedLeaderboard.first().second.username)
        assertEquals(3, snap.rankedLeaderboard.first().second.points)

        composeTestRule.setContent {
            MaterialTheme {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_scroll_container")
            .performScrollToNode(hasTestTag("standings_row_FastUser_1"))
        composeTestRule.onNodeWithTag("standings_row_FastUser_1").assertIsDisplayed()
    }

    @Test
    @Suppress("DEPRECATION")
    fun wifiSharing_autoEnablesWifiAndPromptsHotspotSettingsWhenNeeded() {
        val wifiManager = app.getSystemService(android.content.Context.WIFI_SERVICE) as android.net.wifi.WifiManager
        wifiManager.setWifiEnabled(false)
        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        while (shadowApp.nextStartedActivity != null) { /* drain prior intents */ }

        // 1. Receiver dialog automatically opens Wi-Fi panel when Wi-Fi is off
        composeTestRule.setContent {
            MaterialTheme {
                com.example.footballpredict.ui.transfer.WifiDirectReceiveDialog(
                    onDismiss = {},
                    onDataReceived = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        val launchedIntents = mutableListOf<android.content.Intent>()
        while (true) {
            val next = shadowApp.nextStartedActivity ?: break
            launchedIntents.add(next)
        }
        assertTrue(
            "Expected Wi-Fi settings/panel to launch automatically when Wi-Fi is off; saw ${launchedIntents.map { it.action }}",
            launchedIntents.any {
                it.action == android.provider.Settings.Panel.ACTION_WIFI ||
                    it.action == android.provider.Settings.ACTION_WIFI_SETTINGS
            }
        )
        composeTestRule.onNodeWithTag("wifi_auto_connect_prompt").assertExists()

        // 2. Host helper opens Hotspot/Tethering Settings when auto-hotspot cannot open
        wifiManager.setWifiEnabled(true)
        com.example.footballpredict.util.WifiDirectTransferHelper.openHotspotSettings(app)
        val hotspotIntent = shadowApp.nextStartedActivity
        assertNotNull("Expected Hotspot/Tethering settings intent to start", hotspotIntent)
    }

    @Test
    fun multiPagePdfExports_allPicksAndStandingsProduceMultiplePagesWithAllEntries() {
        // 1. All Picks PDF with 25 participants x 4 matches -> must paginate into multiple valid PDF pages
        val samplePicksJson = JSONArray().apply {
            for (m in 1..4) {
                put(JSONObject().apply {
                    put("id", 500 + m)
                    put("hs", m % 3)
                    put("as", (m + 1) % 3)
                })
            }
        }.toString()
        val participants = (1..25).map { idx ->
            ParticipantPredictionEntity(
                id = idx,
                matchweek = 44,
                username = "PdfPlayer_$idx",
                deviceId = "dev_$idx",
                predictionsJson = samplePicksJson
            )
        }
        val fixtureMap = (1..4).associate { m -> (500 + m) to ("HomeClub$m" to "AwayClub$m") }
        val allPicksUri = com.example.footballpredict.util.AllPicksPdfGenerator.generateAllPicksPdf(
            context = app,
            matchweek = 44,
            predictions = participants,
            fixtureTeamMap = fixtureMap
        )
        assertNotNull("Expected All Picks PDF URI", allPicksUri)
        val allPicksFile = java.io.File(app.cacheDir, "Game_44_All_Picks.pdf")
        assertTrue(allPicksFile.exists())
        assertTrue(
            "All Picks PDF with 25 players should contain multiple pages",
            com.example.footballpredict.util.AllPicksPdfGenerator.verifyPdfHasAtLeastPages(allPicksFile, 2)
        )

        // 2. Standings PDF with 45 ranked entries -> must paginate into multiple valid PDF pages
        val rankedEntries = (1..45).map { idx ->
            idx to LeaderboardEntity(
                matchweek = 44,
                username = "StandingsUser_$idx",
                deviceId = "dev_s_$idx",
                points = 100 - idx,
                exactScores = 10,
                marginScores = 5,
                outcomeScores = 5,
                prizeText = if (idx <= 5) "${20 - idx * 2}%" else ""
            )
        }
        val standingsUri = com.example.footballpredict.util.StandingsPdfGenerator.generateStandingsPdf(
            context = app,
            matchweek = 44,
            rankedLeaderboard = rankedEntries
        )
        assertNotNull("Expected Standings PDF URI", standingsUri)
        val standingsFile = java.io.File(app.cacheDir, "Game_44_User_Standings.pdf")
        assertTrue(standingsFile.exists())
        assertTrue(
            "Standings PDF with 45 users should contain multiple pages",
            com.example.footballpredict.util.AllPicksPdfGenerator.verifyPdfHasAtLeastPages(standingsFile, 2)
        )
    }

    @Test
    fun lockedMatch_blocksSmsQrAndWifiSharingForPredictions() = runBlocking {
        val myPicksVm = MyPicksViewModel(app)
        val predictionsVm = PredictionsViewModel(app)
        predictionsVm.updateFixturesFromQr(sampleFixturesJson(31, "mw_31_lock_share"))
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(31).first().size == 2 } }

        val pick = ParticipantPredictionEntity(
            matchweek = 31,
            username = "LockedSharer",
            deviceId = myPicksVm.localDeviceId,
            predictionsJson = JSONArray().apply {
                put(JSONObject().apply {
                    put("fixtureId", 3101); put("home", "Arsenal"); put("away", "Chelsea")
                    put("homeScore", 2); put("awayScore", 1)
                })
            }.toString(),
            isSharedToAdmin = false
        )
        db.footballDao().insertParticipantPredictions(listOf(pick))

        composeTestRule.setContent {
            MaterialTheme {
                MyPicksScreen(viewModel = myPicksVm, onNavigateToMatches = {})
            }
        }
        waitUntil { myPicksVm.participantPredictions.value.any { it.username == "LockedSharer" } }
        val savedPick = myPicksVm.participantPredictions.value.first { it.username == "LockedSharer" }
        composeTestRule.waitForIdle()

        // Before lock: SMS text is built cleanly and per-pick share buttons exist
        assertTrue(myPicksVm.buildSmsPredictionText(savedPick.username).isNotBlank())

        // Lock match
        AppSettings.setAdminLocked(true, System.currentTimeMillis(), "mw_31_lock_share")
        waitUntil { AppSettings.isAdminLocked.value }
        composeTestRule.waitForIdle()

        // After lock: SMS text blocked, single-pick QR blocked, per-pick share buttons hidden in UI
        assertEquals("", myPicksVm.buildSmsPredictionText(savedPick.username))
        myPicksVm.generateSinglePickQrData(savedPick)
        waitUntil { myPicksVm.scanMessage.value?.contains("locked", ignoreCase = true) == true }
        assertNull(myPicksVm.singleQrBitmap.value)
        assertTrue(myPicksVm.animatedQrBitmaps.value.isEmpty())

        composeTestRule.onNodeWithTag("mypicks_share_qr_${savedPick.id}").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mypicks_share_sms_${savedPick.id}").assertDoesNotExist()
        composeTestRule.onNodeWithTag("mypicks_share_wifi_${savedPick.id}").assertDoesNotExist()
    }

    @Test
    fun translationsAndRulesColors_allKeysExistAcrossEnglishArabicAndTigrinya() {
        val enKeys = com.example.footballpredict.data.settings.AppStrings.allEnglishKeys()
        val arKeys = com.example.footballpredict.data.settings.AppStrings.allArabicKeys()
        val tiKeys = com.example.footballpredict.data.settings.AppStrings.allTigrinyaKeys()

        val missingArabic = enKeys - arKeys
        val missingTigrinya = enKeys - tiKeys
        assertTrue("Missing Arabic translation keys: $missingArabic", missingArabic.isEmpty())
        assertTrue("Missing Tigrinya translation keys: $missingTigrinya", missingTigrinya.isEmpty())

        // Verify Rules outcome color label matches Standings Amber/Orange across all 3 languages
        assertTrue(
            com.example.footballpredict.data.settings.AppStrings.getForLanguage("English", "outcome_match")
                .contains("Amber", ignoreCase = true)
        )
        assertTrue(
            com.example.footballpredict.data.settings.AppStrings.getForLanguage("Arabic", "outcome_match")
                .contains("برتقالي")
        )
        assertTrue(
            com.example.footballpredict.data.settings.AppStrings.getForLanguage("Tigrinya", "outcome_match")
                .contains("ኣራንሾኒ")
        )
    }

    @Test
    fun autoDismissSnackbar_andParallelWifiDirectCandidateProbing() = runBlocking {
        // 1. Auto-dismiss snackbar closes automatically even when actionLabel is present and untouched
        val snackbarHostState = androidx.compose.material3.SnackbarHostState()
        val result = snackbarHostState.showAutoDismissSnackbar(
            message = "Test auto-dismiss alert",
            actionLabel = "View",
            timeoutMs = 500L
        )
        assertEquals(androidx.compose.material3.SnackbarResult.Dismissed, result)
        assertNull(snackbarHostState.currentSnackbarData)

        // 2. Parallel candidate probing connects swiftly even when an unreachable candidate precedes localhost
        val token = "fasttok99"
        val payload = """{"type":"FP_PREDICTION_SUBMIT","username":"FastWifi"}"""
        val server = java.net.ServerSocket(0)
        val port = server.localPort
        val serverJob = launch(Dispatchers.IO) {
            server.use { srv ->
                val client = srv.accept()
                client.use { sock ->
                    val req = java.io.BufferedReader(java.io.InputStreamReader(sock.getInputStream())).readLine()
                    val writer = java.io.BufferedWriter(java.io.OutputStreamWriter(sock.getOutputStream()))
                    if (req == "PULL $token") writer.write("$payload\n") else writer.write("ERR_UNAUTHORIZED\n")
                    writer.flush()
                }
            }
        }
        val startMs = System.currentTimeMillis()
        val fetched = WifiDirectTransferHelper.pullPayloadFromCandidates(
            hosts = listOf("192.0.2.1", "127.0.0.1"),
            port = port,
            token = token,
            rounds = 2
        )
        val elapsedMs = System.currentTimeMillis() - startMs
        serverJob.cancelAndJoin()
        assertTrue("Expected parallel probe to succeed: ${fetched.message}", fetched.success)
        assertEquals(payload, fetched.payload)
        assertTrue("Expected parallel probe to connect rapidly without waiting for bad host timeout (${elapsedMs}ms)", elapsedMs < 1300L)
    }

    @Test
    fun moneySplitting_precisionAbsorbedPositionsAndUnscoredGuard() = runBlocking {
        // 1. Equal-third pools [100, 100, 100]: 4-way tie at 1st must get exact 25%, 5-way tie exact 20%, 3-way tie 33.33%
        val equalThirdPools = com.example.footballpredict.data.scoring.PrizePools(first = 100, second = 100, third = 100)
        fun mkPlayer(name: String, pts: Int, ex: Int = 0, mg: Int = 0, out: Int = 0) =
            LeaderboardEntity(matchweek = 40, username = name, deviceId = "d_$name", points = pts, exactScores = ex, marginScores = mg, outcomeScores = out)

        val tied4 = com.example.footballpredict.data.scoring.PrizeCalculator.sortAndRankLeaderboard(
            listOf(mkPlayer("P1", 10), mkPlayer("P2", 10), mkPlayer("P3", 10), mkPlayer("P4", 10))
        )
        assertEquals(25.0, com.example.footballpredict.data.scoring.PrizeCalculator.computePercentageShares(tied4, equalThirdPools)[1]!!, 0.001)

        val tied5 = com.example.footballpredict.data.scoring.PrizeCalculator.sortAndRankLeaderboard(
            listOf(mkPlayer("P1", 10), mkPlayer("P2", 10), mkPlayer("P3", 10), mkPlayer("P4", 10), mkPlayer("P5", 10))
        )
        assertEquals(20.0, com.example.footballpredict.data.scoring.PrizeCalculator.computePercentageShares(tied5, equalThirdPools)[1]!!, 0.001)

        val tied3 = com.example.footballpredict.data.scoring.PrizeCalculator.sortAndRankLeaderboard(
            listOf(mkPlayer("P1", 10), mkPlayer("P2", 10), mkPlayer("P3", 10))
        )
        assertEquals(33.33, com.example.footballpredict.data.scoring.PrizeCalculator.computePercentageShares(tied3, equalThirdPools)[1]!!, 0.001)

        // 2. Legacy 4-decimal weights [33.3333, 33.3333, 33.3333] still recover exact 25% for 4-way tie
        val legacyPools = com.example.footballpredict.data.scoring.PrizePools.fromPercentages(33.3333, 33.3333, 33.3333, 0.0, 0.0)
        assertEquals(25.0, com.example.footballpredict.data.scoring.PrizeCalculator.computePercentageShares(tied4, legacyPools)[1]!!, 0.001)

        // 3. Unscored matchweek (0 finished matches, all 0 pts) must NOT assign bogus prize shares in StandingsViewModel
        val mw = 41
        AppSettings.setActiveMatchweek(mw, "mw_41_unscored")
        AppSettings.setPrizePoolForMatchweek(mw, com.example.footballpredict.data.scoring.PrizePools.fromPercentages(50.0, 30.0, 20.0))
        db.footballDao().insertParticipantPredictions(
            listOf(
                ParticipantPredictionEntity(matchweek = mw, username = "ZeroA", deviceId = "z1", predictionsJson = "[]"),
                ParticipantPredictionEntity(matchweek = mw, username = "ZeroB", deviceId = "z2", predictionsJson = "[]")
            )
        )
        val vm = StandingsViewModel(app)
        waitUntil { vm.standingsSnapshot.value.leaderboard.size == 2 }
        assertTrue("Expected empty shares before any match is scored", vm.standingsSnapshot.value.sharesByRank.isEmpty())
        assertTrue(vm.standingsSnapshot.value.leaderboard.all { it.prizeText.isEmpty() })

        // 4. Rules guide accurately documents absorbed-position splitting in English, Arabic, and Tigrinya
        assertTrue(com.example.footballpredict.data.settings.AppStrings.getForLanguage("English", "guide_prize_division_desc").contains("750"))
        assertTrue(com.example.footballpredict.data.settings.AppStrings.getForLanguage("Arabic", "guide_prize_division_desc").contains("750"))
        assertTrue(com.example.footballpredict.data.settings.AppStrings.getForLanguage("Tigrinya", "guide_prize_division_desc").contains("750"))
    }

    @Test
    fun bottomTabs_backPressExitsImmediatelyFromAnyTab() {
        var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null
        composeTestRule.setContent {
            backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            MaterialTheme {
                com.example.footballpredict.ui.navigation.AppNavigation()
            }
        }
        composeTestRule.waitForIdle()
        val dispatcher = requireNotNull(backDispatcher) { "OnBackPressedDispatcher must be available" }

        // Matches tab (start): no back interceptor -> Back exits app immediately
        assertFalse("Matches tab must not intercept Back", dispatcher.hasEnabledCallbacks())

        // Navigate across all bottom tabs: Matches -> All Picks -> Live Table -> Settings
        composeTestRule.onNodeWithTag("bottom_tab_my_picks").performClick()
        composeTestRule.waitForIdle()
        assertFalse("All Picks tab must not keep prior tab on backstack", dispatcher.hasEnabledCallbacks())

        composeTestRule.onNodeWithTag("bottom_tab_standings").performClick()
        composeTestRule.waitForIdle()
        assertFalse("Live Table tab must not keep prior tab on backstack", dispatcher.hasEnabledCallbacks())

        composeTestRule.onNodeWithTag("bottom_tab_settings").performClick()
        composeTestRule.waitForIdle()
        assertFalse("Settings tab must not keep prior tab on backstack", dispatcher.hasEnabledCallbacks())

        // Opening drawer enables BackHandler so Back closes drawer first, then Back exits again
        composeTestRule.onNode(
            androidx.compose.ui.test.hasContentDescription(
                com.example.footballpredict.data.settings.AppStrings.getForLanguage("English", "nav_menu")
            )
        ).performClick()
        composeTestRule.waitForIdle()
        assertTrue("Open navigation drawer should intercept Back to close itself", dispatcher.hasEnabledCallbacks())
        composeTestRule.runOnUiThread { dispatcher.onBackPressed() }
        composeTestRule.waitForIdle()
        assertFalse("After closing drawer, Back must exit immediately from Settings tab", dispatcher.hasEnabledCallbacks())
    }

    @Test
    fun scrollToTopFab_appearsOnScrollAndReturnsToTopInAllPicksAndStandings() = runBlocking {
        val mw = 42
        AppSettings.setActiveMatchweek(mw, "mw_42_scroll")
        val preds = (1..25).map { idx ->
            ParticipantPredictionEntity(
                matchweek = mw,
                username = "Player${idx.toString().padStart(2, '0')}",
                deviceId = "dev_$idx",
                predictionsJson = """[{"fixtureId":4201,"home":"Arsenal","away":"Chelsea","homeScore":2,"awayScore":1}]"""
            )
        }
        val lb = (1..25).map { idx ->
            LeaderboardEntity(
                matchweek = mw,
                username = "Player${idx.toString().padStart(2, '0')}",
                deviceId = "dev_$idx",
                points = 30 - idx,
                exactScores = 1,
                marginScores = 1,
                outcomeScores = 1
            )
        }
        db.footballDao().insertParticipantPredictions(preds)
        db.footballDao().insertLeaderboardEntries(lb)

        val myPicksVm = MyPicksViewModel(app)
        val standingsVm = StandingsViewModel(app)
        val showStandings = mutableStateOf(false)
        composeTestRule.setContent {
            MaterialTheme {
                if (showStandings.value) {
                    StandingsScreen(viewModel = standingsVm)
                } else {
                    MyPicksScreen(viewModel = myPicksVm)
                }
            }
        }
        composeTestRule.waitForIdle()
        waitUntil { myPicksVm.parsedParticipantPicks.value.size == 25 }
        composeTestRule.waitForIdle()

        // 1. All Picks: hidden at top -> appears after scrolling down -> clicking returns to top and hides FAB
        composeTestRule.onNodeWithTag("my_picks_scroll_to_top_fab").assertDoesNotExist()
        composeTestRule.onNodeWithTag("my_picks_list").performScrollToIndex(15)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("my_picks_scroll_to_top_fab").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("my_picks_scroll_to_top_fab").assertDoesNotExist()

        // 2. Standings: hidden at top -> appears after scrolling down -> clicking returns to top and hides FAB
        composeTestRule.runOnUiThread { showStandings.value = true }
        composeTestRule.waitForIdle()
        waitUntil { standingsVm.standingsSnapshot.value.rankedLeaderboard.size == 25 }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_scroll_to_top_fab").assertDoesNotExist()
        composeTestRule.onNodeWithTag("standings_scroll_container").performScrollToIndex(18)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_scroll_to_top_fab").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_scroll_to_top_fab").assertDoesNotExist()
    }

    @Test
    fun performanceOptimization_databaseIndexesExistAndPredictionJsonCachePreventsReparsing() = runBlocking {
        // 1. Verify all performance indexes exist in FootballDatabase v12
        val indexNames = mutableSetOf<String>()
        db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'index'"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                indexNames.add(cursor.getString(0))
            }
        }
        assertTrue(indexNames.contains("idx_fixtures_matchweek_order"))
        assertTrue(indexNames.contains("idx_participant_predictions_mw_time"))
        assertTrue(indexNames.contains("idx_participant_predictions_mw_device"))
        assertTrue(indexNames.contains("idx_participant_leaderboard_mw_pts"))
        assertTrue(indexNames.contains("idx_participant_leaderboard_user_device"))

        // Verify v11->v12 and direct jump 1->12 migrations exist
        assertTrue(FootballDatabase.ALL_MIGRATIONS.any { it.startVersion == 11 && it.endVersion == 12 })
        assertTrue(FootballDatabase.ALL_MIGRATIONS.any { it.startVersion == 1 && it.endVersion == 12 })

        // 2. Verify PredictionJsonCache parses each unique JSON payload only once and invalidates on change
        com.example.footballpredict.data.scoring.PredictionJsonCache.clear()
        val sampleJson = """[{"fixtureId":101,"home":"Arsenal","away":"Chelsea","homeScore":2,"awayScore":1}]"""
        val firstParse = com.example.footballpredict.data.scoring.PredictionJsonCache.parse(sampleJson)
        val secondParse = com.example.footballpredict.data.scoring.PredictionJsonCache.parse(sampleJson)
        val thirdParse = com.example.footballpredict.data.scoring.PredictionJsonCache.parse(sampleJson)

        assertEquals(1, firstParse.size)
        assertEquals(2, firstParse[0].homeScore)
        assertEquals(firstParse, secondParse)
        assertEquals(firstParse, thirdParse)
        assertEquals(1L, com.example.footballpredict.data.scoring.PredictionJsonCache.totalParsesForTesting())

        // Changing JSON automatically misses cache and parses updated values with zero stale reads
        val updatedJson = """[{"fixtureId":101,"home":"Arsenal","away":"Chelsea","homeScore":3,"awayScore":0}]"""
        val updatedParse = com.example.footballpredict.data.scoring.PredictionJsonCache.parse(updatedJson)
        assertEquals(3, updatedParse[0].homeScore)
        assertEquals(0, updatedParse[0].awayScore)
        assertEquals(2L, com.example.footballpredict.data.scoring.PredictionJsonCache.totalParsesForTesting())
    }

    @Test
    fun mainActivity_handlesOrientationAndScreenSizeConfigChangesWithoutRecreating() {
        val componentName = android.content.ComponentName(app, MainActivity::class.java)
        val activityInfo = app.packageManager.getActivityInfo(componentName, 0)
        val requiredMask = android.content.pm.ActivityInfo.CONFIG_ORIENTATION or
            android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE or
            android.content.pm.ActivityInfo.CONFIG_SCREEN_LAYOUT or
            android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
        assertEquals(requiredMask, activityInfo.configChanges and requiredMask)
    }

    @Test
    fun serieA_all20TeamLogosResolveToValidPngAssetsInUserApp() {
        val serieATeams = com.example.footballpredict.data.api.PremierLeagueApiRepository.leagueTeams["Serie A"]
        assertNotNull("Serie A league must exist in User app", serieATeams)
        assertEquals(20, serieATeams!!.size)

        serieATeams.forEach { team ->
            val path = com.example.footballpredict.data.api.PremierLeagueApiRepository
                .getAssetLogoPath(app, team, "Serie A")
            assertNotNull("Logo path missing for Serie A club: $team", path)
            assertTrue("Expected Serie A PNG logo for $team, got $path", path!!.startsWith("file:///android_asset/logos/Serie A/") && path.endsWith(".png"))
            val relPath = path.removePrefix("file:///android_asset/")
            app.assets.open(relPath).use { stream ->
                assertTrue("Asset $relPath must be non-empty", stream.readBytes().isNotEmpty())
            }
        }
    }

    @Test
    fun importWithSameGameNumberButDifferentMatches_isRejectedAcrossUserViewModels() = runBlocking {
        val predictionsVm = PredictionsViewModel(app)
        val myPicksVm = MyPicksViewModel(app)
        val standingsVm = StandingsViewModel(app)

        // Load Game #12 with Serie A fixtures (AC Milan vs Inter Milan, Juventus vs Napoli)
        val serieAFixtures = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_GAMEWEEK_FIXTURES_EXPORT")
            put("fromAdmin", true)
            put("matchweek", 12)
            put("batchId", "mw_12_seriea")
            put("fixtures", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1201); put("matchweek", 12)
                    put("homeTeamName", "AC Milan"); put("awayTeamName", "Inter Milan")
                    put("league", "Serie A"); put("kickoffTimestamp", System.currentTimeMillis() + 3600_000L)
                })
                put(JSONObject().apply {
                    put("id", 1202); put("matchweek", 12)
                    put("homeTeamName", "Juventus"); put("awayTeamName", "Napoli")
                    put("league", "Serie A"); put("kickoffTimestamp", System.currentTimeMillis() + 7200_000L)
                })
            })
        }).toString()

        predictionsVm.updateFixturesFromQr(serieAFixtures)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(12).first().size == 2 } }
        assertEquals(12, AppSettings.activeMatchweek.value)

        // Build an All Picks payload for the SAME Game #12, SAME fixture IDs (1201, 1202), but DIFFERENT teams!
        val mismatchedAllPicks = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("isAllPicksShare", true)
            put("matchweek", 12)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "WrongMatchesUser")
                    put("deviceId", "dev-wrong")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1201); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", 2); put("awayScore", 1) })
                        put(JSONObject().apply { put("fixtureId", 1202); put("home", "Liverpool"); put("away", "Everton"); put("homeScore", 1); put("awayScore", 0) })
                    })
                })
            })
        }).toString()

        // 1. MyPicksViewModel MUST reject it and MUST NOT lock or insert wrong picks
        myPicksVm.clearScanMessage()
        myPicksVm.processAdminSyncQr(mismatchedAllPicks)
        waitUntil { myPicksVm.scanMessage.value?.contains("Matches mismatch", ignoreCase = true) == true }
        assertFalse("Mismatched Game #12 All Picks must NOT lock app", AppSettings.isAdminLocked.value)
        assertTrue(db.footballDao().getParticipantPredictions(12).first().isEmpty())

        // 2. StandingsViewModel MUST reject Standings with same Game #12 but different signature/matches
        val mismatchedStandings = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_STANDINGS_RESULTS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("isStandingsShare", true)
            put("matchweek", 12)
            put("fixturesSignature", "deadbeef00000000")
            put("results", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", 1201); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", 2); put("awayScore", 1); put("isCanceled", false) })
            })
        }).toString()
        standingsVm.clearScanMessage()
        standingsVm.processScannedAdminResultsQr(mismatchedStandings)
        waitUntil { standingsVm.scanMessage.value?.contains("Matches mismatch", ignoreCase = true) == true }
        assertFalse("Mismatched Game #12 Standings must NOT lock app", AppSettings.isAdminLocked.value)

        // 3. Matching Game #12 All Picks (same teams & signature) IS accepted cleanly!
        val matchingSig = com.example.footballpredict.util.MatchCompatibilityValidator.computeSignature(
            listOf(
                com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(1201, "AC Milan", "Inter Milan"),
                com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(1202, "Juventus", "Napoli")
            )
        )
        val matchingAllPicks = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("isAllPicksShare", true)
            put("matchweek", 12)
            put("fixturesSignature", matchingSig)
            put("fixturesCount", 2)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "SerieAFan")
                    put("deviceId", "dev-ok")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 1201); put("home", "AC Milan"); put("away", "Inter Milan"); put("homeScore", 2); put("awayScore", 2) })
                        put(JSONObject().apply { put("fixtureId", 1202); put("home", "Juventus"); put("away", "Napoli"); put("homeScore", 1); put("awayScore", 0) })
                    })
                })
            })
        }).toString()

        myPicksVm.clearScanMessage()
        myPicksVm.processAdminSyncQr(matchingAllPicks)
        waitUntil { AppSettings.isAdminLocked.value }
        val savedPicks = db.footballDao().getParticipantPredictions(12).first()
        assertEquals(1, savedPicks.size)
        assertEquals("SerieAFan", savedPicks[0].username)
    }

    @Test
    fun usbTransferHelper_autoDiscoversCategoryFilesAndPrefersMatchingFixtures() {
        val tempUsb = java.io.File(app.cacheDir, "test_usb_root_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val transferDir = java.io.File(tempUsb, com.example.footballpredict.util.UsbTransferHelper.TRANSFER_FOLDER_NAME).apply { mkdirs() }
            val localRefs = listOf(
                com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(1201, "AC Milan", "Inter Milan"),
                com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(1202, "Juventus", "Napoli")
            )
            val goodSig = com.example.footballpredict.util.MatchCompatibilityValidator.computeSignature(localRefs)

            val fixturesPayload = signAsAdminForTest(JSONObject().apply {
                put("type", "FP_GAMEWEEK_FIXTURES_EXPORT")
                put("fromAdmin", true)
                put("matchweek", 12)
                put("exportedAt", 1000L)
                put("fixtures", JSONArray())
            })
            val wrongAllPicks = signAsAdminForTest(JSONObject().apply {
                put("type", "FP_ALL_PICKS_EXPORT")
                put("fromAdmin", true)
                put("matchweek", 12)
                put("fixturesSignature", "0000000000000000")
                put("exportedAt", 9000L)
                put("allPredictions", JSONArray())
            })
            val goodAllPicks = signAsAdminForTest(JSONObject().apply {
                put("type", "FP_ALL_PICKS_EXPORT")
                put("fromAdmin", true)
                put("matchweek", 12)
                put("fixturesSignature", goodSig)
                put("exportedAt", 2000L)
                put("allPredictions", JSONArray())
            })
            val standingsPayload = signAsAdminForTest(JSONObject().apply {
                put("type", "FP_STANDINGS_RESULTS_EXPORT")
                put("fromAdmin", true)
                put("matchweek", 12)
                put("fixturesSignature", goodSig)
                put("exportedAt", 3000L)
                put("results", JSONArray())
                put("leaderboard", JSONArray())
            })

            com.example.footballpredict.util.FncFileCodec.writeFncFile(java.io.File(transferDir, "Unbeaten_Game12_Matches.fnc"), fixturesPayload)
            com.example.footballpredict.util.FncFileCodec.writeFncFile(java.io.File(transferDir, "Wrong_AllPicks.fnc"), wrongAllPicks)
            com.example.footballpredict.util.FncFileCodec.writeFncFile(java.io.File(transferDir, "Unbeaten_Game12_AllPicks.fnc"), goodAllPicks)
            com.example.footballpredict.util.FncFileCodec.writeFncFile(java.io.File(transferDir, "Unbeaten_Game12_Standings.fnc"), standingsPayload)

            val foundMatches = com.example.footballpredict.util.UsbTransferHelper.scanDirectDirectoryForCategory(
                rootDir = tempUsb,
                category = com.example.footballpredict.util.UsbTransferHelper.ImportCategory.MATCHES,
                activeMatchweek = 12,
                localFixtures = localRefs
            )
            assertNotNull(foundMatches)
            assertEquals("Unbeaten_Game12_Matches.fnc", foundMatches!!.fileName)

            val foundAllPicks = com.example.footballpredict.util.UsbTransferHelper.scanDirectDirectoryForCategory(
                rootDir = tempUsb,
                category = com.example.footballpredict.util.UsbTransferHelper.ImportCategory.ALL_PICKS,
                activeMatchweek = 12,
                localFixtures = localRefs
            )
            assertNotNull(foundAllPicks)
            assertEquals("Must prefer fixture-compatible All Picks over newer mismatched file", "Unbeaten_Game12_AllPicks.fnc", foundAllPicks!!.fileName)

            val foundStandings = com.example.footballpredict.util.UsbTransferHelper.scanDirectDirectoryForCategory(
                rootDir = tempUsb,
                category = com.example.footballpredict.util.UsbTransferHelper.ImportCategory.STANDINGS,
                activeMatchweek = 12,
                localFixtures = localRefs
            )
            assertNotNull(foundStandings)
            assertEquals("Unbeaten_Game12_Standings.fnc", foundStandings!!.fileName)

            // Empty USB returns null (triggering manual file picker fallback)
            val emptyUsb = java.io.File(app.cacheDir, "empty_usb_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val missing = com.example.footballpredict.util.UsbTransferHelper.scanDirectDirectoryForCategory(
                    rootDir = emptyUsb,
                    category = com.example.footballpredict.util.UsbTransferHelper.ImportCategory.MATCHES,
                    activeMatchweek = 12,
                    localFixtures = localRefs
                )
                assertNull(missing)
            } finally {
                emptyUsb.deleteRecursively()
            }
        } finally {
            tempUsb.deleteRecursively()
        }
    }

    @Test
    fun pointsOnlyRanking_ignoresExactMarginOutcomeBreakdownForSameTotalPoints() {
        val rows = listOf(
            LeaderboardEntity(matchweek = 50, username = "PlayerExactMargin", deviceId = "d1", points = 5, exactScores = 1, marginScores = 1, outcomeScores = 0),
            LeaderboardEntity(matchweek = 50, username = "PlayerMarginOut", deviceId = "d2", points = 5, exactScores = 0, marginScores = 2, outcomeScores = 1),
            LeaderboardEntity(matchweek = 50, username = "PlayerFiveOut", deviceId = "d3", points = 5, exactScores = 0, marginScores = 0, outcomeScores = 5),
            LeaderboardEntity(matchweek = 50, username = "Leader", deviceId = "d0", points = 8, exactScores = 2, marginScores = 1, outcomeScores = 0),
            LeaderboardEntity(matchweek = 50, username = "Trailer", deviceId = "d4", points = 2, exactScores = 0, marginScores = 1, outcomeScores = 0)
        )

        val ranked = com.example.footballpredict.data.scoring.PrizeCalculator.sortAndRankLeaderboard(rows)
        assertEquals(1, ranked[0].first)
        assertEquals("Leader", ranked[0].second.username)
        // All three 5-point players must tie at Rank #2 regardless of exact/margin/outcome counts
        assertEquals(2, ranked[1].first)
        assertEquals(2, ranked[2].first)
        assertEquals(2, ranked[3].first)
        // Next player with 2 pts gets Rank #5
        assertEquals(5, ranked[4].first)
        assertEquals("Trailer", ranked[4].second.username)

        // calculate1224Ranks also ties strictly on total points
        val uiRanked = com.example.footballpredict.ui.standings.calculate1224Ranks(ranked.map { it.second })
        assertEquals(listOf(1, 2, 2, 2, 5), uiRanked.map { it.first })
    }

    @Test
    fun allPicksSharing_publishesPayloadImmediatelyForHotspot_andPacksCompactCrispAnimatedQr(): Unit = runBlocking {
        val myPicksVm = MyPicksViewModel(app)
        val predictionsVm = PredictionsViewModel(app)

        // Load 10 fixtures for Game #55
        val fixturesArr = JSONArray().apply {
            for (i in 1..10) {
                put(JSONObject().apply {
                    put("id", 5500 + i)
                    put("league", "Premier League")
                    put("homeTeamName", "Home$i")
                    put("awayTeamName", "Away$i")
                    put("matchDate", "12 Dec 2026")
                    put("matchTime", "15:00")
                })
            }
        }
        val fixturesPayload = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_FIXTURES_SYNC")
            put("matchweek", 55)
            put("batchId", "mw_55_compact")
            put("fixtures", fixturesArr)
        }).toString()
        predictionsVm.updateFixturesFromQr(fixturesPayload)
        waitUntil { runBlocking(Dispatchers.IO) { db.footballDao().getFixturesForMatchweek(55).first().size == 10 } }

        // Insert 10 players x 10 matches = 100 picks and lock as Admin All Picks
        val samplePicks = (1..10).map { u ->
            val predsArr = JSONArray().apply {
                for (i in 1..10) {
                    put(JSONObject().apply {
                        put("fixtureId", 5500 + i)
                        put("home", "Home$i")
                        put("away", "Away$i")
                        put("homeScore", (u + i) % 4)
                        put("awayScore", i % 3)
                    })
                }
            }
            ParticipantPredictionEntity(
                matchweek = 55,
                username = "User$u",
                deviceId = "dev_$u",
                predictionsJson = predsArr.toString(),
                isSharedToAdmin = true
            )
        }
        db.footballDao().insertParticipantPredictions(samplePicks)
        AppSettings.setActiveMatchweek(55, "mw_55_compact")
        AppSettings.setAdminLocked(true, System.currentTimeMillis(), "mw_55_compact")

        // Generate All Picks QR & Hotspot payload
        myPicksVm.generateAllPicksQrData(shareAllUsers = true)
        // Payload for Hotspot / File sharing must become available fast
        waitUntil(timeoutMs = 5000) { !myPicksVm.allPicksPayloadJson.value.isNullOrBlank() }
        assertTrue(myPicksVm.allPicksPayloadJson.value!!.contains("FP_ALL_PICKS_EXPORT"))

        // Animated QR frames must finish fast and pack 100 picks into ultra-few crisp frames (<= 4 instead of 100!)
        waitUntil(timeoutMs = 8000) { !myPicksVm.isGeneratingQr.value && myPicksVm.animatedQrBitmaps.value.isNotEmpty() }
        val frames = myPicksVm.animatedQrBitmaps.value
        assertTrue("Expected <= 4 ultra-compact compressed QR frames for 10 users x 10 matches, got ${frames.size}", frames.size in 1..4)
        assertTrue(frames.all { it.width == it.height && it.width >= 512 })

        // Decode every generated QR bitmap with ZXing and verify crisp length & 100% lossless round-trip import
        val reader = com.google.zxing.qrcode.QRCodeReader()
        val decodedPayloads = frames.map { bmp ->
            val w = bmp.width
            val h = bmp.height
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val source = com.google.zxing.RGBLuminanceSource(w, h, pixels)
            val binary = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(source))
            val text = reader.decode(binary, mapOf(com.google.zxing.DecodeHintType.PURE_BARCODE to true)).text
            assertTrue("Expected crisp low-density QR payload <= 420 chars, got ${text.length}", text.length <= 420)
            text
        }

        // Wipe predictions and re-import strictly from the decoded animated QR frames
        AppSettings.resetForTesting()
        AppSettings.setActiveMatchweek(55, "mw_55_compact")
        db.footballDao().deleteParticipantPredictionsForMatchweek(55)
        myPicksVm.resetScanCompletion()
        decodedPayloads.forEach { rawFrame ->
            myPicksVm.processAdminSyncQr(rawFrame)
        }
        waitUntil(timeoutMs = 5000) {
            AppSettings.isAdminLocked.value &&
                runBlocking(Dispatchers.IO) { db.footballDao().getParticipantPredictions(55).first().size == 10 }
        }
        val restored = db.footballDao().getParticipantPredictions(55).first()
        assertEquals(10, restored.size)
        assertTrue(restored.all { JSONArray(it.predictionsJson).length() == 10 })

        // Also verify Single Pick QR packs 10 matches into 1-2 crisp frames (instead of 10!)
        AppSettings.resetForTesting()
        AppSettings.setActiveMatchweek(55, "mw_55_compact")
        myPicksVm.generateSinglePickQrData(samplePicks.first())
        waitUntil(timeoutMs = 5000) { !myPicksVm.isGeneratingQr.value && myPicksVm.animatedQrBitmaps.value.isNotEmpty() }
        assertTrue(
            "Expected 10-match single pick to pack into 1-2 crisp frames, got ${myPicksVm.animatedQrBitmaps.value.size}",
            myPicksVm.animatedQrBitmaps.value.size in 1..2
        )
        assertNotNull(myPicksVm.allPicksPayloadJson.value)
    }

    @Test
    fun copyPayloadToClipboardSafely_compressesLargeAllPicksWithoutCrashing_andRoundTrips() {
        // Build a large 150-user x 10-match All Picks payload (> 120 KB raw JSON)
        val usersArr = JSONArray().apply {
            for (u in 1..150) {
                put(JSONObject().apply {
                    put("username", "Supporter_$u")
                    put("deviceId", "dev_uuid_long_device_identifier_$u")
                    put("picks", JSONArray().apply {
                        for (m in 1..10) {
                            put(JSONObject().apply {
                                put("fixtureId", 7000 + m)
                                put("home", "Manchester United")
                                put("away", "Brighton & Hove Albion")
                                put("homeScore", (u + m) % 4)
                                put("awayScore", m % 3)
                            })
                        }
                    })
                })
            }
        }
        val hugeJson = JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT")
            put("matchweek", 70)
            put("users", usersArr)
        }.toString()
        assertTrue("Expected raw JSON > 120 KB, got ${hugeJson.length}", hugeJson.length > 120_000)

        // Safe clipboard copy compresses to FNCZ: (< 20 KB) and succeeds without TransactionTooLargeException
        val result = com.example.footballpredict.util.FncFileCodec.copyPayloadToClipboardSafely(
            context = app,
            label = "All Picks Payload",
            rawJson = hugeJson
        )
        assertTrue("Large All Picks copy must succeed via FNCZ compression", result.copied)
        assertTrue("Large payload should be compressed", result.compressed)
        assertFalse(result.tooLargeForClipboard)

        val clipboard = app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val copiedText = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertNotNull(copiedText)
        assertTrue(copiedText!!.startsWith("FNCZ:"))
        assertTrue("Expected compressed clipboard size < 20 KB, got ${copiedText.length}", copiedText.length < 20_000)

        // Round-trip decode restores exact JSON losslessly
        val decoded = com.example.footballpredict.util.FncFileCodec.decodeFncString(copiedText)
        assertEquals("FP_ALL_PICKS_EXPORT", decoded.getString("type"))
        assertEquals(70, decoded.getInt("matchweek"))
        assertEquals(150, decoded.getJSONArray("users").length())
        assertEquals("Supporter_150", decoded.getJSONArray("users").getJSONObject(149).getString("username"))

        // Intentionally uncompressible random payload exceeding clipboard limit fails gracefully without crashing
        val rnd = java.util.Random(42)
        val randomBytes = ByteArray(260_000).also { rnd.nextBytes(it) }
        val hugeUncompressible = android.util.Base64.encodeToString(randomBytes, android.util.Base64.NO_WRAP)
        val tooLargeRes = com.example.footballpredict.util.FncFileCodec.copyPayloadToClipboardSafely(
            context = app,
            label = "Oversized",
            rawJson = hugeUncompressible
        )
        assertFalse("Oversized payload must be blocked cleanly before Binder crash", tooLargeRes.copied)
        assertTrue(tooLargeRes.tooLargeForClipboard)
    }

    @Test
    fun standingsScoresDialog_displaysAllTeamLogosAndFullLongTeamNamesCleanly() {
        runBlocking(Dispatchers.IO) {
            db.footballDao().insertTeams(
                listOf(
                    TeamEntity(2001, "Manchester United", "MUN", "teams/premier_league/manchester_united.png"),
                    TeamEntity(2002, "Brighton & Hove Albion", "BHA", "teams/premier_league/brighton.png"),
                    TeamEntity(2003, "Atletico Madrid", "ATM", "teams/la_liga/atletico_madrid.png"),
                    TeamEntity(2004, "Borussia Monchengladbach", "BMG", "")
                )
            )
            db.footballDao().insertFixtures(
                listOf(
                    FixtureEntity(
                        id = 2101,
                        matchweek = 12,
                        homeTeamId = 2001,
                        awayTeamId = 2002,
                        kickoffTimestamp = System.currentTimeMillis() + 3_600_000L
                    ),
                    FixtureEntity(
                        id = 2102,
                        matchweek = 12,
                        homeTeamId = 2003,
                        awayTeamId = 2004,
                        kickoffTimestamp = System.currentTimeMillis() + 7_200_000L
                    )
                )
            )
            AppSettings.setActiveMatchweek(12, "mw_12")
        }

        val standingsVm = StandingsViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        waitUntil { standingsVm.fixturesForStandings.value.size == 2 }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("standings_scores_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("standings_scores_dialog").assertIsDisplayed()

        // Verify both home & away logos and full long team names are visible with full crest plate width (>= 40dp)
        listOf(
            Triple(2101, "Manchester United", "Brighton & Hove Albion"),
            Triple(2102, "Atletico Madrid", "Borussia Monchengladbach")
        ).forEach { (fId, homeName, awayName) ->
            composeTestRule.onNodeWithTag("scores_match_card_$fId").performScrollTo().assertIsDisplayed()
            val homeLogoBounds = composeTestRule.onNodeWithTag("scores_home_logo_$fId", useUnmergedTree = true)
                .assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot
            val awayLogoBounds = composeTestRule.onNodeWithTag("scores_away_logo_$fId", useUnmergedTree = true)
                .assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot
            assertTrue("Home logo must never collapse to 0px (got ${homeLogoBounds.width})", homeLogoBounds.width > 30f)
            assertTrue("Away logo must never collapse to 0px (got ${awayLogoBounds.width})", awayLogoBounds.width > 30f)

            composeTestRule.onNodeWithTag("scores_home_name_$fId", useUnmergedTree = true)
                .assertIsDisplayed()
                .assertTextEquals(homeName)
            composeTestRule.onNodeWithTag("scores_away_name_$fId", useUnmergedTree = true)
                .assertIsDisplayed()
                .assertTextEquals(awayName)
        }
    }

    @Test
    fun userAppStandings_displaysFixedAdminTakeAdjustedPercentagesWithoutShowingAdminTake(): Unit = runBlocking {
        // Seed matchweek 13 fixture
        runBlocking(Dispatchers.IO) {
            db.footballDao().insertTeams(
                listOf(
                    TeamEntity(3001, "Arsenal", "ARS", ""),
                    TeamEntity(3002, "Chelsea", "CHE", "")
                )
            )
            db.footballDao().insertFixtures(
                listOf(
                    FixtureEntity(
                        id = 3101,
                        matchweek = 13,
                        homeTeamId = 3001,
                        awayTeamId = 3002,
                        kickoffTimestamp = System.currentTimeMillis() - 3_600_000L
                    )
                )
            )
            AppSettings.setActiveMatchweek(13, "mw_13")
        }

        // Admin exported percentages calculated after hidden 20% Admin Take (50%, 20%, 10% = 80% total to players)
        val adminSyncPayload = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_STANDINGS_RESULTS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
            put("isStandingsShare", true)
            put("batchId", "mw_13_admin_take")
            put("matchweek", 13)
            put("prizeMode", "PERCENT")
            put("prizePercent", JSONObject().apply {
                put("first", 50.0)
                put("second", 20.0)
                put("third", 10.0)
                put("fourth", 0.0)
                put("fifth", 0.0)
            })
            put("results", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", 3101); put("homeScore", 2); put("awayScore", 1); put("isCanceled", false) })
            })
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "TieAlpha"); put("deviceId", "dev-a")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 3101); put("homeScore", 2); put("awayScore", 1) })
                    })
                })
                put(JSONObject().apply {
                    put("username", "TieBeta"); put("deviceId", "dev-b")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 3101); put("homeScore", 2); put("awayScore", 1) })
                    })
                })
                put(JSONObject().apply {
                    put("username", "ThirdPlace"); put("deviceId", "dev-c")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", 3101); put("homeScore", 1); put("awayScore", 0) })
                    })
                })
            })
        }).toString()

        val standingsVm = StandingsViewModel(app)
        standingsVm.processScannedAdminResultsQr(adminSyncPayload)
        waitUntil { standingsVm.standingsSnapshot.value.rankedLeaderboard.size == 3 }

        // Verify exact tie-split math on non-100% weights: 2-way tie for 1st = (50+20)/2 = 35%, 3rd = 10%
        val snapshot = standingsVm.standingsSnapshot.value
        assertEquals(35.0, snapshot.sharesByRank[1]!!, 0.001)
        assertEquals(10.0, snapshot.sharesByRank[3]!!, 0.001)

        composeTestRule.setContent {
            MaterialTheme {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        composeTestRule.waitForIdle()

        // Prize Shares banner MUST show 50%, 20%, 10% (NOT re-normalized 62.5%/25%/12.5%)
        composeTestRule.onNodeWithTag("standings_prize_shares_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_1", useUnmergedTree = true).assertTextEquals("50%")
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_2", useUnmergedTree = true).assertTextEquals("20%")
        composeTestRule.onNodeWithTag("standings_prize_tier_pct_3", useUnmergedTree = true).assertTextEquals("10%")

        // User App must NEVER display "Admin Take" anywhere
        assertTrue(
            composeTestRule.onAllNodesWithText("Admin Take", substring = true, ignoreCase = true)
                .fetchSemanticsNodes()
                .isEmpty()
        )
    }
}



