package app.evafiles.android
import org.junit.Assert.*
import org.junit.Test

class FilePresentationTest {
    @Test fun officeAndMediaUseSpecificMutedFamilies(){
        assertEquals(FormatKind.PDF,formatFor("guide.PdF",null).kind)
        assertEquals(FormatKind.SHEET,formatFor("table.xlsx",null).kind)
        assertEquals(FormatKind.DOCUMENT,formatFor("letter.docx",null).kind)
        assertEquals(FormatKind.IMAGE,formatFor("photo.webp",null).kind)
        assertEquals("JPEG",formatFor("x.jpeg",null).label)
    }
    @Test fun unknownKeepsExtensionAndGenericStyle(){
        assertEquals(FileFormat("ABV",FormatKind.GENERIC),formatFor("example.abv","application/octet-stream"))
        assertEquals(FileFormat(null,FormatKind.GENERIC),formatFor(".nomedia",null))
        assertEquals(FileFormat(null,FormatKind.GENERIC),formatFor("folder.pdf",null,true))
        assertNull(extensionLabel("bad.abc def"))
    }
    @Test fun apkRecognitionOnlyExplicitRegularFilename(){
        assertTrue(isApkFile("app.APK"))
        assertFalse(isApkFile("app.apk.zip"))
        assertFalse(isApkFile("folder.apk",true))
        assertFalse(isApkFile(".apk"))
        assertEquals(FormatKind.APK,formatFor("app.apk",null).kind)
    }
}
