package app.omibolite.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.omibolite.ble.ScannedPin
import app.omibolite.ui.Connection
import app.omibolite.media.ClipRange
import app.omibolite.media.PinDisplay
import app.omibolite.ui.MainViewModel
import app.omibolite.ui.MediaKind
import app.omibolite.ui.UiState
import app.omibolite.ui.components.CircularCropper
import app.omibolite.ui.components.LogPanel
import app.omibolite.ui.components.rememberAnimatedGif

@Composable
fun ScanScreen(
    state: UiState,
    onScan: () -> Unit,
    onConnect: (ScannedPin) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Find your pin", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Turn the pin on and keep it close to your phone.",
            style = MaterialTheme.typography.bodyMedium,
        )
        val connecting = state.connection as? Connection.Connecting
        Button(onClick = onScan, enabled = !state.scanning && connecting == null, modifier = Modifier.fillMaxWidth()) {
            Text(if (state.scanning) "Scanning…" else "Scan")
        }
        if (connecting != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(12.dp))
                Text("Connecting to ${connecting.name}…")
            }
        }
        if (!state.scanning && state.pins.isEmpty() && connecting == null) {
            Text("No pins found yet.", style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.pins, key = { it.address }) { pin ->
                Card(
                    Modifier.fillMaxWidth().clickable(enabled = connecting == null) { onConnect(pin) },
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(pin.name, style = MaterialTheme.typography.titleMedium)
                        Text("${pin.address} · ${pin.rssi} dBm", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        LogPanel()
    }
}

@Composable
fun PickScreen(
    state: UiState,
    onPick: () -> Unit,
    onQr: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val c = state.connection as? Connection.Connected
        Text("Connected", style = MaterialTheme.typography.headlineSmall)
        if (c != null) {
            Text(c.name, style = MaterialTheme.typography.titleMedium)
            c.firmware?.let { Text("Firmware: $it", style = MaterialTheme.typography.bodySmall) }
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = onPick, modifier = Modifier.fillMaxWidth()) { Text("Choose photo, video or GIF") }
        OutlinedButton(onClick = onQr, modifier = Modifier.fillMaxWidth()) { Text("Make a QR code") }
        Text(
            "Photos, videos and animated GIFs. Videos are trimmed to 10 seconds, GIFs to 60. Everything is processed on this phone; nothing is uploaded anywhere.",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.weight(1f))
        LogPanel()
        OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) { Text("Disconnect") }
    }
}

@Composable
fun CropScreen(
    state: UiState,
    vm: MainViewModel,
) {
    val media = state.media ?: return
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Frame it", style = MaterialTheme.typography.headlineSmall)
        Text("Pinch to zoom, drag to move. The circle is what the pin shows.", style = MaterialTheme.typography.bodySmall)
        val gifBytes = media.gifBytes
        val shown = if (media.kind == MediaKind.Gif && gifBytes != null) {
            rememberAnimatedGif(gifBytes, media.preview).value
        } else {
            media.preview
        }
        CircularCropper(shown, state.crop, vm::updateCrop)

        if (media.isVideo) {
            val clip = state.clip
            fun sec(ms: Long) = "%.1f".format(ms / 1000f)
            Text("Clip ${sec(clip.startMs)} s – ${sec(clip.endMs)} s · sends ${sec(clip.lengthMs)} s")
            if (media.durationMs > ClipRange.MIN_MS) {
                RangeSlider(
                    value = clip.startMs.toFloat()..clip.endMs.toFloat(),
                    onValueChange = { r -> vm.setClip(r.start.toLong(), r.endInclusive.toLong()) },
                    onValueChangeFinished = vm::refreshVideoPreview,
                    valueRange = 0f..media.durationMs.toFloat(),
                )
                Text(
                    "Drag either end to choose up to ${MainViewModel.MAX_VIDEO_MS / 1000} s. " +
                        "The preview shows the frame at the handle you moved.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (media.kind == MediaKind.Gif) {
            val sent = minOf(media.durationMs, PinDisplay.GIF_MAX_MS)
            Text(
                "Animated GIF · ${media.frameCount} frames · ${"%.1f".format(media.durationMs / 1000f)} s" +
                    if (media.durationMs > PinDisplay.GIF_MAX_MS) " · sends the first ${sent / 1000} s" else "",
            )
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = vm::back, modifier = Modifier.weight(1f)) { Text("Back") }
            Button(onClick = vm::send, modifier = Modifier.weight(1f)) { Text("Send to pin") }
        }
    }
}

@Composable
fun TransferScreen(
    state: UiState,
    onCancel: () -> Unit,
    onDone: () -> Unit,
) {
    val t = state.transfer
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                !t.done -> "Sending"
                t.success -> "Success"
                else -> "Not sent"
            },
            style = MaterialTheme.typography.headlineSmall,
        )
        if (!t.done) LinearProgressIndicator(progress = { t.progress }, modifier = Modifier.fillMaxWidth())
        Text(t.label, textAlign = TextAlign.Center)
        if (t.done) {
            Button(onClick = onDone) { Text(if (t.success) "Send another" else "Back") }
        } else {
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
        LogPanel(initiallyExpanded = true)
    }
}
