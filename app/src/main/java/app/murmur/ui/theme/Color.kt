package app.murmur.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/*
 * Departure-board palette. Night board is the primary scheme; the light scheme is the
 * printed daytime timetable. Signal colours each carry exactly ONE meaning:
 *   go     = allowed / live traffic
 *   cancel = blocked by the user's rules
 *   threat = matched a threat list (reserved; never decorative)
 */
/** DigiInn360 brand colours, sampled from the official logo. */
object Brand {
    val Navy = Color(0xFF001733)
    val Red = Color(0xFFDB000A)
    val RedLift = Color(0xFFFF4D57)
    /** Split-flap tile face and its hinge line. */
    val FlapFace = Color(0xFF0A2547)
    val FlapHinge = Color(0xFF000E21)
}

object BoardPalette {
    // Night board
    val NightGround = Color(0xFF001733)      // DigiInn360 navy
    val NightSurface = Color(0xFF05203F)
    val NightSurfaceHigh = Color(0xFF0B2B4F)
    val NightSurfaceHighest = Color(0xFF13375F)
    val NightInk = Color(0xFFF2F4F7)
    val NightInkMuted = Color(0xFF93A6C2)
    val NightRule = Color(0xFF173A63)
    val NightGo = Color(0xFF3DDC97)
    val NightCancel = Color(0xFFFF4D57)     // DigiInn360 red, lifted for navy
    val NightThreat = Color(0xFFFFB020)
    val NightPlatform = Color(0xFF1D4C86)   // platform-sign blue, used for selection/containers

    // Daytime timetable
    val DayGround = Color(0xFFF4F1EA)
    val DaySurface = Color(0xFFFFFFFF)
    val DaySurfaceHigh = Color(0xFFEDE8DE)
    val DaySurfaceHighest = Color(0xFFE3DDD0)
    val DayInk = Color(0xFF001733)
    val DayInkMuted = Color(0xFF4E5B6E)
    val DayRule = Color(0xFFD9D3C7)
    val DayGo = Color(0xFF1B7F55)
    val DayCancel = Color(0xFFDB000A)        // DigiInn360 red
    val DayThreat = Color(0xFF9A5B00)
    val DayPlatform = Color(0xFFD6E2F5)
}

/** Semantic signal colours that Material's scheme has no role for. Read via MaterialTheme.signals. */
@Immutable
data class Signals(
    val go: Color,
    val cancel: Color,
    val threat: Color,
    val onSignal: Color,
    val rule: Color,
    val inkMuted: Color,
)

val NightSignals = Signals(
    go = BoardPalette.NightGo, cancel = BoardPalette.NightCancel, threat = BoardPalette.NightThreat,
    onSignal = BoardPalette.NightGround, rule = BoardPalette.NightRule, inkMuted = BoardPalette.NightInkMuted,
)
val DaySignals = Signals(
    go = BoardPalette.DayGo, cancel = BoardPalette.DayCancel, threat = BoardPalette.DayThreat,
    onSignal = Color.White, rule = BoardPalette.DayRule, inkMuted = BoardPalette.DayInkMuted,
)

val LocalSignals = staticCompositionLocalOf { NightSignals }
