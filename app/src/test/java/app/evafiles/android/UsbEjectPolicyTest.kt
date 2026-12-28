package app.evafiles.android

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UsbEjectPolicyTest {
    @get:Rule val temp=TemporaryFolder()

    @Test fun failClosedWithoutMatchingUsbEvidence() {
        assertTrue(UsbEjectPolicy.diskLabel("USB-накопитель"))
        assertTrue(UsbEjectPolicy.diskLabel(" Usb Drive "))
        assertFalse(UsbEjectPolicy.diskLabel("Моя флешка"))
        assertFalse(UsbEjectPolicy.diskLabel("SD card"))
        assertFalse(UsbEjectPolicy.diskLabel("USB SD card"))
        assertFalse(UsbEjectPolicy.associationIsUnambiguous(0,0,0))
        assertFalse(UsbEjectPolicy.associationIsUnambiguous(1,1,0))
        assertFalse(UsbEjectPolicy.associationIsUnambiguous(2,1,1))
        assertFalse(UsbEjectPolicy.associationIsUnambiguous(1,1,2))
        assertTrue(UsbEjectPolicy.associationIsUnambiguous(2,2,2))
    }

    @Test fun onlyNamedTopLevelFoldersAndHiddenContentsCount() {
        val root=temp.newFolder("usb").canonicalFile
        val allowed=File(root,"DCIM").apply { mkdir() }
        assertEquals(allowed,UsbEjectPolicy.directChild(root,"DCIM"))
        assertEquals(File(root,"Android"),UsbEjectPolicy.directChild(root,"Android"))
        assertTrue(UsbEjectPolicy.defaultChecked("Android"))
        assertFalse(UsbEjectPolicy.defaultChecked("DCIM"))
        assertFalse(UsbEjectPolicy.markerAllowed("Android",arrayOf(".nomedia")))
        assertTrue(UsbEjectPolicy.markerAllowed("DCIM",arrayOf(".nomedia")))
        assertEquals(File(root,"Sounds"),UsbEjectPolicy.directChild(root,"Sounds"))
        assertNull(UsbEjectPolicy.directChild(root,"\$RECYCLE.BIN"))
        assertNull(UsbEjectPolicy.directChild(root,"System Volume Information"))
        assertTrue(UsbEjectPolicy.empty(allowed.list()))
        File(allowed,".hidden").writeText("keep")
        assertFalse(UsbEjectPolicy.empty(allowed.list()))
        assertFalse(UsbEjectPolicy.empty(null))
        listOf("android", "Android/data","Android/obb","nested/DCIM","../DCIM","DCIM/..","DCIM\\..",".","Archive").forEach {
            assertNull(UsbEjectPolicy.directChild(root,it))
        }
        val another=File(root,"Pictures")
        another.mkdir()
        File(another,"Vacation").mkdir()
        assertFalse(UsbEjectPolicy.empty(another.list()))
        assertTrue(allowed.exists())
    }

    @Test fun recognizesRealNamedUsbWithoutGuessingAmbiguousVolumes() {
        val label="USB-диск FORESEE"
        assertTrue(UsbEjectPolicy.namedEligible(label,1,1,"ABCD-1234"))
        assertFalse(UsbEjectPolicy.namedEligible(label,2,1,"ABCD-1234"))
        assertFalse(UsbEjectPolicy.namedEligible(label,1,2,"ABCD-1234"))
        assertFalse(UsbEjectPolicy.namedEligible(label,1,0,"ABCD-1234"))
        assertFalse(UsbEjectPolicy.namedEligible(label,1,1,null))
        assertFalse(UsbEjectPolicy.namedEligible("USB-диск microSD",1,1,"ABCD-1234"))
        assertFalse(UsbEjectPolicy.namedEligible("SD card",1,1,"ABCD-1234"))
    }
    @Test fun keepsReadOnlyOrChangedVolumeOutOfCleanup() {
        assertFalse(UsbEjectPolicy.canPlan(true,false) { error("read-only should not enumerate") })
        assertFalse(UsbEjectPolicy.canPlan(false,true) { error("permission missing should not enumerate") })
        assertFalse(UsbEjectPolicy.canPlan(true,true) { false })
        assertTrue(UsbEjectPolicy.canPlan(true,true) { true })
    }

    @Test fun manualSelectionStaysUnderExactVolumeRoot() {
        assertTrue(UsbEjectPolicy.within("/storage/ABCD-1234","/storage/ABCD-1234"))
        assertTrue(UsbEjectPolicy.within("/storage/ABCD-1234/Documents","/storage/ABCD-1234"))
        assertFalse(UsbEjectPolicy.within("/storage/ABCD-12345","/storage/ABCD-1234"))
        assertFalse(UsbEjectPolicy.within("/storage/emulated/0","/storage/ABCD-1234"))
    }

    @Test fun inventoryRulesKeepSystemFoldersAndNonemptyOut() {
        assertTrue(UsbEjectPolicy.protection("\$RECYCLE.BIN"))
        assertTrue(UsbEjectPolicy.protection("System Volume Information"))
        assertFalse(UsbEjectPolicy.eligibleContents("Android",arrayOf(".nomedia")))
        assertFalse(UsbEjectPolicy.eligibleContents("Pictures",arrayOf(".hidden")))
        assertFalse(UsbEjectPolicy.eligibleContents("Pictures",arrayOf(".nomedia","photo.jpg")))
        assertTrue(UsbEjectPolicy.eligibleContents("Pictures",arrayOf(".nomedia")))
        assertTrue(UsbEjectPolicy.eligibleContents("Android",emptyArray()))
    }
    @Test fun thumbnailsSignatureStaysSeparateFromNormalEmptiness() {
        assertTrue(UsbEjectPolicy.thumbnailPattern("Music",arrayOf(".thumbnails")))
        assertFalse(UsbEjectPolicy.thumbnailPattern("Android",arrayOf(".thumbnails")))
        assertFalse(UsbEjectPolicy.thumbnailPattern("Pictures",arrayOf(".thumbnails","hiddenAlbum")))
        assertFalse(UsbEjectPolicy.thumbnailPattern("Pictures",arrayOf(".Thumbnails")))
        assertFalse(UsbEjectPolicy.eligibleContents("Pictures",arrayOf(".thumbnails")))
    }
    @Test fun onlyExactSoleMarker() {
        assertTrue(UsbEjectPolicy.soleMarker(arrayOf(".nomedia")))
        listOf(emptyArray(),arrayOf(".NoMedia"),arrayOf("Thumbs.db"),arrayOf(".nomedia","other"),
            arrayOf("other",".nomedia"),arrayOf(".nomedia",".hidden")).forEach {
            assertFalse(UsbEjectPolicy.soleMarker(it))
        }
    }

    @Test fun symlinkNeverBecomesCandidateWhenFilesystemSupportsLinks() {
        val root=temp.newFolder("usb").canonicalFile
        val outside=temp.newFolder("keep").canonicalFile
        val link=File(root,"Documents")
        org.junit.Assume.assumeTrue(runCatching { Files.createSymbolicLink(link.toPath(),outside.toPath()) }.isSuccess)
        assertNull(UsbEjectPolicy.directChild(root,"Documents"))
        assertTrue(outside.exists())
    }
}