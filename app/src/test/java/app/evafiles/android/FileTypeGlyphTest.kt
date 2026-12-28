package app.evafiles.android

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class FileTypeGlyphTest {
    @Test fun distinctKindsForEveryRequestedFamily() {
        val examples=mapOf(
            "video.mp4" to FormatKind.VIDEO,"photo.png" to FormatKind.IMAGE,
            "song.flac" to FormatKind.AUDIO,"install.apk" to FormatKind.APK,
            "paper.pdf" to FormatKind.PDF,"letter.docx" to FormatKind.DOCUMENT,
            "numbers.xlsx" to FormatKind.SHEET,"slides.pptx" to FormatKind.PRESENTATION,
            "archive.7z" to FormatKind.ARCHIVE,"notes.txt" to FormatKind.TEXT,
            "script.py" to FormatKind.CODE,"example.ABV" to FormatKind.GENERIC)
        assertEquals(12,examples.map{formatFor(it.key,null).kind}.distinct().size)
        examples.forEach{(name,kind)->
            assertEquals(kind,formatFor(name,null).kind)
            assertEquals(name.substringAfterLast(".").uppercase(),formatFor(name,null).label)
        }
    }
    @Test fun trueExtensionOverridesUnreliableMime() {
        assertEquals(FormatKind.GENERIC,formatFor("x.abv","video/mp4").kind)
        assertEquals(FormatKind.PRESENTATION,formatFor("x.ODP",null).kind)
        assertEquals(FormatKind.CODE,formatFor("x.KT",null).kind)
        assertEquals(FormatKind.IMAGE,formatFor("camera","image/png").kind)
    }
    @Test fun mutedPaletteReadableOnDarkLightAndPastel() {
        val themes=listOf(
            Triple(Color(0xffb0a0e8),Color(0xff17151b),Color(0xffedeaf0)),
            Triple(Color(0xff8c6bae),Color(0xfffaf7fc),Color(0xff212026)),
            Triple(Color(0xffe9b4c7),Color(0xffffe9f1),Color(0xff48313c)),
            Triple(Color(0xff656565),Color.Black,Color.White)
        )
        themes.forEach{(accent,surface,onSurface)->
            FormatKind.entries.forEach{kind->
                val style=fileBadgeStyle(kind,accent,surface,onSurface)
                assertTrue("contrast for "+kind,badgeContrast(style.foreground,style.background)>=3.9f)
                assertTrue("subtle background for "+kind,badgeContrast(style.background,surface)<1.6f)
            }
        }
    }
}
