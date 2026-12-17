package app.evafiles.android

import java.io.IOException
import java.io.InterruptedIOException
import java.nio.channels.Channels
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.EnumSet

private const val MAX_FOLDER_ENTRIES = 20_000
private const val MAX_FOLDER_DEPTH = 64

internal fun folderTargetSafe(source: Path, destinationParent: Path): Boolean =
    !destinationParent.normalize().startsWith(source.normalize())

/** Plain local folders only; no provider operations, path traversal, following links or recursive deletion. */
internal fun transferLocalFolder(
    source: Path, destinationParent: Path, initialName: String, move: Boolean,
    progress: ((Long) -> Unit)? = null,
    validate: (Path) -> Unit = {}
): Path {
    validate(source)
    validate(destinationParent)
    if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS) ||
        !Files.isDirectory(destinationParent, LinkOption.NOFOLLOW_LINKS))
        throw IOException("Папка больше недоступна.")
    if (!folderTargetSafe(source, destinationParent))
        throw IOException("Нельзя перенести папку в саму себя или внутрь неё.")
    if (move && destinationParent == source.parent)
        throw IOException("Папка уже здесь.")
    val name = java.nio.file.Paths.get(initialName)
    require(!name.isAbsolute && name.nameCount == 1 && initialName !in listOf("", ".", ".."))
    val target = destinationParent.resolve(name)
    validate(target)
    Files.createDirectory(target) // Explicit no-overwrite reservation.
    if(move) {
        val reserved = Files.readAttributes(target,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
        try {
            validate(source)
            validate(target)
            if(Thread.currentThread().isInterrupted) throw InterruptedIOException()
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
            return target
        } catch(e: Exception) {
            // Never recurse, and remove only the same empty reservation if its identity is known.
            runCatching {
                val current = Files.readAttributes(target,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
                if (reserved.fileKey()!=null && reserved.fileKey()==current.fileKey() && current.isDirectory &&
                    Files.exists(source,LinkOption.NOFOLLOW_LINKS)) Files.delete(target)
            }
            throw IOException("Не удалось перенести папку одной операцией. Попробуй «Копировать»; исходник не удалён.",e)
        }
    }

    var visited = 0
    var copiedBytes = 0L
    fun check(p: Path): Path {
        validate(p)
        if(Thread.currentThread().isInterrupted) throw InterruptedIOException()
        if (++visited > MAX_FOLDER_ENTRIES) throw IOException("В папке более 20 000 элементов.")
        val destination = target.resolve(source.relativize(p))
        validate(destination)
        return destination
    }
    try {
        Files.walkFileTree(source, EnumSet.noneOf(FileVisitOption::class.java), MAX_FOLDER_DEPTH,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    val destination = check(dir)
                    if(dir != source) Files.createDirectory(destination)
                    return FileVisitResult.CONTINUE
                }
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if(!attrs.isRegularFile || attrs.isSymbolicLink) throw IOException("Ссылка, необычный файл или слишком глубокая папка.")
                    val destination = check(file)
                    val digest = MessageDigest.getInstance("SHA-256")
                    val n = Channels.newInputStream(Files.newByteChannel(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)).use { input ->
                        Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
                            var count = 0L
                            val buffer = ByteArray(64 * 1024)
                            while(true) {
                                if(Thread.currentThread().isInterrupted) throw InterruptedIOException()
                                val size = input.read(buffer)
                                if(size < 0) break
                                output.write(buffer,0,size)
                                digest.update(buffer,0,size)
                                count += size
                                copiedBytes=Math.addExact(copiedBytes,size.toLong())
                                progress?.invoke(copiedBytes)
                            }
                            count
                        }
                    }
                    val expected = digest.digest()
                    val actual = Files.newInputStream(destination, LinkOption.NOFOLLOW_LINKS).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while(true) {
                            if(Thread.currentThread().isInterrupted) throw InterruptedIOException()
                            val count = input.read(buffer)
                            if(count < 0) break
                            digest.update(buffer, 0, count)
                        }
                        digest.digest()
                    }
                    if(n != attrs.size() || !expected.contentEquals(actual))
                        throw IOException("Файл изменился или копия не прошла проверку.")
                    return FileVisitResult.CONTINUE
                }
            })
    } catch (e: Exception) {
        throw IOException("Копирование остановлено. Исходник цел, в «"+initialName+"» могла остаться неполная копия. "+(e.message ?: ""),e)
    }
    return target
}
