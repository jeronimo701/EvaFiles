package app.evafiles.android

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

data class FileRow(
    val label: String,
    val uri: Uri,
    val isDir: Boolean,
    val mime: String,
    val bytes: Long?,
    val modified: Long?,
    val created: Long? = null,
    val contentsModified: Long? = null
)

data class TransferResult(
    val destination: Uri,
    val label: String,
    val sourceRemoved: Boolean,
    val warning: String? = null
)

/** Blocking Storage Access Framework operations. Call resolver operations on an IO thread. */
object Storage {
    private const val MAX_CHILDREN = 10_000
    private const val DEFAULT_MIME = "application/octet-stream"
    private val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )

    fun pickTree(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
    )

    fun persistTree(context: Context, data: Intent): Uri {
        val tree = data.data ?: throw IOException("Папка не выбрана.")
        checkedTree(tree)
        if (tree.pathSegments.size != 2) throw IOException("Android не вернул корень выбранной папки.")
        val granted = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if (granted and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0) throw IOException("Нет разрешения читать папку.")
        context.contentResolver.takePersistableUriPermission(tree, granted)
        return tree
    }

    /** Convert the selection URI to the tree-scoped root document URI. */
    fun root(tree: Uri): Uri {
        checkedTree(tree)
        return DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    }

    fun list(context: Context, folder: Uri, contents: Boolean = false, cancelled: () -> Boolean = { false }): List<FileRow> {
        val rows=if(folder.scheme=="file")SharedFiles.list(context,folder) else listDocuments(context,folder)
        // Network protocols and cloud/virtual providers expose their own row dates.
        // Never enumerate a remote tree just to render the parent folder.
        if(!contents || (folder.scheme!="file" && folder.authority !in localDocuments))return rows
        val deadline=System.nanoTime()+if(folder.scheme=="file")1_650_000_000L else 1_250_000_000L
        fun expired()=cancelled() || System.nanoTime()>=deadline
        val dirs=rows.count{it.isDir}.coerceAtLeast(1)
        val limit=(12_000/dirs).coerceIn(12,2_400)
        val roots=if(folder.scheme=="file")SharedFiles.volumes(context).mapNotNull {it.first.path} else emptyList()
        return rows.map { row ->
            if(!row.isDir||expired()) row else {
                val result=if(folder.scheme=="file"){
                    val path=java.io.File(row.uri.path ?: return@map row).toPath()
                    effectiveFolderTime(path,row.modified,limit,minOf(limit,240),::expired){child,take->
                        localFreshnessChildren(child,take,{permittedSharedPath(it.toString(),roots)},::expired)
                    }
                }else{
                    effectiveFolderTime(row.uri,row.modified,limit,minOf(limit,100),::expired){child,take->
                        listDocuments(context,child,take,::expired).map{FreshnessNode(it.uri,it.isDir,it.modified)}
                    }
                }
                row.copy(contentsModified=result.modified)
            }
        }
    }

    private val localDocuments=setOf("com.android.externalstorage.documents","com.android.providers.downloads.documents",
        "com.android.providers.media.documents")

    private fun listDocuments(context: Context, folder: Uri, take:Int?=null, cancelled:()->Boolean={false}): List<FileRow> {
        checkedFolder(folder)
        val id = DocumentsContract.getDocumentId(folder)
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(folder, id)
        val rows = ArrayList<FileRow>()
        val cursor = context.contentResolver.query(uri, projection, null, null, null)
            ?: throw IOException("Не удалось прочитать папку.")
        cursor.use { c ->
            val ids = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val labels = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val types = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizes = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modified = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while ((take==null || rows.size<take) && !cancelled() && c.moveToNext()) {
                checkThread()
                if (rows.size == MAX_CHILDREN && take==null) throw IOException("В папке больше 10 000 записей. Выбери папку поменьше.")
                val docId = c.getString(ids)?.takeIf(String::isNotEmpty)
                    ?: throw IOException("Поставщик файлов вернул запись без идентификатора.")
                val label = if (labels >= 0) c.getString(labels) ?: docId else docId
                val type = c.getString(types) ?: DEFAULT_MIME
                val isDir = type == DocumentsContract.Document.MIME_TYPE_DIR
                val bytes = if (sizes >= 0 && !c.isNull(sizes)) c.getLong(sizes).takeIf { it >= 0L } else null
                val time = if (modified >= 0 && !c.isNull(modified)) c.getLong(modified).takeIf { it > 0L } else null
                rows.add(FileRow(label, DocumentsContract.buildDocumentUriUsingTree(folder, docId), isDir, type, bytes, time))
            }
        }
        if(take!=null)return rows
        return rows.sortedWith(compareByDescending<FileRow> { it.isDir }
            .thenBy { it.label.lowercase(Locale.ROOT) }
            .thenBy { it.label })
    }

    fun view(context: Context, row: FileRow): Intent {
        if (row.isDir) throw IOException("Эта запись является папкой.")
        val uri = if(row.uri.scheme == "file") SharedFiles.viewerUri(context,row.uri) else row.uri.also(::checkedFolder)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, actualMime(row))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .also { it.clipData = ClipData.newRawUri(row.label, uri) }
    }

    fun share(context: Context, row: FileRow): Intent {
        val viewer = view(context,row)
        val uri = requireNotNull(viewer.data)
        val send = Intent(Intent.ACTION_SEND).setType(actualMime(row))
            .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .also { it.clipData = ClipData.newRawUri(row.label,uri) }
        return Intent.createChooser(send,null)
    }

    /**
     * Copy one regular file, with no overwrite. For move, delete the source only after
     * re-reading and comparing both the destination and the source.
     */
    @Synchronized
    fun transfer(context: Context, source: FileRow, sourceFolder: Uri, destinationFolder: Uri, move: Boolean, progress: ((Long, Long?) -> Unit)? = null, verifying: (() -> Unit)? = null): TransferResult {
        for (u in listOf(sourceFolder,destinationFolder,source.uri)) {
            if (u.scheme == "file") SharedFiles.file(context,u) else checkedFolder(u)
        }
        if (source.isDir) {
            if (listOf(sourceFolder,destinationFolder,source.uri).any { it.scheme != "file" })
                throw IOException("Перенос папок пока доступен только в режиме «Все файлы».")
            val from = SharedFiles.file(context,sourceFolder)
            val actual = SharedFiles.file(context,source.uri)
            val to = SharedFiles.file(context,destinationFolder)
            if (actual.parentFile != from) throw IOException("Папка уже не в исходном каталоге.")
            val name = availableName(actual.name, to.list()?.toList() ?: throw IOException("Целевая папка недоступна."))
            val result = transferLocalFolder(actual.toPath(),to.toPath(),name,move, progress={ copied -> progress?.invoke(copied,null) }) { entry ->
                SharedFiles.file(context,Uri.fromFile(entry.toFile()))
            }
            return TransferResult(Uri.fromFile(result.toFile()),name,move)
        }
        if (move && (identity(sourceFolder) == identity(destinationFolder)))
            throw IOException("Файл уже в этой папке. Выбери другую папку для перемещения.")

        // Resolve the active entry afresh and require direct membership in the source folder.
        val srcId = identity(source.uri)
        val sourceCurrent = list(context, sourceFolder).firstOrNull { identity(it.uri) == srcId }
            ?: throw IOException("Файл больше не находится в выбранной папке.")
        if (sourceCurrent.isDir) throw IOException("Перенос папок пока не поддерживается.")

        val resolver = context.contentResolver
        val existing = list(context, destinationFolder)
        val existingIds = existing.mapTo(HashSet()) { identity(it.uri) }
        val name = availableName(sourceCurrent.label, existing.map { it.label })
        checkThread()
        val localTarget = destinationFolder.scheme == "file"
        val created = if (localTarget) {
            val f = java.io.File(SharedFiles.file(context, destinationFolder), name)
            if (!f.createNewFile()) throw IOException("Имя занято. Повтори копирование.")
            Uri.fromFile(f)
        } else DocumentsContract.createDocument(resolver, destinationFolder, actualMime(sourceCurrent), name)
            ?: throw IOException("Не удалось создать файл. Проверь право записи в папку.")
        val madeId = identity(created)
        if (madeId in existingIds || madeId == srcId || madeId == identity(destinationFolder) || created.authority != destinationFolder.authority)
            throw IOException("Поставщик не вернул новый файл. Существующие файлы не изменены.")
        val target = if (localTarget) created else DocumentsContract.buildDocumentUriUsingTree(destinationFolder, madeId.second)
        var targetLabel = name
        try {
            val meta = if(localTarget) SharedFiles.file(context,target).let { it.name to it.length() } else displayMetadata(resolver, target)
            targetLabel = meta.first ?: name
            if ((meta.second ?: 0L) > 0L || existing.any { comparableName(it.label) == comparableName(targetLabel) })
                throw UnsafeTarget("Поставщик вернул уже существующее имя или непустой файл. Запись отменена.")
            val streamed = input(context, sourceCurrent.uri)?.use { input ->
                output(context, target)?.use { output -> copyAndDigest(input, output) { bytes -> progress?.invoke(bytes,sourceCurrent.bytes) } }
                    ?: throw IOException("Не удалось открыть новый файл для записи.")
            } ?: throw IOException("Не удалось открыть исходный файл для чтения.")
            if (sourceCurrent.bytes != null && sourceCurrent.bytes != streamed.bytes)
                throw IOException("Размер источника изменился во время копирования.")
            verifying?.invoke()
            val copied = fingerprint(context, target)
            if (!streamed.same(copied)) throw IOException("Копия не совпала с исходными данными.")
            if (!move) return TransferResult(target, targetLabel, false)

            // A provider can revoke access or the source can change while copying.
            try {
                checkThread()
                if (!streamed.same(fingerprint(context, sourceCurrent.uri))) {
                    return TransferResult(target, targetLabel, false, "Копия проверена. Исходник изменился и не удалён.")
                }
                checkThread()
                if (!delete(context, sourceCurrent.uri)) {
                    return TransferResult(target, targetLabel, false, "Копия проверена. Поставщик не разрешил удалить исходник.")
                }
                return TransferResult(target, targetLabel, true)
            } catch (_: Exception) {
                return TransferResult(target, targetLabel, false, "Копия проверена. Удаление исходника не подтверждено.")
            }
        } catch (e: UnsafeTarget) {
            // Unexpected provider return values are not safe to delete either.
            throw IOException(e.message, e)
        } catch (e: Exception) {
            val cleaned = try { delete(context, target) } catch (_: Exception) { false }
            val suffix = if (cleaned) "" else " В папке назначения мог остаться неполный файл."
            throw IOException((e.message ?: "Не удалось проверить копию.") + " Исходник не удалён." + suffix, e)
        }
    }


    /** Create a verified copy of a fully downloaded file, never overwrite a destination. */
    @Synchronized
    internal fun importDownload(context: Context, temp: java.io.File, label: String, folder: Uri): String {
        val existing=list(context,folder)
        val taken=existing.mapTo(HashSet()) { identity(it.uri) }
        val name=availableName(label,existing.map{it.label})
        val local=folder.scheme=="file"
        val mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase(Locale.ROOT)) ?: DEFAULT_MIME
        val made=if(local) {
            val f=java.io.File(SharedFiles.file(context,folder),name)
            if(!f.createNewFile()) throw IOException("Имя занято. Повтори копирование.")
            Uri.fromFile(f)
        } else DocumentsContract.createDocument(context.contentResolver,folder,mime,name)
            ?: throw IOException("Не удалось создать файл.")
        val madeId=identity(made)
        if(madeId in taken || madeId==identity(folder) || made.authority!=folder.authority)
            throw IOException("Поставщик не подтвердил создание отдельного файла.")
        val target=if(local) made else DocumentsContract.buildDocumentUriUsingTree(folder,madeId.second)
        val (actual,length)=if(local) name to 0L else displayMetadata(context.contentResolver,target)
        if((length ?: 0L)>0L || existing.any{comparableName(it.label)==comparableName(actual ?: name)})
            throw IOException("Поставщик вернул существующий файл. Запись отменена.")
        try {
            val streamed=temp.inputStream().use { from ->
                output(context,target)?.use { to -> copyAndDigest(from,to) } ?: throw IOException("Папка недоступна для записи.")
            }
            if(streamed.bytes!=temp.length() || !streamed.same(fingerprint(context,target)))
                throw IOException("Копия не прошла проверку.")
            return actual ?: name
        } catch(e:Exception) {
            val cleaned=runCatching{delete(context,target)}.getOrDefault(false)
            throw IOException((e.message ?: "Файл не сохранён.") + if(cleaned) "" else " Мог остаться неполный файл.",e)
        }
    }

    private class UnsafeTarget(message: String): IOException(message)
    private data class Fingerprint(val bytes: Long, val digest: ByteArray) {
        fun same(other: Fingerprint): Boolean = bytes == other.bytes && digest.contentEquals(other.digest)
    }

    private fun checkedTree(uri: Uri) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank() || !DocumentsContract.isTreeUri(uri))
            throw IOException("Папка не относится к выбранному хранилищу.")
    }

    private fun checkedFolder(uri: Uri) {
        checkedTree(uri)
        if (uri.pathSegments.size != 4 || uri.pathSegments[2] != "document")
            throw IOException("Нужен документ внутри выбранной папки.")
        DocumentsContract.getDocumentId(uri)
    }

    private fun identity(uri: Uri): Pair<String, String> =
        if(uri.scheme == "file") "local" to requireNotNull(uri.path) else
            (uri.authority ?: throw IOException("Хранилище недоступно.")) to DocumentsContract.getDocumentId(uri)

    private fun displayMetadata(resolver: ContentResolver, uri: Uri): Pair<String?, Long?> {
        val fields = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE)
        val cursor = resolver.query(uri, fields, null, null, null) ?: throw IOException("Новый файл недоступен.")
        cursor.use { c ->
            if (!c.moveToFirst()) throw IOException("Поставщик не подтвердил создание нового файла.")
            val label = c.getColumnIndex(fields[0])
            val size = c.getColumnIndex(fields[1])
            return (if (label >= 0) c.getString(label) else null) to
                (if (size >= 0 && !c.isNull(size)) c.getLong(size) else null)
        }
    }

    private fun input(context: Context, uri: Uri): InputStream? = if(uri.scheme == "file") SharedFiles.file(context,uri).inputStream() else context.contentResolver.openInputStream(uri)
    private fun output(context: Context, uri: Uri): OutputStream? = if(uri.scheme == "file") SharedFiles.file(context,uri).outputStream() else context.contentResolver.openOutputStream(uri, "w")
    private fun delete(context: Context, uri: Uri): Boolean = if(uri.scheme == "file") SharedFiles.file(context,uri).delete() else DocumentsContract.deleteDocument(context.contentResolver,uri)

    private fun fingerprint(context: Context, uri: Uri): Fingerprint =
        input(context, uri)?.use { copyAndDigest(it, null) }
            ?: throw IOException("Не удалось перечитать файл для проверки.")

    private fun copyAndDigest(input: InputStream, output: OutputStream?, progress: ((Long) -> Unit)? = null): Fingerprint {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var bytes = 0L
        while (true) {
            checkThread()
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) continue
            output?.write(buffer, 0, n)
            digest.update(buffer, 0, n)
            bytes = Math.addExact(bytes, n.toLong())
            progress?.invoke(bytes)
        }
        output?.flush()
        return Fingerprint(bytes, digest.digest())
    }

    private fun checkThread() {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Операция прервана.")
    }

    private fun actualMime(row: FileRow): String {
        if(isApkFile(row.label,row.isDir))return APK_MIME
        if (row.mime.isNotBlank() && row.mime != DEFAULT_MIME) return row.mime
        val extension = row.label.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: DEFAULT_MIME
    }

    private fun comparableName(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFC).lowercase(Locale.ROOT)

    internal fun availableName(raw: String, existing: Collection<String>): String {
        val clean = raw.map { if (it == '/' || it == '\\' || it.isISOControl()) '_' else it }
            .joinToString("").trim().takeUnless { it.isEmpty() || it == "." || it == ".." } ?: "файл"
        val where = clean.lastIndexOf('.').takeIf { it > 0 && it < clean.lastIndex } ?: clean.length
        val stem = clean.substring(0, where)
        val ext = utf8Prefix(clean.substring(where), 42)
        val occupied = existing.mapTo(HashSet(), ::comparableName)
        for (i in 0..MAX_CHILDREN) {
            val suffix = if (i == 0) "" else " ($i)"
            val candidate = utf8Prefix(stem, 230 - suffix.toByteArray().size - ext.toByteArray().size) + suffix + ext
            if (comparableName(candidate) !in occupied) return candidate
        }
        throw IOException("Не удалось подобрать свободное имя для копии.")
    }

    private fun utf8Prefix(s: String, maxBytes: Int): String {
        var end = 0
        var bytes = 0
        while (end < s.length) {
            val c = s.codePointAt(end)
            val cost = when {
                c < 0x80 -> 1
                c < 0x800 -> 2
                c < 0x10000 -> 3
                else -> 4
            }
            if (bytes + cost > maxBytes) break
            bytes += cost
            end += Character.charCount(c)
        }
        return s.substring(0, end)
    }
}
