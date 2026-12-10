package app.murmur.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.ui.components.DigiInnMark
import app.murmur.ui.components.MotionTokens
import app.murmur.ui.components.reducedMotion
import app.murmur.ui.nav.LocalCaptureActions
import app.murmur.ui.theme.signals

private const val STEPS = 4
private const val STEP_WELCOME = 0
private const val STEP_NOTIFY = 1
private const val STEP_MODE = 2
private const val STEP_DISCLOSURE = 3

/**
 * Four steps: welcome (the animated board), notification permission, Simple/Pro, and the VPN
 * prominent disclosure. The disclosure is deliberately last so "I understand" leads straight
 * into Android's VPN consent dialog, as Google Play's VpnService policy expects.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val settings = MurmurApp.container.settingsStore
    val capture = LocalCaptureActions.current
    val reduced = reducedMotion()
    var step by rememberSaveable { mutableIntStateOf(STEP_WELCOME) }
    var forward by rememberSaveable { mutableStateOf(true) }

    fun go(to: Int) { forward = to > step; step = to }
    fun finish(startCapture: Boolean) {
        settings.setVpnDisclosureAccepted(startCapture)
        settings.setOnboarded(true)
        onDone()
        if (startCapture) capture.start()   // notification check, then the system VPN dialog
    }

    BackHandler(enabled = step > STEP_WELCOME) { go(step - 1) }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        AnimatedContent(
            targetState = step,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else {
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally(tween(MotionTokens.Screen, easing = MotionTokens.EaseOut)) { dir * it / 8 } +
                        fadeIn(tween(MotionTokens.Screen, delayMillis = 60)))
                        .togetherWith(
                            slideOutHorizontally(tween(MotionTokens.Screen, easing = MotionTokens.EaseOut)) { -dir * it / 8 } +
                                fadeOut(tween(120))
                        )
                }
            },
            label = "onboarding-step",
        ) { s ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(top = 32.dp, bottom = 16.dp),
            ) {
                when (s) {
                    STEP_WELCOME -> WelcomeStep()
                    STEP_NOTIFY -> NotifyStep()
                    STEP_MODE -> ModeStep(
                        pro = settings.proMode.collectAsState().value,
                        onPick = settings::setProMode,
                    )
                    STEP_DISCLOSURE -> DisclosureStep()
                }
            }
        }

        BottomBar(
            step = step,
            onNext = { go(step + 1) },
            onAcceptDisclosure = { finish(startCapture = true) },
            onDeclineDisclosure = { finish(startCapture = false) },
        )
    }
}

@Composable
private fun StepTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.signals.inkMuted,
        modifier = modifier.widthIn(max = 560.dp),
    )
}

@Composable
private fun WelcomeStep() {
    // Branded lockup: the DigiInn360 mark beside the product name. The mark is decorative here
    // because the line below already says "A DigiInn360 security product".
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.semantics(mergeDescendants = true) {},
    ) {
        DigiInnMark(64.dp, Modifier.clearAndSetSemantics {})
        Column {
            Text(
                stringResource(R.string.onb_brand_name),
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.onb_brand_line),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.signals.inkMuted,
            )
        }
    }
    Spacer(Modifier.height(28.dp))
    OnboardingBoard(Modifier.fillMaxWidth())
    Spacer(Modifier.height(28.dp))
    StepTitle(stringResource(R.string.onb_welcome_title))
    Spacer(Modifier.height(12.dp))
    Body(stringResource(R.string.onb_welcome_body))
}

@Composable
private fun NotifyStep() {
    val ctx = LocalContext.current
    val needsAsk = Build.VERSION.SDK_INT >= 33
    var granted by rememberSaveable {
        mutableStateOf(
            !needsAsk || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it; asked = true
    }

    Icon(
        Icons.Outlined.NotificationsActive,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(bottom = 24.dp),
    )
    StepTitle(stringResource(R.string.onb_notif_title))
    Spacer(Modifier.height(12.dp))
    Body(stringResource(R.string.onb_notif_body))
    Spacer(Modifier.height(12.dp))
    Body(stringResource(R.string.onb_notif_body_2))
    Spacer(Modifier.height(24.dp))

    when {
        granted -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.signals.go)
            Text(
                stringResource(if (needsAsk) R.string.onb_notif_granted else R.string.onb_notif_not_needed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        asked -> Text(
            stringResource(R.string.onb_notif_denied),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        else -> Button(
            onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.onb_notif_allow)) }
    }
}

@Composable
private fun ModeStep(pro: Boolean, onPick: (Boolean) -> Unit) {
    StepTitle(stringResource(R.string.onb_mode_title))
    Spacer(Modifier.height(24.dp))
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ModeOption(
            title = stringResource(R.string.onb_mode_simple),
            body = stringResource(R.string.onb_mode_simple_body),
            selected = !pro,
            onClick = { onPick(false) },
        )
        ModeOption(
            title = stringResource(R.string.onb_mode_pro),
            body = stringResource(R.string.onb_mode_pro_body),
            selected = pro,
            onClick = { onPick(true) },
        )
    }
    Spacer(Modifier.height(16.dp))
    Text(
        stringResource(R.string.onb_mode_footer),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.signals.inkMuted,
    )
}

@Composable
private fun ModeOption(title: String, body: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (selected) cs.primaryContainer else cs.surfaceContainerLow,
        contentColor = if (selected) cs.onPrimaryContainer else cs.onSurface,
        border = BorderStroke(1.dp, if (selected) cs.primary else MaterialTheme.signals.rule),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
            Column(Modifier.weight(1f).padding(top = 8.dp, end = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) cs.onPrimaryContainer else MaterialTheme.signals.inkMuted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DisclosureStep() {
    StepTitle(stringResource(R.string.vpn_disclosure_title))
    Spacer(Modifier.height(20.dp))
    VpnDisclosureContent(Modifier.widthIn(max = 560.dp))
    PrivacyPolicyLink(Modifier.padding(top = 8.dp))
}

@Composable
private fun BottomBar(
    step: Int,
    onNext: () -> Unit,
    onAcceptDisclosure: () -> Unit,
    onDeclineDisclosure: () -> Unit,
) {
    val s = MaterialTheme.signals
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = s.rule)
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            val label = stringResource(R.string.onb_step, step + 1, STEPS)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = s.inkMuted,
                    modifier = Modifier.padding(end = 16.dp),
                )
                LinearProgressIndicator(
                    progress = { (step + 1f) / STEPS },
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = s.rule,
                    drawStopIndicator = {},
                )
            }
            Spacer(Modifier.height(16.dp))
            if (step == STEP_DISCLOSURE) {
                Button(onClick = onAcceptDisclosure, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.vpn_disclosure_accept))
                }
                TextButton(onClick = onDeclineDisclosure, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.vpn_disclosure_decline))
                }
            } else {
                Button(onClick = onNext, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.onb_continue))
                }
            }
        }
    }
}
