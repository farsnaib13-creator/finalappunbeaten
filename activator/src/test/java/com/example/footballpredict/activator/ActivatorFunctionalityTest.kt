package com.example.footballpredict.activator

import android.app.Application
import android.content.Context
import android.util.Base64
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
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
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ActivatorFunctionalityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    companion object {
        private const val ADMIN_PUBLIC_KEY_B64 =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEA8Er3MQP2sNfSo/Jao07WuG+OdUO3Y6C1jxssGk5ccFjYnqnR0p9vPToxX+B90BzO5Sx9yTTZpEWk5mwNfdnBQ=="
    }

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("activator_history_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("activator_auth_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun p1363ToDer(p1363: ByteArray): ByteArray {
        fun intBytes(slice: ByteArray): ByteArray {
            var i = 0
            while (i < slice.size - 1 && slice[i] == 0.toByte()) i++
            val trimmed = slice.copyOfRange(i, slice.size)
            return if ((trimmed[0].toInt() and 0x80) != 0) byteArrayOf(0x00) + trimmed else trimmed
        }
        val r = intBytes(p1363.copyOfRange(0, 32))
        val s = intBytes(p1363.copyOfRange(32, 64))
        val out = ByteArrayOutputStream()
        out.write(0x30)
        out.write(2 + r.size + 2 + s.size)
        out.write(0x02); out.write(r.size); out.write(r)
        out.write(0x02); out.write(s.size); out.write(s)
        return out.toByteArray()
    }

    @Test
    fun cryptoHandshake_signsWithEcdsaP256AndVerifiesWithAdminPublicKey() {
        assertNull(ActivatorCrypto.parseRegistrationPayload(""))
        assertNull(ActivatorCrypto.parseRegistrationPayload("FP_ADMIN_ACT:ALREADYACT"))
        assertEquals("ADMIN_DEV_ABC123", ActivatorCrypto.parseRegistrationPayload("FP_ADMIN_REG:ADMIN_DEV_ABC123"))
        assertEquals("RAW_ID_99", ActivatorCrypto.parseRegistrationPayload("RAW_ID_99"))

        val parsedWithName = ActivatorCrypto.parseRegistrationInfo("FP_ADMIN_REG:ADMIN_DEV_77|Samsung Galaxy S24")
        assertNotNull(parsedWithName)
        assertEquals("ADMIN_DEV_77", parsedWithName!!.deviceId)
        assertEquals("Samsung Galaxy S24", parsedWithName.deviceName)

        val deviceId = "ADMIN_DEVICE_42"
        val generatedKey = ActivatorCrypto.generateActivationKey(deviceId)
        val rawSig = Base64.decode(generatedKey, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        assertEquals(64, rawSig.size)

        val pubKey = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(Base64.decode(ADMIN_PUBLIC_KEY_B64, Base64.DEFAULT)))
        val verifier = Signature.getInstance("SHA256withECDSA").apply {
            initVerify(pubKey)
            update("ADMIN_ACTIVATE:$deviceId".toByteArray(Charsets.UTF_8))
        }
        assertTrue(verifier.verify(p1363ToDer(rawSig)))

        val wrongDeviceVerifier = Signature.getInstance("SHA256withECDSA").apply {
            initVerify(pubKey)
            update("ADMIN_ACTIVATE:OTHER_DEVICE".toByteArray(Charsets.UTF_8))
        }
        assertFalse(wrongDeviceVerifier.verify(p1363ToDer(rawSig)))

        val qrPayload = ActivatorCrypto.buildActivationQrPayload(deviceId)
        assertTrue(qrPayload.startsWith("FP_ADMIN_ACT:"))
        val qrSigBytes = Base64.decode(qrPayload.substringAfter("FP_ADMIN_ACT:"), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        assertEquals(64, qrSigBytes.size)
        val qrVerifier = Signature.getInstance("SHA256withECDSA").apply {
            initVerify(pubKey)
            update("ADMIN_ACTIVATE:$deviceId".toByteArray(Charsets.UTF_8))
        }
        assertTrue(qrVerifier.verify(p1363ToDer(qrSigBytes)))
        assertNotNull(ActivatorCrypto.createQrBitmap(qrPayload))
    }

    @Test
    fun activatorUi_generatesActivationQrAndPersistsHistoryWithDeviceName() {
        val deviceId = "PIXEL_ADMIN_007"
        val deviceName = "Google Pixel 9 Pro"

        composeTestRule.setContent {
            MaterialTheme {
                ActivatorScreen()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("activator_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("activator_serial_input").performScrollTo().performTextInput("FP_ADMIN_REG:$deviceId|$deviceName")
        composeTestRule.onNodeWithTag("activator_generate_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("activator_result_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("activator_qr_image").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("activator_generated_key").performScrollTo().assertIsDisplayed()

        val historyRaw = app.getSharedPreferences("activator_history_prefs", Context.MODE_PRIVATE)
            .getString("issued_records", "") ?: ""
        assertTrue(historyRaw.contains(deviceId))
        assertTrue(historyRaw.contains(deviceName))
        val savedSig = historyRaw.lines().first().split("|")[1]
        composeTestRule.onNodeWithTag("activator_generated_key").performScrollTo().assertTextEquals(savedSig)

        val pubKey = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(Base64.decode(ADMIN_PUBLIC_KEY_B64, Base64.DEFAULT)))
        val rawSig = Base64.decode(savedSig, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        assertEquals(64, rawSig.size)
        val verifier = Signature.getInstance("SHA256withECDSA").apply {
            initVerify(pubKey)
            update("ADMIN_ACTIVATE:$deviceId".toByteArray(Charsets.UTF_8))
        }
        assertTrue(verifier.verify(p1363ToDer(rawSig)))

        // Switch to Devices tab and verify activated device card displays device name
        composeTestRule.onNodeWithTag("activator_tab_devices").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("activator_devices_panel").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("activator_device_card_$deviceId").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun activatorAuth_requiresExactLoginCredentialsAndShowsBiometricGate() {
        assertFalse(ActivatorAuthManager.isOperatorActivated(app))
        assertFalse(ActivatorAuthManager.activateOperator(app, "wrong", "pass"))
        assertFalse(ActivatorAuthManager.activateOperator(app, "farsnaib", "flamboyant13"))
        assertFalse(ActivatorAuthManager.activateOperator(app, "FarsNaib", "Flamboyant13"))
        assertFalse(ActivatorAuthManager.isOperatorActivated(app))

        val deviceUnlocked = androidx.compose.runtime.mutableStateOf(false)

        composeTestRule.setContent {
            MaterialTheme {
                ActivatorAppRoot(
                    isDeviceUnlocked = deviceUnlocked.value,
                    hasDeviceLock = true,
                    biometricError = null,
                    onRequestDeviceAuth = {},
                    onLockVault = { deviceUnlocked.value = false }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Step 1: Login screen shown first
        composeTestRule.onNodeWithTag("activator_login_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("activator_login_username").performScrollTo().performTextInput("WrongUser")
        composeTestRule.onNodeWithTag("activator_login_password").performScrollTo().performTextInput("wrongpass")
        composeTestRule.onNodeWithTag("activator_login_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("activator_login_error").performScrollTo().assertIsDisplayed()
        assertFalse(ActivatorAuthManager.isOperatorActivated(app))

        // Verify exact credentials: FarsNaib / flamboyant13
        assertTrue(ActivatorAuthManager.activateOperator(app, "FarsNaib", "flamboyant13"))
        assertTrue(ActivatorAuthManager.isOperatorActivated(app))

        // Sign out clears operator activation cleanly
        ActivatorAuthManager.signOutOperator(app)
        assertFalse(ActivatorAuthManager.isOperatorActivated(app))
        assertTrue(ActivatorAuthManager.activateOperator(app, "FarsNaib", "flamboyant13"))
        assertTrue(ActivatorAuthManager.isOperatorActivated(app))
    }

    @Test
    fun activatorAppRoot_transitionsFromBiometricGateToConsoleOnUnlock() {
        assertTrue(ActivatorAuthManager.activateOperator(app, "FarsNaib", "flamboyant13"))
        val unlocked = androidx.compose.runtime.mutableStateOf(false)
        var promptTriggered = false

        composeTestRule.setContent {
            MaterialTheme {
                ActivatorAppRoot(
                    isDeviceUnlocked = unlocked.value,
                    hasDeviceLock = true,
                    biometricError = null,
                    onRequestDeviceAuth = { promptTriggered = true },
                    onLockVault = { unlocked.value = false }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Biometric gate is shown when operator is logged in but device is locked
        composeTestRule.onNodeWithTag("activator_biometric_gate").assertIsDisplayed()
        composeTestRule.onNodeWithTag("activator_biometric_unlock_button").performClick()
        assertTrue(promptTriggered)

        // Simulate successful device biometric/PIN unlock -> shows Activator console
        unlocked.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("activator_screen").assertIsDisplayed()
    }

    @Test
    fun activatorCryptoAndUi_autoFillsDeviceNameOnPasteAndManualEntryWithoutStaleLeak() {
        // Multi-line labeled text copied from screen
        val parsedLabeled = ActivatorCrypto.parseRegistrationInfo("Device: Samsung Galaxy A54\nSerial ID: ABC998877")
        assertNotNull(parsedLabeled)
        assertEquals("ABC998877", parsedLabeled!!.deviceId)
        assertEquals("Samsung Galaxy A54", parsedLabeled.deviceName)

        // Embedded token inside WhatsApp message
        val parsedMsg = ActivatorCrypto.parseRegistrationInfo("Please activate me:\nFP_ADMIN_REG:DEV5544|Xiaomi Redmi 13")
        assertNotNull(parsedMsg)
        assertEquals("DEV5544", parsedMsg!!.deviceId)
        assertEquals("Xiaomi Redmi 13", parsedMsg.deviceName)

        // UI paste button auto-fills BOTH Serial ID and Device Name
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(
            android.content.ClipData.newPlainText("Reg", "FP_ADMIN_REG:DEV_ONE_11|OnePlus 12")
        )

        composeTestRule.setContent {
            MaterialTheme {
                ActivatorScreen()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("activator_paste_serial_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("activator_device_name_input").performScrollTo().assertTextContains("OnePlus 12")

        composeTestRule.onNodeWithTag("activator_generate_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("activator_result_device_name").performScrollTo().assertTextEquals("OnePlus 12")

        // Paste a SECOND device without pressing Clear -> must update Device Name to the new device (not keep OnePlus 12!)
        clipboard.setPrimaryClip(
            android.content.ClipData.newPlainText("Reg2", "FP_ADMIN_REG:DEV_TWO_22|Samsung S24 Ultra")
        )
        composeTestRule.onNodeWithTag("activator_paste_serial_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("activator_device_name_input").performScrollTo().assertTextContains("Samsung S24 Ultra")

        composeTestRule.onNodeWithTag("activator_generate_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("activator_result_device_name").performScrollTo().assertTextEquals("Samsung S24 Ultra")
    }
}

