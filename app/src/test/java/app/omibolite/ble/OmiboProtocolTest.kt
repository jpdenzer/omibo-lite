package app.omibolite.ble

import app.omibolite.ble.OmiboProtocol.HeaderResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OmiboProtocolTest {

    @Test fun uuidsUseBluetoothBase() {
        assertEquals("0000abcd-0000-1000-8000-00805f9b34fb", OmiboProtocol.SERVICE.toString())
        assertEquals("0000dcba-0000-1000-8000-00805f9b34fb", OmiboProtocol.CHAR_FILE_DATA.toString())
        assertEquals("0000a008-0000-1000-8000-00805f9b34fb", OmiboProtocol.CHAR_HEADER_RESULT.toString())
    }

    @Test fun nameFilter() {
        assertTrue(OmiboProtocol.isOmiboName("YWYB_PJ_1234"))
        assertTrue(!OmiboProtocol.isOmiboName("Other"))
        assertTrue(!OmiboProtocol.isOmiboName(null))
    }

    @Test fun chunkSizeFollowsMtu() {
        assertEquals(507, OmiboProtocol.chunkSize(512))
        assertEquals(507, OmiboProtocol.chunkSize(517))
        assertEquals(18, OmiboProtocol.chunkSize(23))
        assertEquals(180, OmiboProtocol.chunkSize(185))
    }

    @Test fun chunkingCoversAllBytes() {
        val data = ByteArray(1200) { it.toByte() }
        val size = 507
        val n = OmiboProtocol.chunkCount(data.size, size)
        assertEquals(3, n)
        val rebuilt = (0 until n).map { OmiboProtocol.chunk(data, it, size) }
        assertEquals(listOf(507, 507, 186), rebuilt.map { it.size })
        assertArrayEquals(data, rebuilt.reduce { a, b -> a + b })
        assertEquals(0, OmiboProtocol.chunkCount(0, size))
    }

    @Test fun header() {
        assertEquals("image_abcde1.jpg:4821", String(OmiboProtocol.fileHeader("image_abcde1.jpg", 4821)))
    }

    @Test fun endMarkerLayout() {
        val md5 = OmiboProtocol.md5("hello".toByteArray())
        val m = OmiboProtocol.endMarker(md5)
        assertEquals(21, m.size)
        assertArrayEquals(byteArrayOf(0x5F, 0x5F, 0x45, 0x4E, 0x44), m.copyOfRange(0, 5))
        assertArrayEquals(md5, m.copyOfRange(5, 21))
        // Known MD5 of "hello"
        assertEquals("5d41402abc4b2a76b9719d911017c592", md5.joinToString("") { "%02x".format(it) })
    }

    @Test fun headerResults() {
        assertEquals(HeaderResult.Accepted, OmiboProtocol.parseHeaderResult("success".toByteArray()))
        assertEquals(HeaderResult.FileCountFull, OmiboProtocol.parseHeaderResult("file_full".toByteArray()))
        assertEquals(HeaderResult.StorageFull, OmiboProtocol.parseHeaderResult("space_full".toByteArray()))
        assertEquals(HeaderResult.Unknown("?"), OmiboProtocol.parseHeaderResult("?".toByteArray()))
    }

    @Test fun markers() {
        assertEquals("__CANCEL", String(OmiboProtocol.CANCEL_MARKER))
        assertEquals("_UNLINK_", String(OmiboProtocol.UNLINK_COMMAND))
    }
}
