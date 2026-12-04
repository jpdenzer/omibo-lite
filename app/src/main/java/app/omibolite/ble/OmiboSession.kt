package app.omibolite.ble

import android.content.Context
import app.omibolite.DebugLog
import app.omibolite.ble.OmiboProtocol.HeaderResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

sealed interface UploadResult {
    data object Success : UploadResult
    data object CancelledByDevice : UploadResult
    data object FileCountFull : UploadResult
    data object StorageFull : UploadResult
    data class Failed(val reason: String) : UploadResult
}

enum class UploadStage { Handshake, Header, Data, Verify }

/**
 * One connection to a pin, implementing the upload sequence from docs/PROTOCOL.md.
 */
class OmiboSession(context: Context, pin: ScannedPin) {

    private val gatt = GattClient(context.applicationContext, pin.device)
    private val svc = OmiboProtocol.SERVICE

    val connected: StateFlow<Boolean> get() = gatt.connected
    var chunkSize: Int = OmiboProtocol.chunkSize(23)
        private set

    suspend fun open() {
        DebugLog.d("Connecting to ${gatt.address}…")
        gatt.connect()
        DebugLog.d("Connected")
        val mtu = gatt.requestMtu(OmiboProtocol.REQUESTED_MTU)
        chunkSize = OmiboProtocol.chunkSize(mtu)
        DebugLog.d("MTU $mtu → chunk size $chunkSize")
        gatt.discoverServices()
        gatt.dumpServices().forEach { DebugLog.d(it) }
        if (gatt.service(svc) == null) {
            gatt.close()
            throw GattException("Omibo service not found. Is this an Omibo pin?")
        }
    }

    /** Best-effort read of the firmware version string (A004). */
    suspend fun firmwareVersion(): String? = runCatching {
        val raw = gatt.read(svc, OmiboProtocol.CHAR_FW_VERSION)
        val text = OmiboProtocol.decode(raw)
        if (text.isNotEmpty() && text.all { it.code in 0x20..0x7e }) text
        else raw.joinToString("") { "%02X".format(it) }
    }.getOrNull()

