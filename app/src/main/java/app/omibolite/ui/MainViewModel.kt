package app.omibolite.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.omibolite.BuildConfig
import app.omibolite.DebugLog
import app.omibolite.ble.OmiboScanner
import app.omibolite.ble.OmiboSession
import app.omibolite.ble.ScannedPin
import app.omibolite.ble.UploadResult
import app.omibolite.ble.UploadStage
import app.omibolite.media.ClipRange
import app.omibolite.media.CropSpec
import app.omibolite.media.GifTranscoder
import app.omibolite.media.ImageProcessor
import app.omibolite.media.MediaNaming
import app.omibolite.media.PinDisplay
import app.omibolite.media.QrCode
import app.omibolite.media.QrImage
import app.omibolite.media.VideoTranscoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

enum class Screen { Scan, Pick, Crop, Qr, Transfer }

sealed interface Connection {
    data object Disconnected : Connection
    data class Connecting(val name: String) : Connection
    data class Connected(val name: String, val firmware: String?) : Connection
}

enum class MediaKind { Photo, Video, Gif }

data class SelectedMedia(
    val uri: Uri,
    val kind: MediaKind,
    val preview: Bitmap,
    val durationMs: Long = 0,
    val frameCount: Int = 1,
    /** Raw GIF file, kept for the animated preview and the conversion. */
    val gifBytes: ByteArray? = null,
) {
    val isVideo: Boolean get() = kind == MediaKind.Video
}

data class TransferState(
    val label: String = "",
    val progress: Float = 0f,
    val done: Boolean = false,
    val success: Boolean = false,
)

