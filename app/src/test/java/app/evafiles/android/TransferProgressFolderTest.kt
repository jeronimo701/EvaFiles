package app.evafiles.android
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class TransferProgressFolderTest {
    @get:Rule val temp=TemporaryFolder()
    @Test fun emitsCumulativeWrittenBytesWithoutCountingVerificationReads() {
        val source=temp.newFolder("input").toPath()
        val target=temp.newFolder("output").toPath()
        Files.write(source.resolve("first.bin"),ByteArray(100_000))
        Files.write(source.resolve("second.bin"),ByteArray(13_000))
        val observed=mutableListOf<Long>()
        val copy=transferLocalFolder(source,target,"verified",false,progress={ observed.add(it) })
        assertEquals(113_000L,observed.last())
        assertTrue(observed.zipWithNext().all { (a,b)->a<b })
        assertEquals(100_000L,Files.size(copy.resolve("first.bin")))
        assertEquals(13_000L,Files.size(copy.resolve("second.bin")))
    }
}
