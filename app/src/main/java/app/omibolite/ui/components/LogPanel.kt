package app.omibolite.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.omibolite.DebugLog

/** Collapsible protocol log with Copy/Clear, for testing against real hardware. */
@Composable
fun LogPanel(modifier: Modifier = Modifier, initiallyExpanded: Boolean = false) {
    val lines by DebugLog.lines.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val context = LocalContext.current
    val listState = rememberLazyListState()

    LaunchedEffect(lines.size, expanded) {
        if (expanded && lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex)
    }

    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.weight(1f)) {
                    Text((if (expanded) "Hide" else "Show") + " debug log (${lines.size})")
                }
                if (expanded) {
                    TextButton(onClick = { copy(context, lines.joinToString("\n")) }) { Text("Copy") }
                    TextButton(onClick = DebugLog::clear) { Text("Clear") }
                }
            }
            if (expanded) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    items(lines) {
                        Text(
                            it,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText("omibo-lite log", text))
    Toast.makeText(context, "Log copied", Toast.LENGTH_SHORT).show()
}
