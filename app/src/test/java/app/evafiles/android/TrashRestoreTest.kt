package app.evafiles.android

import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrashRestoreTest {
    @get:Rule val fixture=TemporaryFolder()
    private fun setup(): Triple<java.nio.file.Path,java.nio.file.Path,java.nio.file.Path> {
        val base=fixture.newFolder("phone").toPath().toRealPath()
        val slot=Files.createDirectories(base.resolve(".EvaFilesTrash/item-fixture"))
        val source=Files.write(slot.resolve("note.txt"),byteArrayOf(1,2,3))
        val target=Files.createDirectory(base.resolve("Documents")).resolve("note.txt")
        return Triple(base,source,target)
    }
    @Test fun restoresToOriginalWithoutCopy() {
        val (base,source,target)=setup()
        restoreTrashPath(source,target,base)
        assertFalse(Files.exists(source))
        assertArrayEquals(byteArrayOf(1,2,3),Files.readAllBytes(target))
    }
    @Test fun existingFileIsNotOverwritten() {
        val (base,source,target)=setup()
        Files.write(target,byteArrayOf(9))
        try { restoreTrashPath(source,target,base); fail("Must reject existing target") } catch (_:IOException) { }
        assertArrayEquals(byteArrayOf(1,2,3),Files.readAllBytes(source))
        assertArrayEquals(byteArrayOf(9),Files.readAllBytes(target))
    }
    @Test fun outsideVolumeAndMissingParentLeaveSourceUntouched() {
        val (base,source,_)=setup()
        val outside=fixture.newFolder("other").toPath().resolve("note.txt")
        for(target in listOf(outside,base.resolve("missing/note.txt"))) {
            try { restoreTrashPath(source,target,base); fail("Must reject unsafe target") } catch (_:IOException) { }
            assertArrayEquals(byteArrayOf(1,2,3),Files.readAllBytes(source))
            assertFalse(Files.exists(target))
        }
    }
}
