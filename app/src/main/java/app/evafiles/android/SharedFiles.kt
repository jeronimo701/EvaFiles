package app.evafiles.android

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Locale

internal object SharedFiles {
    fun supported() = Build.VERSION.SDK_INT >= 30
    fun granted() = supported() && Environment.isExternalStorageManager()
    fun settings(context: Context) = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package",context.packageName,null))
    fun volumes(context: Context): List<Pair<Uri,String>> {
        if (!granted()) return emptyList()
        val sm = context.getSystemService(StorageManager::class.java)
        return sm.storageVolumes.mapNotNull {
            val disk = it.directory ?: return@mapNotNull null
            if (it.state !in setOf(Environment.MEDIA_MOUNTED,Environment.MEDIA_MOUNTED_READ_ONLY)) return@mapNotNull null
            Uri.fromFile(disk.canonicalFile) to if(it.isPrimary) "Память телефона" else it.getDescription(context)
        }.distinctBy { it.first }
    }

    fun file(context: Context, uri: Uri): File = checked(uri,volumes(context).mapNotNull {it.first.path})

    private fun checked(uri: Uri, roots: List<String>): File {
        if (!granted() || uri.scheme != "file" || !uri.authority.isNullOrEmpty())
            throw SecurityException("Разрешение «Все файлы» выключено.")
        val raw = File(uri.path ?: throw IOException("Путь недоступен."))
        val disk = raw.canonicalFile
        if (disk.path != raw.absolutePath) throw SecurityException("Ссылки на другие папки не открываются.")
        if (!permittedSharedPath(disk.path,roots))
            throw SecurityException("Хранилище отключено или Android защищает папку.")
        return disk
    }
    fun mime(file: File) = if(isApkFile(file.name,file.isDirectory)) APK_MIME else MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT)) ?: "application/octet-stream"
    fun list(context: Context, uri: Uri): List<FileRow> {
        val roots = volumes(context).mapNotNull {it.first.path}
        val dir = checked(uri,roots)
        val children = dir.listFiles() ?: throw IOException("Не удалось прочитать папку.")
        return children.asSequence().take(10001).mapNotNull { child ->
            val u = Uri.fromFile(child)
            val f = try { checked(u,roots) } catch (_: SecurityException) { return@mapNotNull null }
            val attrs = runCatching { java.nio.file.Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java) }.getOrNull()
            val dir = attrs?.isDirectory ?: f.isDirectory
            val file = attrs?.isRegularFile ?: f.isFile
            val lastModified = attrs?.lastModifiedTime()?.toMillis() ?: f.lastModified()
            val created = trustedLocalCreation(attrs?.creationTime()?.toMillis(), lastModified, attrs?.lastAccessTime()?.toMillis())
            if (!file && !dir) null else FileRow(f.name,u,dir,mime(f),if(file) attrs?.size() ?: f.length() else null,lastModified,created)
        }.toList().also { if(children.size>10000) throw IOException("В папке больше 10 000 записей.") }
            .sortedWith(compareByDescending<FileRow>{it.isDir}.thenBy{it.label.lowercase(Locale.ROOT)}.thenBy{it.label})
    }
    fun viewerUri(context: Context, uri: Uri): Uri {
        val f=file(context,uri)
        if(!f.isFile) throw FileNotFoundException()
        return Uri.Builder().scheme("content").authority(context.packageName+".shared").appendPath(f.path).build()
    }
}

internal fun permittedSharedPath(path: String, roots: List<String>): Boolean {
    val root=roots.firstOrNull { path==it || path.startsWith(it+"/") } ?: return false
    val parts=path.removePrefix(root).trim('/').split('/')
    return !(parts.firstOrNull().equals("Android",true) &&
        parts.getOrNull(1)?.lowercase(Locale.ROOT) in setOf("data","obb"))
}

/** Only exact per-URI read grants issued by ACTION_VIEW; no exported root browsing. */
class SharedViewerProvider : ContentProvider() {
    override fun onCreate() = true
    private fun resolve(uri: Uri): File {
        val p=uri.pathSegments.singleOrNull() ?: throw FileNotFoundException()
        return SharedFiles.file(requireNotNull(context),Uri.fromFile(File(p))).takeIf(File::isFile) ?: throw FileNotFoundException()
    }
    override fun getType(uri: Uri) = SharedFiles.mime(resolve(uri))
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if(mode!="r") throw FileNotFoundException()
        return ParcelFileDescriptor.open(resolve(uri),ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor {
        val f=resolve(uri)
        val fields=projection?.toList()?.toTypedArray() ?: arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
        return MatrixCursor(fields).apply { addRow(fields.map { when(it){ OpenableColumns.DISPLAY_NAME->f.name; OpenableColumns.SIZE->f.length(); else->null } }) }
    }
    override fun insert(uri: Uri, values: ContentValues?) = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = throw UnsupportedOperationException()
}
