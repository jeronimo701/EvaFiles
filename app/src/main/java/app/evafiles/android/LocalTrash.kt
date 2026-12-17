package app.evafiles.android

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException

internal object LocalTrash {
    const val DIR=".EvaFilesTrash"
    fun roots(context: Context) = SharedFiles.volumes(context).mapNotNull { vol ->
        val root=vol.first.path?.let(::File) ?: return@mapNotNull null
        val cursor=File(root,DIR)
        runCatching { SharedFiles.file(context,Uri.fromFile(cursor)) }.getOrNull()?.takeIf{it.isDirectory}
            ?.let { Uri.fromFile(it) to (vol.second+" · Корзина EvaFiles") }
    }
    fun contains(context: Context, uri: Uri): Boolean {
        val path=uri.path ?: return false
        return SharedFiles.volumes(context).any { vol ->
            val root=vol.first.path ?: return@any false
            val bin=File(root,DIR).path
            path==bin || path.startsWith(bin+"/")
        }
    }
    private const val STATE=".eva-original-path"

    fun isEntry(context: Context, uri: Uri): Boolean {
        if(uri.scheme!="file" || !contains(context,uri)) return false
        val entry=runCatching { SharedFiles.file(context,uri) }.getOrNull() ?: return false
        val marker=File(entry,STATE)
        return entry.isDirectory && entry.parentFile?.name==DIR && entry.name.startsWith("item-") &&
            marker.isFile && !java.nio.file.Files.isSymbolicLink(marker.toPath()) && marker.length() in 1..4096
    }

    fun displayName(context: Context, uri: Uri): String? {
        if(!isEntry(context,uri)) return null
        return runCatching {
            val entry=SharedFiles.file(context, uri)
            val marker=SharedFiles.file(context,Uri.fromFile(File(entry,STATE)))
            File(marker.readText(Charsets.UTF_8)).name.takeIf(String::isNotBlank)
        }.getOrNull()
    }

    @Synchronized fun restore(context: Context, uri: Uri) {
        if(!isEntry(context,uri)) throw IOException("Запись корзины недоступна.")
        val entry=SharedFiles.file(context,uri)
        val marker=SharedFiles.file(context,Uri.fromFile(File(entry,STATE)))
        val original=SharedFiles.file(context,Uri.fromFile(File(marker.readText(Charsets.UTF_8))))
        if(contains(context,Uri.fromFile(original))) throw IOException("Нельзя восстановить файл в корзину.")
        val bin=entry.parentFile ?: throw IOException("Корзина недоступна.")
        val root=bin.parentFile ?: throw IOException("Хранилище недоступно.")
        val source=SharedFiles.file(context,Uri.fromFile(File(entry,original.name)))
        restoreTrashPath(source.toPath(),original.toPath(),root.toPath())
        marker.delete()
        entry.delete()
        runCatching { TrashExpiry.forget(File(context.filesDir,"eva-trash-expiry").toPath(),entry.toPath()) }
    }

    @Synchronized fun move(context: Context, uri: Uri) {
        val source=SharedFiles.file(context,uri)
        require(!contains(context,uri))
        if(source.name==STATE) throw IOException("Служебный файл нельзя помещать в корзину.")
        val volume=SharedFiles.volumes(context).mapNotNull { it.first.path }.filter { source.path.startsWith(it+"/") }
            .maxByOrNull(String::length) ?: throw IOException("Для этого хранилища корзина недоступна.")
        val trash=SharedFiles.file(context,Uri.fromFile(File(volume,DIR)))
        if(!trash.isDirectory && !trash.mkdir()) throw IOException("Не удалось создать корзину.")
        val entry=java.nio.file.Files.createTempDirectory(trash.toPath(),"item-").toFile()
        val marker=File(entry,STATE)
        try {
            marker.writeText(source.path,Charsets.UTF_8)
            if(!source.renameTo(File(entry,source.name))) throw IOException("Не удалось переместить в корзину. Исходник не удалён.")
        } catch(e:Exception) {
            marker.delete()
            entry.delete()
            throw e
        }
        val movedAt=System.currentTimeMillis()
        // A bad/unsupported record never makes a successful trash move destructive or unrecoverable.
        runCatching {
            TrashExpiry.remember(File(context.filesDir,"eva-trash-expiry").toPath(),
                java.nio.file.Paths.get(volume),entry.toPath(),source.toPath(),movedAt)
        }
    }

    @Synchronized fun expire(context:Context,now:Long=System.currentTimeMillis()) {
        if(!SharedFiles.granted()) return
        val index=File(context.filesDir,"eva-trash-expiry").toPath()
        SharedFiles.volumes(context).forEach { volume ->
            val uri=volume.first
            val root=runCatching { SharedFiles.file(context,uri).toPath() }.getOrNull() ?: return@forEach
            runCatching { TrashExpiry.purge(index,root,now) }
        }
    }
}


internal fun restoreTrashPath(source: java.nio.file.Path, original: java.nio.file.Path, volume: java.nio.file.Path) {
    val base=volume.toRealPath()
    val target=original.toAbsolutePath().normalize()
    val parent=target.parent?.toRealPath() ?: throw IOException("Исходная папка недоступна.")
    val bin=base.resolve(LocalTrash.DIR)
    val payload=source.toRealPath(java.nio.file.LinkOption.NOFOLLOW_LINKS)
    if(parent!=target.parent || !target.startsWith(base) || target.startsWith(bin) ||
        !payload.startsWith(bin) || java.nio.file.Files.isSymbolicLink(payload) ||
        payload.fileName!=target.fileName || java.nio.file.Files.exists(target,java.nio.file.LinkOption.NOFOLLOW_LINKS))
        throw IOException("Путь занят или находится за пределами хранилища. Файл остаётся в корзине.")
    java.nio.file.Files.move(payload,target)
}
