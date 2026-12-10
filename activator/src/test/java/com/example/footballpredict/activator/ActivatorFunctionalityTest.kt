package com.example.footballpredict.activator

import android.app.Application
import android.content.Context
import android.util.Base64
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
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
    fun activatorUi_generatesActivationQrAndPersistsHistory() {
        val deviceId = "PIXEL_ADMIN_007"

        composeTestRule.setContent {
            MaterialTheme {
                ActivatorScreen()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("activator_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("activator_serial_input").performTextInput("FP_ADMIN_REG:$deviceId")
        composeTestRule.onNodeWithTag("activator_generate_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("activator_result_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("activator_qr_image").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("activator_generated_key").performScrollTo().assertIsDisplayed()

        val historyRaw = app.getSharedPreferences("activator_history_prefs", Context.MODE_PRIVATE)
            .getString("issued_records", "") ?: ""
        assertTrue(historyRaw.contains(deviceId))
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
    }
}