data class UiState(
    val screen: Screen = Screen.Scan,
    val scanning: Boolean = false,
    val pins: List<ScannedPin> = emptyList(),
    val connection: Connection = Connection.Disconnected,
    val media: SelectedMedia? = null,
    val crop: CropSpec = CropSpec(),
    val clip: ClipRange = ClipRange(0, 0),
    /** Text typed on the QR screen; kept so "Back" after sending can edit it. */
    val qrText: String = "",
    /** Optional short name shown under the QR code. */
    val qrCaption: String = "",
    /** Where "Back" goes once a transfer has finished. */
    val transferFrom: Screen = Screen.Pick,
    val transfer: TransferState = TransferState(),
    val message: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx get() = getApplication<Application>()
    private val scanner = OmiboScanner(app)
    private var session: OmiboSession? = null
    private var scanJob: Job? = null
    private var transferJob: Job? = null

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val isBluetoothOn: Boolean get() = scanner.isBluetoothOn

    init {
        DebugLog.d("omibo-lite ${BuildConfig.VERSION_NAME}, Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}")
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    // ---- Scan / connect -------------------------------------------------------

    fun startScan() {
        if (scanJob?.isActive == true) return
        _state.update { it.copy(scanning = true, pins = emptyList()) }
        scanJob = viewModelScope.launch {
            try {
                withTimeoutOrNull(10_000) {
                    scanner.scan().collect { pin ->
                        if (_state.value.pins.none { it.address == pin.address }) {
                            DebugLog.d("Found pin: ${pin.name} (${pin.address}, ${pin.rssi} dBm)")
                        }
                        _state.update { s ->
                            val others = s.pins.filterNot { it.address == pin.address }
                            s.copy(pins = (others + pin).sortedByDescending { it.rssi })
                        }
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(message = e.message ?: "Scan failed") }
            } finally {
                _state.update { it.copy(scanning = false) }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
    }

    fun connect(pin: ScannedPin) {
        stopScan()
        _state.update { it.copy(connection = Connection.Connecting(pin.name)) }
        viewModelScope.launch {
            val s = OmiboSession(ctx, pin)
            try {
                s.open()
                session = s
                val fw = s.firmwareVersion()
                DebugLog.d("Firmware (A004): ${fw ?: "unreadable"}")
                _state.update { it.copy(connection = Connection.Connected(pin.name, fw), screen = Screen.Pick) }
                watchDisconnect(s)
            } catch (e: Exception) {
                DebugLog.d("Connect failed: ${e.javaClass.simpleName}: ${e.message}")
                s.close()
                _state.update {
                    it.copy(connection = Connection.Disconnected, message = "Connection failed: ${e.message}")
                }
            }
        }
    }

    private fun watchDisconnect(s: OmiboSession) = viewModelScope.launch {
        s.connected.collect { up ->
            if (!up && session === s) {
                session = null
                _state.update {
                    it.copy(
                        connection = Connection.Disconnected,
                        screen = if (it.screen == Screen.Transfer && it.transfer.done) it.screen else Screen.Scan,
                        message = if (it.screen == Screen.Transfer && !it.transfer.done) "Pin disconnected" else it.message,
                    )
                }
            }
        }
    }

    fun disconnect() {
        val s = session ?: return
        session = null
        viewModelScope.launch {
            s.unlinkAndClose()
            _state.update { it.copy(connection = Connection.Disconnected, screen = Screen.Scan) }
        }
    }

    // ---- Media ----------------------------------------------------------------

    fun onMediaPicked(uri: Uri?) {
        uri ?: return
        viewModelScope.launch {
            try {
                val type = ctx.contentResolver.getType(uri).orEmpty()
                val media = withContext(Dispatchers.IO) {
                    when {
                        type.startsWith("video/") -> {
                            val info = VideoTranscoder.probe(ctx, uri)
                            SelectedMedia(uri, MediaKind.Video, info.preview, info.durationMs)
                        }
                        type == "image/gif" -> {
                            val gif = GifTranscoder.probe(ctx, uri)
                            DebugLog.d(
                                "GIF ${gif.info.width}x${gif.info.height}, ${gif.info.frameCount} frames, " +
                                    "${gif.info.durationMs} ms"
                            )
                            if (gif.info.frameCount > 1) {
                                SelectedMedia(
                                    uri, MediaKind.Gif, gif.preview, gif.info.durationMs, gif.info.frameCount,
                                    gifBytes = gif.bytes,
                                )
                            } else {
                                // A single-frame GIF is just a picture.
                                SelectedMedia(uri, MediaKind.Photo, gif.preview)
                            }
                        }
                        else -> SelectedMedia(uri, MediaKind.Photo, ImageProcessor.load(ctx, uri, maxSide = 1280))
                    }
                }
                _state.update {
                    it.copy(
                        media = media,
                        crop = CropSpec(),
                        clip = ClipRange.initial(media.durationMs),
                        screen = Screen.Crop,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(message = "Could not open media: ${e.message}") }
            }
        }
    }

    fun updateCrop(crop: CropSpec) = _state.update { it.copy(crop = crop) }

    private var lastMovedHandle = ClipRange.Handle.Start

    fun setClip(startMs: Long, endMs: Long) {
        val media = _state.value.media ?: return
        _state.update {
            val (next, moved) = it.clip.adjust(startMs, endMs, media.durationMs)
            if (moved != null) lastMovedHandle = moved
            it.copy(clip = next)
        }
    }

    /** Shows the frame at whichever handle was released last. */
    fun refreshVideoPreview() {
        val media = _state.value.media ?: return
        val clip = _state.value.clip
        val ms = when (lastMovedHandle) {
            ClipRange.Handle.Start -> clip.startMs
            // A frame a little before the end, which is always decodable.
            ClipRange.Handle.End -> (clip.endMs - 40).coerceAtLeast(clip.startMs)
        }
        viewModelScope.launch {
            val preview = runCatching {
                withContext(Dispatchers.IO) { VideoTranscoder.probe(ctx, media.uri, ms).preview }
            }.getOrNull() ?: return@launch
            _state.update { s -> if (s.media?.uri == media.uri) s.copy(media = s.media.copy(preview = preview)) else s }
        }
    }

    fun back() = _state.update {
        when (it.screen) {
            Screen.Crop -> it.copy(screen = Screen.Pick, media = null)
            Screen.Qr -> it.copy(screen = Screen.Pick)
            Screen.Transfer -> when {
                !it.transfer.done -> it
                it.transferFrom == Screen.Qr -> it.copy(screen = Screen.Qr)
                else -> it.copy(screen = Screen.Pick, media = null)
            }
            else -> it
        }
    }

    // ---- QR code --------------------------------------------------------------

    fun openQr() = _state.update { it.copy(screen = Screen.Qr) }

    fun setQrText(text: String) = _state.update { it.copy(qrText = text.take(QrCode.MAX_CHARS + 50)) }

    fun setQrCaption(text: String) =
        _state.update { it.copy(qrCaption = text.replace('\n', ' ').take(QrCode.MAX_CAPTION_CHARS)) }

    fun sendQr() {
        val st = _state.value
        val caption = st.qrCaption.trim()
        val qr = QrCode.render(st.qrText, withCaption = caption.isNotEmpty()) as? QrCode.Result.Ok ?: return
        DebugLog.d("QR: \"${qr.text}\" (${qr.modules} modules, ${qr.modulePx} px each), caption: \"$caption\"")
        startTransfer(from = Screen.Qr) {
            val bmp = QrImage.bitmap(qr, caption)
            // Maximum quality: hard black/white edges are where JPEG artefacts show most.
            MediaNaming.imageName() to ImageProcessor.encodeJpeg(bmp, 100).also { bmp.recycle() }
        }
    }

    // ---- Transfer -------------------------------------------------------------

    fun send() {
        val st = _state.value
        val media = st.media ?: return
        startTransfer(from = Screen.Pick) {
            when (media.kind) {
                MediaKind.Video -> {
                    val out = File(ctx.cacheDir, "out.avi")
                    DebugLog.d("Video clip ${st.clip.startMs}–${st.clip.endMs} ms")
                    VideoTranscoder.transcode(
                        ctx, media.uri, st.crop, st.clip.startMs, st.clip.lengthMs, out,
                    ) { p ->
                        progress("Transcoding video…", p)
                    }
                    MediaNaming.videoName() to out.readBytes().also { out.delete() }
                }
                MediaKind.Gif -> {
                    val out = File(ctx.cacheDir, "out.avi")
                    GifTranscoder.transcode(ctx, media.uri, st.crop, out, media.gifBytes) { p ->
                        progress("Converting GIF…", p)
                    }
                    // The pin plays GIFs as video, exactly like the reference app sends them.
                    MediaNaming.videoName() to out.readBytes().also { out.delete() }
                }
                MediaKind.Photo ->
                    MediaNaming.imageName() to ImageProcessor.processStill(ctx, media.uri, st.crop)
            }
        }
    }

    /** Runs [prepare] off the main thread to get (file name, bytes), then uploads it. */
    private fun startTransfer(from: Screen, prepare: suspend () -> Pair<String, ByteArray>) {
        val s = session ?: run {
            _state.update { it.copy(message = "Not connected", screen = Screen.Scan) }
            return
        }
        _state.update {
            it.copy(screen = Screen.Transfer, transferFrom = from, transfer = TransferState("Preparing media…"))
        }
        transferJob = viewModelScope.launch {
            try {
                val (name, bytes) = withContext(Dispatchers.Default) { prepare() }
                DebugLog.d("Media ready: $name, ${bytes.size} bytes")
                val result = s.upload(
                    fileName = name,
                    data = bytes,
                    onStage = { stage ->
                        val label = when (stage) {
                            UploadStage.Handshake -> "Handshake…"
                            UploadStage.Header -> "Requesting slot on pin…"
                            UploadStage.Data -> "Sending ${bytes.size / 1024} KB…"
                            UploadStage.Verify -> "Verifying…"
                        }
                        progress(label, if (stage == UploadStage.Verify) 1f else 0f)
                    },
                    onProgress = { p -> _state.update { it.copy(transfer = it.transfer.copy(progress = p)) } },
                )
                finish(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                withContext(NonCancellable) { runCatching { s.sendCancel() } }
                _state.update { it.copy(transfer = TransferState("Cancelled", done = true)) }
                throw e
            } catch (e: Exception) {
                DebugLog.d("Transfer error: ${e.javaClass.simpleName}: ${e.message}")
                _state.update { it.copy(transfer = TransferState("Failed: ${e.message}", done = true)) }
            }
        }
    }

    fun cancelTransfer() {
        transferJob?.cancel()
    }

    private fun progress(label: String, p: Float) =
        _state.update { it.copy(transfer = TransferState(label, p)) }

    private fun finish(result: UploadResult) {
        DebugLog.d("Result: $result")
        val (ok, label) = when (result) {
            UploadResult.Success -> true to "Sent! It should now play on your pin."
            UploadResult.CancelledByDevice -> false to "Cancelled on the pin"
            UploadResult.FileCountFull -> false to "The pin's file limit is reached. Delete something on the pin."
            UploadResult.StorageFull -> false to "The pin's storage is full"
            is UploadResult.Failed -> false to result.reason
        }
        _state.update { it.copy(transfer = TransferState(label, 1f, done = true, success = ok)) }
    }

    override fun onCleared() {
        session?.close()
        session = null
    }

    companion object {
        const val MAX_VIDEO_MS = PinDisplay.VIDEO_MAX_MS
    }
}
