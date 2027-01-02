package com.example.footballpredict.admin

import android.app.Application
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.example.footballpredict.admin.activation.AdminActivationManager
import com.example.footballpredict.admin.activation.AdminActivationScreen
import com.example.footballpredict.admin.db.AdminDatabase
import com.example.footballpredict.admin.db.AdminFixtureEntity
import com.example.footballpredict.admin.db.AdminMatchResultEntity
import com.example.footballpredict.admin.db.AdminPredictionEntity
import com.example.footballpredict.admin.db.AdminUserEntity
import com.example.footballpredict.admin.db.AdminSettings
import com.example.footballpredict.admin.scoring.PrizeCalculator
import com.example.footballpredict.admin.scoring.PrizePools
import com.example.footballpredict.admin.scoring.ScoringCalculator
import com.example.footballpredict.admin.util.PayloadSigner
import com.example.footballpredict.admin.util.PdfGenerator
import com.example.footballpredict.admin.util.UsernameUtils
import com.example.footballpredict.admin.util.WifiDirectTransferHelper
import com.example.footballpredict.admin.util.showAutoDismissSnackbar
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
import org.junit.Assert.assertNotEquals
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
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdminFunctionalityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: AdminDatabase

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        db = AdminDatabase.getDatabase(app)
        AdminSettings.init(app)
        AdminSettings.resetForTesting()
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

    @Test
    fun scoringCalculator_canceledMatchReturnsZeroEvenForExactZeroZero() {
        assertEquals(3, ScoringCalculator.calculatePoints(0, 0, 0, 0, isCanceled = false))
        assertEquals(ScoringCalculator.AccuracyType.EXACT, ScoringCalculator.getAccuracyType(0, 0, 0, 0, isCanceled = false))

        assertEquals(0, ScoringCalculator.calculatePoints(0, 0, 0, 0, isCanceled = true))
        assertEquals(ScoringCalculator.AccuracyType.CANCELED, ScoringCalculator.getAccuracyType(0, 0, 0, 0, isCanceled = true))

        assertEquals(0, ScoringCalculator.calculatePoints(2, 1, 2, 1, isCanceled = true))
        assertEquals(ScoringCalculator.AccuracyType.CANCELED, ScoringCalculator.getAccuracyType(2, 1, 2, 1, isCanceled = true))
    }

    @Test
    fun adminViewModel_persistsFixturesDetectsDuplicatesPlacesSelfPredictionLocksAndClearsNextWeek() = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)

        // 1. Add fixtures & verify persisted to Room and restored in a fresh ViewModel
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        viewModel.addMatchFixture("Premier League", "Liverpool", "Manchester City", "21 Nov 2026", "17:30")
        waitUntil {
            runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(11).first().size == 2 }
        }
        val persistedFixtures = db.adminDao().getFixturesForMatchweek(11).first()
        val f1Id = persistedFixtures[0].id
        val f2Id = persistedFixtures[1].id

        val freshVm = AdminViewModel(app)
        waitUntil { freshVm.publishedFixtures.value.size == 2 }

        val fixturesExport = viewModel.generateGameweekFixturesJsonPayload(freshVm.publishedFixtures.value)
        assertEquals("FP_GAMEWEEK_FIXTURES_EXPORT", fixturesExport.getString("type"))
        assertTrue(fixturesExport.has("batchId"))
        assertTrue(PayloadSigner.verifyAdminPayload(fixturesExport))
        assertEquals(2, fixturesExport.getJSONArray("fixtures").length())

        // 2. Receive Alice (dev-alice1), duplicate Alice (dev-alice2), and Bob (HMAC signed)
        val alice1Payload = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB")
            put("d", "dev-alice1")
            put("u", "Alice")
            put("mw", 11)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("id", f1Id); put("h", "Arsenal"); put("a", "Chelsea"); put("hs", 0); put("as", 0) })
                put(JSONObject().apply { put("id", f2Id); put("h", "Liverpool"); put("a", "Manchester City"); put("hs", 2); put("as", 1) })
            })
        }).toString()

        val aliceDupDevicePayload = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB")
            put("d", "dev-alice2")
            put("u", "Alice")
            put("mw", 11)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("id", f1Id); put("h", "Arsenal"); put("a", "Chelsea"); put("hs", 1); put("as", 1) })
                put(JSONObject().apply { put("id", f2Id); put("h", "Liverpool"); put("a", "Manchester City"); put("hs", 0); put("as", 0) })
            })
        }).toString()

        val bobPayload = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB")
            put("d", "dev-bob")
            put("u", "Bob")
            put("mw", 11)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("id", f1Id); put("h", "Arsenal"); put("a", "Chelsea"); put("hs", 1); put("as", 0) })
                put(JSONObject().apply { put("id", f2Id); put("h", "Liverpool"); put("a", "Manchester City"); put("hs", 2); put("as", 0) })
            })
        }).toString()

        viewModel.processScannedQrCode(alice1Payload)
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(11).first().size == 1 } }

        // Exact same payload from dev-alice1 blocked & warns Admin without adding
        viewModel.processScannedQrCode(alice1Payload)
        waitUntil { viewModel.duplicateWarningMessage.value?.contains("Duplicate", ignoreCase = true) == true }
        assertEquals(1, db.adminDao().getPredictionsForMatchweek(11).first().size)
        viewModel.clearDuplicateWarning()

        // Same username from dev-alice2 is ALSO blocked without adding and warns Admin!
        viewModel.processScannedQrCode(aliceDupDevicePayload)
        waitUntil {
            viewModel.duplicateWarningMessage.value?.contains("Alice", ignoreCase = true) == true &&
                viewModel.duplicateWarningMessage.value?.contains("NOT added", ignoreCase = true) == true
        }
        viewModel.clearDuplicateWarning()

        // Unique username Bob is accepted
        viewModel.processScannedQrCode(bobPayload)
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(11).first().size == 2 } }

        val mw11Preds = db.adminDao().getPredictionsForMatchweek(11).first()
        val aliceEntries = mw11Preds.filter { it.baseUsername.equals("Alice", ignoreCase = true) }
        assertEquals(1, aliceEntries.size)
        assertFalse(mw11Preds.any { it.username.contains("#") })

        // 3. Admin places self-prediction: duplicate "Alice" blocked with warning, unique "CoachSam" allowed
        val dupAdminResult = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("Alice", mapOf(f1Id to (1 to 0), f2Id to (1 to 0))) { ok, _ ->
            dupAdminResult.complete(ok)
        }
        waitUntil { dupAdminResult.isCompleted }
        assertFalse(dupAdminResult.await())
        assertTrue(viewModel.duplicateWarningMessage.value?.contains("Duplicate", ignoreCase = true) == true)
        viewModel.clearDuplicateWarning()

        val okAdminResult = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("CoachSam", mapOf(f1Id to (2 to 2), f2Id to (2 to 1))) { ok, _ ->
            okAdminResult.complete(ok)
        }
        waitUntil { okAdminResult.isCompleted }
        assertTrue(okAdminResult.await())
        assertEquals(3, db.adminDao().getPredictionsForMatchweek(11).first().size)

        // 4. Share All Predictions -> locks Admin irreversibly & blocks further incoming/Admin predictions
        val allPicksPayload = viewModel.generateAllPredictionsExportPayloadJson()
        assertNotNull(allPicksPayload)
        assertTrue(allPicksPayload!!.contains("FP_ALL_PICKS_EXPORT"))
        assertTrue(PayloadSigner.verifyAdminPayload(JSONObject(allPicksPayload)))
        assertTrue(viewModel.isMatchweekLocked.value)
        assertTrue(viewModel.isAllPicksShared.value)
        assertNotNull(viewModel.lockedAtTimestamp.value)

        // Cannot clear matchweek before all matches have results!
        val earlyClearResult = CompletableDeferred<Boolean>()
        viewModel.clearMatchweekAndStartNew { ok, _ -> earlyClearResult.complete(ok) }
        waitUntil { earlyClearResult.isCompleted }
        assertFalse(earlyClearResult.await())
        assertEquals(11, viewModel.selectedMatchweek.value)

        // Blocked incoming prediction while locked
        viewModel.processScannedQrCode(
            PayloadSigner.signUserPayload(JSONObject().apply {
                put("t", "FP_SUB"); put("d", "dev-late"); put("u", "LateComer"); put("mw", 11); put("p", JSONArray())
            }).toString()
        )
        waitUntil { viewModel.statusMessage.value?.contains("locked", ignoreCase = true) == true }
        assertEquals(3, db.adminDao().getPredictionsForMatchweek(11).first().size)

        // 5. Enter results (1101 canceled, 1102 = 2-1) -> calculate standings -> clear matchweek & advance to GW 12
        val doneCalled = CompletableDeferred<Boolean>()
        viewModel.saveResultsAndCalculateStandings(
            listOf(
                AdminMatchResultEntity(fixtureId = f1Id, matchweek = 11, homeScore = 0, awayScore = 0, isCanceled = true),
                AdminMatchResultEntity(fixtureId = f2Id, matchweek = 11, homeScore = 2, awayScore = 1, isCanceled = false)
            )
        ) {
            doneCalled.complete(true)
        }
        withTimeout(5000) {
            while (!doneCalled.isCompleted) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20)
            }
        }

        viewModel.setPrizes("100", "50", "25")
        val syncPayload = viewModel.generateGameweekSyncJsonPayload(requirePrizes = true)!!
        assertEquals("FP_STANDINGS_RESULTS_EXPORT", syncPayload.getString("type"))
        assertTrue(PayloadSigner.verifyAdminPayload(syncPayload))
        val leaderboardArr = syncPayload.getJSONArray("leaderboard")
        val aliceRow = (0 until leaderboardArr.length()).map { leaderboardArr.getJSONObject(it) }
            .first { it.getString("username") == "Alice" }
        assertEquals(3, aliceRow.getInt("points"))

        // Now all matches are finished -> Clear & New archives & clears GW 11 without auto-incrementing GW
        val clearOk = CompletableDeferred<Boolean>()
        viewModel.clearMatchweekAndStartNew { ok, _ -> clearOk.complete(ok) }
        waitUntil { clearOk.isCompleted }
        assertTrue(clearOk.await())
        assertEquals(11, viewModel.selectedMatchweek.value)
        assertFalse(viewModel.isMatchweekLocked.value)
        assertNull(viewModel.lockedAtTimestamp.value)
        assertTrue(viewModel.publishedFixtures.value.isEmpty())
        assertTrue(db.adminDao().getFixturesForMatchweek(11).first().isEmpty())

        // Admin manually picks the new Gameweek inside Add Match
        viewModel.addMatchFixture("Premier League", "Liverpool", "Arsenal", "28 Nov 2026", "15:00", targetMatchweek = 12)
        waitUntil { viewModel.selectedMatchweek.value == 12 && viewModel.publishedFixtures.value.size == 1 }
    }

    @Test
    fun securityAndIntegrity_rejectsTamperedSubmissionDeterministicIdsBumpBatchAndValidatesSms() = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        val initialBatch = AdminSettings.currentBatchId.value

        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        viewModel.addMatchFixture("Premier League", "Liverpool", "Everton", "21 Nov 2026", "17:30")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(11).first().size == 2 } }
        val firstFixtures = db.adminDao().getFixturesForMatchweek(11).first()
        val f1 = firstFixtures[0]
        val f2 = firstFixtures[1]
        val batchAfterAdd = AdminSettings.currentBatchId.value
        assertNotEquals(initialBatch, batchAfterAdd)

        // Delete and re-add the same team -> deterministicTeamId must stay identical while batchId bumps
        viewModel.deleteMatchFixture(f1.id)
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(11).first().size == 1 } }
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(11).first().size == 2 } }
        val reAdded = db.adminDao().getFixturesForMatchweek(11).first().first { it.homeTeamName == "Arsenal" }
        assertEquals(f1.homeTeamId, reAdded.homeTeamId)
        assertEquals(f1.awayTeamId, reAdded.awayTeamId)
        assertNotEquals(batchAfterAdd, AdminSettings.currentBatchId.value)

        // Unsigned and tampered user submissions must be rejected
        val unsignedSub = JSONObject().apply {
            put("t", "FP_SUB"); put("d", "dev-unsigned"); put("u", "Mallory"); put("mw", 11); put("p", JSONArray())
        }.toString()
        viewModel.processScannedQrCode(unsignedSub)
        waitUntil { viewModel.statusMessage.value?.contains("signature", ignoreCase = true) == true }
        assertEquals(0, db.adminDao().getPredictionsForMatchweek(11).first().size)

        val signedSub = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB"); put("d", "dev-tampered"); put("u", "Mallory"); put("mw", 11)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("id", f2.id); put("hs", 1); put("as", 0) })
                put(JSONObject().apply { put("id", reAdded.id); put("hs", 2); put("as", 0) })
            })
        })
        signedSub.getJSONArray("p").getJSONObject(0).put("hs", 9) // Tamper score post-signing!
        viewModel.processScannedQrCode(signedSub.toString())
        waitUntil { viewModel.statusMessage.value?.contains("signature", ignoreCase = true) == true }
        assertEquals(0, db.adminDao().getPredictionsForMatchweek(11).first().size)

        // SMS validation: wrong matchweek & wrong score count rejected, valid ordered SMS accepted
        val wrongMwRes = CompletableDeferred<Pair<Boolean, String>>()
        viewModel.parseAndSaveSmsPrediction("UNB GW12 Sam 2-1 1-0") { ok, msg -> wrongMwRes.complete(ok to msg) }
        waitUntil { wrongMwRes.isCompleted }
        assertFalse(wrongMwRes.await().first)
        assertTrue(wrongMwRes.await().second.contains("Game #12"))

        val wrongCountRes = CompletableDeferred<Pair<Boolean, String>>()
        viewModel.parseAndSaveSmsPrediction("UNB GW11 Sam 2-1") { ok, msg -> wrongCountRes.complete(ok to msg) }
        waitUntil { wrongCountRes.isCompleted }
        assertFalse(wrongCountRes.await().first)
        assertTrue(wrongCountRes.await().second.contains("2"))

        val okSmsRes = CompletableDeferred<Pair<Boolean, String>>()
        viewModel.parseAndSaveSmsPrediction("UNB GW11 Sam 2-1 0-0") { ok, msg -> okSmsRes.complete(ok to msg) }
        waitUntil { okSmsRes.isCompleted }
        assertTrue(okSmsRes.await().first)
        assertEquals(1, db.adminDao().getPredictionsForMatchweek(11).first().size)
    }

    @Test
    fun adminLockUi_confirmationAndPasswordFlowLocksWithTimestampAndDisablesPredict() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "27 Nov 2026", "15:00")
        waitUntil { viewModel.publishedFixtures.value.isNotEmpty() }

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = true,
                    onToggleTheme = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Navigate to Preds tab -> click Lock Week
        composeTestRule.onNodeWithText("Preds (0)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_lock_matchweek_button").performClick()
        composeTestRule.waitForIdle()

        // Confirm lock dialog
        composeTestRule.onNodeWithTag("admin_lock_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_lock_confirm_yes").performClick()
        composeTestRule.waitForIdle()

        // Fallback Password dialog -> enter & confirm password
        composeTestRule.onNodeWithTag("admin_lock_password_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_password_input").performTextInput("9876")
        composeTestRule.onNodeWithTag("admin_password_confirm_input").performTextInput("9876")
        composeTestRule.onNodeWithTag("admin_password_verify_button").performClick()
        composeTestRule.waitForIdle()

        waitUntil { viewModel.isMatchweekLocked.value }

        // Top lock banner with timestamp is visible, locked card visible, no Lock/Unlock switch!
        composeTestRule.onNodeWithTag("admin_top_lock_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_locked_status_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_lock_matchweek_button").assertDoesNotExist()

        // Check Predict tab is locked too
        composeTestRule.onNodeWithText("Predict").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_predict_locked_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_predict_submit_button").assertIsNotEnabled()
    }

    @Test
    fun adminFixturesUi_addMatchUsesSystemDateDropdownGameweekInputTimeStepperPostToggleAndScrolls() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        val systemOptions = buildSystemDateOptions()
        val todayDate = systemOptions[0].first
        val tomorrowLabel = systemOptions[1].second
        val tomorrowDate = systemOptions[1].first

        val predictions = emptyList<com.example.footballpredict.admin.db.AdminPredictionEntity>()
        val results = emptyList<AdminMatchResultEntity>()

        composeTestRule.setContent {
            MaterialTheme {
                AdminFixturePublisherTab(
                    viewModel = viewModel,
                    selectedMatchweek = 11,
                    allPredictions = predictions,
                    matchResults = results
                )
            }
        }
        composeTestRule.waitForIdle()

        // Open Add New Match dialog -> verify system date defaults to today, Gameweek field & 4-digit time stepper exist
        composeTestRule.onNodeWithTag("admin_add_match_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("add_match_gameweek_input").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("add_match_date_dropdown").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("add_match_date_dropdown").assertTextContains(todayDate)
        composeTestRule.onNodeWithTag("add_match_time_h1_up").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("add_match_time_m2_up").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("add_match_time_m2_up").performClick()
        composeTestRule.waitForIdle()

        // Open dropdown & pick tomorrow's system date
        composeTestRule.onNodeWithTag("add_match_date_dropdown").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(tomorrowLabel).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("add_match_date_dropdown").performScrollTo().assertTextContains(tomorrowDate)

        // Confirm add -> fixture persisted with tomorrow's picked system date
        composeTestRule.onNodeWithTag("add_match_confirm_button").performClick()
        waitUntil { viewModel.publishedFixtures.value.size == 1 }
        assertEquals(tomorrowDate, viewModel.publishedFixtures.value.first()["date"])

        // Bottom Post Matches -> Edit toggle (inside admin_fixtures_list LazyColumn)
        composeTestRule.onNodeWithTag("admin_fixtures_list").performScrollToNode(hasTestTag("admin_post_edit_matches_button"))
        composeTestRule.onNodeWithTag("admin_post_edit_matches_button").assertTextContains("Post Matches")
        composeTestRule.onNodeWithTag("admin_post_edit_matches_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_post_edit_matches_button").assertTextContains("Edit")
        composeTestRule.onNodeWithTag("admin_post_edit_matches_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_post_edit_matches_button").assertTextContains("Post Matches")

        // Add 10 more fixtures -> verify admin_fixtures_list LazyColumn scrolls to bottom item
        repeat(10) { idx ->
            viewModel.addMatchFixture("Premier League", "TeamH$idx", "TeamA$idx", todayDate, "15:00")
        }
        waitUntil { viewModel.publishedFixtures.value.size == 11 }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_fixtures_list").performScrollToNode(hasText("TeamH9"))
        composeTestRule.onNode(hasText("TeamH9")).performScrollTo()
        composeTestRule.onNode(hasText("TeamH9")).assertIsDisplayed()
    }

    @Test
    fun wifiDirectTransfer_unlockedAcceptsAndLockedRejectsRoundtrip() = runBlocking {
        var accepting = true
        val received = mutableListOf<String>()
        val boundPort = CompletableDeferred<Int>()
        val receivedSignal = AtomicInteger(0)

        val serverJob = launch(Dispatchers.IO) {
            WifiDirectTransferHelper.startServer(
                port = 0,
                isAccepting = { accepting },
                onServerStarted = { port -> boundPort.complete(port) },
                onDataReceived = { data ->
                    received.add(data)
                    receivedSignal.incrementAndGet()
                }
            )
        }

        val port = withTimeout(5000) { boundPort.await() }
        val samplePayload = """{"type":"FP_GAMEWEEK_FIXTURES_EXPORT","matchweek":11}"""

        val resUnlocked = WifiDirectTransferHelper.sendDataToIpWithStatus("127.0.0.1", port, samplePayload)
        assertTrue(resUnlocked.success)
        assertEquals(1, receivedSignal.get())
        assertEquals(samplePayload, received.first())

        accepting = false
        val resLocked = WifiDirectTransferHelper.sendDataToIpWithStatus("127.0.0.1", port, samplePayload)
        assertFalse(resLocked.success)
        assertTrue(resLocked.message.contains("locked", ignoreCase = true))
        assertEquals(1, receivedSignal.get())

        serverJob.cancelAndJoin()
    }

    @Test
    fun adminMatchResultsUi_persistsPendingAndCanceledAcrossRecreation() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        viewModel.updatePublishedFixtures(
            listOf(
                mapOf(
                    "id" to 1101,
                    "matchweek" to 11,
                    "homeTeamName" to "Arsenal",
                    "awayTeamName" to "Chelsea",
                    "league" to "Premier League",
                    "date" to "27 Nov 2026",
                    "time" to "15:00"
                ),
                mapOf(
                    "id" to 1102,
                    "matchweek" to 11,
                    "homeTeamName" to "Real Madrid",
                    "awayTeamName" to "FC Barcelona",
                    "league" to "LaLiga",
                    "date" to "27 Nov 2026",
                    "time" to "20:00"
                )
            )
        )

        var calculatedTriggered = false
        composeTestRule.setContent {
            val results by viewModel.currentMatchResults.collectAsState()
            MaterialTheme {
                AdminMatchResultsTab(
                    viewModel = viewModel,
                    selectedMatchweek = 11,
                    currentMatchResults = results,
                    onDoneCalculated = { calculatedTriggered = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Toggle 1102 to Full-Time (since default is Pending!) -> verify persisted in Room, then toggle back to Pending
        composeTestRule.onNodeWithTag("admin_results_list").performScrollToNode(hasTestTag("admin_result_card_1102"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_result_status_badge_1102").performClick()
        waitUntil {
            viewModel.currentMatchResults.value.any { it.fixtureId == 1102 && !it.isPending } &&
                runBlocking(Dispatchers.IO) {
                    db.adminDao().getMatchResultsForMatchweek(11).first().any { it.fixtureId == 1102 && !it.isPending }
                }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_result_status_badge_1102").performClick()
        waitUntil {
            viewModel.currentMatchResults.value.any { it.fixtureId == 1102 && it.isPending } &&
                runBlocking(Dispatchers.IO) {
                    db.adminDao().getMatchResultsForMatchweek(11).first().any { it.fixtureId == 1102 && it.isPending }
                }
        }
        composeTestRule.waitForIdle()

        // Mark 1101 canceled -> persisted immediately in Room
        composeTestRule.onNodeWithTag("admin_results_list").performScrollToNode(hasTestTag("admin_result_card_1101"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_match_canceled_button_1101").performClick()
        composeTestRule.waitForIdle()

        waitUntil {
            viewModel.currentMatchResults.value.any { it.fixtureId == 1101 && it.isCanceled } &&
                runBlocking(Dispatchers.IO) {
                    db.adminDao().getMatchResultsForMatchweek(11).first().any { it.fixtureId == 1101 && it.isCanceled }
                }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("MATCH CANCELED (0 PTS)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_results_list").performScrollToNode(hasTestTag("admin_result_card_1102"))
        composeTestRule.onNodeWithText("PENDING").assertIsDisplayed()

        composeTestRule.onNodeWithTag("admin_calculate_standings_button").performClick()
        composeTestRule.waitForIdle()

        waitUntil { calculatedTriggered }

        val savedResults = runBlocking(Dispatchers.IO) { db.adminDao().getMatchResultsForMatchweek(11).first() }
        assertTrue(savedResults.first { it.fixtureId == 1101 }.isCanceled)
        assertTrue(savedResults.first { it.fixtureId == 1102 }.isPending)
    }

    @Test
    fun smsAndTextImport_handlesMultiWordUsernamesCommasCopiedJsonAndDialogUi() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        viewModel.addMatchFixture("LaLiga", "Real Madrid", "FC Barcelona", "21 Nov 2026", "20:00")
        waitUntil { viewModel.publishedFixtures.value.size == 2 }
        val fixtures = viewModel.publishedFixtures.value

        // 1. Spaced GW, multi-word username, and comma-separated scores
        val multiWordRes = CompletableDeferred<Boolean>()
        viewModel.parseAndSaveSmsPrediction("UNB GW 11 Coach Sam 2-1,0-0") { ok, _ -> multiWordRes.complete(ok) }
        waitUntil { multiWordRes.isCompleted }
        assertTrue(runBlocking { multiWordRes.await() })

        // 2. Pasted user-signed FP_SUB JSON payload (from User "Copy Data" button)
        val copiedJson = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB")
            put("d", "dev-copy-99")
            put("u", "CopiedUser")
            put("mw", 11)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", fixtures[0]["id"]); put("homeScore", 1); put("awayScore", 1) })
                put(JSONObject().apply { put("fixtureId", fixtures[1]["id"]); put("homeScore", 3); put("awayScore", 2) })
            })
        }).toString()
        val copyRes = CompletableDeferred<Boolean>()
        viewModel.parseAndSaveSmsPrediction(copiedJson) { ok, _ -> copyRes.complete(ok) }
        waitUntil { copyRes.isCompleted }
        assertTrue(runBlocking { copyRes.await() })

        // 3. UI dialog flow: open Preds -> SMS Text -> type UNB SMS -> Import
        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = true,
                    onToggleTheme = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Preds (2)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_sms_import_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_sms_input").performTextInput("UNB GW11 @TextHero 2-0 1-1")
        composeTestRule.onNodeWithTag("admin_sms_submit_button").performClick()
        waitUntil {
            runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(11).first().size == 3 }
        }
        val names = runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(11).first().map { it.username } }
        assertTrue(names.contains("Coach Sam"))
        assertTrue(names.contains("CopiedUser"))
        assertTrue(names.contains("TextHero"))
    }

    private fun signActivationForTest(deviceId: String): String {
        val privB64 = "MEECAQAwEwYHKoZIzj0CAQYIKoZIzj0DAQcEJzAlAgEBBCBJHeSesIisy+S68VMhkXMU5y3ujjufYvlzcltIVj1FZA=="
        val privBytes = android.util.Base64.decode(privB64, android.util.Base64.DEFAULT)
        val privKey = java.security.KeyFactory.getInstance("EC")
            .generatePrivate(java.security.spec.PKCS8EncodedKeySpec(privBytes))
        val signer = java.security.Signature.getInstance("SHA256withECDSA").apply {
            initSign(privKey)
            update("ADMIN_ACTIVATE:${deviceId.trim()}".toByteArray(Charsets.UTF_8))
        }
        val der = signer.sign()
        // Convert DER signature to compact 64-byte IEEE P1363
        var idx = 2
        if ((der[1].toInt() and 0x80) != 0) idx += (der[1].toInt() and 0x7F)
        val rLen = der[idx + 1].toInt() and 0xFF
        val rStart = idx + 2
        val sTag = rStart + rLen
        val sLen = der[sTag + 1].toInt() and 0xFF
        val sStart = sTag + 2
        val out = ByteArray(64)
        fun copy32(srcPos: Int, len: Int, dstPos: Int) {
            var o = srcPos; var l = len
            while (l > 32 && der[o] == 0.toByte()) { o++; l-- }
            val c = l.coerceAtMost(32)
            System.arraycopy(der, o + (l - c), out, dstPos + (32 - c), c)
        }
        copy32(rStart, rLen, 0)
        copy32(sStart, sLen, 32)
        return android.util.Base64.encodeToString(
            out,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
        )
    }

    @Test
    fun adminActivation_requiresEcdsaQrOnFreshInstallAndPersistsAcrossRestarts() {
        app.getSharedPreferences("admin_activation_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        java.io.File(app.filesDir, "admin_activation.dat").delete()
        java.io.File(app.filesDir, "admin_device_id.dat").delete()

        val freshMgr = AdminActivationManager(app)
        assertFalse(freshMgr.isActivated.value)
        assertFalse(freshMgr.verifyAndActivate("FP_ADMIN_ACT:WRONGKEY00000000"))

        val deviceId = freshMgr.getDeviceId()
        val wrongDeviceKey = signActivationForTest("OTHER_ADMIN_DEVICE_999")
        assertFalse(freshMgr.verifyAndActivate("FP_ADMIN_ACT:$wrongDeviceKey"))

        val validKey = signActivationForTest(deviceId)
        var callbackActivated = false
        composeTestRule.setContent {
            MaterialTheme {
                AdminActivationScreen(
                    activationManager = freshMgr,
                    onActivated = { callbackActivated = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_activation_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_activation_key_input").performScrollTo().performTextInput("FP_ADMIN_ACT:$validKey")
        composeTestRule.onNodeWithTag("admin_activation_verify_button").performScrollTo().performClick()
        waitUntil { freshMgr.isActivated.value }

        assertTrue(freshMgr.isActivated.value)
        assertTrue(callbackActivated)

        // Simulate device restart (re-verifies persisted ECDSA signature with embedded public key only)
        val restartedMgr = AdminActivationManager(app)
        assertTrue(restartedMgr.isActivated.value)

        // Even if SharedPreferences were cleared but internal filesDir signed proof survived, restart restores activation!
        app.getSharedPreferences("admin_activation_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        val recoveredMgr = AdminActivationManager(app)
        assertTrue(recoveredMgr.isActivated.value)
    }

    @Test
    fun smallerQrChunks_rearrangeWarning_andClearStandingsPdfWarning(): Unit = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        repeat(3) { idx ->
            viewModel.addMatchFixture("Premier League", "Home$idx", "Away$idx", "22 Nov 2026", "15:00")
        }
        waitUntil { viewModel.publishedFixtures.value.size == 3 }

        // 1. 3 fixtures -> strictly 1 match per QR frame -> 3 animated frames
        val fixtureFrames = viewModel.generateGameweekFixturesAnimatedQrBitmaps(viewModel.publishedFixtures.value)
        assertEquals(3, fixtureFrames.size)

        // Multi-frame FP_SUB (1 match per frame or 2+1) reassembly
        val fixtures = viewModel.publishedFixtures.value
        val frame1 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB"); put("d", "dev-multi"); put("u", "MultiUser"); put("mw", 11)
            put("batchId", "sub_1"); put("f", 1); put("total", 2)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", fixtures[0]["id"]); put("hs", 2); put("as", 1) })
                put(JSONObject().apply { put("fixtureId", fixtures[1]["id"]); put("hs", 0); put("as", 0) })
            })
        }).toString()
        val frame2 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB"); put("d", "dev-multi"); put("u", "MultiUser"); put("mw", 11)
            put("batchId", "sub_1"); put("f", 2); put("total", 2)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", fixtures[2]["id"]); put("hs", 3); put("as", 2) })
            })
        }).toString()

        viewModel.processScannedQrCode(frame1)
        waitUntil { viewModel.statusMessage.value?.contains("Frame 1 of 2", ignoreCase = true) == true }
        assertEquals(0, db.adminDao().getPredictionsForMatchweek(11).first().size)

        viewModel.processScannedQrCode(frame2)
        waitUntil {
            runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(11).first().size == 1 }
        }

        // Verify sliced All Picks QR frames (max 2 match picks per frame) merge back cleanly into 1 participant
        val f0Id = fixtures[0]["id"] as Int
        val f1Id = fixtures[1]["id"] as Int
        val f2Id = fixtures[2]["id"] as Int
        val slicedAllPicks1 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT"); put("fromAdmin", false); put("matchweek", 11)
            put("batchId", "slice_all_1"); put("f", 1); put("total", 2)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "SliceUser"); put("deviceId", "dev-slice")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", f0Id); put("hs", 1); put("as", 0) })
                        put(JSONObject().apply { put("fixtureId", f1Id); put("hs", 2); put("as", 2) })
                    })
                })
            })
        }).toString()
        val slicedAllPicks2 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT"); put("fromAdmin", false); put("matchweek", 11)
            put("batchId", "slice_all_1"); put("f", 2); put("total", 2)
            put("allPredictions", JSONArray().apply {
                put(JSONObject().apply {
                    put("username", "SliceUser"); put("deviceId", "dev-slice")
                    put("predictions", JSONArray().apply {
                        put(JSONObject().apply { put("fixtureId", f2Id); put("hs", 0); put("as", 1) })
                    })
                })
            })
        }).toString()
        viewModel.processScannedQrCode(slicedAllPicks1)
        waitUntil { viewModel.statusMessage.value?.contains("Frame 1 of 2", ignoreCase = true) == true }
        viewModel.processScannedQrCode(slicedAllPicks2)
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.adminDao().getPredictionsForMatchweek(11).first().any { it.username == "SliceUser" }
            }
        }
        val mergedSlice = db.adminDao().getPredictionsForMatchweek(11).first().first { it.username == "SliceUser" }
        assertEquals(3, JSONArray(mergedSlice.predictionsJson).length())

        // 2. Post Matches -> Edit when predictions exist triggers warning & deletes received predictions on confirm
        viewModel.setFixturesPosted(true)
        val predsState = viewModel.allPredictions
        val resultsState = viewModel.currentMatchResults
        composeTestRule.setContent {
            val preds by predsState.collectAsState()
            val results by resultsState.collectAsState()
            MaterialTheme {
                AdminFixturePublisherTab(
                    viewModel = viewModel,
                    selectedMatchweek = 11,
                    allPredictions = preds,
                    matchResults = results
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_fixtures_list").performScrollToNode(hasTestTag("admin_post_edit_matches_button"))
        composeTestRule.onNodeWithTag("admin_post_edit_matches_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_rearrange_delete_preds_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_rearrange_confirm_delete_button").performClick()
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.adminDao().getPredictionsForMatchweek(11).first().isEmpty() && !viewModel.isFixturesPosted.value
            }
        }

        // 3. Finish all 3 matches -> Clear & New warns when Standings/PDF not saved, then proceeds cleanly once saved
        val calcDone = CompletableDeferred<Boolean>()
        viewModel.saveMatchResults(
            listOf(
                AdminMatchResultEntity(fixtureId = f0Id, matchweek = 11, homeScore = 1, awayScore = 0, isPending = false),
                AdminMatchResultEntity(fixtureId = f1Id, matchweek = 11, homeScore = 2, awayScore = 1, isPending = false),
                AdminMatchResultEntity(fixtureId = f2Id, matchweek = 11, homeScore = 0, awayScore = 0, isPending = false)
            )
        )
        waitUntil { viewModel.currentMatchResults.value.count { !it.isPending } == 3 }

        composeTestRule.onNodeWithTag("admin_clear_matchweek_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_clear_standings_pdf_warning_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_clear_go_save_button").performClick()
        composeTestRule.waitForIdle()

        // Mark Standings calculated AND PDF saved -> Clear & New goes straight to normal confirm dialog
        viewModel.saveResultsAndCalculateStandings(viewModel.currentMatchResults.value) { calcDone.complete(true) }
        waitUntil { calcDone.isCompleted && viewModel.isStandingsCalculated.value }
        viewModel.markStandingsPdfSaved()
        waitUntil { viewModel.isStandingsPdfSaved.value }

        composeTestRule.onNodeWithTag("admin_clear_matchweek_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_clear_standings_pdf_warning_dialog").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_clear_matchweek_confirm_dialog").assertIsDisplayed()
    }

    @Test
    fun animatedQrScanner_staysOpenAcrossFramesUntilComplete() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "22 Nov 2026", "15:00")
        viewModel.addMatchFixture("LaLiga", "Real Madrid", "FC Barcelona", "22 Nov 2026", "20:00")
        waitUntil { viewModel.publishedFixtures.value.size == 2 }
        val fixtures = viewModel.publishedFixtures.value

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = true,
                    onToggleTheme = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Preds (0)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_scan_qr_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_scan_dialog").assertIsDisplayed()

        // Scan Frame 1 of 2 -> scanner dialog MUST stay open and display frame progress!
        val frame1 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB"); put("d", "dev-anim"); put("u", "AnimUser"); put("mw", 11)
            put("batchId", "anim_sub_1"); put("f", 1); put("total", 2)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", fixtures[0]["id"]); put("hs", 2); put("as", 1) })
            })
        }).toString()
        val frame2 = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB"); put("d", "dev-anim"); put("u", "AnimUser"); put("mw", 11)
            put("batchId", "anim_sub_1"); put("f", 2); put("total", 2)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("fixtureId", fixtures[1]["id"]); put("hs", 1); put("as", 1) })
            })
        }).toString()

        viewModel.processScannedQrCode(frame1)
        waitUntil { viewModel.scanProgressText.value?.contains("1 of 2") == true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_scan_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_scan_progress").assertTextContains("1 of 2", substring = true)

        // Scan Frame 2 of 2 -> completes scan and closes scanner dialog automatically!
        viewModel.processScannedQrCode(frame2)
        waitUntil {
            runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(11).first().size == 1 }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_scan_dialog").assertDoesNotExist()
    }

    @Test
    fun adminMatchResultsUi_allowsEditingScoresAfterLockingAndFullTime() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        viewModel.updatePublishedFixtures(
            listOf(
                mapOf(
                    "id" to 1101,
                    "matchweek" to 11,
                    "homeTeamName" to "Arsenal",
                    "awayTeamName" to "Chelsea",
                    "league" to "Premier League",
                    "date" to "27 Nov 2026",
                    "time" to "15:00"
                )
            )
        )
        val predDone = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("PickerOne", mapOf(1101 to (1 to 0))) { ok, _ ->
            predDone.complete(ok)
        }
        waitUntil { predDone.isCompleted }
        // Lock the game via All Picks sharing first
        runBlocking { viewModel.generateAllPredictionsExportPayloadJson() }
        waitUntil { viewModel.isMatchweekLocked.value }

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = true,
                    onToggleTheme = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Navigate to Results tab while locked -> results must remain editable (no "Resolved" / disabled lock)
        composeTestRule.onNodeWithText("Results").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_result_card_1101").assertIsDisplayed()

        composeTestRule.onNodeWithTag("admin_result_home_1101_plus").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        waitUntil {
            viewModel.currentMatchResults.value.firstOrNull { it.fixtureId == 1101 }?.homeScore == 1
        }
        composeTestRule.onNodeWithTag("admin_set_score_button_1101").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        waitUntil {
            viewModel.currentMatchResults.value.firstOrNull { it.fixtureId == 1101 }?.isPending == false
        }

        // Even after setting Full-Time, steppers stay enabled so scores can be adjusted directly
        composeTestRule.onNodeWithTag("admin_result_away_1101_plus").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        waitUntil {
            viewModel.currentMatchResults.value.firstOrNull { it.fixtureId == 1101 }?.let {
                it.homeScore == 1 && it.awayScore == 1 && !it.isPending
            } == true
        }
    }

    @Test
    fun adminFixturesUi_clearAndNewAlwaysClearableWithWarningWhenPredictionsOrUnsavedStandingsExist() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "22 Nov 2026", "15:00")
        waitUntil { viewModel.publishedFixtures.value.size == 1 }
        val fId = viewModel.publishedFixtures.value.first()["id"] as Int

        val predDeferred = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("PredictorOne", mapOf(fId to (2 to 1))) { ok, _ ->
            predDeferred.complete(ok)
        }
        waitUntil { predDeferred.isCompleted }

        composeTestRule.setContent {
            val preds by viewModel.allPredictions.collectAsState()
            val results by viewModel.currentMatchResults.collectAsState()
            MaterialTheme {
                AdminFixturePublisherTab(
                    viewModel = viewModel,
                    selectedMatchweek = 11,
                    allPredictions = preds,
                    matchResults = results
                )
            }
        }
        composeTestRule.waitForIdle()

        // Tap Clear & New while matches are unfinished & predictions exist & standings PDF not saved
        composeTestRule.onNodeWithTag("admin_clear_matchweek_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_clear_standings_pdf_warning_dialog").assertIsDisplayed()

        // Confirm Clear Anyway -> confirm modal -> forceClear clears fixtures & predictions
        composeTestRule.onNodeWithTag("admin_clear_anyway_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_clear_matchweek_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_clear_matchweek_confirm_yes").performClick()

        waitUntil {
            viewModel.publishedFixtures.value.isEmpty() &&
                runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(11).first().isEmpty() }
        }
    }

    @Test
    fun usernameLimit_enforces15UnicodeCharactersAcrossAdminPredictSmsAndUi(): Unit = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "22 Nov 2026", "15:00")
        waitUntil { viewModel.publishedFixtures.value.isNotEmpty() }
        val fId = viewModel.publishedFixtures.value.first()["id"] as Int

        // 1. Place Admin prediction with 20-char Tigrigna/Ethiopic name -> saved cleanly at 15 chars
        val ti15 = "ሰላምታንበያኩዕሶእግሪሃም"
        val ti20 = "${ti15}ግሪሃግሪ"
        assertEquals(15, UsernameUtils.characterCount(ti15))
        val adminDone = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction(ti20, mapOf(fId to (2 to 1))) { ok, _ -> adminDone.complete(ok) }
        waitUntil { adminDone.isCompleted }
        assertTrue(adminDone.await())

        // 2. SMS import with >15 Arabic characters -> saved cleanly at 15 chars
        val ar15 = "محمدعبداللهأحمد"
        val ar18 = "${ar15}علي"
        val smsDone = CompletableDeferred<Boolean>()
        viewModel.parseAndSaveSmsPrediction("UNB GN11 $ar18 1-0") { ok, _ -> smsDone.complete(ok) }
        waitUntil { smsDone.isCompleted }
        assertTrue(smsDone.await())

        val storedNames = db.adminDao().getPredictionsForMatchweek(11).first().map { it.username }
        assertTrue(storedNames.contains(ti15))
        assertTrue(storedNames.contains(ar15))

        // 3. UI input in AdminSelfPredictTab clamps to 15 chars
        composeTestRule.setContent {
            MaterialTheme {
                AdminSelfPredictTab(
                    viewModel = viewModel,
                    selectedMatchweek = 11,
                    isMatchweekLocked = false,
                    lockedAtTimestamp = null
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_predict_username_input").performTextInput("ABCDEFGHIJKLMNOPQRST")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("15 / 15 characters max").assertIsDisplayed()
    }

    @Test
    fun prizeCalculationAndPersistence_supports1stThrough5thWith1224TieSplittingByTotalPointsOnly(): Unit = runBlocking {
        // 1. Ranking must be based solely on total points (ignoring exact/margin/outcome breakdown)
        val rawRows = listOf(
            LeaderboardRow("Bob", "d2", points = 12, exact = 4, margin = 0, outcome = 0, predictionRows = emptyList()),
            LeaderboardRow("EveDiffBreakdown", "d6", points = 5, exact = 0, margin = 0, outcome = 5, predictionRows = emptyList()),
            LeaderboardRow("Alice", "d1", points = 12, exact = 2, margin = 2, outcome = 2, predictionRows = emptyList()),
            LeaderboardRow("DaveTie4B", "d5", points = 5, exact = 0, margin = 2, outcome = 1, predictionRows = emptyList()),
            LeaderboardRow("Carol3rd", "d3", points = 9, exact = 2, margin = 0, outcome = 3, predictionRows = emptyList()),
            LeaderboardRow("DaveTie4A", "d4", points = 5, exact = 1, margin = 1, outcome = 0, predictionRows = emptyList()),
            LeaderboardRow("Frank7th", "d7", points = 3, exact = 1, margin = 0, outcome = 0, predictionRows = emptyList())
        )
        val ranked = PrizeCalculator.sortAndRankLeaderboard(rawRows)
        // Alice (12) and Bob (12) share Rank #1 even with different exact/margin/outcome counts
        assertEquals(1, ranked[0].first)
        assertEquals(1, ranked[1].first)
        // Carol3rd (9) is Rank #3
        assertEquals(3, ranked[2].first)
        assertEquals("Carol3rd", ranked[2].second.username)
        // All three 5-point players (1EX+1MG, 2MG+1OT, 5OT) MUST share Rank #4!
        assertEquals(4, ranked[3].first)
        assertEquals(4, ranked[4].first)
        assertEquals(4, ranked[5].first)
        // Next player with 3 pts is Rank #7
        assertEquals(7, ranked[6].first)
        assertEquals("Frank7th", ranked[6].second.username)

        val pools = PrizePools(first = 1000, second = 500, third = 250, fourth = 150, fifth = 100)
        val shares = PrizeCalculator.computePrizeShares(ranked, pools)
        // Absorbed-position rule:
        // 2 tied at 1st absorb 1st+2nd => (1000 + 500) / 2 = 750.00
        assertEquals(750.0, shares[1]!!, 0.001)
        assertNull(shares[2])
        // 1 at 3rd gets 3rd => 250.00
        assertEquals(250.0, shares[3]!!, 0.001)
        // 3 tied at 4th absorb 4th+5th (6th has 0) => (150 + 100) / 3 = 83.33
        assertEquals(83.33, shares[4]!!, 0.001)
        assertNull(shares[5])
        // 7th place is out of bounds => 0.00
        assertEquals(0.0, shares[7]!!, 0.001)

        // Exact user-specified verification example:
        // prizePool = [500, 300, 200, 100, 50], 3 tie for 1st -> 333.33 each; 2 tie for 4th -> 75.00 each
        val exampleRows = listOf(
            LeaderboardRow("T1A", "e1", points = 10, exact = 2, margin = 2, outcome = 0, predictionRows = emptyList()),
            LeaderboardRow("T1B", "e2", points = 10, exact = 2, margin = 2, outcome = 0, predictionRows = emptyList()),
            LeaderboardRow("T1C", "e3", points = 10, exact = 2, margin = 2, outcome = 0, predictionRows = emptyList()),
            LeaderboardRow("T4A", "e4", points = 6, exact = 1, margin = 1, outcome = 1, predictionRows = emptyList()),
            LeaderboardRow("T4B", "e5", points = 6, exact = 1, margin = 1, outcome = 1, predictionRows = emptyList())
        )
        val exampleRanked = PrizeCalculator.sortAndRankLeaderboard(exampleRows)
        val examplePools = PrizePools(first = 500, second = 300, third = 200, fourth = 100, fifth = 50)
        val exampleShares = PrizeCalculator.computePrizeShares(exampleRanked, examplePools)
        assertEquals(333.33, exampleShares[1]!!, 0.0001)
        assertEquals(75.00, exampleShares[4]!!, 0.0001)
        assertEquals("333.33", PrizeCalculator.formatAmount(exampleShares[1]!!))
        assertEquals("75.00", PrizeCalculator.formatAmount(exampleShares[4]!!))

        // 2. ViewModel + AdminSettings persistence + Sync JSON + PDF export with 1st-5th slots
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "22 Nov 2026", "15:00")
        waitUntil { viewModel.publishedFixtures.value.isNotEmpty() }
        val fId = viewModel.publishedFixtures.value.first()["id"] as Int

        listOf(
            "P1_Exact" to (2 to 1),  // 3 pts -> 1st (1000)
            "P2_Margin" to (1 to 0), // 2 pts -> 2nd (500)
            "P3_OutA" to (3 to 0),   // 1 pt  -> tied 3rd (absorbs 3rd+4th = (250+150)/2 = 200.00)
            "P4_OutB" to (4 to 0),   // 1 pt  -> tied 3rd (200.00)
            "P5_Miss" to (0 to 2)    // 0 pts -> 5th (100.00)
        ).forEach { (name, score) ->
            val d = CompletableDeferred<Boolean>()
            viewModel.placeAdminPrediction(name, mapOf(fId to score)) { ok, _ -> d.complete(ok) }
            waitUntil { d.isCompleted }
            assertTrue(d.await())
        }

        val calcDone = CompletableDeferred<Boolean>()
        viewModel.saveResultsAndCalculateStandings(
            listOf(AdminMatchResultEntity(fixtureId = fId, matchweek = 11, homeScore = 2, awayScore = 1, isPending = false))
        ) { calcDone.complete(true) }
        waitUntil { calcDone.isCompleted }

        viewModel.setPrizes("1000", "500", "250", "150", "100")

        // Verify persistence across a fresh AdminViewModel instance
        val reloadedVm = AdminViewModel(app)
        assertEquals("1000", reloadedVm.firstPrize.value)
        assertEquals("500", reloadedVm.secondPrize.value)
        assertEquals("250", reloadedVm.thirdPrize.value)
        assertEquals("150", reloadedVm.fourthPrize.value)
        assertEquals("100", reloadedVm.fifthPrize.value)

        val payload = reloadedVm.generateGameweekSyncJsonPayload(requirePrizes = true)!!
        assertEquals("PERCENT", payload.getString("prizeMode"))
        assertFalse("Sync payload must not expose Nakfa pool totals", payload.has("prizes"))
        val pctObj = payload.getJSONObject("prizePercent")
        // Total pool = 2000 -> 1st=50%, 2nd=25%, 3rd=12.5%, 4th=7.5%, 5th=5%
        assertEquals(7.5, pctObj.getDouble("fourth"), 0.01)
        assertEquals(5.0, pctObj.getDouble("fifth"), 0.01)

        val lb = payload.getJSONArray("leaderboard")
        val rows = (0 until lb.length()).map { lb.getJSONObject(it) }
        val p1 = rows.first { it.getString("username") == "P1_Exact" }
        val p2 = rows.first { it.getString("username") == "P2_Margin" }
        val p3 = rows.first { it.getString("username") == "P3_OutA" }
        val p4 = rows.first { it.getString("username") == "P4_OutB" }
        val p5 = rows.first { it.getString("username") == "P5_Miss" }
        assertEquals(50.0, p1.getDouble("prizePercentShare"), 0.01)
        assertEquals(25.0, p2.getDouble("prizePercentShare"), 0.01)
        assertEquals(10.0, p3.getDouble("prizePercentShare"), 0.01) // #3 absorbs 3rd+4th = (12.5+7.5)/2 = 10%
        assertEquals(10.0, p4.getDouble("prizePercentShare"), 0.01)
        assertEquals(5.0, p5.getDouble("prizePercentShare"), 0.01)  // #5 gets full 5th place 5%
        assertEquals(0, p1.getInt("prizeAmount"))

        val pdfUri = PdfGenerator.generateStandingsPdf(
            context = app,
            matchweek = 11,
            leaderboard = ranked,
            firstPrize = "1000",
            secondPrize = "500",
            thirdPrize = "250",
            fourthPrize = "150",
            fifthPrize = "100"
        )
        assertNotNull(pdfUri)
    }

    @Test
    fun adminStandingsAndFixturesUi_inputsAll5PrizesAndDragReordersCardsCleanly() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(11)
        viewModel.updatePublishedFixtures(
            listOf(
                mapOf("id" to 1101, "matchweek" to 11, "homeTeamName" to "Arsenal", "awayTeamName" to "Chelsea", "league" to "Premier League", "date" to "22 Nov 2026", "time" to "15:00"),
                mapOf("id" to 1102, "matchweek" to 11, "homeTeamName" to "Liverpool", "awayTeamName" to "Everton", "league" to "Premier League", "date" to "22 Nov 2026", "time" to "17:30"),
                mapOf("id" to 1103, "matchweek" to 11, "homeTeamName" to "Man City", "awayTeamName" to "Spurs", "league" to "Premier League", "date" to "22 Nov 2026", "time" to "20:00")
            )
        )
        waitUntil { viewModel.publishedFixtures.value.size == 3 }

        val showStandings = androidx.compose.runtime.mutableStateOf(false)
        composeTestRule.setContent {
            val preds by viewModel.allPredictions.collectAsState()
            val results by viewModel.currentMatchResults.collectAsState()
            MaterialTheme {
                if (!showStandings.value) {
                    AdminFixturePublisherTab(
                        viewModel = viewModel,
                        selectedMatchweek = 11,
                        allPredictions = preds,
                        matchResults = results
                    )
                } else {
                    AdminStandingsTab(
                        viewModel = viewModel,
                        selectedMatchweek = 11,
                        allPredictions = preds,
                        currentMatchResults = results
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fixture_drag_handle_1101").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fixture_drag_handle_1101").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 520f, durationMillis = 450)
        }
        waitUntil(timeoutMs = 5000) {
            viewModel.publishedFixtures.value.firstOrNull()?.get("id") != 1101
        }
        val newOrderIds = viewModel.publishedFixtures.value.map { it["id"] as Int }
        assertNotEquals(listOf(1101, 1102, 1103), newOrderIds)
        assertTrue(newOrderIds.containsAll(listOf(1101, 1102, 1103)))

        // 2. Test AdminStandingsTab entering & saving all 5 prize places
        showStandings.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_prize_1st_input").performScrollTo().performTextInput("1000")
        composeTestRule.onNodeWithTag("admin_prize_2nd_input").performScrollTo().performTextInput("500")
        composeTestRule.onNodeWithTag("admin_prize_3rd_input").performScrollTo().performTextInput("250")
        composeTestRule.onNodeWithTag("admin_prize_4th_input").performScrollTo().performTextInput("150")
        composeTestRule.onNodeWithTag("admin_prize_5th_input").performScrollTo().performTextInput("100")
        composeTestRule.onNodeWithTag("admin_save_prizes_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_confirm_save_prizes_button").performClick()

        waitUntil {
            viewModel.firstPrize.value == "1000" &&
                viewModel.fourthPrize.value == "150" &&
                viewModel.fifthPrize.value == "100"
        }
    }

    @Test
    fun customGameNumber_preservedBySuggestAndChangeGameNumberAndAllPicksQrRoundtrip(): Unit = runBlocking {
        val viewModel = AdminViewModel(app)

        // 1. Admin switches to custom Game #75 and taps Suggest -> MUST keep Game #75 (never reset to 11!)
        viewModel.changeActiveGameNumber(75, moveCurrentFixtures = false)
        waitUntil { viewModel.selectedMatchweek.value == 75 }

        viewModel.suggestFixturesFromSchedule()
        waitUntil { viewModel.publishedFixtures.value.isNotEmpty() }
        assertEquals(75, viewModel.selectedMatchweek.value)

        val fixturesPayload = viewModel.generateGameweekFixturesJsonPayload(viewModel.publishedFixtures.value)
        assertEquals(75, fixturesPayload.getInt("matchweek"))
        assertEquals(75, fixturesPayload.getJSONArray("fixtures").getJSONObject(0).getInt("matchweek"))

        // 2. Move current fixtures to Game #3 (lower than default 11) -> renumbers fixtures cleanly to Game #3
        viewModel.changeActiveGameNumber(3, moveCurrentFixtures = true)
        waitUntil { viewModel.selectedMatchweek.value == 3 && viewModel.publishedFixtures.value.isNotEmpty() }
        val movedPayload = viewModel.generateGameweekFixturesJsonPayload(viewModel.publishedFixtures.value)
        assertEquals(3, movedPayload.getInt("matchweek"))

        // 3. Place predictions for 2 users on Game #3 and generate All Picks Animated QR bitmaps
        val firstTwoIds = viewModel.publishedFixtures.value.take(3).map { it["id"] as Int }
        val scoreMap = firstTwoIds.associateWith { 2 to 1 }
        val p1 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("UserAlpha", scoreMap) { ok, _ -> p1.complete(ok) }
        waitUntil { p1.isCompleted }
        val p2 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("UserBeta", scoreMap) { ok, _ -> p2.complete(ok) }
        waitUntil { p2.isCompleted }

        val qrFrames = viewModel.generateAllPredictionsAnimatedQrBitmaps()
        assertTrue("Expected compact crisp animated QR frames for Game #3 All Picks, got ${qrFrames.size}", qrFrames.size in 1..6)
        assertTrue(qrFrames.all { it.width == it.height && it.width >= 512 })
        assertTrue(viewModel.isMatchweekLocked.value)
    }

    @Test
    fun adminBackupRestore_findsMatchingFixtureBackupRecoversLostPredictionsAndOpensDedicatedWindow(): Unit = runBlocking {
        // Clear any pre-existing backup files from prior tests
        java.io.File(app.filesDir, "prediction_backups").deleteRecursively()
        app.getExternalFilesDir("Backups")?.deleteRecursively()

        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(14)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Liverpool", "28 Nov 2026", "15:00", targetMatchweek = 14)
        viewModel.addMatchFixture("LaLiga", "Real Madrid", "Atletico Madrid", "28 Nov 2026", "20:00", targetMatchweek = 14)
        waitUntil { viewModel.publishedFixtures.value.size == 2 }
        val fixtures = viewModel.publishedFixtures.value
        val f1 = fixtures[0]["id"] as Int
        val f2 = fixtures[1]["id"] as Int

        // Receive 2 predictions (triggers automatic backup + create explicit manual backup)
        val p1 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("Daniel", mapOf(f1 to (2 to 1), f2 to (1 to 1))) { ok, _ -> p1.complete(ok) }
        waitUntil { p1.isCompleted }
        val p2 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("Hanna", mapOf(f1 to (0 to 0), f2 to (3 to 2))) { ok, _ -> p2.complete(ok) }
        waitUntil { p2.isCompleted }
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(14).first().size == 2 } }

        viewModel.createManualPredictionBackup()
        waitUntil { viewModel.availableBackups.value.any { it.matchesCurrentFixtures && it.predictionCount == 2 } }

        // Simulate data loss: wipe all predictions for Game #14!
        db.adminDao().deletePredictionsForMatchweek(14)
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(14).first().isEmpty() } }

        // Open Preds tab -> tap Backup & Restore button -> verify dedicated window finds matching backup & restores on click
        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = true,
                    onToggleTheme = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Preds (0)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_open_backup_restore_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_backup_restore_window").assertIsDisplayed()

        waitUntil { !viewModel.isScanningBackups.value && viewModel.availableBackups.value.any { it.matchesCurrentFixtures && it.predictionCount == 2 } }
        val targetBackup = viewModel.availableBackups.value.first { it.matchesCurrentFixtures && it.predictionCount == 2 }
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodes(hasTestTag("admin_backup_list")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitForIdle()

        // Scroll to the matching backup card and tap Restore -> confirm modal -> restores all 2 predictions!
        composeTestRule.onNodeWithTag("admin_backup_list")
            .performScrollToNode(hasTestTag("admin_backup_item_${targetBackup.fileName}"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_backup_restore_btn_${targetBackup.fileName}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_restore_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_restore_confirm_yes").performScrollTo().performClick()

        waitUntil {
            runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(14).first().size == 2 }
        }
        val recoveredNames = db.adminDao().getPredictionsForMatchweek(14).first().map { it.username }
        assertTrue(recoveredNames.contains("Daniel"))
        assertTrue(recoveredNames.contains("Hanna"))
    }

    @Test
    fun duplicatePredictionBlocked_showsWarningDialogAndDoesNotAddEntry() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(15)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(15).first().size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(15).first().first().id }

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = true,
                    onToggleTheme = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val firstPayload = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB"); put("d", "dev-one"); put("u", "Samuel"); put("mw", 15)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("id", fId); put("h", "Arsenal"); put("a", "Chelsea"); put("hs", 2); put("as", 1) })
            })
        }).toString()
        val duplicatePayload = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB"); put("d", "dev-two"); put("u", "samuel"); put("mw", 15)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("id", fId); put("h", "Arsenal"); put("a", "Chelsea"); put("hs", 0); put("as", 0) })
            })
        }).toString()

        viewModel.processScannedQrCode(firstPayload)
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(15).first().size == 1 } }

        viewModel.processScannedQrCode(duplicatePayload)
        waitUntil { viewModel.duplicateWarningMessage.value != null }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_duplicate_warning_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_duplicate_warning_dismiss").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_duplicate_warning_dialog").assertDoesNotExist()

        val saved = runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(15).first() }
        assertEquals(1, saved.size)
        assertEquals("Samuel", saved.first().username)
    }

    @Test
    fun adminStandingsSearch_filtersParticipantsPreservingTrueRanks() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(16)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(16).first().size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(16).first().first().id }

        // Alice = 3 pts (#1), Bob = 1 pt (#2), Charlie = 0 pts (#3)
        val p1 = CompletableDeferred<Boolean>()
        val p2 = CompletableDeferred<Boolean>()
        val p3 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("Alice", mapOf(fId to (2 to 1))) { ok, _ -> p1.complete(ok) }
        viewModel.placeAdminPrediction("Bob", mapOf(fId to (3 to 0))) { ok, _ -> p2.complete(ok) }
        viewModel.placeAdminPrediction("Charlie", mapOf(fId to (0 to 2))) { ok, _ -> p3.complete(ok) }
        waitUntil { p1.isCompleted && p2.isCompleted && p3.isCompleted }

        val resDone = CompletableDeferred<Boolean>()
        viewModel.saveResultsAndCalculateStandings(
            listOf(AdminMatchResultEntity(fixtureId = fId, matchweek = 16, homeScore = 2, awayScore = 1, isPending = false))
        ) { resDone.complete(true) }
        waitUntil { resDone.isCompleted }

        val preds = runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(16).first() }
        val results = runBlocking(Dispatchers.IO) { db.adminDao().getMatchResultsForMatchweek(16).first() }

        composeTestRule.setContent {
            MaterialTheme {
                AdminStandingsTab(
                    viewModel = viewModel,
                    selectedMatchweek = 16,
                    allPredictions = preds,
                    currentMatchResults = results
                )
            }
        }
        composeTestRule.waitForIdle()

        // Scroll to search input and type "Charlie"
        composeTestRule.onNodeWithTag("admin_standings_list")
            .performScrollToNode(hasTestTag("admin_standings_search_input"))
        composeTestRule.onNodeWithTag("admin_standings_search_input").performTextInput("Charlie")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_standings_list")
            .performScrollToNode(hasTestTag("admin_standings_search_count"))
        composeTestRule.onNodeWithTag("admin_standings_search_count")
            .assertTextContains("Showing 1 of 3", substring = true)
        composeTestRule.onNodeWithTag("admin_standings_list")
            .performScrollToNode(hasTestTag("admin_standings_row_Charlie"))
        composeTestRule.onNodeWithTag("admin_standings_row_Charlie").assertIsDisplayed()
        composeTestRule.onNodeWithText("#3").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_standings_row_Alice").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_standings_row_Bob").assertDoesNotExist()

        // Clear search restores full standings
        composeTestRule.onNodeWithTag("admin_standings_list")
            .performScrollToNode(hasTestTag("admin_standings_search_input"))
        composeTestRule.onNodeWithTag("admin_standings_search_clear").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_standings_search_count").assertDoesNotExist()
    }

    @Test
    fun adminPredictTab_warnsImmediatelyWhenDuplicateUsernameEntered() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(17)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(17).first().size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(17).first().first().id }

        val placed = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("Samuel", mapOf(fId to (1 to 0))) { ok, _ -> placed.complete(ok) }
        waitUntil { placed.isCompleted }

        composeTestRule.setContent {
            MaterialTheme {
                AdminSelfPredictTab(
                    viewModel = viewModel,
                    selectedMatchweek = 17,
                    isMatchweekLocked = false,
                    lockedAtTimestamp = null
                )
            }
        }
        waitUntil { viewModel.allPredictions.value.isNotEmpty() }
        composeTestRule.waitForIdle()

        // Typing existing username (even lowercase) immediately warns and disables submit!
        composeTestRule.onNodeWithTag("admin_predict_username_input").performTextInput("samuel")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_predict_duplicate_warning", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_predict_duplicate_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_predict_submit_button").assertIsNotEnabled()

        // Changing to a unique username immediately clears the warning and enables submit!
        composeTestRule.onNodeWithTag("admin_predict_username_input").performTextReplacement("NewPlayer")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_predict_duplicate_warning", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_predict_duplicate_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_predict_submit_button").assertIsEnabled()
    }

    @Test
    fun adminStandingsTab_expandedDropdownRendersCompactSingleLineRowsForLongTeamNames() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(18)
        viewModel.addMatchFixture(
            "Premier League",
            "Wolverhampton Wanderers",
            "Brighton & Hove Albion",
            "21 Nov 2026",
            "15:00"
        )
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(18).first().size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(18).first().first().id }

        val placed = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("LongTeamTester", mapOf(fId to (2 to 1))) { ok, _ -> placed.complete(ok) }
        waitUntil { placed.isCompleted }

        val results = listOf(
            AdminMatchResultEntity(fixtureId = fId, matchweek = 18, homeScore = 2, awayScore = 1, isCanceled = false, isPending = false)
        )
        runBlocking(Dispatchers.IO) { db.adminDao().insertMatchResults(results) }
        val preds = runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(18).first() }

        composeTestRule.setContent {
            MaterialTheme {
                AdminStandingsTab(
                    viewModel = viewModel,
                    selectedMatchweek = 18,
                    allPredictions = preds,
                    currentMatchResults = results
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_standings_list")
            .performScrollToNode(hasTestTag("admin_standings_row_LongTeamTester"))
        composeTestRule.onNodeWithTag("admin_standings_row_LongTeamTester").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_standings_list").performTouchInput {
            swipeUp(
                startY = bottom * 0.8f,
                endY = top + (bottom - top) * 0.2f
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_standings_pred_row_LongTeamTester_0", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Wolverhampton Wanderers vs Brighton & Hove Albion", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Actual: 2-1 | Pick: 2 - 1", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_standings_match_badge_LongTeamTester_0", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasContentDescription("+3 (Exact!)"))
    }

    @Test
    fun adminViewModel_importsLegacyAdminPredictionsFncAndRemapsFixtureIds() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(19)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(19).first().size == 1 } }
        val liveFixtureId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(19).first().first().id }

        // Build an unsigned legacy admin_predictions.fnc file matching exportDataToRootDirectory()
        val legacyPredsArr = JSONArray().apply {
            put(JSONObject().apply {
                put("username", "LegacyUser")
                put("deviceId", "old_dev_01")
                put("matchweek", 19)
                put(
                    "predictionsJson",
                    JSONArray().apply {
                        put(JSONObject().apply {
                            put("fixtureId", 9999) // Different legacy fixture ID
                            put("home", "Arsenal")
                            put("away", "Chelsea")
                            put("homeScore", 3)
                            put("awayScore", 1)
                        })
                    }.toString()
                )
            })
        }
        val legacyRoot = JSONObject().apply {
            put("predictions", legacyPredsArr)
        }
        val tempFile = java.io.File(app.cacheDir, "legacy_admin_predictions.fnc")
        com.example.footballpredict.admin.util.FncFileCodec.writeFncFile(tempFile, legacyRoot)

        viewModel.importPredictionsFromJsonUri(app, android.net.Uri.fromFile(tempFile))
        waitUntil {
            runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(19).first().size == 1 }
        }

        val imported = runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(19).first().first() }
        assertEquals("LegacyUser", imported.username)
        val parsedPicks = JSONArray(imported.predictionsJson)
        assertEquals(1, parsedPicks.length())
        assertEquals(liveFixtureId, parsedPicks.getJSONObject(0).getInt("fixtureId"))
        assertEquals(3, parsedPicks.getJSONObject(0).getInt("homeScore"))
        assertEquals(1, parsedPicks.getJSONObject(0).getInt("awayScore"))

        // Re-importing the exact same legacy file triggers duplicate rejection without duplicating entries
        viewModel.importPredictionsFromJsonUri(app, android.net.Uri.fromFile(tempFile))
        waitUntil { viewModel.duplicateWarningMessage.value?.contains("LegacyUser", ignoreCase = true) == true }
        val countAfterDup = runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(19).first().size }
        assertEquals(1, countAfterDup)
    }

    @Test
    fun adminDatabase_migratesFromOlderVersionPreservingSavedPredictions() = runBlocking(Dispatchers.IO) {
        val dbName = "test_upgrade_migration_admin.db"
        app.deleteDatabase(dbName)
        val dbFile = app.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create a real legacy v3 SQLite database (missing baseUsername, isDuplicateUsername, isPending, admin_fixtures)
        val rawDb = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL(
            """
            CREATE TABLE admin_users (
                deviceId TEXT NOT NULL PRIMARY KEY,
                username TEXT NOT NULL,
                age INTEGER NOT NULL,
                password TEXT NOT NULL,
                activationKey TEXT NOT NULL,
                registeredAtTimestamp INTEGER NOT NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE admin_predictions (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                deviceId TEXT NOT NULL,
                username TEXT NOT NULL,
                matchweek INTEGER NOT NULL,
                predictionsJson TEXT NOT NULL,
                submittedAtTimestamp INTEGER NOT NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE admin_match_results (
                fixtureId INTEGER NOT NULL PRIMARY KEY,
                matchweek INTEGER NOT NULL,
                homeScore INTEGER NOT NULL,
                awayScore INTEGER NOT NULL,
                isCanceled INTEGER NOT NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE used_topups (
                topupId TEXT NOT NULL PRIMARY KEY,
                addCount INTEGER NOT NULL,
                redeemedAt INTEGER NOT NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            INSERT INTO admin_predictions (deviceId, username, matchweek, predictionsJson, submittedAtTimestamp)
            VALUES ('old_dev_99', 'Fars', 20, '[{"fixtureId":2001,"home":"Arsenal","away":"Chelsea","homeScore":2,"awayScore":1}]', 1700000000000)
            """.trimIndent()
        )
        rawDb.version = 3
        rawDb.close()

        // Open v6 AdminDatabase on top of the legacy v3 file using ALL_MIGRATIONS
        val upgradedDb = androidx.room.Room.databaseBuilder(
            app,
            AdminDatabase::class.java,
            dbName
        )
            .addMigrations(*AdminDatabase.ALL_MIGRATIONS)
            .build()

        try {
            val survived = upgradedDb.adminDao().getPredictionsForMatchweek(20).first()
            assertEquals(1, survived.size)
            assertEquals("Fars", survived.first().username)
            assertEquals("Fars", survived.first().baseUsername)
            assertEquals("old_dev_99", survived.first().deviceId)
            assertFalse(survived.first().isDuplicateUsername)
        } finally {
            upgradedDb.close()
            app.deleteDatabase(dbName)
        }
    }

    @Test
    fun adminPredictTab_displaysSpaciousMatchCardsWithReadableTeamNamesAndSteppers() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(21)
        viewModel.addMatchFixture(
            "Premier League",
            "Wolverhampton Wanderers",
            "Brighton & Hove Albion",
            "21 Nov 2026",
            "15:00"
        )
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(21).first().size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(21).first().first().id }

        composeTestRule.setContent {
            MaterialTheme {
                AdminSelfPredictTab(
                    viewModel = viewModel,
                    selectedMatchweek = 21,
                    isMatchweekLocked = false,
                    lockedAtTimestamp = null
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_predict_match_card_$fId").assertIsDisplayed()
        composeTestRule.onNodeWithText("Wolverhampton Wanderers").assertIsDisplayed()
        composeTestRule.onNodeWithText("Brighton & Hove Albion").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_predict_home_${fId}_plus").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_predict_home_${fId}_value").assertTextEquals("1")
    }

    @Test
    fun adminFixturesTab_removesDragWarningBannerAndWarnsBeforeSuggestDeletesPredictions() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(22)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(22).first().size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(22).first().first().id }

        val placed = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("TesterOne", mapOf(fId to (2 to 0))) { ok, _ -> placed.complete(ok) }
        waitUntil { placed.isCompleted }

        val predsFlow = viewModel.allPredictions
        val resultsFlow = viewModel.currentMatchResults

        composeTestRule.setContent {
            MaterialTheme {
                val preds by predsFlow.collectAsState()
                val res by resultsFlow.collectAsState()
                AdminFixturePublisherTab(
                    viewModel = viewModel,
                    selectedMatchweek = 22,
                    allPredictions = preds,
                    matchResults = res
                )
            }
        }
        waitUntil { viewModel.allPredictions.value.size == 1 }
        composeTestRule.waitForIdle()

        // Drag/move warning banner must be completely gone
        composeTestRule.onNodeWithTag("admin_fixtures_warning_banner").assertDoesNotExist()

        // When posted, only ONE posted notice should appear (no duplicate Edit notice)
        viewModel.setFixturesPosted(true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_fixtures_posted_notice").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_fixtures_warning_banner").assertDoesNotExist()
        assertEquals(
            1,
            composeTestRule.onAllNodesWithText("Tap 'Edit'", substring = true).fetchSemanticsNodes().size
        )

        // Switch back to edit mode and tap Suggest -> must show warning dialog before deleting predictions
        viewModel.setFixturesPosted(false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_suggest_matches_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_suggest_warning_dialog").assertIsDisplayed()
        // Predictions are STILL intact until Admin confirms
        assertEquals(1, runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(22).first().size })

        // Confirming clears stale predictions and loads suggested fixtures
        composeTestRule.onNodeWithTag("admin_suggest_confirm_button").performClick()
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.adminDao().getPredictionsForMatchweek(22).first().isEmpty() &&
                    db.adminDao().getFixturesForMatchweek(22).first().size >= 5
            }
        }
        assertEquals(0, runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(22).first().size })
    }

    @Test
    fun adminPredictionsPdf_generatesLandscapeMatrixWithUsersOnRowsAndMatchesOnColumns() = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(23)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        viewModel.addMatchFixture("Premier League", "Liverpool", "Everton", "21 Nov 2026", "17:30")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(23).first().size == 2 } }
        val fixtures = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(23).first() }
        val f1 = fixtures[0].id
        val f2 = fixtures[1].id

        val p1 = CompletableDeferred<Boolean>()
        val p2 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("Alice", mapOf(f1 to (2 to 1), f2 to (3 to 0))) { ok, _ -> p1.complete(ok) }
        viewModel.placeAdminPrediction("Bob", mapOf(f1 to (1 to 1), f2 to (2 to 2))) { ok, _ -> p2.complete(ok) }
        waitUntil { p1.isCompleted && p2.isCompleted }

        val resDone = CompletableDeferred<Boolean>()
        viewModel.saveResultsAndCalculateStandings(
            listOf(
                AdminMatchResultEntity(fixtureId = f1, matchweek = 23, homeScore = 2, awayScore = 1, isPending = false),
                AdminMatchResultEntity(fixtureId = f2, matchweek = 23, homeScore = 1, awayScore = 0, isPending = false)
            )
        ) { resDone.complete(true) }
        waitUntil { resDone.isCompleted }

        val uri = viewModel.generatePredictionsMatrixPdf(app)
        assertNotNull("Expected a valid Predictions PDF URI", uri)
        val pdfFile = java.io.File(app.cacheDir, "Game_23_Predictions.pdf")
        assertTrue("Predictions PDF file should exist", pdfFile.exists())
        assertTrue("Predictions PDF file should be non-empty", pdfFile.length() > 100L)
        val header = pdfFile.inputStream().use { ins ->
            val buf = ByteArray(5)
            ins.read(buf)
            String(buf, Charsets.US_ASCII)
        }
        assertEquals("%PDF-", header)
    }

    @Test
    fun adminPredictionsTab_hidesShareButtonsBeforeLockAndShowsAfterLock() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(24)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(24).first().size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(24).first().first().id }

        val placed = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("LockCheckUser", mapOf(fId to (2 to 1))) { ok, _ -> placed.complete(ok) }
        waitUntil { placed.isCompleted }

        // Launch full AdminAppContent and navigate to Predictions tab (index 4)
        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }
        waitUntil { viewModel.allPredictions.value.isNotEmpty() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Preds", substring = true).performClick()
        composeTestRule.waitForIdle()

        // Before locking: QR, .FNC, and Wi-Fi share buttons MUST NOT exist; Export PDF and lock hint MUST exist
        composeTestRule.onNodeWithTag("admin_share_all_qr_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_share_all_file_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_share_all_wifi_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_share_locked_hint").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_export_predictions_pdf_button").assertIsDisplayed()

        // Lock the matchweek
        viewModel.lockMatchweekPermanently()
        waitUntil { viewModel.isMatchweekLocked.value }
        composeTestRule.waitForIdle()

        // After locking: QR, .FNC, and Wi-Fi share buttons MUST appear along with Export PDF
        composeTestRule.onNodeWithTag("admin_share_locked_hint").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_share_all_qr_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_share_all_file_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_share_all_wifi_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_received_preds_list").performTouchInput {
            swipeUp(startY = bottom * 0.7f, endY = bottom * 0.4f)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_export_predictions_pdf_button").assertIsDisplayed()
    }

    @Test
    fun adminActivationScreen_copySerialCopiesRegistrationPayloadWithDeviceName() {
        val mgr = AdminActivationManager(app)
        val expectedId = mgr.getDeviceId()
        val expectedName = mgr.getDeviceDisplayName()

        composeTestRule.setContent {
            MaterialTheme {
                AdminActivationScreen(
                    activationManager = mgr,
                    onActivated = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_copy_serial_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val clipboard = app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val copied = clipboard.primaryClip?.getItemAt(0)?.coerceToText(app)?.toString()
        assertEquals("FP_ADMIN_REG:$expectedId|$expectedName", copied)
    }

    @Test
    fun adminFixturesTab_dragAndQuickMoveButtonsPersistOrderStably() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(25)
        viewModel.updatePublishedFixtures(
            listOf(
                mapOf("id" to 2501, "matchweek" to 25, "homeTeamName" to "Arsenal", "awayTeamName" to "Chelsea", "league" to "Premier League", "date" to "29 Nov 2026", "time" to "15:00"),
                mapOf("id" to 2502, "matchweek" to 25, "homeTeamName" to "Liverpool", "awayTeamName" to "Everton", "league" to "Premier League", "date" to "29 Nov 2026", "time" to "17:30"),
                mapOf("id" to 2503, "matchweek" to 25, "homeTeamName" to "Man City", "awayTeamName" to "Spurs", "league" to "Premier League", "date" to "29 Nov 2026", "time" to "20:00")
            )
        )
        waitUntil { viewModel.publishedFixtures.value.size == 3 }

        composeTestRule.setContent {
            val preds by viewModel.allPredictions.collectAsState()
            val results by viewModel.currentMatchResults.collectAsState()
            MaterialTheme {
                AdminFixturePublisherTab(
                    viewModel = viewModel,
                    selectedMatchweek = 25,
                    allPredictions = preds,
                    matchResults = results
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. One-tap Move Down on first fixture (2501) -> [2502, 2501, 2503]
        composeTestRule.onNodeWithTag("fixture_move_down_2501").assertIsDisplayed().performClick()
        waitUntil(timeoutMs = 5000) {
            viewModel.publishedFixtures.value.map { it["id"] as Int } == listOf(2502, 2501, 2503) &&
                runBlocking(Dispatchers.IO) {
                    db.adminDao().getFixturesForMatchweekOnce(25).map { it.id }
                } == listOf(2502, 2501, 2503)
        }

        // 2. One-tap Move Up on second fixture (2501) -> back to [2501, 2502, 2503]
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fixture_move_up_2501").assertIsDisplayed().performClick()
        waitUntil(timeoutMs = 5000) {
            viewModel.publishedFixtures.value.map { it["id"] as Int } == listOf(2501, 2502, 2503) &&
                runBlocking(Dispatchers.IO) {
                    db.adminDao().getFixturesForMatchweekOnce(25).map { it.id }
                } == listOf(2501, 2502, 2503)
        }

        // 3. Drag first fixture (2501) downward via handle -> must move off index 0 and persist atomically
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fixture_drag_handle_2501").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fixture_drag_handle_2501").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 520f, durationMillis = 450)
        }
        waitUntil(timeoutMs = 5000) {
            val vmIds = viewModel.publishedFixtures.value.map { it["id"] as Int }
            vmIds.firstOrNull() != 2501 &&
                runBlocking(Dispatchers.IO) {
                    db.adminDao().getFixturesForMatchweekOnce(25).map { it.id }
                } == vmIds
        }
        val draggedIds = viewModel.publishedFixtures.value.map { it["id"] as Int }
        assertNotEquals(listOf(2501, 2502, 2503), draggedIds)
        assertTrue(draggedIds.containsAll(listOf(2501, 2502, 2503)))
    }

    @Test
    fun adminPredictionsTab_deleteButtonWarnsBeforeDeletingAndRemovesPrediction() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(26)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "30 Nov 2026", "15:00", targetMatchweek = 26)
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweekOnce(26).size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweekOnce(26).first().id }

        val p1 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("AliceDelete", mapOf(fId to (2 to 1))) { ok, _ -> p1.complete(ok) }
        waitUntil { p1.isCompleted }
        val p2 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("BobKeep", mapOf(fId to (1 to 1))) { ok, _ -> p2.complete(ok) }
        waitUntil { p2.isCompleted }

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }
        waitUntil { viewModel.allPredictions.value.size == 2 }
        val alicePred = viewModel.allPredictions.value.first { it.username == "AliceDelete" }
        composeTestRule.waitForIdle()

        // Navigate to Predictions tab
        composeTestRule.onNodeWithText("Preds", substring = true).performClick()
        composeTestRule.waitForIdle()

        // Scroll to Alice's prediction card and click the top-right delete icon button
        composeTestRule.onNodeWithTag("admin_received_preds_list")
            .performScrollToNode(hasTestTag("admin_prediction_card_${alicePred.id}"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_delete_prediction_${alicePred.id}").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Warning confirmation dialog must appear
        composeTestRule.onNodeWithTag("admin_delete_prediction_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Are you sure you want to delete", substring = true).assertIsDisplayed()

        // Cancel must keep Alice's prediction intact
        composeTestRule.onNodeWithTag("admin_delete_prediction_cancel").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_delete_prediction_dialog").assertDoesNotExist()
        assertEquals(2, viewModel.allPredictions.value.size)

        // Click delete again and confirm -> Alice's prediction is deleted from UI and Room, BobKeep remains
        composeTestRule.onNodeWithTag("admin_delete_prediction_${alicePred.id}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_delete_prediction_confirm").performClick()

        waitUntil(timeoutMs = 5000) {
            val remaining = runBlocking(Dispatchers.IO) {
                db.adminDao().getPredictionsForMatchweek(26).first()
            }
            remaining.size == 1 && remaining.first().username == "BobKeep"
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_prediction_card_${alicePred.id}").assertDoesNotExist()
    }

    @Test
    fun adminEntryPaymentTracker_setsFeeTogglesPaidFiltersAndWorksAfterLock() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(27)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Liverpool", "05 Dec 2026", "18:00", targetMatchweek = 27)
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweekOnce(27).size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweekOnce(27).first().id }

        val p1 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("PayAlice", mapOf(fId to (2 to 1))) { ok, _ -> p1.complete(ok) }
        waitUntil { p1.isCompleted }
        val p2 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("PayBob", mapOf(fId to (0 to 0))) { ok, _ -> p2.complete(ok) }
        waitUntil { p2.isCompleted }

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }
        waitUntil { viewModel.allPredictions.value.size == 2 }
        val alice = viewModel.allPredictions.value.first { it.username == "PayAlice" }
        val bob = viewModel.allPredictions.value.first { it.username == "PayBob" }
        assertFalse(alice.isPaid)
        assertFalse(bob.isPaid)
        composeTestRule.waitForIdle()

        // Go to Preds tab -> verify Entry Payment Tracker card and set entry fee = 100 Nfk
        composeTestRule.onNodeWithText("Preds", substring = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_received_preds_list")
            .performScrollToNode(hasTestTag("admin_payment_tracker_card"))
        composeTestRule.onNodeWithTag("admin_payment_tracker_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_entry_fee_input").performTextReplacement("100")
        composeTestRule.onNodeWithTag("admin_save_entry_fee_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals("100", viewModel.entryFee.value)
        composeTestRule.onNodeWithTag("admin_payment_collected_text").assertTextContains("0 Nfk")
        composeTestRule.onNodeWithTag("admin_payment_pending_text").assertTextContains("200 Nfk")

        // Tap Mark Paid on PayAlice -> Room updates isPaid = true and collected jumps to 100 Nfk
        composeTestRule.onNodeWithTag("admin_received_preds_list")
            .performScrollToNode(hasTestTag("admin_prediction_card_${alice.id}"))
        composeTestRule.onNodeWithTag("admin_payment_toggle_${alice.id}").performClick()
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.adminDao().getPredictionsForMatchweek(27).first().first { it.id == alice.id }.isPaid
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_received_preds_list")
            .performScrollToNode(hasTestTag("admin_payment_tracker_card"))
        composeTestRule.onNodeWithTag("admin_payment_collected_text").assertTextContains("100 Nfk")
        composeTestRule.onNodeWithTag("admin_payment_pending_text").assertTextContains("100 Nfk")

        // Filter by Paid -> only PayAlice shown; filter by Unpaid -> only PayBob shown
        composeTestRule.onNodeWithTag("admin_received_preds_list")
            .performScrollToNode(hasTestTag("admin_prediction_card_${alice.id}"))
        composeTestRule.onNodeWithTag("admin_received_preds_list")
            .performScrollToNode(hasTestTag("admin_payment_filter_paid"))
        composeTestRule.onNodeWithTag("admin_payment_filter_paid").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_received_preds_list")
            .performScrollToNode(hasTestTag("admin_prediction_card_${alice.id}"))
        composeTestRule.onNodeWithTag("admin_prediction_card_${alice.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_prediction_card_${bob.id}").assertDoesNotExist()

        composeTestRule.onNodeWithTag("admin_received_preds_list")
            .performScrollToNode(hasTestTag("admin_payment_filter_unpaid"))
        composeTestRule.onNodeWithTag("admin_payment_filter_unpaid").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_received_preds_list")
            .performScrollToNode(hasTestTag("admin_prediction_card_${bob.id}"))
        composeTestRule.onNodeWithTag("admin_prediction_card_${bob.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_prediction_card_${alice.id}").assertDoesNotExist()

        // Lock the matchweek -> payment toggle STILL works after locking so Admin can collect late cash!
        viewModel.lockMatchweekPermanently()
        waitUntil { viewModel.isMatchweekLocked.value }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_received_preds_list")
            .performScrollToNode(hasTestTag("admin_prediction_card_${bob.id}"))
        composeTestRule.onNodeWithTag("admin_payment_toggle_${bob.id}").performClick()
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.adminDao().getPredictionsForMatchweek(27).first().first { it.id == bob.id }.isPaid
            }
        }

        // Verify Room migrations include step (7->8) and direct-jump (1->8) paths preserving predictions
        assertTrue(AdminDatabase.ALL_MIGRATIONS.size >= 7)
        assertTrue(AdminDatabase.ALL_MIGRATIONS.any { it.startVersion == 7 && it.endVersion == 8 })
        assertTrue(AdminDatabase.ALL_MIGRATIONS.any { it.startVersion == 1 && it.endVersion == 8 })
    }

    @Test
    fun adminNavigationDrawer_paymentTrackerTabShowsAllPaidAndUnpaidSubTabs() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(28)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Man City", "06 Dec 2026", "17:00", targetMatchweek = 28)
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweekOnce(28).size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweekOnce(28).first().id }

        val p1 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("PaidPlayer", mapOf(fId to (2 to 1))) { ok, _ -> p1.complete(ok) }
        waitUntil { p1.isCompleted }
        val p2 = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("UnpaidPlayer", mapOf(fId to (1 to 1))) { ok, _ -> p2.complete(ok) }
        waitUntil { p2.isCompleted }

        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(28).first().size == 2 } }
        val preds = runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(28).first() }
        val paidUser = preds.first { it.username == "PaidPlayer" }
        val unpaidUser = preds.first { it.username == "UnpaidPlayer" }
        viewModel.togglePredictionPaid(paidUser)
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.adminDao().getPredictionsForMatchweek(28).first().first { it.id == paidUser.id }.isPaid
            }
        }

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }
        waitUntil { viewModel.allPredictions.value.size == 2 }
        composeTestRule.waitForIdle()

        // Open Navigation Drawer and tap Payment Tracker tab
        composeTestRule.onNodeWithTag("admin_menu_drawer_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_drawer_payments_tab").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Dedicated Payment Tracker tab with All / Paid / Unpaid sub-tabs appears
        composeTestRule.onNodeWithTag("admin_payments_tab_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_payments_subtabs").assertIsDisplayed()

        // Default "All" sub-tab shows both players
        composeTestRule.onNodeWithTag("admin_payments_list")
            .performScrollToNode(hasTestTag("admin_payment_row_${paidUser.id}"))
        composeTestRule.onNodeWithTag("admin_payment_row_${paidUser.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_payments_list")
            .performScrollToNode(hasTestTag("admin_payment_row_${unpaidUser.id}"))
        composeTestRule.onNodeWithTag("admin_payment_row_${unpaidUser.id}").assertIsDisplayed()

        // "Paid" sub-tab shows ONLY PaidPlayer
        composeTestRule.onNodeWithTag("admin_payments_subtab_paid").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_payments_list")
            .performScrollToNode(hasTestTag("admin_payment_row_${paidUser.id}"))
        composeTestRule.onNodeWithTag("admin_payment_row_${paidUser.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_payment_row_${unpaidUser.id}").assertDoesNotExist()

        // "Unpaid" sub-tab shows ONLY UnpaidPlayer
        composeTestRule.onNodeWithTag("admin_payments_subtab_unpaid").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_payments_list")
            .performScrollToNode(hasTestTag("admin_payment_row_${unpaidUser.id}"))
        composeTestRule.onNodeWithTag("admin_payment_row_${unpaidUser.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_payment_row_${paidUser.id}").assertDoesNotExist()

        // Tap Mark Paid right inside Unpaid sub-tab -> moves UnpaidPlayer out of Unpaid into Paid!
        composeTestRule.onNodeWithTag("admin_payments_row_toggle_${unpaidUser.id}").performClick()
        waitUntil {
            runBlocking(Dispatchers.IO) {
                db.adminDao().getPredictionsForMatchweek(28).first().all { it.isPaid }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_payment_row_${unpaidUser.id}").assertDoesNotExist()
    }

    @Test
    fun adminPredictionScan_resolvesFixtureTeamNamesInsteadOfHomeAndAway() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(29)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "22 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(29).first().size == 1 } }
        val fixture = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(29).first().first() }

        // Ultra-compact user QR payload (omits home/away names, sending only id/hs/as)
        val compactQr = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB")
            put("d", "dev_qr_01")
            put("u", "CompactUser")
            put("mw", 29)
            put("p", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", fixture.id)
                    put("hs", 2)
                    put("as", 1)
                })
            })
        }).toString()

        viewModel.processScannedQrCode(compactQr)
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(29).first().size == 1 } }

        val savedPred = runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(29).first().first() }
        assertTrue(savedPred.predictionsJson.contains("Arsenal"))
        assertTrue(savedPred.predictionsJson.contains("Chelsea"))

        val fixturesList = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(29).first() }
        composeTestRule.setContent {
            MaterialTheme {
                AdminPredictionCard(
                    pred = savedPred,
                    fixtures = fixturesList
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Arsenal vs Chelsea").assertIsDisplayed()
        composeTestRule.onNodeWithText("Home vs Away").assertDoesNotExist()
    }

    @Test
    fun adminShareAllPicks_warnsBeforeSharingWithoutPrizesAndShowsPrizeNearPointsInStandings(): Unit = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(30)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "22 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(30).first().size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(30).first().first().id }

        // 3 players tie for 1st (2-1 exact), 2 players tie for 4th (3-0 outcome)
        listOf(
            "Tie1A" to (2 to 1),
            "Tie1B" to (2 to 1),
            "Tie1C" to (2 to 1),
            "Tie4A" to (3 to 0),
            "Tie4B" to (3 to 0)
        ).forEach { (name, score) ->
            val d = CompletableDeferred<Boolean>()
            viewModel.placeAdminPrediction(name, mapOf(fId to score)) { ok, _ -> d.complete(ok) }
            waitUntil { d.isCompleted }
            assertTrue(d.await())
        }
        viewModel.lockMatchweekPermanently()

        val calcDone = CompletableDeferred<Boolean>()
        viewModel.saveResultsAndCalculateStandings(
            listOf(AdminMatchResultEntity(fixtureId = fId, matchweek = 30, homeScore = 2, awayScore = 1, isPending = false))
        ) { calcDone.complete(true) }
        waitUntil { calcDone.isCompleted }

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }
        waitUntil { viewModel.allPredictions.value.size == 5 }
        composeTestRule.waitForIdle()

        // Navigate to Preds tab and tap Share QR WITHOUT saved prizes -> warning dialog must show!
        composeTestRule.onNodeWithText("Preds (5)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_share_all_qr_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_missing_prize_warning_dialog").assertIsDisplayed()

        // Tap "Enter Prizes First" -> navigates directly to Standings tab
        composeTestRule.onNodeWithTag("admin_warning_go_to_prizes_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_standings_list").assertIsDisplayed()

        // Save prizes [500, 300, 200, 100, 50]
        viewModel.setPrizes("500", "300", "200", "100", "50")
        composeTestRule.waitForIdle()

        // Verify Admin Standings displays live total pool banner and 333.33 Nfk / 75.00 Nfk with trophy IconButtons right of points
        composeTestRule.onNodeWithTag("admin_prize_total_banner", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_standings_list")
            .performScrollToNode(hasTestTag("admin_standings_row_Tie1A"))
        composeTestRule.onNodeWithTag("admin_standings_prize_icon_Tie1A", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_standings_prize_Tie1A", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("333.33 Nfk", substring = false)

        composeTestRule.onNodeWithTag("admin_standings_list")
            .performScrollToNode(hasTestTag("admin_standings_row_Tie4A"))
        composeTestRule.onNodeWithTag("admin_standings_prize_icon_Tie4A", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_standings_prize_Tie4A", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("75.00 Nfk", substring = false)

        // Verify All Picks export payload embeds percentage shares ONLY (no Nakfa pool total leaked to user app)
        val allPicksPayload = JSONObject(viewModel.generateAllPredictionsExportPayloadJson()!!)
        assertEquals("PERCENT", allPicksPayload.getString("prizeMode"))
        assertFalse("Nakfa prizePool must not be exposed to User app", allPicksPayload.has("prizePool"))
        val ppPct = allPicksPayload.getJSONObject("prizePercent")
        assertEquals(43.4783, ppPct.getDouble("first"), 0.01)
        assertEquals(26.0870, ppPct.getDouble("second"), 0.01)
        assertEquals(17.3913, ppPct.getDouble("third"), 0.01)
        assertEquals(8.6957, ppPct.getDouble("fourth"), 0.01)
        assertEquals(4.3478, ppPct.getDouble("fifth"), 0.01)
    }

    @Test
    fun adminHotspotQrTransfer_roundtripAndScanUserQrButtonVisible(): Unit = runBlocking {
        // 1. Verify Admin WifiQrInfo & TCP pull roundtrip
        val payload = """{"type":"FP_GAMEWEEK_FIXTURES_EXPORT","matchweek":31}"""
        val token = "adm_tok_9876"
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

        val info = com.example.footballpredict.admin.util.WifiQrInfo(
            ssid = "AdminHotspot_77",
            passphrase = "adminpass",
            host = "127.0.0.1",
            port = port,
            token = token,
            mode = "lan"
        )
        val parsed = com.example.footballpredict.admin.util.WifiQrInfo.parse(info.toQrJson())
        assertNotNull(parsed)
        assertEquals("AdminHotspot_77", parsed!!.ssid)
        assertEquals(port, parsed.port)

        val fetched = WifiDirectTransferHelper.pullPayloadFromServer(
            host = parsed.host,
            port = parsed.port,
            token = parsed.token
        )
        assertTrue(fetched.success)
        assertEquals(payload, fetched.payload)
        serverJob.cancelAndJoin()

        // 2. Verify Predictions tab renders Scan User Hotspot QR button
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(31)
        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Preds (0)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_wifi_scan_user_qr_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun adminHotspotQrServer_concurrentMultiClientAndGatewayFallbackWorks() = runBlocking {
        val samplePayload = """{"type":"FP_GAMEWEEK_FIXTURES_EXPORT","matchweek":31,"fixtures":[]}"""
        val readyState = CompletableDeferred<com.example.footballpredict.admin.util.HotspotQrSessionState>()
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
        assertTrue(com.example.footballpredict.admin.util.WifiQrInfo.isWifiQrPayload(qrJson))
        val parsed = com.example.footballpredict.admin.util.WifiQrInfo.parse(qrJson)!!

        // Concurrent downloads from 2 clients (including candidate gateway fallback)
        val first = WifiDirectTransferHelper.pullPayloadFromServer("127.0.0.1", parsed.port, parsed.token)
        assertTrue(first.success)
        assertEquals(samplePayload, first.payload)

        val fallback = WifiDirectTransferHelper.pullPayloadFromCandidates(
            hosts = listOf("192.0.2.1", "127.0.0.1"),
            port = parsed.port,
            token = parsed.token,
            rounds = 1
        )
        assertTrue(fallback.success)
        assertEquals(samplePayload, fallback.payload)

        val badToken = WifiDirectTransferHelper.pullPayloadFromServer("127.0.0.1", parsed.port, "bad_tok")
        assertFalse(badToken.success)

        waitUntil { synchronized(deliveredCounts) { deliveredCounts.any { it >= 2 } } }
        serverJob.cancelAndJoin()
    }

    @Test
    fun adminPercentPrizeMode_accuracyCircleAndAutoConnectStatus_workCorrectly(): Unit = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(32)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "22 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(32).first().size == 1 } }
        val fId = runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(32).first().first().id }

        val predDone = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("PctWinner", mapOf(fId to (2 to 1))) { ok, _ -> predDone.complete(ok) }
        waitUntil { predDone.isCompleted }
        assertTrue(predDone.await())

        val calcDone = CompletableDeferred<Boolean>()
        viewModel.saveResultsAndCalculateStandings(
            listOf(AdminMatchResultEntity(fixtureId = fId, matchweek = 32, homeScore = 2, awayScore = 1, isPending = false))
        ) { calcDone.complete(true) }
        waitUntil { calcDone.isCompleted }

        // Save percentage-mode prizes (50%, 30%, 20%)
        viewModel.setPrizes("50", "30", "20", "", "", com.example.footballpredict.admin.scoring.PrizePools.MODE_PERCENT)

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("Standings")[0].performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_standings_list")
            .performScrollToNode(hasTestTag("admin_standings_row_PctWinner"))
        composeTestRule.onNodeWithTag("admin_standings_list").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_standings_prize_PctWinner", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("50%")

        // Expand row and verify styled match breakdown badge pill (no circle fill)
        composeTestRule.onNodeWithTag("admin_standings_row_PctWinner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_standings_list").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_standings_match_badge_PctWinner_0", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasContentDescription("+3 (Exact!)"))
        composeTestRule.onNodeWithTag("admin_standings_accuracy_circle_PctWinner_0", useUnmergedTree = true)
            .assertDoesNotExist()

        // Verify Wi-Fi auto-connect check works cleanly in admin module
        val autoStatus = WifiDirectTransferHelper.checkAutoConnectStatus(app)
        assertNotNull(autoStatus)
        if (!autoStatus.isReadyForAutoConnect) {
            assertTrue(autoStatus.missingRequirementsSummary().isNotBlank())
        }
    }

    @Test
    fun adminApkUpdateHosting_streamsBinaryApkWithSha256AndRendersDialog(): Unit = runBlocking {
        // 1. Stage a realistic binary file (192 KB including 0x00 and 0x0A bytes)
        val stagedFile = java.io.File(app.cacheDir, "test_user_update.apk")
        val payloadBytes = ByteArray(192 * 1024) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        stagedFile.writeBytes(payloadBytes)
        val expectedSha = com.example.footballpredict.admin.util.AdminAppUpdateHelper.computeSha256(stagedFile)
        val apkMeta = com.example.footballpredict.admin.util.AdminApkMetadata(
            packageName = com.example.footballpredict.admin.util.AdminAppUpdateHelper.USER_APP_PACKAGE_NAME,
            versionCode = 6L,
            versionName = "2.4",
            sizeBytes = payloadBytes.size.toLong(),
            sha256 = expectedSha,
            fileName = "Unbeaten-v2.4.apk",
            cachedApkFile = stagedFile
        )

        val readyState = CompletableDeferred<com.example.footballpredict.admin.util.HotspotQrSessionState>()
        val deliveredCounts = mutableListOf<Int>()
        val serverJob = launch(Dispatchers.IO) {
            WifiDirectTransferHelper.startHotspotApkUpdateServer(
                context = app,
                apkMeta = apkMeta,
                onStateChanged = { st ->
                    if (!st.isStarting && !st.qrJson.isNullOrBlank() && !readyState.isCompleted) {
                        readyState.complete(st)
                    }
                },
                onClientTransferred = { count ->
                    synchronized(deliveredCounts) { deliveredCounts.add(count) }
                }
            )
        }

        val session = withTimeout(5000L) { readyState.await() }
        val qrJson = session.qrJson!!
        assertTrue(com.example.footballpredict.admin.util.AdminAppUpdateQrInfo.isApkUpdateQr(qrJson))
        val parsed = com.example.footballpredict.admin.util.AdminAppUpdateQrInfo.parse(qrJson)!!
        assertEquals(6L, parsed.versionCode)
        assertEquals("2.4", parsed.versionName)
        assertEquals(payloadBytes.size.toLong(), parsed.sizeBytes)
        assertEquals(expectedSha, parsed.sha256)

        // 2. Pull binary APK stream over loopback and verify exact bytes + header
        val receivedBytes = kotlinx.coroutines.withContext(Dispatchers.IO) {
            java.net.Socket("127.0.0.1", parsed.port).use { sock ->
                sock.soTimeout = 5000
                sock.getOutputStream().write("PULL_APK ${parsed.token}\n".toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()
                val input = java.io.BufferedInputStream(sock.getInputStream())
                val headerBaos = java.io.ByteArrayOutputStream()
                while (true) {
                    val b = input.read()
                    if (b == -1 || b == '\n'.code) break
                    headerBaos.write(b)
                }
                val header = headerBaos.toString("UTF-8").trim()
                assertEquals("OK ${payloadBytes.size} $expectedSha", header)
                input.readBytes()
            }
        }
        assertTrue(payloadBytes.contentEquals(receivedBytes))

        // 3. Unauthorized token must be rejected
        val rejectedHeader = kotlinx.coroutines.withContext(Dispatchers.IO) {
            java.net.Socket("127.0.0.1", parsed.port).use { sock ->
                sock.soTimeout = 5000
                sock.getOutputStream().write("PULL_APK wrong_token\n".toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()
                java.io.BufferedReader(java.io.InputStreamReader(sock.getInputStream())).readLine()
            }
        }
        assertEquals("ERR_UNAUTHORIZED", rejectedHeader)
        waitUntil { synchronized(deliveredCounts) { deliveredCounts.any { it >= 1 } } }
        serverJob.cancelAndJoin()
        stagedFile.delete()

        // 4. Render AdminAppUpdateDialog and verify core action button
        composeTestRule.setContent {
            MaterialTheme {
                com.example.footballpredict.admin.util.AdminAppUpdateDialog(onDismiss = {})
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_app_update_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_update_pick_apk_button").performScrollTo().assertIsDisplayed()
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
    fun adminMultiPagePdfGeneration_paginatesLargeStandingsAndPredictionsMatrix() {
        // 1. Admin Standings PDF with 55 players must span multiple pages (no 20-row cap)
        val rankedStandings = (1..55).map { idx ->
            idx to LeaderboardRow(
                username = "AdminPlayer_$idx",
                deviceId = "dev_$idx",
                points = (60 - idx).coerceAtLeast(0),
                exact = (55 - idx) / 10,
                margin = idx % 3,
                outcome = idx % 4,
                predictionRows = emptyList()
            )
        }
        val standingsUri = PdfGenerator.generateStandingsPdf(
            context = app,
            matchweek = 44,
            leaderboard = rankedStandings,
            firstPrize = "500",
            secondPrize = "400",
            thirdPrize = "300",
            fourthPrize = "200",
            fifthPrize = "100"
        )
        assertNotNull(standingsUri)
        val standingsFile = java.io.File(app.cacheDir, "Game_44_Standings.pdf")
        val standingsPages = extractPdfPageCount(standingsFile)
        assertTrue("Expected multi-page Admin Standings PDF for 55 players, got $standingsPages page(s)", standingsPages >= 2)

        // 2. Admin Predictions Matrix PDF with 40 players x 15 matches must paginate BOTH rows AND match columns
        val fixtures = (1..15).map { m ->
            mapOf<String, Any>(
                "id" to (4400 + m),
                "matchweek" to 44,
                "homeTeamName" to "HomeTeam$m",
                "awayTeamName" to "AwayTeam$m"
            )
        }
        val predsJson = JSONArray().apply {
            for (m in 1..15) {
                put(JSONObject().apply {
                    put("fixtureId", 4400 + m)
                    put("home", "HomeTeam$m")
                    put("away", "AwayTeam$m")
                    put("homeScore", m % 4)
                    put("awayScore", (m + 1) % 3)
                })
            }
        }.toString()
        val predictions = (1..40).map { u ->
            com.example.footballpredict.admin.db.AdminPredictionEntity(
                matchweek = 44,
                username = "MatrixUser_$u",
                deviceId = "dev_m_$u",
                predictionsJson = predsJson,
                submittedAtTimestamp = System.currentTimeMillis()
            )
        }
        val matchResults = (1..15).map { m ->
            AdminMatchResultEntity(
                fixtureId = 4400 + m,
                matchweek = 44,
                homeScore = m % 4,
                awayScore = (m + 1) % 3,
                isCanceled = false,
                isPending = false
            )
        }
        val matrixUri = PdfGenerator.generatePredictionsMatrixPdf(
            context = app,
            matchweek = 44,
            fixtures = fixtures,
            predictions = predictions,
            results = matchResults,
            isLocked = true
        )
        assertNotNull(matrixUri)
        val matrixFile = java.io.File(app.cacheDir, "Game_44_Predictions.pdf")
        val matrixPages = extractPdfPageCount(matrixFile)
        assertTrue("Expected >= 4 pages for 40 players x 15 matches matrix PDF, got $matrixPages page(s)", matrixPages >= 4)
    }

    @Test
    fun adminStandings_fastLargeLeaderboardAndCompactShareExportRowFitsOnSingleLine() {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(45)

        val matchResults = (1..10).map { m ->
            AdminMatchResultEntity(
                fixtureId = 4500 + m,
                matchweek = 45,
                homeScore = 2,
                awayScore = 1,
                isCanceled = false,
                isPending = false
            )
        }
        val predictions = (1..250).map { idx ->
            val arr = JSONArray().apply {
                for (m in 1..10) {
                    put(JSONObject().apply {
                        put("fixtureId", 4500 + m)
                        put("home", "TeamH$m")
                        put("away", "TeamA$m")
                        put("homeScore", if (idx == 1) 2 else (idx + m) % 4)
                        put("awayScore", if (idx == 1) 1 else (idx + m + 1) % 3)
                    })
                }
            }
            com.example.footballpredict.admin.db.AdminPredictionEntity(
                matchweek = 45,
                username = "BulkPlayer_$idx",
                deviceId = "dev_bulk_$idx",
                predictionsJson = arr.toString(),
                submittedAtTimestamp = System.currentTimeMillis()
            )
        }

        val ranked = AdminViewModel.computeRankedStandings(predictions, matchResults)
        assertEquals(250, ranked.size)
        assertEquals(1, ranked.first().first)
        assertEquals("BulkPlayer_1", ranked.first().second.username)
        assertEquals(30, ranked.first().second.points)
        // Collapsed rows defer predictionRows parsing until expanded
        assertTrue(ranked.all { it.second.predictionRows.isEmpty() && it.second.predictionsJson.isNotBlank() })

        composeTestRule.setContent {
            MaterialTheme {
                AdminStandingsTab(
                    viewModel = viewModel,
                    selectedMatchweek = 45,
                    allPredictions = predictions,
                    currentMatchResults = matchResults
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_standings_list")
            .performScrollToNode(hasTestTag("admin_standings_compact_actions_row"))
        composeTestRule.waitForIdle()

        val fncBounds = composeTestRule.onNodeWithTag("admin_share_standings_fnc_button").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val pdfBounds = composeTestRule.onNodeWithTag("admin_export_standings_pdf_button").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val wifiBounds = composeTestRule.onNodeWithTag("admin_share_standings_wifi_button").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        // All 3 compact action buttons sit side-by-side on the same horizontal row
        assertTrue("Expected Share FNC and Export PDF on same row", kotlin.math.abs(fncBounds.top - pdfBounds.top) < 8f)
        assertTrue("Expected Export PDF and Wi-Fi on same row", kotlin.math.abs(pdfBounds.top - wifiBounds.top) < 8f)
        assertTrue("Expected Share FNC left of Export PDF", fncBounds.right <= pdfBounds.left + 2f)
        assertTrue("Expected Export PDF left of Wi-Fi", pdfBounds.right <= wifiBounds.left + 2f)
    }

    @Test
    @Suppress("DEPRECATION")
    fun adminWifiSharing_autoEnablesWifiAndPromptsHotspotSettingsWhenNeeded() {
        val wifiManager = app.getSystemService(android.content.Context.WIFI_SERVICE) as android.net.wifi.WifiManager
        wifiManager.setWifiEnabled(true)
        val shadowApp = org.robolectric.Shadows.shadowOf(app)

        composeTestRule.setContent {
            MaterialTheme {
                com.example.footballpredict.admin.util.AdminWifiDirectSendDialog(
                    title = "Share Fixtures",
                    subtitle = "Hotspot QR sharing",
                    payloadJson = """{"type":"FP_FIXTURES","matchweek":10}""",
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodes(hasTestTag("admin_wifi_hotspot_prompt_card")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("admin_wifi_hotspot_prompt_card").assertExists()
        composeTestRule.onNodeWithTag("admin_wifi_open_hotspot_settings_button").assertExists()
        while (shadowApp.nextStartedActivity != null) { /* drain initial permission request */ }
        composeTestRule.onNodeWithTag("admin_wifi_open_hotspot_settings_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        val hotspotIntent = shadowApp.nextStartedActivity
        assertNotNull("Expected Hotspot settings intent to launch when tapped", hotspotIntent)

        // Verify ensureWifiEnabledOrPrompt triggers Wi-Fi panel when Wi-Fi is off
        wifiManager.setWifiEnabled(false)
        val alreadyOn = WifiDirectTransferHelper.ensureWifiEnabledOrPrompt(app)
        assertFalse(alreadyOn)
        val wifiIntent = shadowApp.nextStartedActivity
        assertNotNull("Expected Wi-Fi panel/settings intent when Wi-Fi is off", wifiIntent)
        assertTrue(
            wifiIntent.action == android.provider.Settings.Panel.ACTION_WIFI ||
                wifiIntent.action == android.provider.Settings.ACTION_WIFI_SETTINGS
        )
    }

    @Test
    fun standingsShareInsteadOfAllPicks_locksAdminAndExportsFullPayload() = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(14)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(14).first().size == 1 } }
        val fId = db.adminDao().getFixturesForMatchweek(14).first().first().id

        val d = CompletableDeferred<Boolean>()
        viewModel.placeAdminPrediction("Alice", mapOf(fId to (2 to 1))) { ok, _ -> d.complete(ok) }
        waitUntil { d.isCompleted }
        assertTrue(d.await())

        assertFalse("Matchweek should be unlocked before sharing standings", viewModel.isMatchweekLocked.value)
        assertFalse("All picks should not be marked shared yet", viewModel.isAllPicksShared.value)

        // Admin shares Standings directly (instead of All Picks), even without setting prizes
        val syncPayload = viewModel.generateGameweekSyncJsonPayload(requirePrizes = false)
        assertNotNull(syncPayload)
        assertEquals("FP_STANDINGS_RESULTS_EXPORT", syncPayload!!.getString("type"))
        assertTrue(syncPayload.getBoolean("fromAdmin"))
        assertTrue(syncPayload.getBoolean("isLocked"))
        assertTrue(syncPayload.getBoolean("isStandingsShare"))
        assertTrue(PayloadSigner.verifyAdminPayload(syncPayload))
        assertEquals(1, syncPayload.getJSONArray("allPredictions").length())
        assertEquals(1, syncPayload.getJSONArray("leaderboard").length())

        assertTrue("Sharing Standings must lock Admin matchweek", viewModel.isMatchweekLocked.value)
        assertTrue("Sharing Standings must mark picks shared", viewModel.isAllPicksShared.value)

        // Share FNC file also works directly without requiring prizes
        val fncUri = viewModel.generateGameweekSyncJsonFile(app)
        assertNotNull("Share Standings FNC should succeed directly without requiring All Picks or prizes first", fncUri)
    }

    @Test
    fun adminBackwardCompatibility_handlesLegacyDbMigrationPlainJsonMasterReportAndPercentBackup() = runBlocking {
        // 1. Verify FncFileCodec reads legacy plain JSON with UTF-8 BOM cleanly via readFncFile()
        val legacyPlainFile = java.io.File(app.cacheDir, "legacy_plain_bom.fnc")
        legacyPlainFile.writeText("\uFEFF" + """{"type":"FP_MASTER_ACCESS_REPORT","mw":15,"predictions":[]}""")
        val decodedPlain = com.example.footballpredict.admin.util.FncFileCodec.readFncFile(legacyPlainFile)
        assertEquals("FP_MASTER_ACCESS_REPORT", decodedPlain.getString("type"))
        assertEquals(15, decodedPlain.getInt("mw"))

        // 2. Verify Room direct jump migration from legacy v1 schema (missing newer columns) -> v7 preserves data
        val legacyDbName = "test_legacy_v1_admin_db_${System.nanoTime()}"
        val dbFile = app.getDatabasePath(legacyDbName)
        dbFile.parentFile?.mkdirs()
        val rawSqlite = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawSqlite.execSQL(
            """
            CREATE TABLE admin_predictions (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                deviceId TEXT NOT NULL,
                username TEXT NOT NULL,
                matchweek INTEGER NOT NULL,
                predictionsJson TEXT NOT NULL
            )
            """.trimIndent()
        )
        rawSqlite.execSQL(
            """
            CREATE TABLE admin_fixtures (
                id INTEGER PRIMARY KEY NOT NULL,
                matchweek INTEGER NOT NULL,
                homeTeamName TEXT NOT NULL,
                awayTeamName TEXT NOT NULL
            )
            """.trimIndent()
        )
        rawSqlite.execSQL(
            "INSERT INTO admin_predictions (deviceId, username, matchweek, predictionsJson) VALUES ('legacy-dev', 'LegacyUser', 9, '[]')"
        )
        rawSqlite.execSQL(
            "INSERT INTO admin_fixtures (id, matchweek, homeTeamName, awayTeamName) VALUES (901, 9, 'Arsenal', 'Chelsea')"
        )
        rawSqlite.version = 1
        rawSqlite.close()

        val migratedDb = androidx.room.Room.databaseBuilder(app, AdminDatabase::class.java, legacyDbName)
            .addMigrations(*AdminDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val migratedPreds = migratedDb.adminDao().getPredictionsForMatchweek(9).first()
            assertEquals(1, migratedPreds.size)
            assertEquals("LegacyUser", migratedPreds[0].username)
            assertEquals("LegacyUser", migratedPreds[0].baseUsername)
            assertFalse(migratedPreds[0].isPaid)

            val migratedFixtures = migratedDb.adminDao().getFixturesForMatchweekOnce(9)
            assertEquals(1, migratedFixtures.size)
            assertEquals("Arsenal", migratedFixtures[0].homeTeamName)
            assertEquals("Premier League", migratedFixtures[0].league)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }

        // 3. Verify Admin imports legacy FP_MASTER_ACCESS_REPORT (with predictionsJson as JSONArray) & legacy untyped single-user file with mw
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(15)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "21 Nov 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(15).first().size == 1 } }
        val fId = db.adminDao().getFixturesForMatchweek(15).first().first().id

        val masterReportFile = java.io.File(app.cacheDir, "legacy_master_report.fnc")
        masterReportFile.writeText(
            JSONObject().apply {
                put("type", "FP_MASTER_ACCESS_REPORT")
                put("predictions", JSONArray().apply {
                    put(JSONObject().apply {
                        put("username", "MasterUser")
                        put("deviceId", "dev-master")
                        put("matchweek", 15)
                        put("predictionsJson", JSONArray().apply {
                            put(JSONObject().apply {
                                put("fixtureId", fId)
                                put("home", "Arsenal")
                                put("away", "Chelsea")
                                put("homeScore", 2)
                                put("awayScore", 0)
                            })
                        })
                    })
                })
            }.toString()
        )
        viewModel.importPredictionsFromJsonUri(app, android.net.Uri.fromFile(masterReportFile))
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(15).first().any { it.username == "MasterUser" } } }

        val legacySingleFile = java.io.File(app.cacheDir, "legacy_single_user.json")
        legacySingleFile.writeText(
            JSONObject().apply {
                put("u", "OldUser")
                put("d", "dev-old")
                put("mw", 15)
                put("p", JSONArray().apply {
                    put(JSONObject().apply { put("id", fId); put("hs", 1); put("as", 1) })
                })
            }.toString()
        )
        viewModel.importPredictionsFromJsonUri(app, android.net.Uri.fromFile(legacySingleFile))
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(15).first().any { it.username == "OldUser" } } }

        // 4. Verify PERCENT prize mode survives backup & restore and outbound standings export carries legacy-compatible fields
        viewModel.setPrizes("50", "25", "12.5", "7.5", "5", mode = "PERCENT")
        val backupSummary = com.example.footballpredict.admin.archive.PredictionBackupManager.createBackup(app, db.adminDao(), 15)
        assertNotNull(backupSummary)
        viewModel.setPrizes("100", "50", "25", "", "", mode = "NAKFA")
        val restoreRes = com.example.footballpredict.admin.archive.PredictionBackupManager.restoreFromSummary(
            context = app,
            summary = backupSummary!!,
            dao = db.adminDao(),
            currentFixtures = db.adminDao().getFixturesForMatchweekOnce(15)
        )
        assertTrue(restoreRes.success)
        assertEquals("PERCENT", AdminSettings.prizeMode.value)
        assertEquals("12.5", AdminSettings.thirdPrize.value)

        val standingsExport = viewModel.generateGameweekSyncJsonPayload(requirePrizes = true)!!
        assertEquals(15, standingsExport.getInt("matchweek"))
        assertEquals(15, standingsExport.getInt("mw"))
        assertTrue(standingsExport.getBoolean("isAllPicksShare"))
        assertTrue(standingsExport.getBoolean("isStandingsShare"))
        assertTrue(standingsExport.getJSONArray("allPredictions").getJSONObject(0).has("baseUsername"))
    }

    @Test
    fun multiPagePdfExports_adminStandingsAndPredictionsMatrixProduceMultiplePages() {
        // 1. Admin Standings PDF with 45 ranked users -> must contain multiple pages
        val ranked = (1..45).map { idx ->
            idx to LeaderboardRow(
                username = "AdminStandings_$idx",
                deviceId = "dev_$idx",
                points = 90 - idx,
                exact = 10,
                margin = 4,
                outcome = 3,
                predictionRows = emptyList()
            )
        }
        val standingsUri = PdfGenerator.generateStandingsPdf(
            context = app,
            matchweek = 45,
            leaderboard = ranked,
            firstPrize = "500",
            secondPrize = "300",
            thirdPrize = "200"
        )
        assertNotNull(standingsUri)
        val standingsFile = java.io.File(app.cacheDir, "Game_45_Standings.pdf")
        assertTrue(standingsFile.exists())
        val standingsText = standingsFile.readBytes().toString(Charsets.ISO_8859_1)
        val standingsCountMatch = Regex("/Type\\s*/Pages[\\s\\S]{0,400}?/Count\\s+(\\d+)").find(standingsText)
        val standingsPageCount = standingsCountMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        assertTrue("Expected Admin Standings PDF to have >= 2 pages, got $standingsPageCount", standingsPageCount >= 2)

        // 2. Admin Predictions Matrix PDF with 40 users across 5 fixtures -> must contain multiple pages
        val fixtures = (1..5).map { m ->
            mapOf(
                "id" to (4500 + m),
                "homeTeamName" to "TeamA$m",
                "awayTeamName" to "TeamB$m"
            )
        }
        val predsJson = JSONArray().apply {
            for (m in 1..5) {
                put(JSONObject().apply {
                    put("fixtureId", 4500 + m)
                    put("home", "TeamA$m")
                    put("away", "TeamB$m")
                    put("homeScore", 2)
                    put("awayScore", 1)
                })
            }
        }.toString()
        val predictions = (1..40).map { idx ->
            com.example.footballpredict.admin.db.AdminPredictionEntity(
                id = idx,
                deviceId = "dev_m_$idx",
                username = "MatrixUser_$idx",
                baseUsername = "MatrixUser_$idx",
                matchweek = 45,
                predictionsJson = predsJson,
                submittedAtTimestamp = System.currentTimeMillis()
            )
        }
        val matrixUri = PdfGenerator.generatePredictionsMatrixPdf(
            context = app,
            matchweek = 45,
            fixtures = fixtures,
            predictions = predictions,
            results = emptyList(),
            isLocked = false
        )
        assertNotNull(matrixUri)
        val matrixFile = java.io.File(app.cacheDir, "Game_45_Predictions.pdf")
        assertTrue(matrixFile.exists())
        val matrixText = matrixFile.readBytes().toString(Charsets.ISO_8859_1)
        val matrixCountMatch = Regex("/Type\\s*/Pages[\\s\\S]{0,400}?/Count\\s+(\\d+)").find(matrixText)
        val matrixPageCount = matrixCountMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        assertTrue("Expected Admin Predictions Matrix PDF to have >= 2 pages, got $matrixPageCount", matrixPageCount >= 2)
    }

    @Test
    fun adminSuggestFixtures_usesSystemDateNotEnteredGameNumber() = runBlocking {
        val viewModel = AdminViewModel(app)
        val (expectedWeek, expectedFixtures) = com.example.footballpredict.admin.api.PremierLeagueSchedule2026_27
            .getSuggestedFixturesForNextMatchweek(System.currentTimeMillis())

        // Pick a custom game number deliberately different from expectedWeek
        val customGameNumber = if (expectedWeek == 1) 2 else 1
        viewModel.changeActiveGameNumber(customGameNumber, moveCurrentFixtures = false)
        waitUntil { viewModel.selectedMatchweek.value == customGameNumber }

        viewModel.suggestFixturesFromSchedule()
        waitUntil { viewModel.publishedFixtures.value.isNotEmpty() }

        assertEquals(customGameNumber, viewModel.selectedMatchweek.value)
        val suggestedPairs = viewModel.publishedFixtures.value.map {
            (it["homeTeamName"] as String) to (it["awayTeamName"] as String)
        }
        val expectedPairs = expectedFixtures.map { it.homeTeam to it.awayTeam }
        assertEquals(
            "Suggested fixtures must come from system date week #$expectedWeek, not entered game #$customGameNumber",
            expectedPairs,
            suggestedPairs
        )
    }

    @Test
    fun adminAutoDismissSnackbar_andParallelWifiDirectProbing() = runBlocking {
        // 1. Admin auto-dismiss snackbar closes automatically even with actionLabel = "View"
        val hostState = androidx.compose.material3.SnackbarHostState()
        val result = hostState.showAutoDismissSnackbar(
            message = "Admin auto-dismiss check",
            actionLabel = "View",
            timeoutMs = 500L
        )
        assertEquals(androidx.compose.material3.SnackbarResult.Dismissed, result)
        assertNull(hostState.currentSnackbarData)

        // 2. Parallel candidate host probing in Admin WifiDirectTransferHelper
        val token = "admtok88"
        val payload = """{"type":"FP_SUB","u":"FastAdminPeer"}"""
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
        assertTrue("Expected parallel probe to connect rapidly (${elapsedMs}ms)", elapsedMs < 1300L)
    }

    @Test
    fun adminMoneySplitting_exactPercentAndPastFifthTieAndDecimalNakfaFormatting() {
        // 1. Equal-third Nakfa pools [100, 100, 100]: 4-way tie at 1st = exact 25%, 5-way tie = exact 20%, 3-way tie = 33.33%
        val equalThirds = PrizePools.fromStrings("100", "100", "100")
        fun row(name: String, pts: Int) = LeaderboardRow(name, "d_$name", pts, 0, 0, 0, emptyList())

        val tied4 = PrizeCalculator.sortAndRankLeaderboard(listOf(row("A", 12), row("B", 12), row("C", 12), row("D", 12)))
        assertEquals(25.0, PrizeCalculator.computePercentageShares(tied4, equalThirds)[1]!!, 0.001)
        assertEquals(75.0, PrizeCalculator.computePrizeShares(tied4, equalThirds)[1]!!, 0.001)

        val tied5 = PrizeCalculator.sortAndRankLeaderboard(listOf(row("A", 12), row("B", 12), row("C", 12), row("D", 12), row("E", 12)))
        assertEquals(20.0, PrizeCalculator.computePercentageShares(tied5, equalThirds)[1]!!, 0.001)
        assertEquals(60.0, PrizeCalculator.computePrizeShares(tied5, equalThirds)[1]!!, 0.001)

        val tied3 = PrizeCalculator.sortAndRankLeaderboard(listOf(row("A", 12), row("B", 12), row("C", 12)))
        assertEquals(33.33, PrizeCalculator.computePercentageShares(tied3, equalThirds)[1]!!, 0.001)
        assertEquals(100.0, PrizeCalculator.computePrizeShares(tied3, equalThirds)[1]!!, 0.001)

        // 2. 3-way tie at 4th absorbs 4th + 5th (and 6th has 0), splitting (100 + 50) / 3 = 50.00 Nfk each
        val fiveTiers = PrizePools.fromStrings("500", "300", "200", "100", "50")
        val pastFifthRows = PrizeCalculator.sortAndRankLeaderboard(
            listOf(row("R1", 20), row("R2", 18), row("R3", 16), row("R4a", 12), row("R4b", 12), row("R4c", 12), row("R7", 8))
        )
        val pastFifthShares = PrizeCalculator.computePrizeShares(pastFifthRows, fiveTiers)
        assertEquals(500.0, pastFifthShares[1]!!, 0.001)
        assertEquals(300.0, pastFifthShares[2]!!, 0.001)
        assertEquals(200.0, pastFifthShares[3]!!, 0.001)
        assertEquals(50.0, pastFifthShares[4]!!, 0.001)
        assertEquals(0.0, pastFifthShares[7]!!, 0.001)

        // 3. Decimal Nakfa formatting preserves fractional cents without truncating
        assertEquals("1000 Nfk", PrizeCalculator.formatNakfaCompact(1000.0))
        assertEquals("1000.50 Nfk", PrizeCalculator.formatNakfaCompact(1000.5))
        assertEquals("125.75 Nfk", PrizeCalculator.formatNakfaCompact(125.75))
    }

    @Test
    fun adminScrollToTopFab_worksAcrossStandingsPredictAndAllPicksTabs(): Unit = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(45)
        // Seed 8 fixtures so AdminSelfPredictTab scrolls well past 200px, and 18 predictions for Standings & All Picks
        val pairs = listOf(
            "Arsenal" to "Chelsea",
            "Liverpool" to "Everton",
            "Man City" to "Man Utd",
            "Tottenham" to "Newcastle",
            "Aston Villa" to "West Ham",
            "Brighton" to "Fulham",
            "Brentford" to "Wolves",
            "Crystal Palace" to "Bournemouth"
        )
        pairs.forEach { (h, a) ->
            viewModel.addMatchFixture("Premier League", h, a, "28 Nov 2026", "15:00", targetMatchweek = 45)
        }
        waitUntil { viewModel.publishedFixtures.value.size == 8 }
        val fId = viewModel.publishedFixtures.value.first()["id"] as Int

        (1..18).forEach { i ->
            val d = CompletableDeferred<Boolean>()
            viewModel.placeAdminPrediction("AdminUser${i.toString().padStart(2, '0')}", mapOf(fId to (2 to 1))) { ok, _ -> d.complete(ok) }
            waitUntil { d.isCompleted }
        }
        waitUntil { viewModel.allPredictions.value.size == 18 }
        viewModel.clearStatusMessage()

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Admin Standings tab
        composeTestRule.onAllNodesWithText("Standings")[0].performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_standings_scroll_to_top_fab").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_standings_list").performScrollToIndex(14)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_standings_scroll_to_top_fab").assertIsDisplayed().performClick()
        composeTestRule.mainClock.advanceTimeBy(1500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_standings_scroll_to_top_fab").assertDoesNotExist()

        // 2. Admin Predictions (Predict) tab
        composeTestRule.onNodeWithText("Predict").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_predict_scroll_to_top_fab").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_predict_submit_button").performScrollTo()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_predict_scroll_to_top_fab").assertIsDisplayed().performClick()
        composeTestRule.mainClock.advanceTimeBy(1500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_predict_scroll_to_top_fab").assertDoesNotExist()

        // 3. Admin All Picks (Preds) tab
        composeTestRule.onNodeWithText("Preds (18)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_all_picks_scroll_to_top_fab").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_received_preds_list").performScrollToIndex(14)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_all_picks_scroll_to_top_fab").assertIsDisplayed().performClick()
        composeTestRule.mainClock.advanceTimeBy(1500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_all_picks_scroll_to_top_fab").assertDoesNotExist()
    }

    @Test
    fun performanceOptimization_adminIndexesExistAndPredictionJsonCachePreventsReparsing() = runBlocking {
        // 1. Verify all performance indexes exist in AdminDatabase v8
        val indexNames = mutableSetOf<String>()
        db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'index'"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                indexNames.add(cursor.getString(0))
            }
        }
        assertTrue(indexNames.contains("idx_admin_users_registered_at"))
        assertTrue(indexNames.contains("idx_admin_predictions_mw_time"))
        assertTrue(indexNames.contains("idx_admin_predictions_mw_device"))
        assertTrue(indexNames.contains("idx_admin_predictions_mw_base_user"))
        assertTrue(indexNames.contains("idx_admin_predictions_mw_paid"))
        assertTrue(indexNames.contains("idx_admin_match_results_mw"))
        assertTrue(indexNames.contains("idx_admin_fixtures_mw_order"))

        // 2. Verify AdminPredictionJsonCache parses each unique JSON payload only once across scoring/display
        com.example.footballpredict.admin.scoring.AdminPredictionJsonCache.clear()
        val json = """[{"id":501,"h":"Liverpool","a":"Arsenal","hs":2,"as":2}]"""
        val first = com.example.footballpredict.admin.scoring.AdminPredictionJsonCache.parse(json)
        val second = com.example.footballpredict.admin.scoring.AdminPredictionJsonCache.parse(json)
        assertEquals(1, first.size)
        assertEquals(501, first[0].fixtureId)
        assertEquals(2, first[0].homeScore)
        assertEquals(2, first[0].awayScore)
        assertEquals(first, second)
        assertEquals(1L, com.example.footballpredict.admin.scoring.AdminPredictionJsonCache.totalParsesForTesting())

        // Changing JSON automatically parses fresh entry
        val editedJson = """[{"id":501,"h":"Liverpool","a":"Arsenal","hs":1,"as":3}]"""
        val edited = com.example.footballpredict.admin.scoring.AdminPredictionJsonCache.parse(editedJson)
        assertEquals(1, edited[0].homeScore)
        assertEquals(3, edited[0].awayScore)
        assertEquals(2L, com.example.footballpredict.admin.scoring.AdminPredictionJsonCache.totalParsesForTesting())
    }

    @Test
    fun adminMainActivity_handlesOrientationAndScreenSizeConfigChangesWithoutRecreating() {
        val componentName = android.content.ComponentName(app, AdminMainActivity::class.java)
        val activityInfo = app.packageManager.getActivityInfo(componentName, 0)
        val requiredMask = android.content.pm.ActivityInfo.CONFIG_ORIENTATION or
            android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE or
            android.content.pm.ActivityInfo.CONFIG_SCREEN_LAYOUT or
            android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
        assertEquals(requiredMask, activityInfo.configChanges and requiredMask)
    }

    @Test
    fun serieA_all20TeamLogosResolveToValidPngAssetsInAdminApp() {
        val serieATeams = com.example.footballpredict.admin.api.PremierLeagueApiRepository.leagueTeams["Serie A"]
        assertNotNull("Serie A league must exist in Admin app", serieATeams)
        assertEquals(20, serieATeams!!.size)

        serieATeams.forEach { team ->
            val path = com.example.footballpredict.admin.api.PremierLeagueApiRepository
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
    fun adminImport_rejectsPredictionWithSameGameNumberButDifferentMatches() = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(14)
        waitUntil { viewModel.selectedMatchweek.value == 14 }

        viewModel.addMatchFixture("Serie A", "AC Milan", "Inter Milan", "21 Nov 2026", "18:00")
        viewModel.addMatchFixture("Serie A", "Juventus", "Napoli", "21 Nov 2026", "20:45")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweekOnce(14).size == 2 } }
        val fixtures = db.adminDao().getFixturesForMatchweekOnce(14)
        val f1Id = fixtures[0].id
        val f2Id = fixtures[1].id

        // 1. Same Game #14, SAME fixture IDs, but DIFFERENT teams -> MUST BE REJECTED!
        val wrongMatchesPayload = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB")
            put("d", "dev-wrong-matches")
            put("u", "WrongWeekPlayer")
            put("mw", 14)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("id", f1Id); put("h", "Arsenal"); put("a", "Chelsea"); put("hs", 2); put("as", 1) })
                put(JSONObject().apply { put("id", f2Id); put("h", "Liverpool"); put("a", "Everton"); put("hs", 1); put("as", 0) })
            })
        }).toString()

        viewModel.clearStatusMessage()
        viewModel.processScannedQrCode(wrongMatchesPayload)
        waitUntil { viewModel.statusMessage.value?.contains("Matches mismatch", ignoreCase = true) == true }
        assertTrue(
            "Mismatched matches prediction must NOT be inserted",
            db.adminDao().getPredictionsForMatchweek(14).first().isEmpty()
        )

        // 2. Same Game #14 with mismatched fixturesSignature -> MUST BE REJECTED!
        val wrongSigPayload = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB")
            put("d", "dev-wrong-sig")
            put("u", "WrongSigPlayer")
            put("mw", 14)
            put("fSig", "1122334455667788")
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("id", f1Id); put("hs", 1); put("as", 1) })
                put(JSONObject().apply { put("id", f2Id); put("hs", 2); put("as", 0) })
            })
        }).toString()

        viewModel.clearStatusMessage()
        viewModel.processScannedQrCode(wrongSigPayload)
        waitUntil { viewModel.statusMessage.value?.contains("Matches mismatch", ignoreCase = true) == true }
        assertTrue(db.adminDao().getPredictionsForMatchweek(14).first().isEmpty())

        // 3. Same Game #14 with MATCHING Serie A teams & signature -> ACCEPTED!
        val validSig = com.example.footballpredict.admin.util.MatchCompatibilityValidator.computeSignature(
            fixtures.map {
                com.example.footballpredict.admin.util.MatchCompatibilityValidator.FixtureRef(
                    id = it.id,
                    homeTeam = it.homeTeamName,
                    awayTeam = it.awayTeamName
                )
            }
        )
        val validPayload = PayloadSigner.signUserPayload(JSONObject().apply {
            put("t", "FP_SUB")
            put("d", "dev-seriea-ok")
            put("u", "Marco")
            put("mw", 14)
            put("fSig", validSig)
            put("fixturesCount", 2)
            put("p", JSONArray().apply {
                put(JSONObject().apply { put("id", f1Id); put("h", "AC Milan"); put("a", "Inter Milan"); put("hs", 2); put("as", 1) })
                put(JSONObject().apply { put("id", f2Id); put("h", "Juventus"); put("a", "Napoli"); put("hs", 1); put("as", 1) })
            })
        }).toString()

        viewModel.processScannedQrCode(validPayload)
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getPredictionsForMatchweek(14).first().size == 1 } }
        assertEquals("Marco", db.adminDao().getPredictionsForMatchweek(14).first()[0].username)
    }

    @Test
    fun adminUsbTransferHelper_writesStandardizedFilesToUnbeatenTransferFolder() {
        val tempUsb = java.io.File(app.cacheDir, "admin_usb_test_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val payload = PayloadSigner.signAdminPayload(JSONObject().apply {
                put("type", "FP_GAMEWEEK_FIXTURES_EXPORT")
                put("fromAdmin", true)
                put("matchweek", 14)
                put("fixtures", JSONArray())
            })
            val fileName = com.example.footballpredict.admin.util.UsbTransferHelper.buildTransferFileName(
                com.example.footballpredict.admin.util.UsbTransferHelper.ExportKind.MATCHES,
                14
            )
            assertEquals("Unbeaten_Game14_Matches.fnc", fileName)
            val result = com.example.footballpredict.admin.util.UsbTransferHelper.writePayloadToDirectDirectory(
                rootDir = tempUsb,
                fileName = fileName,
                payloadJson = payload
            )
            assertTrue(result.success)
            assertEquals("UnbeatenTransfer/Unbeaten_Game14_Matches.fnc", result.displayPath)
            val writtenFile = java.io.File(tempUsb, "UnbeatenTransfer/$fileName")
            assertTrue(writtenFile.exists())
            val decoded = com.example.footballpredict.admin.util.FncFileCodec.readFncFile(writtenFile)
            assertEquals("FP_GAMEWEEK_FIXTURES_EXPORT", decoded.getString("type"))
            assertEquals(14, decoded.getInt("matchweek"))
        } finally {
            tempUsb.deleteRecursively()
        }
    }

    @Test
    fun fullGameStateBackupAndRestore_restoresLockedStateFixturesResultsPredictionsUsersAndAllFlags() = runBlocking {
        val targetMw = 22
        AdminSettings.setMatchweek(targetMw)
        val dao = db.adminDao()

        val originalFixtures = listOf(
            AdminFixtureEntity(
                id = 2201,
                matchweek = targetMw,
                homeTeamId = 1,
                homeTeamName = "AC Milan",
                homeTeamShort = "ACM",
                awayTeamId = 2,
                awayTeamName = "Inter Milan",
                awayTeamShort = "INT",
                kickoffTimestamp = 1_790_000_000_000L,
                date = "Sat 18 Oct",
                time = "19:45",
                league = "Serie A",
                sortOrder = 0
            ),
            AdminFixtureEntity(
                id = 2202,
                matchweek = targetMw,
                homeTeamId = 3,
                homeTeamName = "Arsenal",
                homeTeamShort = "ARS",
                awayTeamId = 4,
                awayTeamName = "Chelsea",
                awayTeamShort = "CHE",
                kickoffTimestamp = 1_790_003_600_000L,
                date = "Sun 19 Oct",
                time = "16:30",
                league = "Premier League",
                sortOrder = 1
            )
        )
        dao.replaceFixturesForMatchweek(targetMw, originalFixtures)

        val predJson = JSONArray().apply {
            put(JSONObject().apply { put("fixtureId", 2201); put("home", "AC Milan"); put("away", "Inter Milan"); put("homeScore", 2); put("awayScore", 1) })
            put(JSONObject().apply { put("fixtureId", 2202); put("home", "Arsenal"); put("away", "Chelsea"); put("homeScore", 3); put("awayScore", 0) })
        }.toString()
        dao.insertPrediction(
            AdminPredictionEntity(
                deviceId = "dev-full-1",
                username = "Dawit",
                matchweek = targetMw,
                predictionsJson = predJson,
                submittedAtTimestamp = 1_789_900_000_000L,
                baseUsername = "Dawit",
                isDuplicateUsername = false,
                isPaid = true,
                paidAtTimestamp = 1_789_950_000_000L
            )
        )
        dao.insertMatchResults(
            listOf(
                AdminMatchResultEntity(fixtureId = 2201, matchweek = targetMw, homeScore = 2, awayScore = 1, isCanceled = false, isPending = false),
                AdminMatchResultEntity(fixtureId = 2202, matchweek = targetMw, homeScore = 0, awayScore = 0, isCanceled = true, isPending = false)
            )
        )
        dao.insertUser(
            AdminUserEntity(
                deviceId = "dev-full-1",
                username = "Dawit",
                age = 27,
                password = "secret",
                activationKey = AdminUserEntity.generateExpectedKey("dev-full-1"),
                registeredAtTimestamp = 1_789_000_000_000L
            )
        )

        val exactLockedAt = 1_789_999_123_000L
        AdminSettings.setFixturesPosted(true, targetMw)
        AdminSettings.setPrizes("50", "30", "20", "", "", targetMw, mode = "PERCENT")
        AdminSettings.setEntryFee("250", targetMw)
        AdminSettings.lockPermanently(exactLockedAt)
        AdminSettings.markAllPicksShared(exactLockedAt)
        AdminSettings.setStandingsCalculated(true, targetMw)
        AdminSettings.setStandingsPdfSaved(true, targetMw)
        val originalBatchId = AdminSettings.currentBatchId.value

        val backup = com.example.footballpredict.admin.archive.PredictionBackupManager.createBackup(
            context = app,
            dao = dao,
            matchweek = targetMw,
            isAutoBackup = false,
            reasonTag = "full_state_test"
        )
        assertNotNull(backup)
        assertEquals(targetMw, backup!!.matchweek)
        assertEquals(2, backup.fixtureCount)
        assertEquals(1, backup.predictionCount)
        assertEquals(2, backup.resultsCount)
        assertTrue(backup.isLocked)
        assertTrue(backup.isFixturesPosted)
        assertTrue(backup.isAllPicksShared)
        assertTrue(backup.isStandingsCalculated)
        assertTrue(backup.hasPrizes)
        assertEquals("250", backup.entryFee)

        // Mutate EVERY SINGLE aspect of the game state (clear, change fixtures/times, edit results, unlock, switch gameweek)
        dao.deletePredictionsForMatchweek(targetMw)
        dao.deleteMatchResultsForMatchweek(targetMw)
        dao.replaceFixturesForMatchweek(
            targetMw,
            listOf(
                originalFixtures[0].copy(time = "22:00", date = "Mon 20 Oct", sortOrder = 5)
            )
        )
        dao.insertMatchResults(
            listOf(
                AdminMatchResultEntity(fixtureId = 2201, matchweek = targetMw, homeScore = 9, awayScore = 9, isCanceled = false, isPending = false)
            )
        )
        AdminSettings.clearCurrentMatchweekState(targetMw)
        AdminSettings.setPrizes("999", "", "", "", "", targetMw, mode = "NAKFA")
        AdminSettings.setEntryFee("10", targetMw)
        AdminSettings.setMatchweek(29)

        assertFalse(AdminSettings.isMatchweekLockedFor(targetMw))
        assertEquals(29, AdminSettings.selectedMatchweek.value)

        // Restore the backup and assert EVERY piece of state returned identically
        val res = com.example.footballpredict.admin.archive.PredictionBackupManager.restoreFromSummary(
            context = app,
            summary = backup,
            dao = dao,
            currentFixtures = dao.getFixturesForMatchweekOnce(29),
            restoreFixturesIfDifferent = true
        )
        assertTrue(res.success)
        assertEquals(targetMw, res.restoredMatchweek)
        assertEquals(2, res.restoredFixturesCount)
        assertEquals(1, res.restoredPredictionsCount)
        assertEquals(2, res.restoredResultsCount)
        assertTrue(res.restoredIsLocked)

        // Verify AdminSettings state
        assertEquals(targetMw, AdminSettings.selectedMatchweek.value)
        assertTrue(AdminSettings.isMatchweekLocked.value)
        assertEquals(exactLockedAt, AdminSettings.lockedAtTimestamp.value)
        assertEquals(originalBatchId, AdminSettings.currentBatchId.value)
        assertTrue(AdminSettings.isFixturesPosted.value)
        assertTrue(AdminSettings.isAllPicksShared.value)
        assertTrue(AdminSettings.isStandingsCalculated.value)
        assertTrue(AdminSettings.isStandingsPdfSaved.value)
        assertEquals("PERCENT", AdminSettings.prizeMode.value)
        assertEquals("50", AdminSettings.firstPrize.value)
        assertEquals("30", AdminSettings.secondPrize.value)
        assertEquals("20", AdminSettings.thirdPrize.value)
        assertEquals("250", AdminSettings.entryFee.value)

        // Verify Room Fixtures (exact order, times, leagues, dates)
        val restoredFixtures = dao.getFixturesForMatchweekOnce(targetMw)
        assertEquals(2, restoredFixtures.size)
        assertEquals("AC Milan", restoredFixtures[0].homeTeamName)
        assertEquals("19:45", restoredFixtures[0].time)
        assertEquals("Sat 18 Oct", restoredFixtures[0].date)
        assertEquals("Serie A", restoredFixtures[0].league)
        assertEquals("Arsenal", restoredFixtures[1].homeTeamName)
        assertEquals("16:30", restoredFixtures[1].time)

        // Verify Room Predictions (including payment metadata)
        val restoredPreds = dao.getPredictionsForMatchweek(targetMw).first()
        assertEquals(1, restoredPreds.size)
        assertEquals("Dawit", restoredPreds[0].username)
        assertTrue(restoredPreds[0].isPaid)
        assertEquals(1_789_950_000_000L, restoredPreds[0].paidAtTimestamp)

        // Verify Room Results (replaced mutated 9-9 with original 2-1 and canceled match!)
        val restoredResults = dao.getMatchResultsForMatchweek(targetMw).first().associateBy { it.fixtureId }
        assertEquals(2, restoredResults.size)
        assertEquals(2, restoredResults[2201]!!.homeScore)
        assertEquals(1, restoredResults[2201]!!.awayScore)
        assertFalse(restoredResults[2201]!!.isCanceled)
        assertTrue(restoredResults[2202]!!.isCanceled)
    }

    @Test
    fun fullGameStateBackupAndRestore_revertsLockedGameBackToEarlierUnlockedZeroPickSnapshot() = runBlocking {
        val targetMw = 23
        AdminSettings.setMatchweek(targetMw)
        val dao = db.adminDao()

        val initialFixture = AdminFixtureEntity(
            id = 2301,
            matchweek = targetMw,
            homeTeamId = 10,
            homeTeamName = "Juventus",
            homeTeamShort = "JUV",
            awayTeamId = 11,
            awayTeamName = "Napoli",
            awayTeamShort = "NAP",
            kickoffTimestamp = 1_791_000_000_000L,
            date = "Sat 25 Oct",
            time = "18:00",
            league = "Serie A",
            sortOrder = 0
        )
        dao.replaceFixturesForMatchweek(targetMw, listOf(initialFixture))
        AdminSettings.setFixturesPosted(true, targetMw)

        // 1. Back up BEFORE any predictions arrive and WHILE unlocked
        val unlockedBackup = com.example.footballpredict.admin.archive.PredictionBackupManager.createBackup(
            context = app,
            dao = dao,
            matchweek = targetMw,
            isAutoBackup = false,
            reasonTag = "before_picks"
        )
        assertNotNull("Backup should succeed even with 0 predictions when fixtures exist", unlockedBackup)
        assertEquals(1, unlockedBackup!!.fixtureCount)
        assertEquals(0, unlockedBackup.predictionCount)
        assertFalse(unlockedBackup.isLocked)

        // 2. Now lock the game, add a prediction, add a result, and set prizes/fee
        dao.insertPrediction(
            AdminPredictionEntity(
                deviceId = "dev-late",
                username = "Sami",
                matchweek = targetMw,
                predictionsJson = JSONArray().apply {
                    put(JSONObject().apply { put("fixtureId", 2301); put("home", "Juventus"); put("away", "Napoli"); put("homeScore", 1); put("awayScore", 1) })
                }.toString(),
                submittedAtTimestamp = System.currentTimeMillis()
            )
        )
        dao.insertMatchResults(
            listOf(AdminMatchResultEntity(fixtureId = 2301, matchweek = targetMw, homeScore = 2, awayScore = 0, isCanceled = false, isPending = false))
        )
        AdminSettings.setPrizes("500", "200", "", "", "", targetMw, mode = "NAKFA")
        AdminSettings.setEntryFee("100", targetMw)
        AdminSettings.lockPermanently(System.currentTimeMillis())
        AdminSettings.markAllPicksShared()
        assertTrue(AdminSettings.isMatchweekLocked.value)

        // 3. Restore the earlier unlocked snapshot -> game MUST unlock, clear late picks/results/prizes/fee
        val res = com.example.footballpredict.admin.archive.PredictionBackupManager.restoreFromSummary(
            context = app,
            summary = unlockedBackup,
            dao = dao,
            currentFixtures = dao.getFixturesForMatchweekOnce(targetMw),
            restoreFixturesIfDifferent = true
        )
        assertTrue(res.success)
        assertFalse(res.restoredIsLocked)
        assertFalse(AdminSettings.isMatchweekLocked.value)
        assertNull(AdminSettings.lockedAtTimestamp.value)
        assertFalse(AdminSettings.isAllPicksShared.value)
        assertTrue(AdminSettings.isFixturesPosted.value)
        assertEquals("", AdminSettings.firstPrize.value)
        assertEquals("", AdminSettings.entryFee.value)
        assertTrue(dao.getPredictionsForMatchweek(targetMw).first().isEmpty())
        assertTrue(dao.getMatchResultsForMatchweek(targetMw).first().isEmpty())
        assertEquals(1, dao.getFixturesForMatchweekOnce(targetMw).size)
    }

    @Test
    fun compressedClipboardAndQr_roundTripsLargeAllPicksInAdmin(): Unit = runBlocking {
        // 1. Verify Admin FncFileCodec encodes/decodes FNCZ: compressed clipboard strings losslessly
        val largeJson = JSONObject().apply {
            put("type", "FP_ALL_PICKS_EXPORT")
            put("matchweek", 41)
            put("users", JSONArray().apply {
                for (u in 1..80) {
                    put(JSONObject().apply {
                        put("username", "AdminUser_$u")
                        put("deviceId", "dev_admin_$u")
                        put("picks", JSONArray().apply {
                            for (m in 1..10) {
                                put(JSONObject().apply {
                                    put("fixtureId", 4100 + m)
                                    put("home", "HomeTeam$m")
                                    put("away", "AwayTeam$m")
                                    put("homeScore", u % 3)
                                    put("awayScore", m % 2)
                                })
                            }
                        })
                    })
                }
            })
        }.toString()
        val fncz = com.example.footballpredict.admin.util.FncFileCodec.encodeCompressedString(largeJson)
        assertTrue(fncz.startsWith("FNCZ:"))
        assertTrue("Expected > 75% compression on 80-user All Picks JSON", fncz.length < largeJson.length / 4)
        val decodedAdmin = com.example.footballpredict.admin.util.FncFileCodec.decodeFncString(fncz)
        assertEquals("FP_ALL_PICKS_EXPORT", decodedAdmin.getString("type"))
        assertEquals(80, decodedAdmin.getJSONArray("users").length())

        // 2. Verify Admin QrCompressedCodec compresses 10 users x 10 matches into <= 4 crisp frames (<= 420 chars each)
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(41)
        for (m in 1..10) {
            viewModel.addMatchFixture("Premier League", "Home$m", "Away$m", "20 Dec 2026", "15:00")
        }
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(41).first().size == 10 } }
        val fixtures = db.adminDao().getFixturesForMatchweek(41).first()
        for (u in 1..10) {
            val done = CompletableDeferred<Boolean>()
            val scoreMap = fixtures.associate { it.id to ((u + it.id) % 4 to it.id % 3) }
            viewModel.placeAdminPrediction("Player$u", scoreMap) { ok, _ -> done.complete(ok) }
            waitUntil { done.isCompleted }
            assertTrue(done.await())
        }
        val qrFrames = viewModel.generateAllPredictionsAnimatedQrBitmaps()
        assertTrue("Expected <= 4 compressed QR frames for 10 users x 10 matches, got ${qrFrames.size}", qrFrames.size in 1..4)

        val reader = com.google.zxing.qrcode.QRCodeReader()
        val assembler = com.example.footballpredict.admin.util.QrCompressedCodec.FrameAssembler()
        var reassembled: JSONObject? = null
        qrFrames.forEach { bmp ->
            val pixels = IntArray(bmp.width * bmp.height)
            bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            val binary = com.google.zxing.BinaryBitmap(
                com.google.zxing.common.HybridBinarizer(com.google.zxing.RGBLuminanceSource(bmp.width, bmp.height, pixels))
            )
            val text = reader.decode(binary, mapOf(com.google.zxing.DecodeHintType.PURE_BARCODE to true)).text
            assertTrue("Expected crisp <= 420 char frame, got ${text.length}", text.length <= 420)
            val res = assembler.addFrame(JSONObject(text))
            if (res is com.example.footballpredict.admin.util.QrCompressedCodec.AssemblyResult.Complete) {
                reassembled = res.payloadJson
            }
        }
        assertNotNull("Compressed Admin All Picks QR frames must reassemble losslessly", reassembled)
        val parsed = reassembled!!
        assertEquals("FP_ALL_PICKS_EXPORT", parsed.getString("type"))
        assertEquals(10, parsed.getJSONArray("allPredictions").length())
    }

    @Test
    fun adminPrizeCalculation_deductsAdminTakeFrom50NfkTotalCollectedAndExportsFixedPercentages(): Unit = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(42)
        viewModel.addMatchFixture("Premier League", "Arsenal", "Chelsea", "28 Dec 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(42).first().size == 1 } }
        val fId = db.adminDao().getFixturesForMatchweek(42).first().first().id

        // 20 users entered -> 20 × 50 Nfk = 1,000 Nfk total collected
        // First 2 users predict exact 2-1 (tied for 1st), 3rd predicts 1-0 (margin = 2 pts, rank 3), rest 0-2 (0 pts)
        for (i in 1..20) {
            val done = CompletableDeferred<Boolean>()
            val pick = when (i) {
                1, 2 -> 2 to 1
                3 -> 1 to 0
                else -> 0 to 2
            }
            viewModel.placeAdminPrediction("User$i", mapOf(fId to pick)) { ok, _ -> done.complete(ok) }
            waitUntil { done.isCompleted }
            assertTrue(done.await())
        }

        val calcDone = CompletableDeferred<Boolean>()
        viewModel.saveResultsAndCalculateStandings(
            listOf(AdminMatchResultEntity(fixtureId = fId, matchweek = 42, homeScore = 2, awayScore = 1, isPending = false))
        ) { calcDone.complete(true) }
        waitUntil { calcDone.isCompleted }

        // Admin Take = 200 Nfk (20% of 1,000), Player Prizes = 500 / 200 / 100 (800 Nfk net pool)
        viewModel.setPrizes(
            first = "500",
            second = "200",
            third = "100",
            fourth = "",
            fifth = "",
            mode = com.example.footballpredict.admin.scoring.PrizePools.MODE_NAKFA,
            adminTake = "200"
        )

        val pools = viewModel.buildCurrentPrizePools(20)
        assertEquals(1000.0, pools.totalCollected, 0.001)
        assertEquals(200.0, pools.adminTake, 0.001)
        assertEquals(800.0, pools.availableForPlayers(), 0.001)
        // User percentages MUST be calculated against total collected (1,000 Nfk), NOT player sum (800 Nfk)!
        val weights = pools.toPercentageWeights()
        assertEquals(50.0, weights[0], 0.001)
        assertEquals(20.0, weights[1], 0.001)
        assertEquals(10.0, weights[2], 0.001)
        assertEquals(0.0, weights[3], 0.001)
        assertEquals(0.0, weights[4], 0.001)

        // All Picks JSON export must carry 50/20/10 and NEVER expose adminTake or totalCollected
        val allPicksStr = viewModel.generateAllPredictionsExportPayloadJson()
        assertNotNull(allPicksStr)
        val allPicksJson = JSONObject(allPicksStr!!)
        assertFalse("All Picks payload must never expose adminTake", allPicksJson.has("adminTake"))
        assertFalse("All Picks payload must never expose totalCollected", allPicksJson.has("totalCollected"))
        val allPicksPct = allPicksJson.getJSONObject("prizePercent")
        assertEquals(50.0, allPicksPct.getDouble("first"), 0.001)
        assertEquals(20.0, allPicksPct.getDouble("second"), 0.001)
        assertEquals(10.0, allPicksPct.getDouble("third"), 0.001)

        // Standings Sync JSON export must carry 50/20/10, 2-way tie for 1st = (50+20)/2 = 35%, 3rd = 10%, and NO adminTake
        val syncJson = viewModel.generateGameweekSyncJsonPayload(requirePrizes = true)
        assertNotNull(syncJson)
        assertFalse("Standings sync payload must never expose adminTake", syncJson!!.has("adminTake"))
        assertFalse("Standings sync payload must never expose totalCollected", syncJson.has("totalCollected"))
        val syncPct = syncJson.getJSONObject("prizePercent")
        assertEquals(50.0, syncPct.getDouble("first"), 0.001)
        assertEquals(20.0, syncPct.getDouble("second"), 0.001)
        assertEquals(10.0, syncPct.getDouble("third"), 0.001)

        val lb = syncJson.getJSONArray("leaderboard")
        val sharesByName = (0 until lb.length()).associate { idx ->
            val obj = lb.getJSONObject(idx)
            obj.getString("username") to obj.getDouble("prizePercentShare")
        }
        assertEquals(35.0, sharesByName["User1"]!!, 0.001)
        assertEquals(35.0, sharesByName["User2"]!!, 0.001)
        assertEquals(10.0, sharesByName["User3"]!!, 0.001)
        assertEquals(0.0, sharesByName["User4"]!!, 0.001)

        // Verify backup and restore preserves adminTake
        val backupSummary = com.example.footballpredict.admin.archive.PredictionBackupManager.createBackup(
            app, db.adminDao(), 42, isAutoBackup = false, reasonTag = "admin_take_test"
        )
        assertNotNull(backupSummary)
        AdminSettings.clearCurrentMatchweekState(42)
        assertEquals("", AdminSettings.adminTake.value)
        val restoreRes = com.example.footballpredict.admin.archive.PredictionBackupManager.restoreFromSummary(
            app, backupSummary!!, db.adminDao(), db.adminDao().getFixturesForMatchweekOnce(42)
        )
        assertTrue(restoreRes.success)
        assertEquals("200", AdminSettings.adminTake.value)
        assertEquals("500", AdminSettings.firstPrize.value)
    }

    @Test
    fun adminStandingsUi_displaysTotalCollected50NfkAndAdminTakeInput(): Unit = runBlocking {
        val viewModel = AdminViewModel(app)
        viewModel.selectMatchweek(43)
        viewModel.addMatchFixture("Premier League", "Liverpool", "Everton", "29 Dec 2026", "15:00")
        waitUntil { runBlocking(Dispatchers.IO) { db.adminDao().getFixturesForMatchweek(43).first().size == 1 } }
        val fId = db.adminDao().getFixturesForMatchweek(43).first().first().id

        // 10 users entered -> 10 × 50 Nfk = 500 Nfk total collected
        for (i in 1..10) {
            val done = CompletableDeferred<Boolean>()
            viewModel.placeAdminPrediction("Player$i", mapOf(fId to (2 to 0))) { ok, _ -> done.complete(ok) }
            waitUntil { done.isCompleted }
            assertTrue(done.await())
        }

        composeTestRule.setContent {
            MaterialTheme {
                AdminAppContent(
                    viewModel = viewModel,
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("Standings")[0].performClick()
        composeTestRule.waitForIdle()

        // Total Collected summary must show 500 Nfk (10 × 50 Nfk)
        composeTestRule.onNodeWithTag("admin_prize_collected_summary").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("500 Nfk", substring = true)[0].assertIsDisplayed()
        composeTestRule.onNodeWithText("10 × 50 Nfk", substring = true).assertIsDisplayed()

        // Enter Admin Take = 100 Nfk -> Player Pool updates to 400 Nfk, 1st = 250 Nfk (50% of total), 2nd = 150 Nfk (30% of total)
        composeTestRule.onNodeWithTag("admin_prize_take_input").performTextInput("100")
        composeTestRule.onNodeWithTag("admin_prize_1st_input").performTextInput("250")
        composeTestRule.onNodeWithTag("admin_prize_2nd_input").performTextInput("150")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_standings_list").performScrollToIndex(0)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_prize_player_pool_summary").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("400 Nfk", substring = true)[0].assertIsDisplayed()
        composeTestRule.onNodeWithText("Users get 50% of total", substring = true).assertExists()
        composeTestRule.onNodeWithText("Users get 30% of total", substring = true).assertExists()

        composeTestRule.onNodeWithTag("admin_standings_list").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_save_prizes_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("admin_confirm_save_prizes_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals("100", AdminSettings.adminTake.value)
        assertEquals("250", AdminSettings.firstPrize.value)
        assertEquals("150", AdminSettings.secondPrize.value)
    }
}
