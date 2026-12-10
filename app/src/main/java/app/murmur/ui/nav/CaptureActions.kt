package app.murmur.ui.nav

import androidx.compose.runtime.staticCompositionLocalOf

/** Start/stop capture from anywhere in the UI. Provided by MainActivity (handles VPN consent). */
class CaptureActions(val start: () -> Unit, val stop: () -> Unit)

val LocalCaptureActions = staticCompositionLocalOf { CaptureActions({}, {}) }
