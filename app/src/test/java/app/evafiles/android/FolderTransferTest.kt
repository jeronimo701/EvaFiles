package app.evafiles.android

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.nio.file.FileAlreadyExistsException

class FolderTransferTest {
    @Rule @JvmField val temp = TemporaryFolder()

    @Test fun nestedCopyKeepsSourceAndEmptyFolders() {
        val src=temp.newFolder("from").toPath()
        val dest=temp.newFolder("to").toPath()
        val data=byteArrayOf(0,39,-1)
        Files.createDirectory(src.resolve("empty"))
        Files.createDirectories(src.resolve("deep/child"))
        Files.write(src.resolve("deep/child/data"),data)
        val copy=transferLocalFolder(src,dest,"verified",false)
        assertArrayEquals(data,Files.readAllBytes(copy.resolve("deep/child/data")))
        assertArrayEquals(data,Files.readAllBytes(src.resolve("deep/child/data")))
        assertTrue(Files.isDirectory(copy.resolve("empty")))
    }

    @Test fun rejectsDescendantAndExistingFolderWithoutRemovingFiles() {
        val src=temp.newFolder("from").toPath()
        val dest=temp.newFolder("to").toPath()
        val inside=Files.createDirectory(src.resolve("inside"))
        val taken=Files.createDirectory(dest.resolve("taken"))
        Files.write(taken.resolve("keep"),byteArrayOf(1))
        assertThrows(IOException::class.java) { transferLocalFolder(src,inside,"no",false) }
        assertFalse(Files.exists(inside.resolve("no")))
        assertThrows(FileAlreadyExistsException::class.java) { transferLocalFolder(src,dest,"taken",true) }
        assertTrue(Files.exists(taken.resolve("keep")))
        assertTrue(Files.isDirectory(src))
    }

    @Test fun atomicMoveLeavesOneIntactDirectoryOrFailsClosed() {
        val src=temp.newFolder("from").toPath()
        val dest=temp.newFolder("to").toPath()
        val sample=byteArrayOf(10,32,14)
        Files.write(src.resolve("contents"),sample)
        val result=runCatching { transferLocalFolder(src,dest,"moved",true) }
        if(result.isSuccess) {
            assertFalse(Files.exists(src))
            assertArrayEquals(sample,Files.readAllBytes(result.getOrThrow().resolve("contents")))
        } else {
            assertArrayEquals(sample,Files.readAllBytes(src.resolve("contents")))
            val reserve=dest.resolve("moved")
            if(Files.exists(reserve)) Files.list(reserve).use { assertEquals(0L,it.count()) }
        }
    }

    @Test fun disablingValidationMidCopyNeverDeletesSource() {
        val src=temp.newFolder("from").toPath()
        val dest=temp.newFolder("to").toPath()
        Files.write(src.resolve("kept"),byteArrayOf(1))
        assertThrows(IOException::class.java) {
            transferLocalFolder(src,dest,"no",false){ if(it==src.resolve("kept")) throw IOException("access revoked") }
        }
        assertTrue(Files.exists(src.resolve("kept")))
    }

}
