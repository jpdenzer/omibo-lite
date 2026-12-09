package app.omibolite.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.omibolite.media.QrCode
import app.omibolite.media.QrImage
import app.omibolite.ui.UiState

@Composable
fun QrScreen(
    state: UiState,
    onTextChange: (String) -> Unit,
    onCaptionChange: (String) -> Unit,
    onSend: () -> Unit,
    onBack: () -> Unit,
) {
    val caption = state.qrCaption.trim()
    val withCaption = caption.isNotEmpty()
    val result = remember(state.qrText, withCaption) { QrCode.render(state.qrText, withCaption = withCaption) }
    val bitmap = remember(result, caption) {
        (result as? QrCode.Result.Ok)?.let { QrImage.bitmap(it, caption).asImageBitmap() }
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("QR code", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = state.qrText,
            onValueChange = onTextChange,
            label = { Text("Link or text") },
            placeholder = { Text("example.com") },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.qrCaption,
            onValueChange = onCaptionChange,
            label = { Text("Name under the code (optional)") },
            placeholder = { Text("e.g. Scan me!") },
            singleLine = true,
            supportingText = { Text("${state.qrCaption.length} / ${QrCode.MAX_CAPTION_CHARS}") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )

        // Round preview: exactly what the pin will show.
        Box(
            Modifier
                .fillMaxWidth(0.8f)
                .aspectRatio(1f)
                .align(Alignment.CenterHorizontally)
                .clip(CircleShape)
                .background(Color.White)
                .border(6.dp, Color.Black, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "QR code preview",
                    contentScale = ContentScale.Fit,
                    // Smooth scaling for the caption; modules are large enough to stay crisp.
                    filterQuality = FilterQuality.Medium,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text("Your QR code\nappears here", color = Color.Gray, style = MaterialTheme.typography.bodyMedium)
            }
        }

        when (result) {
            QrCode.Result.Empty -> Text(
                "Type or paste a link. Plain text, e-mail (mailto:) and phone (tel:) links work too.",
                style = MaterialTheme.typography.bodySmall,
            )
            QrCode.Result.TooLong -> Text(
                "Too long to fit on the round screen in a way phones can scan. Try a shorter link or a link shortener.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            is QrCode.Result.Ok -> {
                Text("Encodes: ${result.text}", style = MaterialTheme.typography.bodySmall)
                if (result.hardToScan) {
                    Text(
                        "This is a long one: phones may need to get quite close to scan it. A shorter link scans more easily.",
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f, fill = false))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) { Text("Back") }
            Button(
                onClick = onSend,
                enabled = result is QrCode.Result.Ok,
                modifier = Modifier.weight(1f),
            ) { Text("Send to pin") }
        }
    }
}
