package app.evafiles.android

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

class NetworkStorageTest {
    @Test fun wifiPinsFailClosed() {
        assertTrue(allowsWifi(null, null))
        assertTrue(allowsWifi("home", "home"))
        assertFalse(allowsWifi("home", "office"))
        assertFalse(allowsWifi("home", null))
    }

    @Test fun interruptedWifiDoesNotWriteNextChunk() {
        var active = true
        val guard = NetworkScope(null) { if (!active) throw IOException("network changed") }
        val input = object : InputStream() {
            override fun read(): Int = error("Unexpected single byte read")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                active = false
                b[off] = 99
                return 1
            }
        }
        val result = ByteArrayOutputStream()
        assertThrows(IOException::class.java) { guardedCopy(guard, input, result) }
        assertEquals(0, result.size())
    }

    @Test fun verifiedCopyAndNames() {
        val input = byteArrayOf(0, 1, 92, -1)
        val target = ByteArrayOutputStream()
        assertEquals(4L, guardedCopy(NetworkScope(null) {}, ByteArrayInputStream(input), target))
        assertArrayEquals(input, target.toByteArray())
        listOf(".", "..", "a/b", "a\\b", "a\r\nb", "").forEach { assertFalse(isNetworkName(it)) }
        assertTrue(isNetworkName("Смета 2026.txt"))
        assertEquals("/a/\\?\\*.txt", sftpPath(listOf("a", "?*.txt")))
        assertEquals("SHA256:47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU", fingerprintSshKey(byteArrayOf()))
    }

    @Test fun ftpLoopback() {
        val port = System.getenv("EVAFILES_FTP_TEST_PORT")?.toIntOrNull()
        assumeTrue("Run with a loopback fixture", port != null)
        val share = NetworkShare(label = "Fixture", protocol = NetworkProtocol.FTP, host = "127.0.0.1", port = port!!, user = "fixture")
        val scope = NetworkScope(null) {}
        assertTrue(ftpList(scope, share, emptyList(), "test-only").any { it.name == "readme.txt" && !it.isDirectory })
        val output = ByteArrayOutputStream()
        assertEquals(11, ftpDownload(scope, share, listOf("readme.txt"), "test-only", output).toInt())
        assertEquals("local only\n", output.toString("UTF-8"))
    }

    @Test fun sftpLoopbackAndBadFingerprint() {
        val port = System.getenv("EVAFILES_SFTP_TEST_PORT")?.toIntOrNull()
        val key = System.getenv("EVAFILES_SFTP_TEST_KEY")
        assumeTrue("Run with a loopback fixture", port != null && key != null)
        val share = NetworkShare(label = "Fixture", protocol = NetworkProtocol.SFTP, host = "127.0.0.1", port = port!!, user = "fixture", expectedHostKey = key)
        val scope = NetworkScope(null) {}
        assertTrue(sftpList(scope, share, emptyList(), "test-only").any { it.name == "readme.txt" && !it.isDirectory })
        val output = ByteArrayOutputStream()
        assertEquals(11, sftpDownload(scope, share, listOf("readme.txt"), "test-only", output).toInt())
        assertEquals("local only\n", output.toString("UTF-8"))
        assertThrows(IOException::class.java) {
            sftpList(scope, share.copy(expectedHostKey = fingerprintSshKey(byteArrayOf())), emptyList(), "test-only")
        }
    }
}
