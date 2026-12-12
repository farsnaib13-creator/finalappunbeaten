package com.example.footballpredict.activator

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview as CameraPreview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private val VaultEmerald = Color(0xFF10B981)
private val VaultCyan = Color(0xFF38BDF8)
private val VaultBgDeep = Color(0xFF050A14)
private val VaultSurface = Color(0xFF0E182B)
private val VaultSurfaceElevated = Color(0xFF16243D)

private val ActivatorDarkScheme = darkColorScheme(
    primary = VaultEmerald,
    onPrimary = Color(0xFF022C1E),
    primaryContainer = Color(0xFF064E3B),
    onPrimaryContainer = Color(0xFFD1FAE5),
    secondary = VaultCyan,
    onSecondary = Color(0xFF082F49),
    background = VaultBgDeep,
    onBackground = Color(0xFFF8FAFC),
    surface = VaultSurface,
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = VaultSurfaceElevated,
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF334155),
    error = Color(0xFFF43F5E)
)

data class IssuedActivationRecord(
    val deviceId: String,
    val activationKey: String,
    val issuedAtText: String,
    val deviceName: String = "Admin Device (${deviceId.takeLast(4).uppercase()})"
)

class ActivatorMainActivity : FragmentActivity() {

    private val isDeviceUnlockedState = mutableStateOf(false)
    private val biometricErrorState = mutableStateOf<String?>(null)
    private val hasDeviceLockState = mutableStateOf(true)

    private val keyguardFallbackLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            isDeviceUnlockedState.value = true
            biometricErrorState.value = null
        } else {
            biometricErrorState.value = "Device unlock cancelled. Tap Unlock to try again."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val secureDevice = keyguard?.isDeviceSecure == true
        hasDeviceLockState.value = secureDevice
        if (!secureDevice) {
            // Device has no PIN/Pattern/Password/Biometric enrolled -> proceed directly to Operator Login
            isDeviceUnlockedState.value = true
        }

        setContent {
            MaterialTheme(colorScheme = ActivatorDarkScheme) {
                ActivatorAppRoot(
                    isDeviceUnlocked = isDeviceUnlockedState.value,
                    hasDeviceLock = hasDeviceLockState.value,
                    biometricError = biometricErrorState.value,
                    onRequestDeviceAuth = { triggerDeviceBiometricOrCredentialPrompt() },
                    onLockVault = {
                        if (hasDeviceLockState.value) {
                            isDeviceUnlockedState.value = false
                            biometricErrorState.value = null
                            triggerDeviceBiometricOrCredentialPrompt()
                        }
                    }
                )
            }
        }

        if (secureDevice && !isDeviceUnlockedState.value) {
            window.decorView.post {
                triggerDeviceBiometricOrCredentialPrompt()
            }
        }
    }

    private fun triggerDeviceBiometricOrCredentialPrompt() {
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard?.isDeviceSecure != true) {
            hasDeviceLockState.value = false
            isDeviceUnlockedState.value = true
            biometricErrorState.value = null
            return
        }
        hasDeviceLockState.value = true

        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val canAuth = runCatching { BiometricManager.from(this).canAuthenticate(authenticators) }
            .getOrDefault(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE)
        if (canAuth == BiometricManager.BIOMETRIC_SUCCESS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val launchBiometric = runCatching {
                val executor = ContextCompat.getMainExecutor(this)
                val prompt = BiometricPrompt(
                    this,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            isDeviceUnlockedState.value = true
                            biometricErrorState.value = null
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            biometricErrorState.value = errString.toString()
                        }

                        override fun onAuthenticationFailed() {
                            biometricErrorState.value = "Biometric not recognized. Try again or use device PIN/password."
                        }
                    }
                )
                val promptInfo = BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Unlock Unbeaten Activator")
                    .setSubtitle("Verify with fingerprint, face, or device PIN/password")
                    .setAllowedAuthenticators(authenticators)
                    .build()
                prompt.authenticate(promptInfo)
            }
            if (launchBiometric.isSuccess) return
        }

        @Suppress("DEPRECATION")
        val intent = runCatching {
            keyguard.createConfirmDeviceCredentialIntent(
                "Unlock Unbeaten Activator",
                "Enter your device PIN, pattern, password, or biometrics"
            )
        }.getOrNull()
        if (intent != null) {
            runCatching {
                keyguardFallbackLauncher.launch(intent)
            }.onFailure {
                isDeviceUnlockedState.value = true
                biometricErrorState.value = null
            }
        } else {
            isDeviceUnlockedState.value = true
            biometricErrorState.value = null
        }
    }
}

