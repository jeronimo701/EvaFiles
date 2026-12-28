package app.evafiles.android

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SecureDirectoryStream
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrashExpiryTest {
    private fun writeText(path:Path,text:String):Path = Files.write(path,text.toByteArray(Charsets.UTF_8))
    private fun readText(path:Path):String = String(Files.readAllBytes(path),Charsets.UTF_8)
    @get:Rule val temp=TemporaryFolder()
    private val moved=1_800_000_000_000L
    private val span=TrashExpiry.RETENTION_MS

    private fun root():Path = temp.newFolder("volume").toPath().toRealPath()
    private fun secure(root:Path) = Files.newDirectoryStream(root).use { it is SecureDirectoryStream<Path> }

    @Test fun sevenFullDaysFromMove() {
        assertFalse(TrashExpiry.expired(moved,moved+span-1))
        assertFalse(TrashExpiry.expired(moved,moved+6*24*3600_000L+23*3600_000L))
        assertTrue(TrashExpiry.expired(moved,moved+span))
    }

    @Test fun rejectUnknownFutureAndOverflowingTime() {
        assertFalse(TrashExpiry.expired(0,moved))
        assertFalse(TrashExpiry.expired(-1,moved))
        assertFalse(TrashExpiry.expired(moved+1,moved))
        assertFalse(TrashExpiry.expired(Long.MAX_VALUE,moved))
        assertFalse(TrashExpiry.expired(moved,Long.MIN_VALUE))
    }

    private fun item(root:Path,id:String,original:Path):Path {
        val wrapper=Files.createDirectories(root.resolve(".EvaFilesTrash/item-"+id))
        writeText(wrapper.resolve(".eva-original-path"),original.toString())
        writeText(wrapper.resolve(original.fileName),"synthetic payload")
        return wrapper
    }

    @Test fun missingPrivateRecordKeepsLegacyWrapper() {
        val root=root()
        val privateStore=temp.newFolder("private").toPath()
        val wr=item(root,"legacy",root.resolve("test.txt"))
        assertEquals(0,TrashExpiry.purge(privateStore,root,moved+2*span))
        assertTrue(Files.exists(wr.resolve("test.txt")))
    }

    @Test fun expiryOnlyDeletesEligibleUnchangedWrapperOnSecureFilesystem() {
        val root=root();assumeTrue(secure(root))
        val privateStore=temp.newFolder("private").toPath()
        val first=root.resolve("old.txt")
        val second=root.resolve("late.txt")
        val future=root.resolve("future.txt")
        val changed=root.resolve("changed.txt")
        val w1=item(root,"first",first)
        val w2=item(root,"second",second)
        val w3=item(root,"third",future)
        val w4=item(root,"changed",changed)
        TrashExpiry.remember(privateStore,root,w1,first,moved)
        TrashExpiry.remember(privateStore,root,w2,second,moved+3600000L)
        TrashExpiry.remember(privateStore,root,w3,future,moved+2*span)
        TrashExpiry.remember(privateStore,root,w4,changed,moved)
        writeText(w4.resolve("unknown.txt"),"do not touch")
        assertEquals(0,TrashExpiry.purge(privateStore,root,moved+span-1))
        assertEquals(1,TrashExpiry.purge(privateStore,root,moved+span))
        assertFalse(Files.exists(w1))
        assertTrue(Files.exists(w2))
        assertTrue(Files.exists(w3))
        assertEquals("do not touch",readText(w4.resolve("unknown.txt")))
    }

    @Test fun malformedAndEscapingMarkersNeverRemoveAnything() {
        val root=root();assumeTrue(secure(root))
        val records=temp.newFolder("private").toPath()
        val outside=writeText(temp.root.toPath().resolve("outside.txt"),"outside")
        val outsideMarker=item(root,"outside",outside)
        TrashExpiry.remember(records,root,outsideMarker,outside,moved)
        val corrupt=item(root,"corrupt",root.resolve("corrupt.txt"))
        TrashExpiry.remember(records,root,corrupt,root.resolve("corrupt.txt"),moved)
        Files.newDirectoryStream(records).use { for (record in it) writeText(record,"bad timestamp and record") }
        assertEquals(0,TrashExpiry.purge(records,root,moved+2*span))
        assertTrue(Files.exists(outsideMarker))
        assertTrue(Files.exists(corrupt))
        assertEquals("outside",readText(outside))
    }

    @Test fun neverFollowsPayloadOrOriginalSymlinks() {
        val root=root();assumeTrue(secure(root))
        val records=temp.newFolder("private").toPath()
        val outside=writeText(temp.root.toPath().resolve("outside.txt"),"outside")
        val original=root.resolve("symlink.txt")
        val wr=item(root,"symlink",original)
        TrashExpiry.remember(records,root,wr,original,moved)
        Files.createSymbolicLink(original,outside)
        val p=root.resolve("payload.txt")
        val wrapper=item(root,"payload",p)
        TrashExpiry.remember(records,root,wrapper,p,moved)
        Files.delete(wrapper.resolve("payload.txt"));Files.createSymbolicLink(wrapper.resolve("payload.txt"),outside)
        assertEquals(0,TrashExpiry.purge(records,root,moved+2*span))
        assertTrue(Files.exists(wr))
        assertTrue(Files.isSymbolicLink(wrapper.resolve("payload.txt")))
        assertEquals("outside",readText(outside))
    }
}
