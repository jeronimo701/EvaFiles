package app.evafiles.android

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ArchiveToolsTest {
    private fun withZip(vararg names:String, block:(ZipFile)->Unit) {
        val file=File.createTempFile("eva-zip-test",".zip")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                for(name in names) {
                    zip.putNextEntry(ZipEntry(name))
                    if(!name.endsWith("/")) zip.write("check".toByteArray())
                    zip.closeEntry()
                }
            }
            ZipFile(file).use(block)
        } finally { file.delete() }
    }
    @Test fun zipBrowseInfersNestedFoldersAndReadsExactBytes() {
        withZip("a/b/first.txt","a/second.log","empty/","docs/пример.md") { zip ->
            val rows=zipIndex(zip)
            assertEquals(listOf("a","docs","empty"),rows.filter{it.parent==""}.map{it.label})
            assertTrue(rows.single{it.path=="a/b"}.directory)
            val out=ByteArrayOutputStream()
            extractZipEntry(zip,"a/b/first.txt",out,100)
            assertEquals("check",out.toString("UTF-8"))
        }
    }
    @Test fun zipRejectsOutsideNamesAndOversizeMembers() {
        withZip("../x","/y","C:/x","a/../../z","dir\\bad","good.txt"){zip ->
            assertEquals(listOf("good.txt"),zipIndex(zip).map{it.path})
            assertThrows(IOException::class.java){extractZipEntry(zip,"../x",ByteArrayOutputStream(),20)}
            assertThrows(IOException::class.java){extractZipEntry(zip,"good.txt",ByteArrayOutputStream(),4)}
        }
    }
    @Test fun zipRejectsFileDirectoryCollision() {
        withZip("node","node/nested"){zip ->
            assertThrows(IOException::class.java){zipIndex(zip)}
        }
    }
    @Test fun textKeepsBomAndCrLfAndRejectsInvalidBytes() {
        val original="\uFEFFПривет\r\nпроверка\r\n".toByteArray()
        val decoded=decodePlainText(original)
        assertEquals("Привет\r\nпроверка\r\n",decoded.value)
        assertArrayEquals(original,decoded.bytes(decoded.value))
        assertThrows(IOException::class.java){decodePlainText(byteArrayOf(0))}
        assertThrows(IOException::class.java){decodePlainText(byteArrayOf(0xFF.toByte()))}
    }
    @Test fun classifiersSeparatePlainTextAndOfficeDocuments() {
        assertTrue(editableText("readme.MD","application/octet-stream"))
        assertTrue(editableText("setup.cfg","application/octet-stream"))
        assertFalse(editableText("document.docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertFalse(editableText("sheet.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
    }
}
