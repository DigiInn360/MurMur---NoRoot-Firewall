package app.murmur.ui.stats

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.murmur.R
import app.murmur.core.model.CapturePhase
import app.murmur.core.pcap.CaptureFormat
import app.murmur.core.pcap.ExportFiles
import app.murmur.core.pcap.PcapRecorder
import app.murmur.ui.components.FlipText
import app.murmur.ui.components.Format
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals
import kotlinx.coroutines.launch
import java.io.File

/** Pro-mode packet recording: format, start/stop, live size, and the files on disk. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PcapSection(recorder: PcapRecorder, capturePhase: CapturePhase, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by recorder.state.collectAsState()
    val files by recorder.recordings.collectAsState()
    var pending by remember { mutableStateOf<File?>(null) }
    val saved = stringResource(R.string.st_saved)
    val failed = stringResource(R.string.st_save_failed)
    val chooserTitle = stringResource(R.string.st_share_chooser)
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val f = pending ?: return@rememberLauncherForActivityResult
        pending = null
        if (uri != null) scope.launch { snackbar.showSnackbar(if (ExportFiles.copyTo(ctx, f, uri)) saved else failed) }
    }

    StatSection(stringResource(R.string.st_pcap))
    StatNote(stringResource(R.string.st_pcap_body))

    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        CaptureFormat.entries.forEachIndexed { i, f ->
            SegmentedButton(
                selected = state.format == f,
                onClick = { recorder.setFormat(f) },
                enabled = !state.recording,
                shape = SegmentedButtonDefaults.itemShape(i, CaptureFormat.entries.size),
            ) { Text(f.label) }
        }
    }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Button(
            onClick = { if (state.recording) recorder.stop() else recorder.start() },
            modifier = Modifier.heightIn(min = 48.dp),
            colors = if (state.recording) ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) else ButtonDefaults.buttonColors(),
        ) { Text(stringResource(if (state.recording) R.string.st_pcap_stop else R.string.st_pcap_start)) }
        if (state.recording || state.packets > 0) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                FlipText(Format.bytes(state.bytesWritten), BoardText.figures, color = MaterialTheme.colorScheme.onSurface)
                FlipText("${StatFmt.count(state.packets)} packets", BoardText.figures, color = MaterialTheme.signals.inkMuted)
            }
        }
    }
    if (capturePhase != CapturePhase.RUNNING) {
        StatNote(stringResource(R.string.st_pcap_idle_capture))
    }
    state.error?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
    }

    if (files.isNotEmpty()) {
        Text(
            stringResource(R.string.st_pcap_recordings),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        files.forEach { f ->
            val live = state.recording && state.file == f
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(f.name, style = BoardText.data, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${Format.bytes(f.length())}  ·  ${Format.time(f.lastModified())}",
                        style = BoardText.figures,
                        color = MaterialTheme.signals.inkMuted,
                    )
                }
                IconButton(onClick = { ctx.startActivity(ExportFiles.shareIntent(ctx, f, chooserTitle)) }, enabled = !live) {
                    Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.st_share) + " " + f.name)
                }
                IconButton(onClick = { pending = f; saver.launch(f.name) }, enabled = !live) {
                    Icon(Icons.Outlined.Save, contentDescription = stringResource(R.string.st_save) + " " + f.name)
                }
                IconButton(onClick = { recorder.delete(f) }, enabled = !live) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.st_delete) + " " + f.name)
                }
            }
        }
    }
}
