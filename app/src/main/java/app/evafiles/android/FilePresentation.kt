package app.evafiles.android

import java.util.Locale

internal const val APK_MIME = "application/vnd.android.package-archive"
internal enum class FormatKind { GENERIC, PDF, SHEET, DOCUMENT, IMAGE, AUDIO, VIDEO, ARCHIVE, APK, TEXT, PRESENTATION, CODE }
internal data class FileFormat(val label:String?,val kind:FormatKind)
internal fun extensionLabel(name:String):String? {
    val dot=name.lastIndexOf('.')
    if(dot<=0 || dot==name.lastIndex)return null
    return name.substring(dot+1).takeIf{it.length<=12 && it.all(Char::isLetterOrDigit)}?.uppercase(Locale.ROOT)
}
internal fun isApkFile(name:String,isDirectory:Boolean=false)=!isDirectory&&extensionLabel(name)=="APK"
internal fun formatFor(name:String,mime:String?,isDirectory:Boolean=false):FileFormat {
    if(isDirectory)return FileFormat(null,FormatKind.GENERIC)
    val ext=extensionLabel(name)
    val kind=when(ext) {
        "PDF"->FormatKind.PDF
        "XLS","XLSX","XLSM","ODS","CSV","TSV"->FormatKind.SHEET
        "DOC","DOCX","DOCM","ODT","RTF"->FormatKind.DOCUMENT
        "PPT","PPTX","PPTM","PPS","PPSX","ODP"->FormatKind.PRESENTATION
        "JPG","JPEG","PNG","WEBP","GIF","BMP","HEIC","HEIF","SVG","TIFF","TIF","AVIF","DNG"->FormatKind.IMAGE
        "MP3","FLAC","WAV","AAC","M4A","OGG","OPUS","WMA"->FormatKind.AUDIO
        "MP4","MKV","AVI","WEBM","MOV","MPEG","MPG","M4V","TS","WMV","FLV","3GP","MTS"->FormatKind.VIDEO
        "ZIP","7Z","RAR","TAR","GZ","BZ2","XZ"->FormatKind.ARCHIVE
        "APK"->FormatKind.APK
        "TXT","MD","LOG","INI","CONF"->FormatKind.TEXT
        "JSON","XML","YAML","YML","KT","KTS","JAVA","JS","PY","HTML","HTM","CSS","CPP","C","H","CS","RS","GO","SH","BAT","PS1","TOML","SQL"->FormatKind.CODE
        else->when {
            ext!=null->FormatKind.GENERIC
            mime=="application/pdf"->FormatKind.PDF
            mime?.startsWith("image/")==true->FormatKind.IMAGE
            mime?.startsWith("audio/")==true->FormatKind.AUDIO
            mime?.startsWith("video/")==true->FormatKind.VIDEO
            else->FormatKind.GENERIC
        }
    }
    return FileFormat(ext,kind)
}
