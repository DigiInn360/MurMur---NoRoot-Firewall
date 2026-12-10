package app.murmur.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.murmur.R
import app.murmur.ui.theme.BoardCondensed
import app.murmur.ui.theme.BoardSans
import app.murmur.ui.theme.signals

/** True when the current surface is dark (navy board), so the white wordmark is used. */
@Composable
fun onDarkSurface(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.3f

/** The DigiInn360 shield "d" mark, unaltered. */
@Composable
fun DigiInnMark(size: Dp, modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.digiinn360_mark),
        contentDescription = "DigiInn360",
        modifier = modifier.size(width = size * 0.84f, height = size),
    )
}

/** Full DigiInn360 logo, ink or white version picked from the surface. */
@Composable
fun DigiInnLogo(height: Dp, modifier: Modifier = Modifier) {
    Image(
        painterResource(if (onDarkSurface()) R.drawable.digiinn360_logo_white else R.drawable.digiinn360_logo_ink),
        contentDescription = "DigiInn360",
        modifier = modifier.height(height),
    )
}

/**
 * Product lockup: DigiInn360 mark + "Murmur" + "by DigiInn360".
 * Used in the Board top bar, onboarding and About.
 */
@Composable
fun MurmurLockup(modifier: Modifier = Modifier, markSize: Dp = 34.dp, large: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        DigiInnMark(markSize)
        Column {
            Text(
                "Murmur",
                fontFamily = BoardCondensed, fontWeight = FontWeight.Bold,
                fontSize = if (large) 34.sp else 24.sp, lineHeight = if (large) 36.sp else 26.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "by DigiInn360",
                fontFamily = BoardSans, fontWeight = FontWeight.SemiBold,
                fontSize = if (large) 13.sp else 11.sp, letterSpacing = 0.06.sp,
                color = MaterialTheme.signals.inkMuted,
            )
        }
    }
}

/** Quiet footer signature for the bottom of long screens. */
@Composable
fun DigiInnSignature(modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DigiInnLogo(22.dp)
        Text(
            "Security engineered by DigiInn360",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.signals.inkMuted,
        )
    }
}