private fun Modifier.vaultBackdrop(): Modifier = this.drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF040811), Color(0xFF0A1426), Color(0xFF060C18))
        )
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(VaultEmerald.copy(alpha = 0.16f), Color.Transparent),
            center = Offset(size.width * 0.15f, size.height * 0.12f),
            radius = size.width * 0.72f
        ),
        radius = size.width * 0.72f,
        center = Offset(size.width * 0.15f, size.height * 0.12f)
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(VaultCyan.copy(alpha = 0.12f), Color.Transparent),
            center = Offset(size.width * 0.88f, size.height * 0.78f),
            radius = size.width * 0.70f
        ),
        radius = size.width * 0.70f,
        center = Offset(size.width * 0.88f, size.height * 0.78f)
    )
}

@Composable
fun ActivatorAppRoot(
    isDeviceUnlocked: Boolean,
    hasDeviceLock: Boolean,
    biometricError: String?,
    onRequestDeviceAuth: () -> Unit,
    onLockVault: () -> Unit
) {
    val context = LocalContext.current
    var isOperatorActivated by remember { mutableStateOf(ActivatorAuthManager.isOperatorActivated(context)) }

    val screenStage = when {
        !isOperatorActivated -> "LOGIN"
        !isDeviceUnlocked -> "BIOMETRIC"
        else -> "CONSOLE"
    }

    AnimatedContent(
        targetState = screenStage,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "activator_stage"
    ) { stage ->
        when (stage) {
            "LOGIN" -> {
                ActivatorLoginScreen(
                    onLoginSuccess = {
                        isOperatorActivated = true
                        if (hasDeviceLock && !isDeviceUnlocked) {
                            onRequestDeviceAuth()
                        }
                    }
                )
            }
            "BIOMETRIC" -> {
                ActivatorBiometricGateScreen(
                    errorMessage = biometricError,
                    onUnlockClick = onRequestDeviceAuth,
                    onSignOutClick = {
                        ActivatorAuthManager.signOutOperator(context)
                        isOperatorActivated = false
                    }
                )
            }
            else -> {
                ActivatorScreen(
                    showVaultLockAction = hasDeviceLock,
                    onLockVault = onLockVault,
                    onSignOut = {
                        ActivatorAuthManager.signOutOperator(context)
                        isOperatorActivated = false
                    }
                )
            }
        }
    }
}

