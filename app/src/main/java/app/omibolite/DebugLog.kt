package app.omibolite

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * In-memory protocol log (never written to disk or sent anywhere), shown in
 * the app so users can copy it into bug reports when testing against hardware.
 */
object DebugLog {
    private const val MAX_LINES = 400
    private val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun d(msg: String) {
        Log.d("OmiboLite", msg)
        val line = "${synchronized(time) { time.format(Date()) }} $msg"
        _lines.update { (it + line).takeLast(MAX_LINES) }
    }

    fun clear() = _lines.update { emptyList() }

    /** Printable text if the bytes are ASCII, otherwise hex; truncated for long values. */
    fun show(bytes: ByteArray?): String {
        if (bytes == null) return "null"
        val head = bytes.take(32).toByteArray()
        val more = if (bytes.size > 32) "…(${bytes.size} B)" else ""
        return if (head.isNotEmpty() && head.all { it in 0x20..0x7e }) "\"${String(head)}\"$more"
        else head.joinToString(" ") { "%02X".format(it) } + more
    }
}
