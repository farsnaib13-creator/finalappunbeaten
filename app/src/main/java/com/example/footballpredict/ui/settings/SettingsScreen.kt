package com.example.footballpredict.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.footballpredict.R
import com.example.footballpredict.data.settings.AppSettings
import com.example.footballpredict.data.settings.AppStrings
import com.example.footballpredict.ui.theme.AppThemeStyle
import com.example.footballpredict.util.AppUpdateManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val currentThemeMode by AppSettings.themeMode.collectAsState()
    val currentThemeStyleId by AppSettings.themeStyle.collectAsState()
    val currentThemeStyle = remember(currentThemeStyleId) { AppThemeStyle.fromId(currentThemeStyleId) }
    val currentLanguage by AppSettings.language.collectAsState()
    val languages = listOf("English", "Tigrinya", "Arabic")
    val themes = listOf("Dark", "Light", "System")

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val installedAppInfo = remember { AppUpdateManager.getInstalledAppInfo(context) }
    var canInstallUnknownApps by remember {
        mutableStateOf(AppUpdateManager.canRequestPackageInstalls(context))
    }
    var showAppUpdateDialog by rememberSaveable { mutableStateOf(false) }
    var showShareAppUpdateDialog by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstallUnknownApps = AppUpdateManager.canRequestPackageInstalls(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var isThemeExpanded by rememberSaveable { mutableStateOf(false) }
    var isLanguageExpanded by rememberSaveable { mutableStateOf(false) }
    var isRulesExpanded by rememberSaveable { mutableStateOf(false) }

    if (showAppUpdateDialog) {
        UserAppUpdateDialog(onDismiss = { showAppUpdateDialog = false })
    }
    if (showShareAppUpdateDialog) {
        UserShareAppUpdateDialog(onDismiss = { showShareAppUpdateDialog = false })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                    }
                }
                Column {
                    Text(AppStrings.get("settings_title"), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(AppStrings.get("settings_subtitle"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Section 0: Offline App Update Card (Admin Wi-Fi QR + PackageInstaller)
        val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        val readyBadgeColor = if (isDarkSurface) Color(0xFF34D399) else Color(0xFF059669)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_app_update_card"),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.SystemUpdate,
                                    contentDescription = "App Update",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = AppStrings.get("app_update_title"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = AppStrings.format("app_update_current_version", installedAppInfo.versionName, installedAppInfo.versionCode),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("settings_app_version_text")
                            )
                        }
                    }
                    Surface(
                        color = if (canInstallUnknownApps) {
                            readyBadgeColor.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = if (canInstallUnknownApps) AppStrings.get("app_update_ready") else AppStrings.get("app_update_setup_needed"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (canInstallUnknownApps) readyBadgeColor else MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                if (!canInstallUnknownApps) {
                    InstallUnknownAppsPromptCard(
                        onEnableClick = { AppUpdateManager.openInstallUnknownAppsSettings(context) },
                        onRecheckClick = {
                            canInstallUnknownApps = AppUpdateManager.canRequestPackageInstalls(context)
                        },
                        cardTag = "settings_unknown_apps_prompt",
                        buttonTag = "settings_enable_unknown_apps_button"
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showAppUpdateDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_receive_update_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = AppStrings.get("receive_update_btn"),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    OutlinedButton(
                        onClick = { showShareAppUpdateDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_share_app_update_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = AppStrings.format("share_my_app_btn", installedAppInfo.versionName),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        // Section 1: App Theme & Color Palette Selection Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_theme_section"),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { isThemeExpanded = !isThemeExpanded }
                        .testTag("settings_theme_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text(AppStrings.get("app_theme"), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val displayMode = when (currentThemeMode) {
                            "Dark" -> AppStrings.get("dark_mode")
                            "Light" -> AppStrings.get("light_mode")
                            else -> AppStrings.get("system_default")
                        }
                        Text(
                            text = "${currentThemeStyle.displayName} • $displayMode",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = if (isThemeExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                AnimatedVisibility(visible = isThemeExpanded) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        // Dark / Light / System selector row
                        Text(
                            text = AppStrings.get("appearance_mode"),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            themes.forEach { mode ->
                                val isSelected = currentThemeMode == mode
                                val icon = when (mode) {
                                    "Dark" -> Icons.Default.DarkMode
                                    "Light" -> Icons.Default.LightMode
                                    else -> Icons.Default.SettingsBrightness
                                }
                                val label = when (mode) {
                                    "Dark" -> AppStrings.get("mode_dark_short")
                                    "Light" -> AppStrings.get("mode_light_short")
                                    else -> AppStrings.get("mode_system_short")
                                }
                                Surface(
                                    onClick = { AppSettings.setThemeMode(mode) },
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    shape = RoundedCornerShape(12.dp),
                                    border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("theme_mode_$mode")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 6.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(icon, contentDescription = label, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = label,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 12.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        // Color Theme Gallery showing Dark & Light versions side-by-side
                        Text(
                            text = AppStrings.get("color_themes_hint"),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AppThemeStyle.entries.chunked(2).forEach { rowStyles ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    rowStyles.forEach { style ->
                                        ThemeStylePreviewCard(
                                            style = style,
                                            isSelectedStyle = currentThemeStyle == style,
                                            currentThemeMode = currentThemeMode,
                                            onSelectStyleOnly = { AppSettings.setThemeStyle(style.id) },
                                            onSelectDark = {
                                                AppSettings.setThemeStyle(style.id)
                                                AppSettings.setThemeMode("Dark")
                                            },
                                            onSelectLight = {
                                                AppSettings.setThemeStyle(style.id)
                                                AppSettings.setThemeMode("Light")
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (rowStyles.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 2: Language Options Card (English, Tigrinya, Arabic)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { isLanguageExpanded = !isLanguageExpanded }
                        .testTag("settings_language_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text(AppStrings.get("language_pref"), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(currentLanguage, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = if (isLanguageExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                AnimatedVisibility(visible = isLanguageExpanded) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        languages.forEach { lang ->
                            val isSelected = currentLanguage.equals(lang, ignoreCase = true)
                            Surface(
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        AppSettings.setLanguage(lang)
                                        isLanguageExpanded = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val displayName = when(lang) {
                                        "English" -> "🇬🇧 English"
                                        "Tigrinya" -> "🇪🇷 ትግርኛ (Tigrinya)"
                                        "Arabic" -> "🇸🇦 العربية (Arabic)"
                                        else -> lang
                                    }
                                    Text(displayName, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                                    if (isSelected) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 3: Rules & Complete How-It-Works Breakdown
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { isRulesExpanded = !isRulesExpanded }
                        .testTag("settings_rules_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.AutoMirrored.Filled.Help, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text(AppStrings.get("rules_title"), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Icon(
                        imageVector = if (isRulesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                AnimatedVisibility(visible = isRulesExpanded) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        RuleCard(
                            stepNumber = "1",
                            title = AppStrings.get("step1_title"),
                            description = AppStrings.get("step1_desc")
                        )

                        RuleCard(
                            stepNumber = "2",
                            title = AppStrings.get("step2_title"),
                            description = AppStrings.get("step2_desc")
                        )

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(AppStrings.get("scoring_breakdown"), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)

                                ScoreRuleItem(
                                    badgeText = "3 PTS",
                                    badgeColor = Color(0xFF15803D),
                                    textColor = Color.White,
                                    title = AppStrings.get("exact_score_match"),
                                    detail = AppStrings.get("exact_desc")
                                )

                                ScoreRuleItem(
                                    badgeText = "2 PTS",
                                    badgeColor = Color(0xFF7C3AED),
                                    textColor = Color.White,
                                    title = AppStrings.get("margin_match"),
                                    detail = AppStrings.get("margin_desc")
                                )

                                ScoreRuleItem(
                                    badgeText = "1 PT",
                                    badgeColor = Color(0xFFD97706),
                                    textColor = Color.White,
                                    title = AppStrings.get("outcome_match"),
                                    detail = AppStrings.get("outcome_desc")
                                )

                                ScoreRuleItem(
                                    badgeText = "0 PTS",
                                    badgeColor = Color(0xFFE11D48),
                                    textColor = Color.White,
                                    title = AppStrings.get("miss_label"),
                                    detail = AppStrings.get("miss_desc")
                                )
                            }
                        }

                        RuleCard(
                            stepNumber = "3",
                            title = AppStrings.get("step3_title"),
                            description = AppStrings.get("step3_desc")
                        )

                        RuleCard(
                            stepNumber = "4",
                            title = AppStrings.get("guide_wifi_direct_title"),
                            description = AppStrings.get("guide_wifi_direct_desc")
                        )

                        RuleCard(
                            stepNumber = "5",
                            title = AppStrings.get("guide_fulltime_canceled_title"),
                            description = AppStrings.get("guide_fulltime_canceled_desc")
                        )
                    }
                }
            }
        }

        // Developer Branding Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.fn_dev_logo),
                    contentDescription = "FN_coding Logo",
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                )
                Column {
                    Text("FN_coding", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(AppStrings.get("dev_subtitle"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun RuleCard(
    stepNumber: String,
    title: String,
    description: String
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = CircleShape,
                modifier = Modifier.size(24.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(stepNumber, fontWeight = FontWeight.Bold, fontSize = 11.sp, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(description, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 16.sp)
            }
        }
    }
}

@Composable
fun ScoreRuleItem(
    badgeText: String,
    badgeColor: Color,
    textColor: Color = Color.White,
    title: String,
    detail: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            color = badgeColor,
            shape = RoundedCornerShape(6.dp)
        ) {
            Text(
                text = badgeText,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                color = textColor,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Column {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(detail, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ThemeStylePreviewCard(
    style: AppThemeStyle,
    isSelectedStyle: Boolean,
    currentThemeMode: String,
    onSelectStyleOnly: () -> Unit,
    onSelectDark: () -> Unit,
    onSelectLight: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDarkActive = isSelectedStyle && currentThemeMode == "Dark"
    val isLightActive = isSelectedStyle && currentThemeMode == "Light"

    Surface(
        onClick = onSelectStyleOnly,
        shape = RoundedCornerShape(16.dp),
        color = if (isSelectedStyle) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            width = if (isSelectedStyle) 2.dp else 1.dp,
            color = if (isSelectedStyle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier.testTag("theme_style_card_${style.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Theme Title + Active Check
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = style.displayName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = style.tagline,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isSelectedStyle) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier.size(20.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = "Selected theme",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }

            // Side-by-side Dark & Light live previews of this theme
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ThemeVariantMiniTile(
                    label = "Dark",
                    scheme = style.darkScheme,
                    isActiveVariant = isDarkActive,
                    onClick = onSelectDark,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("theme_preview_dark_${style.id}")
                )
                ThemeVariantMiniTile(
                    label = "Light",
                    scheme = style.lightScheme,
                    isActiveVariant = isLightActive,
                    onClick = onSelectLight,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("theme_preview_light_${style.id}")
                )
            }
        }
    }
}

@Composable
private fun ThemeVariantMiniTile(
    label: String,
    scheme: ColorScheme,
    isActiveVariant: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = scheme.background,
        border = BorderStroke(
            width = if (isActiveVariant) 2.dp else 1.dp,
            color = if (isActiveVariant) scheme.primary else scheme.outlineVariant
        ),
        modifier = modifier.heightIn(min = 56.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Mini card surface showing crisp readable text + accent dot
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(scheme.surface)
                    .padding(horizontal = 5.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Aa",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(scheme.primary)
                    )
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(scheme.secondary)
                    )
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(scheme.tertiary)
                    )
                }
            }
            // Mini primary button preview showing high-contrast onPrimary text
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(scheme.primary)
                    .padding(vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimary,
                    maxLines = 1
                )
            }
        }
    }
}
