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
        displayName = "Sky Breeze",
        tagline = "Fresh Sky Blue & Crisp Cloud",
        darkScheme = darkColorScheme(
            primary = Color(0xFF7AB3FF),
            onPrimary = Color(0xFF0B2040),
            primaryContainer = Color(0xFF1E3A6E),
            onPrimaryContainer = Color(0xFFE3EEFF),
            secondary = Color(0xFF6CC4F0),
            onSecondary = Color(0xFF082436),
            secondaryContainer = Color(0xFF173B54),
            onSecondaryContainer = Color(0xFFE0F4FF),
            tertiary = Color(0xFF9DA8FF),
            onTertiary = Color(0xFF14194A),
            tertiaryContainer = Color(0xFF2A2F63),
            onTertiaryContainer = Color(0xFFEAECFF),
            background = Color(0xFF0F1624),
            onBackground = Color(0xFFF1F5FC),
            surface = Color(0xFF182235),
            onSurface = Color(0xFFF1F5FC),
            surfaceVariant = Color(0xFF23324D),
            onSurfaceVariant = Color(0xFFB8C7DE),
            outline = Color(0xFF53698A),
            outlineVariant = Color(0xFF324361),
            error = Color(0xFFF28B82),
            onError = Color(0xFF3E0E0B),
            errorContainer = Color(0xFF69201B),
            onErrorContainer = Color(0xFFFFE5E3)
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFF2563EB),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFDBEAFE),
            onPrimaryContainer = Color(0xFF17367A),
            secondary = Color(0xFF1D70B8),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFE0F2FE),
            onSecondaryContainer = Color(0xFF0F3D66),
            tertiary = Color(0xFF4F46E5),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFE5E7FF),
            onTertiaryContainer = Color(0xFF1F1B66),
            background = Color(0xFFF4F8FF),
            onBackground = Color(0xFF111C30),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF111C30),
            surfaceVariant = Color(0xFFE6F0FF),
            onSurfaceVariant = Color(0xFF3C4E6B),
            outline = Color(0xFF93A8C8),
            outlineVariant = Color(0xFFD0DFF5),
            error = Color(0xFFC93B3B),
            onError = Color.White,
            errorContainer = Color(0xFFFDE8E8),
            onErrorContainer = Color(0xFF631717)
        )
    ),
    PITCH_EMERALD(
        id = "PitchEmerald",
        displayName = "Mint Pitch",
        tagline = "Fresh Emerald & Soft Turf",
        darkScheme = darkColorScheme(
            primary = Color(0xFF5FD6AA),
            onPrimary = Color(0xFF052A1D),
            primaryContainer = Color(0xFF164635),
            onPrimaryContainer = Color(0xFFDCFAEE),
            secondary = Color(0xFF65D0C6),
            onSecondary = Color(0xFF072B28),
            secondaryContainer = Color(0xFF174340),
            onSecondaryContainer = Color(0xFFDFF9F6),
            tertiary = Color(0xFF86D99F),
            onTertiary = Color(0xFF0D2C16),
            tertiaryContainer = Color(0xFF1E442A),
            onTertiaryContainer = Color(0xFFE5FAE9),
            background = Color(0xFF0E1A16),
            onBackground = Color(0xFFEEF9F4),
            surface = Color(0xFF162721),
            onSurface = Color(0xFFEEF9F4),
            surfaceVariant = Color(0xFF213830),
            onSurfaceVariant = Color(0xFFB1D1C4),
            outline = Color(0xFF4B7565),
            outlineVariant = Color(0xFF2D4C40),
            error = Color(0xFFF28B82),
            onError = Color(0xFF3E0E0B),
            errorContainer = Color(0xFF69201B),
            onErrorContainer = Color(0xFFFFE5E3)
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFF0D805A),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFD2F4E5),
            onPrimaryContainer = Color(0xFF083B2A),
            secondary = Color(0xFF16796F),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFDCF5F1),
            onSecondaryContainer = Color(0xFF0A3B36),
            tertiary = Color(0xFF2F7D4E),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFE2F4E8),
            onTertiaryContainer = Color(0xFF143B21),
            background = Color(0xFFF2FBF7),
            onBackground = Color(0xFF0F261D),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF0F261D),
            surfaceVariant = Color(0xFFE1F5EC),
            onSurfaceVariant = Color(0xFF34594B),
            outline = Color(0xFF82B8A3),
            outlineVariant = Color(0xFFC5E8D9),
            error = Color(0xFFC93B3B),
            onError = Color.White,
            errorContainer = Color(0xFFFDE8E8),
            onErrorContainer = Color(0xFF631717)
        )
    ),
    CHAMPIONS_GOLD(
        id = "ChampionsGold",
        displayName = "Honey Amber",
        tagline = "Warm Golden Sun & Cream",
        darkScheme = darkColorScheme(
            primary = Color(0xFFF5B756),
            onPrimary = Color(0xFF2B1803),
            primaryContainer = Color(0xFF52350E),
            onPrimaryContainer = Color(0xFFFFF0D6),
            secondary = Color(0xFFEAB974),
            onSecondary = Color(0xFF291A06),
            secondaryContainer = Color(0xFF4A3315),
            onSecondaryContainer = Color(0xFFFDEED9),
            tertiary = Color(0xFF7DB7F0),
            onTertiary = Color(0xFF0C233B),
            tertiaryContainer = Color(0xFF1E3A5C),
            onTertiaryContainer = Color(0xFFE6F1FC),
            background = Color(0xFF1A150E),
            onBackground = Color(0xFFFCF6ED),
            surface = Color(0xFF261F15),
            onSurface = Color(0xFFFCF6ED),
            surfaceVariant = Color(0xFF362C1E),
            onSurfaceVariant = Color(0xFFD6C4AC),
            outline = Color(0xFF786347),
            outlineVariant = Color(0xFF4D3F2C),
            error = Color(0xFFF28B82),
            onError = Color(0xFF3E0E0B),
            errorContainer = Color(0xFF69201B),
            onErrorContainer = Color(0xFFFFE5E3)
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFFA85908),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFFDE8C4),
            onPrimaryContainer = Color(0xFF4A2504),
            secondary = Color(0xFF9E5A14),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFFAEBD2),
            onSecondaryContainer = Color(0xFF432406),
            tertiary = Color(0xFF2B6CB0),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFE3EEFC),
            onTertiaryContainer = Color(0xFF143254),
            background = Color(0xFFFFFBF3),
            onBackground = Color(0xFF261B0E),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF261B0E),
            surfaceVariant = Color(0xFFFBF0D9),
            onSurfaceVariant = Color(0xFF614C34),
            outline = Color(0xFFCDB084),
            outlineVariant = Color(0xFFEFDEC0),
            error = Color(0xFFC93B3B),
            onError = Color.White,
            errorContainer = Color(0xFFFDE8E8),
            onErrorContainer = Color(0xFF631717)
        )
    ),
    DERBY_CRIMSON(
        id = "DerbyCrimson",
        displayName = "Coral Rose",
        tagline = "Lively Berry & Soft Blush",
        darkScheme = darkColorScheme(
            primary = Color(0xFFF589A6),
            onPrimary = Color(0xFF360918),
            primaryContainer = Color(0xFF5C1F33),
            onPrimaryContainer = Color(0xFFFFE6EE),
            secondary = Color(0xFFE892B7),
            onSecondary = Color(0xFF330B1D),
            secondaryContainer = Color(0xFF542139),
            onSecondaryContainer = Color(0xFFFCE6F0),
            tertiary = Color(0xFFF2A485),
            onTertiary = Color(0xFF331408),
            tertiaryContainer = Color(0xFF572B19),
            onTertiaryContainer = Color(0xFFFFEBE3),
            background = Color(0xFF1B1115),
            onBackground = Color(0xFFFDF1F4),
            surface = Color(0xFF281A20),
            onSurface = Color(0xFFFDF1F4),
            surfaceVariant = Color(0xFF39252E),
            onSurfaceVariant = Color(0xFFD9B8C5),
            outline = Color(0xFF7D5465),
            outlineVariant = Color(0xFF523440),
            error = Color(0xFFF59B95),
            onError = Color(0xFF3E0E0B),
            errorContainer = Color(0xFF69201B),
            onErrorContainer = Color(0xFFFFE5E3)
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFFC2355D),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFFCDCE5),
            onPrimaryContainer = Color(0xFF521024),
            secondary = Color(0xFFA83B68),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFF9E0EB),
            onSecondaryContainer = Color(0xFF4A122B),
            tertiary = Color(0xFFB5512D),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFFCE6DC),
            onTertiaryContainer = Color(0xFF4E1F0E),
            background = Color(0xFFFFF5F7),
            onBackground = Color(0xFF2B121B),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF2B121B),
            surfaceVariant = Color(0xFFFCE5EB),
            onSurfaceVariant = Color(0xFF6B3949),
            outline = Color(0xFFD496A8),
            outlineVariant = Color(0xFFF4CFD9),
            error = Color(0xFFC93B3B),
            onError = Color.White,
            errorContainer = Color(0xFFFDE8E8),
            onErrorContainer = Color(0xFF631717)
        )
    ),
    NEON_FLOODLIGHT(
        id = "NeonFloodlight",
        displayName = "Lagoon Teal",
        tagline = "Crisp Aqua & Coastal Mist",
        darkScheme = darkColorScheme(
            primary = Color(0xFF61D0DF),
            onPrimary = Color(0xFF05282E),
            primaryContainer = Color(0xFF15454F),
            onPrimaryContainer = Color(0xFFDFF9FC),
            secondary = Color(0xFF73C2EA),
            onSecondary = Color(0xFF082436),
            secondaryContainer = Color(0xFF183D54),
            onSecondaryContainer = Color(0xFFE2F4FD),
            tertiary = Color(0xFF8CB4F0),
            onTertiary = Color(0xFF0E2240),
            tertiaryContainer = Color(0xFF21395E),
            onTertiaryContainer = Color(0xFFE6F0FD),
            background = Color(0xFF0D191D),
            onBackground = Color(0xFFEDF8FA),
            surface = Color(0xFF16262C),
            onSurface = Color(0xFFEDF8FA),
            surfaceVariant = Color(0xFF21373F),
            onSurfaceVariant = Color(0xFFB0CFD6),
            outline = Color(0xFF4B727D),
            outlineVariant = Color(0xFF2D4A52),
            error = Color(0xFFF28B82),
            onError = Color(0xFF3E0E0B),
            errorContainer = Color(0xFF69201B),
            onErrorContainer = Color(0xFFFFE5E3)
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFF0E7B8C),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFD2F0F5),
            onPrimaryContainer = Color(0xFF083A43),
            secondary = Color(0xFF1A759F),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFDCF0FA),
            onSecondaryContainer = Color(0xFF0C374D),
            tertiary = Color(0xFF3467AE),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFE2ECFA),
            onTertiaryContainer = Color(0xFF183154),
            background = Color(0xFFF2FAFC),
            onBackground = Color(0xFF0E252B),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF0E252B),
            surfaceVariant = Color(0xFFE0F3F6),
            onSurfaceVariant = Color(0xFF335963),
            outline = Color(0xFF81B6C2),
            outlineVariant = Color(0xFFC4E4EB),
            error = Color(0xFFC93B3B),
            onError = Color.White,
            errorContainer = Color(0xFFFDE8E8),
            onErrorContainer = Color(0xFF631717)
        )
    ),
    ROYAL_PREMIER(
        id = "RoyalPremier",
        displayName = "Soft Iris",
        tagline = "Vibrant Violet & Periwinkle",
        darkScheme = darkColorScheme(
            primary = Color(0xFFABA3FA),
            onPrimary = Color(0xFF191352),
            primaryContainer = Color(0xFF352E78),
            onPrimaryContainer = Color(0xFFECEAFF),
            secondary = Color(0xFFC49EF5),
            onSecondary = Color(0xFF270F4A),
            secondaryContainer = Color(0xFF462A6E),
            onSecondaryContainer = Color(0xFFF3EAFF),
            tertiary = Color(0xFF7EC0F5),
            onTertiary = Color(0xFF0A263D),
            tertiaryContainer = Color(0xFF1D3D5C),
            onTertiaryContainer = Color(0xFFE5F3FE),
            background = Color(0xFF131221),
            onBackground = Color(0xFFF2F1FC),
            surface = Color(0xFF1D1C32),
            onSurface = Color(0xFFF2F1FC),
            surfaceVariant = Color(0xFF2B2947),
            onSurfaceVariant = Color(0xFFC1BDE0),
            outline = Color(0xFF5D598A),
            outlineVariant = Color(0xFF3B3861),
            error = Color(0xFFF28B82),
            onError = Color(0xFF3E0E0B),
            errorContainer = Color(0xFF69201B),
            onErrorContainer = Color(0xFFFFE5E3)
        ),
        lightScheme = lightColorScheme(
            primary = Color(0xFF5B4FCF),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFE3E0FF),
            onPrimaryContainer = Color(0xFF221B66),
            secondary = Color(0xFF7447BD),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFEDE3FC),
            onSecondaryContainer = Color(0xFF31165E),
            tertiary = Color(0xFF2472B0),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFE1F0FC),
            onTertiaryContainer = Color(0xFF113554),
            background = Color(0xFFF6F5FF),
            onBackground = Color(0xFF191633),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF191633),
            surfaceVariant = Color(0xFFEAE8FF),
            onSurfaceVariant = Color(0xFF464070),
            outline = Color(0xFF9C96CE),
            outlineVariant = Color(0xFFD5D1F5),
            error = Color(0xFFC93B3B),
            onError = Color.White,
            errorContainer = Color(0xFFFDE8E8),
            onErrorContainer = Color(0xFF631717)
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