    suspend fun upload(
        fileName: String,
        data: ByteArray,
        onStage: (UploadStage) -> Unit = {},
        onProgress: (Float) -> Unit = {},
    ): UploadResult = coroutineScope {
        // 1. Challenge / echo handshake.
        onStage(UploadStage.Handshake)
        DebugLog.d("Upload $fileName (${data.size} B)")
        val challenge = gatt.read(svc, OmiboProtocol.CHAR_CHALLENGE)
        DebugLog.d("A001 challenge = ${DebugLog.show(challenge)}")
        gatt.write(svc, OmiboProtocol.CHAR_TOKEN, challenge)
        DebugLog.d("A002 token echoed")

        // 2. Header: "<name>:<size>", then check the result characteristic.
        onStage(UploadStage.Header)
        val md5 = OmiboProtocol.md5(data)
        retry(times = 9, delayMs = 150) {
            gatt.write(svc, OmiboProtocol.CHAR_FILE_HEADER, OmiboProtocol.fileHeader(fileName, data.size))
        }
        DebugLog.d("A003 header sent: $fileName:${data.size}")
        delay(400)
        when (val r = readHeaderResult()) {
            HeaderResult.Accepted -> Unit
            HeaderResult.FileCountFull -> return@coroutineScope UploadResult.FileCountFull
            HeaderResult.StorageFull -> return@coroutineScope UploadResult.StorageFull
            is HeaderResult.Unknown -> return@coroutineScope UploadResult.Failed("Pin rejected header: '${r.raw}'")
        }
        if (!awaitFilenameEcho(fileName)) {
            sendCancel()
            return@coroutineScope UploadResult.Failed("Pin did not acknowledge file name")
        }

        // 3. Watch the control characteristic for a device-side cancel.
        val deviceCancelled = AtomicBoolean(false)
        val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
            gatt.notifications
                .filter { it.characteristic == OmiboProtocol.CHAR_CONTROL }
                .collect {
                    DebugLog.d("A007 notify = ${DebugLog.show(it.value)}")
                    if (OmiboProtocol.decode(it.value) == OmiboProtocol.EVENT_DEVICE_CANCEL) deviceCancelled.set(true)
                }
        }
        try {
            runCatching { gatt.setNotifications(svc, OmiboProtocol.CHAR_CONTROL, true) }

            // 4. Raw data chunks.
            onStage(UploadStage.Data)
            val total = OmiboProtocol.chunkCount(data.size, chunkSize)
            DebugLog.d("Sending $total chunks to DCBA")
            val started = System.currentTimeMillis()
            for (i in 0 until total) {
                coroutineContext.ensureActive()
                if (deviceCancelled.get()) {
                    DebugLog.d("Pin cancelled at chunk $i/$total")
                    return@coroutineScope UploadResult.CancelledByDevice
                }
                val chunk = OmiboProtocol.chunk(data, i, chunkSize)
                retry(times = 5, delayMs = 20) { gatt.write(svc, OmiboProtocol.CHAR_FILE_DATA, chunk) }
                if (i > 0 && i % OmiboProtocol.PACE_EVERY_N_CHUNKS == 0) delay(OmiboProtocol.PACE_DELAY_MS)
                onProgress((i + 1).toFloat() / total)
            }

            val secs = (System.currentTimeMillis() - started) / 1000.0
            DebugLog.d("All chunks sent in ${"%.1f".format(secs)} s (${"%.1f".format(data.size / 1024.0 / secs)} KB/s)")

            // 5. End marker with MD5, then wait for "DONE".
            onStage(UploadStage.Verify)
            gatt.write(svc, OmiboProtocol.CHAR_FILE_DATA, OmiboProtocol.endMarker(md5))
            DebugLog.d("End marker sent, md5=${md5.joinToString("") { "%02x".format(it) }}")
            delay(200)
            val status = awaitFinalStatus()
            DebugLog.d("Final status: ${status.ifEmpty { "(empty)" }}")
            if (status == OmiboProtocol.STATUS_DONE) UploadResult.Success
            else UploadResult.Failed("Pin reported '${status.ifEmpty { "no answer" }}' after transfer")
        } catch (t: Throwable) {
            DebugLog.d("Upload aborted: ${t.javaClass.simpleName}: ${t.message}")
            runCatching { sendCancel() }
            throw t
        } finally {
            watcher.cancel()
            runCatching { gatt.setNotifications(svc, OmiboProtocol.CHAR_CONTROL, false) }
        }
    }

    suspend fun sendCancel() {
        DebugLog.d("Sending __CANCEL")
        gatt.write(svc, OmiboProtocol.CHAR_FILE_DATA, OmiboProtocol.CANCEL_MARKER)
    }

    /** Polite disconnect: send "_UNLINK_", wait for the pin, then close. */
    suspend fun unlinkAndClose() {
        runCatching {
            gatt.write(svc, OmiboProtocol.CHAR_CONTROL, OmiboProtocol.UNLINK_COMMAND, preferNoResponse = true)
            delay(800)
        }
        gatt.close()
    }

    fun close() = gatt.close()

    private suspend fun readHeaderResult(): HeaderResult {
        var last: HeaderResult = HeaderResult.Unknown("")
        repeat(5) {
            val raw = gatt.read(svc, OmiboProtocol.CHAR_HEADER_RESULT)
            DebugLog.d("A008 result = ${DebugLog.show(raw)}")
            last = OmiboProtocol.parseHeaderResult(raw)
            if (last !is HeaderResult.Unknown) return last
            delay(300)
        }
        return last
    }

    private suspend fun awaitFilenameEcho(fileName: String): Boolean {
        repeat(5) {
            val raw = gatt.read(svc, OmiboProtocol.CHAR_FILE_HEADER)
            DebugLog.d("A003 echo = ${DebugLog.show(raw)}")
            if (OmiboProtocol.decode(raw) == fileName) return true
            delay(300)
        }
        return false
    }

    private suspend fun awaitFinalStatus(): String {
        var last = ""
        repeat(15) {
            val raw = gatt.read(svc, OmiboProtocol.CHAR_FILE_DATA)
            DebugLog.d("DCBA read = ${DebugLog.show(raw)}")
            last = OmiboProtocol.decode(raw)
            if (last == OmiboProtocol.STATUS_DONE || last == "FAIL" || last == "FAILED") return last
            delay(300)
        }
        return last
    }

    private suspend fun retry(times: Int, delayMs: Long, block: suspend () -> Unit) {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: GattException) {
                DebugLog.d("Retry ${attempt + 1}/$times after: ${e.message}")
                if (++attempt > times || !gatt.connected.value) throw e
                delay(delayMs)
            }
        }
    }
}

