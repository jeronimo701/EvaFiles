package app.evafiles.android

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.CRC32
import java.util.zip.ZipFile

internal const val MAX_TEXT = 512 * 1024L
internal const val MAX_ARCHIVE_MEMBER = 256 * 1024 * 1024L
private const val MAX_ARCHIVE = 512 * 1024 * 1024L
private const val MAX_ITEMS = 10_000
private val textExt = setOf("txt","md","markdown","log","ini","cfg","conf","properties","json","xml","yaml","yml","toml","csv","tsv","sh","bat","ps1","kt","java","js","py","html","css","sql")
internal fun editableText(name: String, mime: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in textExt ||
        (mime.startsWith("text/") && name.substringAfterLast('.', "").lowercase() !in setOf("html","svg") ) ||
        name.lowercase() in setOf("readme","license","makefile","dockerfile")

internal fun copyBounded(input: InputStream, out: OutputStream, limit: Long, crc: CRC32? = null): Long {
    val buf = ByteArray(65536)
    var total = 0L
    while (true) {
        if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("Операция прервана.")
        val read = input.read(buf)
        if (read < 0) break
        total += read
        if (total > limit) throw IOException("Файл больше допустимого размера.")
        out.write(buf, 0, read)
        crc?.update(buf, 0, read)
    }
    return total
}

internal data class PlainText(val value: String, val bom: Boolean) {
    fun bytes(value: String): ByteArray {
        val data = if (bom) ("\uFEFF"+value).toByteArray(Charsets.UTF_8) else value.toByteArray(Charsets.UTF_8)
        if (data.size > MAX_TEXT) throw IOException("Лимит редактора: 512 КиБ.")
        return data
    }
}

internal fun decodePlainText(bytes: ByteArray): PlainText {
    val text = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: java.nio.charset.CharacterCodingException) {
        throw IOException("Редактор поддерживает UTF-8. Файл в другой кодировке не изменён.")
    }
    if (text.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' })
        throw IOException("Это не обычный текстовый файл.")
    return PlainText(text.removePrefix("\uFEFF"), text.startsWith("\uFEFF"))
}

internal fun readText(context: Context, row: FileRow): PlainText {
    val buffer = java.io.ByteArrayOutputStream()
    readSource(context,row).use { copyBounded(it,buffer,MAX_TEXT) }
    return decodePlainText(buffer.toByteArray())
}

private fun readSource(context: Context, row: FileRow): InputStream =
    if (row.uri.scheme=="file") SharedFiles.file(context,row.uri).inputStream()
    else context.contentResolver.openInputStream(row.uri) ?: throw IOException("Файл не читается.")

internal data class ZipItem(val path: String, val directory: Boolean, val size: Long?) {
    val label get() = path.substringAfterLast('/')
    val parent get() = path.substringBeforeLast('/', "")
}

private fun safeZipPath(name: String, directory: Boolean): String? {
    val v = if (directory) name.removeSuffix("/") else name
    return v.takeIf { it.length in 1..1024 && '\\' !in it && ':' !in it &&
        it.none(Char::isISOControl) && it.split('/').let { parts ->
            parts.size <= 48 && parts.none { p -> p.isEmpty() || p=="." || p==".." } }
    }
}

internal fun zipIndex(zip: ZipFile): List<ZipItem> {
    val seen = linkedMapOf<String,ZipItem>()
    val regularNames = hashSetOf<String>()
    var count = 0
    fun put(row: ZipItem) {
        val prev = seen.putIfAbsent(row.path, row)
        if (prev != null && prev.directory != row.directory)
            throw IOException("Неоднозначные имена в ZIP.")
        if (seen.size > MAX_ITEMS) throw IOException("Слишком много записей в ZIP.")
    }
    val entries = zip.entries()
    while (entries.hasMoreElements()) {
        if (++count > MAX_ITEMS) throw IOException("Слишком много записей в ZIP.")
        val ent = entries.nextElement()
        val p = safeZipPath(ent.name,ent.isDirectory) ?: continue
        if (!ent.isDirectory && !regularNames.add(p)) throw IOException("ZIP содержит несколько файлов с одним именем.")
        var parent = p.substringBeforeLast('/', "")
        while (parent.isNotEmpty()) {
            put(ZipItem(parent,true,null))
            parent = parent.substringBeforeLast('/', "")
        }
        put(ZipItem(p,ent.isDirectory,ent.size.takeIf { it>=0 && !ent.isDirectory }))
    }
    return seen.values.sortedWith(compareByDescending<ZipItem>{it.directory}.thenBy{it.label.lowercase()}.thenBy{it.path})
}

internal fun extractZipEntry(zip: ZipFile, name: String, target: OutputStream, limit: Long) {
    if (safeZipPath(name,false)==null) throw IOException("Недопустимое имя в ZIP.")
    val entry = zip.getEntry(name)?.takeUnless { it.isDirectory || it.name != name }
        ?: throw IOException("Файл больше не найден в ZIP.")
    if (entry.size !in 0..limit) throw IOException("Лимит распаковки одного файла: 256 МиБ.")
    val crc = CRC32()
    val size = zip.getInputStream(entry).use { copyBounded(it,target,limit,crc) }
    if (size != entry.size || crc.value != entry.crc) throw IOException("Файл не прошёл проверку ZIP.")
}

internal fun <T> useArchive(context: Context, row: FileRow, operation: (ZipFile)->T): T {
    if (row.uri.scheme == "file") {
        val f = SharedFiles.file(context,row.uri)
        if (f.length()>MAX_ARCHIVE) throw IOException("Лимит ZIP: 512 МиБ.")
        return ZipFile(f).use(operation)
    }
    val f = File.createTempFile("zip-source-", ".tmp", context.cacheDir)
    try {
        readSource(context,row).use { from -> f.outputStream().use { copyBounded(from,it,MAX_ARCHIVE) } }
        return ZipFile(f).use(operation)
    } finally { f.delete() }
}
