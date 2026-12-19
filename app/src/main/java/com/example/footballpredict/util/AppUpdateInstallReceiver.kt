package com.example.footballpredict.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class AppUpdateInstallState {
    data object Idle : AppUpdateInstallState()
    data class Installing(val message: String = "Preparing update package...") : AppUpdateInstallState()
    data class WaitingForUserConfirmation(
        val message: String = "Tap Update on the Android installer prompt to finish."
    ) : AppUpdateInstallState()
    data class Success(val message: String = "App updated successfully!") : AppUpdateInstallState()
    data class Error(val message: String) : AppUpdateInstallState()
}

object AppUpdateInstallStateBus {
    private val _state = MutableStateFlow<AppUpdateInstallState>(AppUpdateInstallState.Idle)
    val state: StateFlow<AppUpdateInstallState> = _state.asStateFlow()

    fun update(newState: AppUpdateInstallState) {
        _state.value = newState
    }

    fun reset() {
        _state.value = AppUpdateInstallState.Idle
    }
}

class AppUpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    AppUpdateInstallStateBus.update(AppUpdateInstallState.WaitingForUserConfirmation())
                    runCatching {
                        context.startActivity(confirmIntent)
                    }.onFailure { err ->
                        AppUpdateInstallStateBus.update(
                            AppUpdateInstallState.Error(
                                "Could not open Android installer prompt: ${err.localizedMessage ?: "unknown error"}"
                            )
                        )
                    }
                } else {
                    AppUpdateInstallStateBus.update(
                        AppUpdateInstallState.Error("Android installer confirmation screen could not be opened.")
                    )
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                AppUpdateInstallStateBus.update(
                    AppUpdateInstallState.Success("Update installed! Reopen Unbeaten if it does not restart automatically.")
                )
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                AppUpdateInstallStateBus.update(
                    AppUpdateInstallState.Error("Update was canceled. Tap Install Update Now whenever you're ready.")
                )
            }

            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                AppUpdateInstallStateBus.update(
                    AppUpdateInstallState.Error(
                        "Signature mismatch: this APK was signed with a different key than the installed app."
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                AppUpdateInstallStateBus.update(
                    AppUpdateInstallState.Error("Not enough free storage space to install the update.")
                )
            }

            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                AppUpdateInstallStateBus.update(
                    AppUpdateInstallState.Error("This update APK is not compatible with this device.")
                )
            }

            PackageInstaller.STATUS_FAILURE_INVALID -> {
                AppUpdateInstallStateBus.update(
                    AppUpdateInstallState.Error("The update APK file is invalid or corrupted. Please download again.")
                )
            }

            else -> {
                val detail = statusMessage.ifBlank { "Installation failed (code $status)." }
                AppUpdateInstallStateBus.update(AppUpdateInstallState.Error(detail))
            }
        }
    }
}
