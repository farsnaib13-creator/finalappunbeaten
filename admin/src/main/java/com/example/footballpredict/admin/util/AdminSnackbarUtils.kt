package com.example.footballpredict.admin.util

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Displays a Material 3 Snackbar that is guaranteed to auto-dismiss after [timeoutMs]
 * even when [actionLabel] is provided (which otherwise defaults to SnackbarDuration.Indefinite)
 * or when the user never taps it.
 */
suspend fun SnackbarHostState.showAutoDismissSnackbar(
    message: String,
    actionLabel: String? = null,
    withDismissAction: Boolean = false,
    timeoutMs: Long = 3200L
): SnackbarResult = coroutineScope {
    currentSnackbarData?.dismiss()
    val dismissJob = launch {
        delay(timeoutMs.coerceAtLeast(500L))
        currentSnackbarData?.dismiss()
    }
    try {
        showSnackbar(
            message = message,
            actionLabel = actionLabel,
            withDismissAction = withDismissAction,
            duration = SnackbarDuration.Short
        )
    } finally {
        dismissJob.cancel()
    }
}
