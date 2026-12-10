package app.murmur.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.murmur.R

/** Board voice: condensed grotesk for destinations, headings and numbers. */
val BoardCondensed = FontFamily(
    Font(R.font.barlow_condensed_medium, FontWeight.Medium),
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

/** Reading voice: body, labels, controls. */
val BoardSans = FontFamily(
    Font(R.font.barlow_regular, FontWeight.Normal),
    Font(R.font.barlow_medium, FontWeight.Medium),
    Font(R.font.barlow_semibold, FontWeight.SemiBold),
)

/** Data voice: IPs, ports, hex. Only for real data, never as a "technical" costume. */
val BoardMono = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))

private const val TNUM = "tnum"

val MurmurTypography = Typography(
    displayLarge = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.SemiBold, fontSize = 57.sp, lineHeight = 60.sp, letterSpacing = (-0.01).em, fontFeatureSettings = TNUM),
    displayMedium = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.SemiBold, fontSize = 45.sp, lineHeight = 48.sp, fontFeatureSettings = TNUM),
    displaySmall = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.SemiBold, fontSize = 36.sp, lineHeight = 40.sp, fontFeatureSettings = TNUM),
    headlineLarge = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 22.sp, letterSpacing = 0.01.em),
    titleSmall = TextStyle(fontFamily = BoardSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = BoardSans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = BoardSans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = BoardSans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = BoardSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.02.em),
    labelMedium = TextStyle(fontFamily = BoardSans, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.04.em, fontFeatureSettings = TNUM),
    labelSmall = TextStyle(fontFamily = BoardSans, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.06.em, fontFeatureSettings = TNUM),
)

/** Extra styles outside Material's scale. */
object BoardText {
    /** Board row destination (domain). */
    val destination = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 24.sp)
    /** Times, byte counts, ports in rows: tabular figures so columns don't jitter. */
    val figures = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 20.sp, fontFeatureSettings = TNUM)
    /** Pro-mode data (IPs, hex). */
    val data = TextStyle(fontFamily = BoardMono, fontSize = 12.sp, lineHeight = 18.sp)
    /** Status tag on a row: CANCELLED, THREAT, LIVE. */
    val tag = TextStyle(fontFamily = BoardCondensed, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 16.sp, letterSpacing = 0.08.em)
}
