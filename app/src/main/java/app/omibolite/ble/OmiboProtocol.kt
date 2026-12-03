package app.omibolite.ble

import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.math.min

/**
 * Wire-level constants and framing for the Omibo pin.
 * See docs/PROTOCOL.md for the full description. Everything in here is pure
 * Kotlin with no Android dependencies, so it can be unit-tested on the JVM.
 */
object OmiboProtocol {

    /** Substring of the advertised local name that identifies a pin. */
    const val DEVICE_NAME_TAG = "YWYB_PJ"

    const val REQUESTED_MTU = 512
    const val MAX_CHUNK = 507
    private const val MTU_MARGIN = 5

    /** Pacing used by the reference app on generic Android devices. */
    const val PACE_EVERY_N_CHUNKS = 40
    const val PACE_DELAY_MS = 10L

    /** 16-bit short UUID expanded with the Bluetooth base UUID. */
    fun uuid16(short: Int): UUID =
        UUID.fromString(String.format(Locale.ROOT, "0000%04x-0000-1000-8000-00805f9b34fb", short))

    val SERVICE: UUID = uuid16(0xABCD)
    val CHAR_CHALLENGE: UUID = uuid16(0xA001)
    val CHAR_TOKEN: UUID = uuid16(0xA002)
    val CHAR_FILE_HEADER: UUID = uuid16(0xA003)
    val CHAR_FW_VERSION: UUID = uuid16(0xA004)
    val CHAR_CONTROL: UUID = uuid16(0xA007)
    val CHAR_HEADER_RESULT: UUID = uuid16(0xA008)
    val CHAR_HARDWARE_ID: UUID = uuid16(0xA009)
    val CHAR_FILE_DATA: UUID = uuid16(0xDCBA)
    val CCCD: UUID = uuid16(0x2902)

    val CANCEL_MARKER: ByteArray = "__CANCEL".toByteArray(Charsets.UTF_8)
    val UNLINK_COMMAND: ByteArray = "_UNLINK_".toByteArray(Charsets.UTF_8)
    private val END_PREFIX: ByteArray = "__END".toByteArray(Charsets.UTF_8)

    const val STATUS_DONE = "DONE"
    const val EVENT_DEVICE_CANCEL = "file_cancel"

    fun isOmiboName(name: String?): Boolean = name?.contains(DEVICE_NAME_TAG) == true

    /** Chunk payload size for a negotiated ATT MTU. */
    fun chunkSize(mtu: Int): Int = min(MAX_CHUNK, mtu - MTU_MARGIN).coerceAtLeast(1)

    fun chunkCount(totalBytes: Int, chunkSize: Int): Int =
        if (totalBytes == 0) 0 else (totalBytes + chunkSize - 1) / chunkSize

    fun chunk(data: ByteArray, index: Int, chunkSize: Int): ByteArray {
        val from = index * chunkSize
        require(from in data.indices) { "chunk $index out of range" }
        return data.copyOfRange(from, min(from + chunkSize, data.size))
    }

    /** `"<name>:<size>"`, written to [CHAR_FILE_HEADER]. */
    fun fileHeader(fileName: String, sizeBytes: Int): ByteArray {
        require(':' !in fileName) { "file name must not contain ':'" }
        return "$fileName:$sizeBytes".toByteArray(Charsets.UTF_8)
    }

    /** `"__END"` followed by the 16-byte MD5 of the whole file. */
    fun endMarker(md5: ByteArray): ByteArray {
        require(md5.size == 16) { "MD5 digest must be 16 bytes" }
        return END_PREFIX + md5
    }

    fun md5(data: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(data)

    fun decode(value: ByteArray?): String = value?.toString(Charsets.UTF_8)?.trim('\u0000', ' ') ?: ""

    sealed interface HeaderResult {
        data object Accepted : HeaderResult
        data object FileCountFull : HeaderResult
        data object StorageFull : HeaderResult
        data class Unknown(val raw: String) : HeaderResult
    }

    fun parseHeaderResult(value: ByteArray?): HeaderResult = when (val s = decode(value)) {
        "success" -> HeaderResult.Accepted
        "file_full" -> HeaderResult.FileCountFull
        "space_full" -> HeaderResult.StorageFull
        else -> HeaderResult.Unknown(s)
    }
}
