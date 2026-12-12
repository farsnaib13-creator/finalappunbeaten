package com.example.footballpredict

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.example.footballpredict.data.settings.AppSettings
import com.example.footballpredict.ui.navigation.AppNavigation
import com.example.footballpredict.ui.theme.FootballPredictTheme
import com.example.footballpredict.util.AllPicksReminderScheduler

class MainActivity : ComponentActivity() {

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            AllPicksReminderScheduler.restoreOrTriggerPersistedSchedule(applicationContext)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppSettings.init(applicationContext)
        requestNotificationPermissionIfNeeded()
        AllPicksReminderScheduler.restoreOrTriggerPersistedSchedule(applicationContext)
        enableEdgeToEdge()
        setContent {
            val themeMode by AppSettings.themeMode.collectAsState()
            val themeStyle by AppSettings.themeStyle.collectAsState()
            val darkTheme = when (themeMode) {
                "Dark" -> true
                "Light" -> false
                else -> isSystemInDarkTheme()
            }

            FootballPredictTheme(
                darkTheme = darkTheme,
                themeStyleId = themeStyle
            ) {
                AppNavigation()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AllPicksReminderScheduler.restoreOrTriggerPersistedSchedule(applicationContext)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
