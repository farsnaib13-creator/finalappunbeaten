package com.example.footballpredict.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class AppThemeStyle(
    val id: String,
    val displayName: String,
    val tagline: String,
    val darkScheme: ColorScheme,
    val lightScheme: ColorScheme
) {
    CLASSIC(
        id = "Classic",
        displayName = "Cobalt Ink",
        tagline = "Clean Alabaster, Slate & Electric Cobalt",
        darkScheme = darkColorScheme(
            primary = Color(0xFF60A5FA),
            onPrimary = Color(0xFF0A192F),
            primaryContainer = Color(0xFF172B4D),
            onPrimaryContainer = Color(0xFFDBEAFE),
            secondary = Color(0xFF38BDF8),
            onSecondary = Color(0xFF082032),
            secondaryContainer = Color(0xFF162C42),
            onSecondaryContainer = Color(0xFFE0F2FE),
            tertiary = Color(0xFF818CF8),
            onTertiary = Color(0xFF14164A),
            tertiaryContainer = Color(0xFF232659),
            onTertiaryContainer = Color(0xFFE0E7FF),
            background = DarkBackground,
            onBackground = DarkOnSurface,
            surface = DarkSurface,
            onSurface = DarkOnSurface,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = DarkOnSurfaceVariant,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = SemanticErrorDark,
            onError = Color(0xFF3F0B0B),
            errorContainer = SemanticErrorContainerDark,
            onErrorContainer = SemanticOnErrorContainerDark
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFF2563EB),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFEFF6FF),
            onPrimaryContainer = Color(0xFF1E3A8A),
            secondary = Color(0xFF0369A1),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFF0F9FF),
            onSecondaryContainer = Color(0xFF0C4A6E),
            tertiary = Color(0xFF4F46E5),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFEEF2FF),
            onTertiaryContainer = Color(0xFF312E81),
            background = LightBackground,
            onBackground = LightOnSurface,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightOnSurfaceVariant,
            outline = LightOutline,
            outlineVariant = LightOutlineVariant,
            error = SemanticErrorLight,
            onError = Color.White,
            errorContainer = SemanticErrorContainerLight,
            onErrorContainer = SemanticOnErrorContainerLight
        )
    ),
    PITCH_EMERALD(
        id = "PitchEmerald",
        displayName = "Pitch Emerald",
        tagline = "Crisp Neutral Canvas & Matchday Emerald",
        darkScheme = darkColorScheme(
            primary = Color(0xFF34D399),
            onPrimary = Color(0xFF04261B),
            primaryContainer = Color(0xFF11382B),
            onPrimaryContainer = Color(0xFFD1FAE5),
            secondary = Color(0xFF2DD4BF),
            onSecondary = Color(0xFF062623),
            secondaryContainer = Color(0xFF123633),
            onSecondaryContainer = Color(0xFFCCFBF1),
            tertiary = Color(0xFF60A5FA),
            onTertiary = Color(0xFF0A192F),
            tertiaryContainer = Color(0xFF172B4D),
            onTertiaryContainer = Color(0xFFDBEAFE),
            background = DarkBackground,
            onBackground = DarkOnSurface,
            surface = DarkSurface,
            onSurface = DarkOnSurface,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = DarkOnSurfaceVariant,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = SemanticErrorDark,
            onError = Color(0xFF3F0B0B),
            errorContainer = SemanticErrorContainerDark,
            onErrorContainer = SemanticOnErrorContainerDark
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFF047857),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFECFDF5),
            onPrimaryContainer = Color(0xFF064E3B),
            secondary = Color(0xFF0F766E),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFF0FDFA),
            onSecondaryContainer = Color(0xFF134E4A),
            tertiary = Color(0xFF2563EB),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFEFF6FF),
            onTertiaryContainer = Color(0xFF1E3A8A),
            background = LightBackground,
            onBackground = LightOnSurface,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightOnSurfaceVariant,
            outline = LightOutline,
            outlineVariant = LightOutlineVariant,
            error = SemanticErrorLight,
            onError = Color.White,
            errorContainer = SemanticErrorContainerLight,
            onErrorContainer = SemanticOnErrorContainerLight
        )
    ),
    CHAMPIONS_GOLD(
        id = "ChampionsGold",
        displayName = "Champagne Gold",
        tagline = "Editorial Neutral & Refined Gold",
        darkScheme = darkColorScheme(
            primary = Color(0xFFFBBF24),
            onPrimary = Color(0xFF271803),
            primaryContainer = Color(0xFF3D2B0D),
            onPrimaryContainer = Color(0xFFFEF3C7),
            secondary = Color(0xFFF59E0B),
            onSecondary = Color(0xFF271603),
            secondaryContainer = Color(0xFF38260E),
            onSecondaryContainer = Color(0xFFFDE68A),
            tertiary = Color(0xFF60A5FA),
            onTertiary = Color(0xFF0A192F),
            tertiaryContainer = Color(0xFF172B4D),
            onTertiaryContainer = Color(0xFFDBEAFE),
            background = DarkBackground,
            onBackground = DarkOnSurface,
            surface = DarkSurface,
            onSurface = DarkOnSurface,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = DarkOnSurfaceVariant,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = SemanticErrorDark,
            onError = Color(0xFF3F0B0B),
            errorContainer = SemanticErrorContainerDark,
            onErrorContainer = SemanticOnErrorContainerDark
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFFB45309),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFFFFBEB),
            onPrimaryContainer = Color(0xFF78350F),
            secondary = Color(0xFF92400E),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFFEF3C7),
            onSecondaryContainer = Color(0xFF78350F),
            tertiary = Color(0xFF2563EB),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFEFF6FF),
            onTertiaryContainer = Color(0xFF1E3A8A),
            background = LightBackground,
            onBackground = LightOnSurface,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightOnSurfaceVariant,
            outline = LightOutline,
            outlineVariant = LightOutlineVariant,
            error = SemanticErrorLight,
            onError = Color.White,
            errorContainer = SemanticErrorContainerLight,
            onErrorContainer = SemanticOnErrorContainerLight
        )
    ),
    DERBY_CRIMSON(
        id = "DerbyCrimson",
        displayName = "Crimson Studio",
        tagline = "Minimal Slate & Editorial Crimson",
        darkScheme = darkColorScheme(
            primary = Color(0xFFFB7185),
            onPrimary = Color(0xFF330812),
            primaryContainer = Color(0xFF471522),
            onPrimaryContainer = Color(0xFFFFE4E6),
            secondary = Color(0xFFF472B6),
            onSecondary = Color(0xFF330A20),
            secondaryContainer = Color(0xFF42162F),
            onSecondaryContainer = Color(0xFFFCE7F3),
            tertiary = Color(0xFF60A5FA),
            onTertiary = Color(0xFF0A192F),
            tertiaryContainer = Color(0xFF172B4D),
            onTertiaryContainer = Color(0xFFDBEAFE),
            background = DarkBackground,
            onBackground = DarkOnSurface,
            surface = DarkSurface,
            onSurface = DarkOnSurface,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = DarkOnSurfaceVariant,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = SemanticErrorDark,
            onError = Color(0xFF3F0B0B),
            errorContainer = SemanticErrorContainerDark,
            onErrorContainer = SemanticOnErrorContainerDark
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFFBE123C),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFFFF1F2),
            onPrimaryContainer = Color(0xFF881337),
            secondary = Color(0xFFBE185D),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFFDF2F8),
            onSecondaryContainer = Color(0xFF831843),
            tertiary = Color(0xFF2563EB),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFEFF6FF),
            onTertiaryContainer = Color(0xFF1E3A8A),
            background = LightBackground,
            onBackground = LightOnSurface,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightOnSurfaceVariant,
            outline = LightOutline,
            outlineVariant = LightOutlineVariant,
            error = SemanticErrorLight,
            onError = Color.White,
            errorContainer = SemanticErrorContainerLight,
            onErrorContainer = SemanticOnErrorContainerLight
        )
    ),
    NEON_FLOODLIGHT(
        id = "NeonFloodlight",
        displayName = "Nordic Teal",
        tagline = "Clean Snow & Coastal Teal",
        darkScheme = darkColorScheme(
            primary = Color(0xFF2DD4BF),
            onPrimary = Color(0xFF042623),
            primaryContainer = Color(0xFF103836),
            onPrimaryContainer = Color(0xFFCCFBF1),
            secondary = Color(0xFF38BDF8),
            onSecondary = Color(0xFF072130),
            secondaryContainer = Color(0xFF133346),
            onSecondaryContainer = Color(0xFFE0F2FE),
            tertiary = Color(0xFF818CF8),
            onTertiary = Color(0xFF14164A),
            tertiaryContainer = Color(0xFF232659),
            onTertiaryContainer = Color(0xFFE0E7FF),
            background = DarkBackground,
            onBackground = DarkOnSurface,
            surface = DarkSurface,
            onSurface = DarkOnSurface,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = DarkOnSurfaceVariant,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = SemanticErrorDark,
            onError = Color(0xFF3F0B0B),
            errorContainer = SemanticErrorContainerDark,
            onErrorContainer = SemanticOnErrorContainerDark
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFF0F766E),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFF0FDFA),
            onPrimaryContainer = Color(0xFF134E4A),
            secondary = Color(0xFF0369A1),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFF0F9FF),
            onSecondaryContainer = Color(0xFF0C4A6E),
            tertiary = Color(0xFF4F46E5),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFEEF2FF),
            onTertiaryContainer = Color(0xFF312E81),
            background = LightBackground,
            onBackground = LightOnSurface,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightOnSurfaceVariant,
            outline = LightOutline,
            outlineVariant = LightOutlineVariant,
            error = SemanticErrorLight,
            onError = Color.White,
            errorContainer = SemanticErrorContainerLight,
            onErrorContainer = SemanticOnErrorContainerLight
        )
    ),
    ROYAL_PREMIER(
        id = "RoyalPremier",
        displayName = "Indigo Velvet",
        tagline = "Sleek Monochrome & Modern Indigo",
        darkScheme = darkColorScheme(
            primary = Color(0xFF818CF8),
            onPrimary = Color(0xFF131445),
            primaryContainer = Color(0xFF23255C),
            onPrimaryContainer = Color(0xFFE0E7FF),
            secondary = Color(0xFFA78BFA),
            onSecondary = Color(0xFF1E1042),
            secondaryContainer = Color(0xFF2E1E59),
            onSecondaryContainer = Color(0xFFEDE9FE),
            tertiary = Color(0xFF38BDF8),
            onTertiary = Color(0xFF072130),
            tertiaryContainer = Color(0xFF133346),
            onTertiaryContainer = Color(0xFFE0F2FE),
            background = DarkBackground,
            onBackground = DarkOnSurface,
            surface = DarkSurface,
            onSurface = DarkOnSurface,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = DarkOnSurfaceVariant,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = SemanticErrorDark,
            onError = Color(0xFF3F0B0B),
            errorContainer = SemanticErrorContainerDark,
            onErrorContainer = SemanticOnErrorContainerDark
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFF4F46E5),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFEEF2FF),
            onPrimaryContainer = Color(0xFF312E81),
            secondary = Color(0xFF7C3AED),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFF5F3FF),
            onSecondaryContainer = Color(0xFF4C1D95),
            tertiary = Color(0xFF0284C7),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFF0F9FF),
            onTertiaryContainer = Color(0xFF0C4A6E),
            background = LightBackground,
            onBackground = LightOnSurface,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightOnSurfaceVariant,
            outline = LightOutline,
            outlineVariant = LightOutlineVariant,
            error = SemanticErrorLight,
            onError = Color.White,
            errorContainer = SemanticErrorContainerLight,
            onErrorContainer = SemanticOnErrorContainerLight
        )
    );

    companion object {
        fun fromId(id: String?): AppThemeStyle {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: CLASSIC
        }
    }
}

@Composable
fun FootballPredictTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themeStyleId: String = AppThemeStyle.CLASSIC.id,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val selectedStyle = AppThemeStyle.fromId(themeStyleId)
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> selectedStyle.darkScheme
        else -> selectedStyle.lightScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