@Composable
fun ActivatorLoginScreen(
    onLoginSuccess: () -> Unit
) {
    val context = LocalContext.current
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun attemptLogin() {
        val ok = ActivatorAuthManager.activateOperator(context, username, password)
        if (ok) {
            errorText = null
            onLoginSuccess()
        } else {
            errorText = "Invalid operator username or password. Access denied."
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .vaultBackdrop()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 28.dp)
                .testTag("activator_login_screen"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(VaultEmerald.copy(alpha = 0.25f), VaultCyan.copy(alpha = 0.20f))
                            )
                        )
                        .border(1.5.dp, VaultEmerald.copy(alpha = 0.65f), RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = "Unbeaten Activator Vault",
                        tint = VaultEmerald,
                        modifier = Modifier.size(44.dp)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "UNBEATEN ACTIVATOR",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp,
                        letterSpacing = 1.6.sp,
                        color = Color.White
                    )
                    Text(
                        text = "Master Operator Authentication Required",
                        fontSize = 12.sp,
                        color = VaultCyan
                    )
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = VaultSurface.copy(alpha = 0.92f)),
                    border = BorderStroke(1.dp, VaultEmerald.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "SIGN IN TO ACTIVATE CONSOLE",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = VaultEmerald
                        )

                        OutlinedTextField(
                            value = username,
                            onValueChange = {
                                username = it
                                errorText = null
                            },
                            label = { Text("Operator Username") },
                            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null, tint = VaultCyan) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("activator_login_username")
                        )

                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                errorText = null
                            },
                            label = { Text("Operator Password") },
                            leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = VaultEmerald) },
                            trailingIcon = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (passwordVisible) "Hide Password" else "Show Password"
                                    )
                                }
                            },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { attemptLogin() }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("activator_login_password")
                        )

                        AnimatedVisibility(visible = errorText != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = errorText.orEmpty(),
                                    color = Color(0xFFFDA4AF),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .padding(10.dp)
                                        .testTag("activator_login_error")
                                )
                            }
                        }

                        Button(
                            onClick = { attemptLogin() },
                            enabled = username.isNotBlank() && password.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("activator_login_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = VaultEmerald,
                                contentColor = Color(0xFF022C1E)
                            )
                        ) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Activate & Sign In", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        }
                    }
                }

                Text(
                    text = "Protected by Hardware Biometrics & ECDSA P-256 Root Key",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun ActivatorBiometricGateScreen(
    errorMessage: String?,
    onUnlockClick: () -> Unit,
    onSignOutClick: () -> Unit
) {
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .vaultBackdrop()
                .padding(innerPadding)
                .padding(24.dp)
                .testTag("activator_biometric_gate"),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = VaultSurface.copy(alpha = 0.94f)),
                border = BorderStroke(1.2.dp, VaultCyan.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(VaultCyan.copy(alpha = 0.16f))
                            .border(1.5.dp, VaultCyan.copy(alpha = 0.7f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fingerprint,
                            contentDescription = "Biometric Unlock",
                            tint = VaultCyan,
                            modifier = Modifier.size(44.dp)
                        )
                    }

                    Text(
                        text = "Vault Locked",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp,
                        color = Color.White
                    )

                    Text(
                        text = "Use your device fingerprint, face unlock, PIN, pattern, or password to access Unbeaten Activator.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = errorMessage,
                                color = Color(0xFFFDA4AF),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Button(
                        onClick = onUnlockClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("activator_biometric_unlock_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VaultCyan, contentColor = Color(0xFF042033))
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unlock with Biometrics / PIN", fontWeight = FontWeight.ExtraBold)
                    }

                    TextButton(
                        onClick = onSignOutClick,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Switch Operator Account", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun loadHistory(context: Context): List<IssuedActivationRecord> {
    val prefs = context.getSharedPreferences("activator_history_prefs", Context.MODE_PRIVATE)
    val raw = prefs.getString("issued_records", "") ?: ""
    if (raw.isBlank()) return emptyList()
    return raw.lines().mapNotNull { line ->
        val parts = line.split("|")
        when {
            parts.size >= 4 -> IssuedActivationRecord(
                deviceId = parts[0],
                activationKey = parts[1],
                issuedAtText = parts[2],
                deviceName = parts.drop(3).joinToString("|").ifBlank { "Admin Device (${parts[0].takeLast(4).uppercase()})" }
            )
            parts.size == 3 -> IssuedActivationRecord(
                deviceId = parts[0],
                activationKey = parts[1],
                issuedAtText = parts[2],
                deviceName = "Admin Device (${parts[0].takeLast(4).uppercase()})"
            )
            else -> null
        }
    }
}

private fun persistHistory(context: Context, records: List<IssuedActivationRecord>) {
    val serialized = records.joinToString("\n") { rec ->
        val safeName = rec.deviceName.replace("|", "-").replace("\n", " ").trim()
            .ifBlank { "Admin Device (${rec.deviceId.takeLast(4).uppercase()})" }
        "${rec.deviceId}|${rec.activationKey}|${rec.issuedAtText}|$safeName"
    }
    context.getSharedPreferences("activator_history_prefs", Context.MODE_PRIVATE)
        .edit()
        .putString("issued_records", serialized)
        .apply()
}

private fun saveHistoryRecord(context: Context, record: IssuedActivationRecord): List<IssuedActivationRecord> {
    val existing = loadHistory(context)
        .filterNot { it.deviceId.equals(record.deviceId, ignoreCase = true) }
    val updated = (listOf(record) + existing).take(100)
    persistHistory(context, updated)
    return updated
}

private fun renameHistoryDevice(context: Context, deviceId: String, newName: String): List<IssuedActivationRecord> {
    val clean = newName.replace("|", "-").replace("\n", " ").trim()
    if (clean.isEmpty()) return loadHistory(context)
    val updated = loadHistory(context).map { rec ->
        if (rec.deviceId.equals(deviceId, ignoreCase = true)) rec.copy(deviceName = clean) else rec
    }
    persistHistory(context, updated)
    return updated
}

@Composable
fun ActivatorScreen(
    showVaultLockAction: Boolean = false,
    onLockVault: () -> Unit = {},
    onSignOut: () -> Unit = {}
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(0) } // 0: Provision, 1: Activated Devices
    var serialInput by remember { mutableStateOf("") }
    var deviceNameInput by remember { mutableStateOf("") }
    var isDeviceNameUserEdited by remember { mutableStateOf(false) }
    var generatedKey by remember { mutableStateOf<String?>(null) }
    var generatedPayload by remember { mutableStateOf<String?>(null) }
    var generatedForDeviceName by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showScannerDialog by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var historyRecords by remember { mutableStateOf(loadHistory(context)) }
    var deviceSearchQuery by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<IssuedActivationRecord?>(null) }

    val filteredDevices = remember(historyRecords, deviceSearchQuery) {
        if (deviceSearchQuery.isBlank()) historyRecords
        else historyRecords.filter {
            it.deviceName.contains(deviceSearchQuery, ignoreCase = true) ||
                it.deviceId.contains(deviceSearchQuery, ignoreCase = true)
        }
    }

    fun onSerialInputChanged(newVal: String) {
        serialInput = newVal
        val parsed = ActivatorCrypto.parseRegistrationInfo(newVal)
        val embeddedName = parsed?.deviceName?.trim()?.takeIf { it.isNotEmpty() }
        if (embeddedName != null) {
            deviceNameInput = embeddedName
            isDeviceNameUserEdited = false
        } else if (parsed != null && !isDeviceNameUserEdited) {
            val matchedExisting = historyRecords.firstOrNull {
                it.deviceId.equals(parsed.deviceId, ignoreCase = true)
            }?.deviceName
            deviceNameInput = matchedExisting ?: ""
        } else if (newVal.isBlank() && !isDeviceNameUserEdited) {
            deviceNameInput = ""
        }
    }

    fun issueActivationFor(rawInput: String, overrideName: String? = null, explicitOverride: Boolean = false) {
        val parsed = ActivatorCrypto.parseRegistrationInfo(rawInput)
        if (parsed == null) {
            feedbackMessage = "Scan a valid Admin Registration QR (FP_ADMIN_REG:...) or enter an Admin Serial ID."
            return
        }
        val parsedId = parsed.deviceId
        val existingName = historyRecords.firstOrNull { it.deviceId.equals(parsedId, ignoreCase = true) }?.deviceName
        val userEnteredName = if (explicitOverride || isDeviceNameUserEdited) {
            overrideName?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val resolvedName = (userEnteredName
            ?: parsed.deviceName?.trim()?.takeIf { it.isNotEmpty() }
            ?: overrideName?.trim()?.takeIf { it.isNotEmpty() }
            ?: existingName
            ?: "Admin Device (${parsedId.takeLast(4).uppercase()})")

        serialInput = parsedId
        deviceNameInput = resolvedName
        isDeviceNameUserEdited = false
        val key = ActivatorCrypto.generateActivationKey(parsedId)
        val payload = "${ActivatorCrypto.ACT_PREFIX}$key"
        generatedKey = key
        generatedPayload = payload
        generatedForDeviceName = resolvedName
        qrBitmap = ActivatorCrypto.createQrBitmap(payload, 560, 560)
        val ts = SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault()).format(Date())
        historyRecords = saveHistoryRecord(
            context,
            IssuedActivationRecord(
                deviceId = parsedId,
                activationKey = key,
                issuedAtText = ts,
                deviceName = resolvedName
            )
        )
        selectedTab = 0
        feedbackMessage = "Activation QR ready for '$resolvedName' ($parsedId). Scan this QR in the Admin app."
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .vaultBackdrop()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .testTag("activator_screen"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Glowing Obsidian Header Card
            Surface(
                color = VaultSurface.copy(alpha = 0.94f),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, VaultEmerald.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(VaultEmerald.copy(alpha = 0.25f), VaultCyan.copy(alpha = 0.2f))
                                )
                            )
                            .border(1.dp, VaultEmerald.copy(alpha = 0.6f), RoundedCornerShape(15.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.VerifiedUser,
                            contentDescription = "Unbeaten Admin Activator",
                            tint = VaultEmerald,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Unbeaten Activator",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            color = Color.White
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(VaultEmerald)
                            )
                            Text(
                                text = "Vault Unlocked • ${historyRecords.size} Device(s) Activated",
                                fontSize = 11.sp,
                                color = VaultCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (showVaultLockAction) {
                        IconButton(
                            onClick = onLockVault,
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("activator_lock_vault_button")
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = "Lock Vault", tint = VaultCyan)
                        }
                    }
                    IconButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("activator_signout_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out", tint = Color(0xFFFDA4AF))
                    }
                }
            }

            // Tab Switcher: Provision vs Activated Devices
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(VaultSurface.copy(alpha = 0.85f))
                    .border(1.dp, Color(0xFF23334D), RoundedCornerShape(16.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    onClick = { selectedTab = 0 },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selectedTab == 0) VaultEmerald else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .testTag("activator_tab_provision")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.QrCode2,
                            contentDescription = null,
                            tint = if (selectedTab == 0) Color(0xFF022C1E) else Color(0xFF94A3B8),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Activate Device",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = if (selectedTab == 0) Color(0xFF022C1E) else Color(0xFFCBD5E1)
                        )
                    }
                }

                Surface(
                    onClick = { selectedTab = 1 },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selectedTab == 1) VaultCyan else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .testTag("activator_tab_devices")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Devices,
                            contentDescription = null,
                            tint = if (selectedTab == 1) Color(0xFF042033) else Color(0xFF94A3B8),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Devices (${historyRecords.size})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = if (selectedTab == 1) Color(0xFF042033) else Color(0xFFCBD5E1)
                        )
                    }
                }
            }

            if (selectedTab == 0) {
                // STEP 1 Card: Scan or Enter Serial + Device Name
                Card(
                    colors = CardDefaults.cardColors(containerColor = VaultSurface.copy(alpha = 0.94f)),
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, Color(0xFF23334D)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "STEP 1 • SCAN ADMIN REGISTRATION QR",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            color = VaultCyan
                        )

                        Button(
                            onClick = { showScannerDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("activator_scan_reg_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = VaultEmerald, contentColor = Color(0xFF022C1E))
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scan Admin Registration QR", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        }

                        OutlinedTextField(
                            value = serialInput,
                            onValueChange = { onSerialInputChanged(it) },
                            label = { Text("Admin Device Serial ID (or FP_ADMIN_REG:...)") },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val clipText = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                        if (!clipText.isNullOrBlank()) {
                                            onSerialInputChanged(clipText)
                                            feedbackMessage = "Pasted registration info from clipboard."
                                        }
                                    },
                                    modifier = Modifier.testTag("activator_paste_serial_button")
                                ) {
                                    Icon(
                                        Icons.Default.ContentPaste,
                                        contentDescription = "Paste Serial ID",
                                        tint = VaultCyan
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("activator_serial_input"),
                            shape = RoundedCornerShape(14.dp)
                        )

                        OutlinedTextField(
                            value = deviceNameInput,
                            onValueChange = {
                                deviceNameInput = it
                                isDeviceNameUserEdited = it.isNotBlank()
                            },
                            label = { Text("Device Name (auto-filled from QR/Copy or enter custom)") },
                            supportingText = {
                                if (serialInput.isNotBlank() && deviceNameInput.isBlank()) {
                                    Text(
                                        text = "Tip: Paste from Admin's 'Copy Serial ID & Device Name' to auto-fill, or type a name here.",
                                        fontSize = 11.sp,
                                        color = VaultCyan
                                    )
                                }
                            },
                            leadingIcon = { Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = VaultCyan) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("activator_device_name_input"),
                            shape = RoundedCornerShape(14.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { issueActivationFor(serialInput, deviceNameInput) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("activator_generate_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = VaultCyan, contentColor = Color(0xFF042033))
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Generate QR", fontWeight = FontWeight.ExtraBold)
                            }
                            OutlinedButton(
                                onClick = {
                                    serialInput = ""
                                    deviceNameInput = ""
                                    isDeviceNameUserEdited = false
                                    generatedKey = null
                                    generatedPayload = null
                                    generatedForDeviceName = null
                                    qrBitmap = null
                                    feedbackMessage = null
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("activator_clear_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Clear")
                            }
                        }

                        if (!feedbackMessage.isNullOrBlank()) {
                            Surface(
                                color = VaultSurfaceElevated,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, VaultEmerald.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = feedbackMessage!!,
                                    fontSize = 12.sp,
                                    color = Color(0xFFD1FAE5),
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }

                // STEP 2 Result Card
                if (generatedPayload != null && generatedKey != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = VaultSurface.copy(alpha = 0.96f)),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.5.dp, VaultEmerald.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("activator_result_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "STEP 2 • SCAN THIS QR IN ADMIN APP",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = VaultEmerald
                            )

                            generatedForDeviceName?.let { dName ->
                                Surface(
                                    color = VaultEmerald.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, VaultEmerald.copy(alpha = 0.4f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = VaultEmerald, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = dName,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = Color.White,
                                            modifier = Modifier.testTag("activator_result_device_name")
                                        )
                                    }
                                }
                            }

                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(3.dp, VaultEmerald),
                                modifier = Modifier.size(236.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(12.dp)
                                ) {
                                    qrBitmap?.let { bmp ->
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Admin Activation QR Code",
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .testTag("activator_qr_image")
                                        )
                                    } ?: Text("Unable to render QR", color = Color.Black)
                                }
                            }

                            Surface(
                                color = Color(0xFF070E1B),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFF1F304A)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "ECDSA P-256 ACTIVATION SIGNATURE",
                                        fontSize = 10.sp,
                                        color = VaultCyan,
                                        letterSpacing = 0.7.sp
                                    )
                                    Text(
                                        text = generatedKey!!,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = VaultEmerald,
                                        modifier = Modifier.testTag("activator_generated_key")
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Admin Activation Key", generatedKey))
                                    feedbackMessage = "Copied activation key to clipboard."
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("activator_copy_key_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, VaultEmerald.copy(alpha = 0.6f))
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp), tint = VaultEmerald)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy Activation Key", fontWeight = FontWeight.Bold, color = VaultEmerald)
                            }
                        }
                    }
                }

                // Quick Preview of Activated Device Names right below Step 1/2
                if (historyRecords.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = VaultSurface.copy(alpha = 0.9f)),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, Color(0xFF23334D)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "RECENTLY ACTIVATED DEVICES (${historyRecords.size})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = VaultCyan
                                )
                                TextButton(onClick = { selectedTab = 1 }) {
                                    Text("View All", fontSize = 11.sp, color = VaultEmerald, fontWeight = FontWeight.Bold)
                                }
                            }
                            historyRecords.take(3).forEach { rec ->
                                ActivatedDeviceRowCard(
                                    rec = rec,
                                    onReShowQr = { issueActivationFor(rec.deviceId, rec.deviceName, explicitOverride = true) },
                                    onRenameClick = { renameTarget = rec }
                                )
                            }
                        }
                    }
                }
            } else {
                // TAB 2: Full Activated Devices Directory
                Card(
                    colors = CardDefaults.cardColors(containerColor = VaultSurface.copy(alpha = 0.94f)),
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, VaultCyan.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("activator_devices_panel")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Activated Admin Devices",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 16.sp,
                                    color = Color.White
                                )
                                Text(
                                    text = "${historyRecords.size} total device(s) activated by this vault",
                                    fontSize = 11.sp,
                                    color = VaultCyan
                                )
                            }
                            Surface(
                                color = VaultEmerald.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "${historyRecords.size}",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                    color = VaultEmerald,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = deviceSearchQuery,
                            onValueChange = { deviceSearchQuery = it },
                            placeholder = { Text("Search by device name or serial ID...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = VaultCyan) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("activator_device_search_input")
                        )

                        if (filteredDevices.isEmpty()) {
                            Surface(
                                color = Color(0xFF070E1B),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.Devices, contentDescription = null, tint = Color(0xFF64748B), modifier = Modifier.size(34.dp))
                                    Text(
                                        text = if (historyRecords.isEmpty()) "No devices activated yet." else "No matching devices found.",
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF94A3B8),
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        } else {
                            filteredDevices.forEach { rec ->
                                ActivatedDeviceRowCard(
                                    rec = rec,
                                    onReShowQr = { issueActivationFor(rec.deviceId, rec.deviceName, explicitOverride = true) },
                                    onRenameClick = { renameTarget = rec }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Rename Device Label Dialog
    renameTarget?.let { target ->
        var editLabel by remember(target.deviceId) { mutableStateOf(target.deviceName) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Activated Device", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Serial ID: ${target.deviceId}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = VaultCyan)
                    OutlinedTextField(
                        value = editLabel,
                        onValueChange = { editLabel = it },
                        label = { Text("Device Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        historyRecords = renameHistoryDevice(context, target.deviceId, editLabel)
                        renameTarget = null
                    },
                    enabled = editLabel.isNotBlank()
                ) {
                    Text("Save Name", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showScannerDialog) {
        AlertDialog(
            onDismissRequest = { showScannerDialog = false },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Scan Admin Reg QR", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    IconButton(onClick = { showScannerDialog = false }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close scanner")
                    }
                }
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .background(Color.Black, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    ActivatorQrScannerView { raw ->
                        val parsed = ActivatorCrypto.parseRegistrationInfo(raw)
                        if (parsed != null) {
                            showScannerDialog = false
                            issueActivationFor(raw)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showScannerDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ActivatedDeviceRowCard(
    rec: IssuedActivationRecord,
    onReShowQr: () -> Unit,
    onRenameClick: () -> Unit
) {
    Surface(
        onClick = onReShowQr,
        color = Color(0xFF070E1B),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Color(0xFF1F304A)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag("activator_device_card_${rec.deviceId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(VaultEmerald.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = VaultEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rec.deviceName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "ID: ${rec.deviceId}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = VaultCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Activated: ${rec.issuedAtText}",
                        fontSize = 10.sp,
                        color = Color(0xFF94A3B8)
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onRenameClick,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "Rename Device", tint = VaultCyan, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = onReShowQr,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Default.Key, contentDescription = "Re-show QR", tint = VaultEmerald, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ActivatorQrScannerView(onQrScanned: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> hasPermission = granted }
    )
    LaunchedEffect(Unit) {
        if (!hasPermission) launcher.launch(Manifest.permission.CAMERA)
    }

    if (hasPermission) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    val cameraProvider = future.get()
                    val preview = CameraPreview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val barcodeScanner = BarcodeScanning.getClient()
                    val executor = Executors.newSingleThreadExecutor()
                    val busy = AtomicBoolean(false)
                    @SuppressLint("UnsafeOptInUsageError")
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build().also { a ->
                            a.setAnalyzer(executor) { imageProxy ->
                                val mediaImage = imageProxy.image
                                if (mediaImage != null && busy.compareAndSet(false, true)) {
                                    val img = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                    barcodeScanner.process(img)
                                        .addOnSuccessListener { barcodes ->
                                            barcodes.firstNotNullOfOrNull { it.rawValue }?.let(onQrScanned)
                                        }
                                        .addOnCompleteListener {
                                            busy.set(false)
                                            imageProxy.close()
                                        }
                                } else {
                                    imageProxy.close()
                                }
                            }
                        }
                    try {
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                    } catch (_: Exception) {
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
            modifier = Modifier.fillMaxSize()
        )
    } else {
        Text(
            text = "Camera permission is required to scan the Admin Registration QR.",
            color = Color.White,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(16.dp)
        )
    }
}
