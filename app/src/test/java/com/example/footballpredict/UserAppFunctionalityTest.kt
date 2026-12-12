package com.example.footballpredict

import android.app.Application
import android.os.Looper
import android.util.Base64
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
            is Number, is Boolean -> value.toString()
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

        // 5. Receive Admin All-Picks / Results sync -> permanently locks GW 11 on user app
        val adminExportJson = signAsAdminForTest(JSONObject().apply {
            put("type", "FP_STANDINGS_RESULTS_EXPORT")
            put("fromAdmin", true)
            put("isLocked", true)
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
        val encodedFnc = Base64.encodeToString(adminExportJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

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
                    prizeText = if (idx == 1) "500 Nfk" else "",
                    prizeAmount = if (idx == 1) 500 else 0
                )
            }
            db.footballDao().insertLeaderboardEntries(manyStandings)
        }

        val standingsVm = StandingsViewModel(app)
        composeTestRule.setContent {
            MaterialTheme {
                StandingsScreen(viewModel = standingsVm)
            }
        }
        waitUntil { standingsVm.participantLeaderboard.value.size == 12 }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("🏆 500 Nfk").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("@Champion12").performScrollTo().assertIsDisplayed()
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
        assertEquals(36, myPicksVm.animatedQrBitmaps.value.size) // 6 users * 6 matches (strictly 1 ultra-compact pick per frame)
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
        composeTestRule.onNodeWithTag("settings_theme_toggle").performClick()
        composeTestRule.waitForIdle()

        // Dark, Light, System buttons exist and are visible
        composeTestRule.onNodeWithTag("theme_mode_Dark").assertIsDisplayed()
        composeTestRule.onNodeWithTag("theme_mode_Light").assertIsDisplayed()
        composeTestRule.onNodeWithTag("theme_mode_System").assertIsDisplayed()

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
}
