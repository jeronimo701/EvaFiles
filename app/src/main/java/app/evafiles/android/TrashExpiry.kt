package app.evafiles.android

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.OpenOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SecureDirectoryStream
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.Locale

/** Trusted timestamps never reside on the shared volume. Legacy/unrecognized data is retained. */
internal object TrashExpiry {
    const val RETENTION_MS=7L*24*60*60*1000
    private const val MARKER=".eva-original-path"
    private const val LIMIT=4096
    private val wrapper=Regex("item-[A-Za-z0-9_-]{1,100}")
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    private val readOnly=setOf<OpenOption>(StandardOpenOption.READ,nofollow)
    private data class Record(val movedAt:Long,val original:String,val snapshot:String)
    private data class Node(val name:Path,val directory:Boolean,val key:String,val bytes:Long,val changed:Long)
    private data class Snapshot(val digest:String,val nodes:Map<Path,Node>)

    fun expired(movedAt:Long,now:Long):Boolean =
        movedAt>0L && now>=movedAt && now-movedAt>=RETENTION_MS

    private fun bytesHash(bytes:ByteArray):String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(Locale.ROOT,it.toInt() and 255) }
    private fun recordKey(dir:Path,entry:Path) =
        dir.resolve(bytesHash(entry.toAbsolutePath().normalize().toString().toByteArray(Charsets.UTF_8)))

    private fun originalIsSafe(volume:Path,original:Path):Boolean = runCatching {
        val parent=original.parent ?: return false
        val bin=volume.resolve(LocalTrash.DIR)
        original.isAbsolute && original==original.normalize() && original!=volume &&
            original.startsWith(volume) && !original.startsWith(bin) &&
            parent.toRealPath()==parent && !Files.isSymbolicLink(original) &&
            original.fileName.toString()!=MARKER
    }.getOrDefault(false)

    private fun openSecure(stream:DirectoryStream<Path>):SecureDirectoryStream<Path> =
        (stream as? SecureDirectoryStream<Path>) ?: throw IOException("Secure directory access unavailable")

    private fun <T> inBin(volume:Path,action:(Path,SecureDirectoryStream<Path>)->T):T {
        val base=volume.toAbsolutePath().normalize()
        if(base.toRealPath()!=base) throw IOException("Unexpected volume alias")
        Files.newDirectoryStream(base).use { root ->
            val secure=openSecure(root)
            val n=base.fileSystem.getPath(LocalTrash.DIR)
            secure.newDirectoryStream(n,nofollow).use { bin ->
                return action(base,bin)
            }
        }
    }

    private fun flags(a:BasicFileAttributes):Int = when {
        a.isSymbolicLink || a.isOther -> -1
        a.isDirectory -> 1
        a.isRegularFile -> 0
        else -> -1
    }

    private fun node(ds:SecureDirectoryStream<Path>, name:Path):Node {
        val a=ds.getFileAttributeView(name,BasicFileAttributeView::class.java,nofollow).readAttributes()
        val kind=flags(a)
        val key=a.fileKey()?.toString() ?: throw IOException("No stable file identity")
        if(kind<0) throw IOException("Unsupported trash item")
        return Node(name,kind==1,key,a.size(),a.lastModifiedTime().toMillis())
    }

    private fun marker(ds:SecureDirectoryStream<Path>,relative:Path):String {
        ds.newByteChannel(relative,readOnly).use { channel ->
            if(channel.size() !in 1L..4096L) throw IOException("Unexpected marker length")
            val out=java.nio.ByteBuffer.allocate(4097)
            while(channel.read(out)>0) if(!out.hasRemaining()) throw IOException("Unexpected marker length")
            return String(out.array(),0,out.position(),Charsets.UTF_8)
        }
    }

    private fun snapshot(ds:SecureDirectoryStream<Path>,root:Path,payload:Path,original:Path):Snapshot {
        val now=HashMap<Path,Node>()
        val n=root.fileSystem.getPath(MARKER)
        val top=ds.asSequence().take(3).map { it.fileName }.toSet()
        if(top!=setOf(payload,n) || marker(ds,n)!=original.toString())
            throw IOException("Unexpected contents in trash record")
        val b=java.io.ByteArrayOutputStream()
        DataOutputStream(b).use { out ->
            fun scan(dir:SecureDirectoryStream<Path>,dirRel:Path,children:Set<Path>,depth:Int) {
                if(depth>24 || children.size+now.size>LIMIT) throw IOException("Trash contents exceed safe limits")
                for(child in children.sortedBy(Path::toString)) {
                    if(now.size>=LIMIT) throw IOException("Trash contents exceed safe limits")
                    val rel=dirRel.resolve(child)
                    val item=node(dir,child)
                    now[rel]=item
                    out.writeUTF(rel.toString())
                    out.writeBoolean(item.directory)
                    out.writeUTF(item.key)
                    out.writeLong(item.bytes)
                    out.writeLong(item.changed)
                    if(item.directory) dir.newDirectoryStream(child,nofollow).use {
                        val identity=it.getFileAttributeView(BasicFileAttributeView::class.java).readAttributes().fileKey()?.toString()
                        if(identity!=item.key) throw IOException("Concurrent directory change")
                        scan(it,rel,it.asSequence().take(LIMIT+1).map { entry -> entry.fileName }.toSet(),depth+1)
                    }
                }
            }
            val at=ds.getFileAttributeView(BasicFileAttributeView::class.java).readAttributes()
            out.writeUTF(at.fileKey()?.toString() ?: throw IOException("No stable wrapper identity"))
            scan(ds,root.fileSystem.getPath(""),top,0)
        }
        return Snapshot(bytesHash(b.toByteArray()),now)
    }

    fun remember(records:Path,volume:Path,entry:Path,original:Path,movedAt:Long) {
        if(movedAt<=0L) return
        inBin(volume) { base,bin ->
            val expected=base.resolve(LocalTrash.DIR)
            if(entry.parent!=expected || !wrapper.matches(entry.fileName.toString()) || !originalIsSafe(base,original)) return@inBin
            val signature=bin.newDirectoryStream(entry.fileName,nofollow).use { inside ->
                snapshot(inside,entry,original.fileName,original).digest
            }
            Files.createDirectories(records)
            val tmp=Files.createTempFile(records,"stage-",".tmp")
            try {
                DataOutputStream(Files.newOutputStream(tmp)).use {
                    it.writeInt(1)
                    it.writeLong(movedAt)
                    it.writeUTF(original.toString())
                    it.writeUTF(signature)
                }
                Files.move(tmp,recordKey(records,entry),StandardCopyOption.ATOMIC_MOVE)
            } finally { Files.deleteIfExists(tmp) }
        }
    }

    fun forget(records:Path,entry:Path) { Files.deleteIfExists(recordKey(records,entry)) }

    private fun readRecord(p:Path):Record? = runCatching {
        if(!Files.isRegularFile(p,nofollow) || Files.size(p) !in 1L..4352L) return null
        DataInputStream(Files.newInputStream(p,nofollow)).use {
            if(it.readInt()!=1) return null
            val r=Record(it.readLong(),it.readUTF(),it.readUTF())
            if(it.read()!=-1 || !r.snapshot.matches(Regex("[0-9a-f]{64}"))) return null
            r
        }
    }.getOrNull()

    fun purge(records:Path,volume:Path,now:Long):Int {
        if(!Files.isDirectory(records,nofollow)) return 0
        return runCatching { inBin(volume) { base,bin ->
            var removed=0
            for(item in bin) {
                // Stay responsive even with many entries; subsequent foregrounds continue work.
                if(removed>=32) break
                val name=item.fileName
                if(!wrapper.matches(name.toString())) continue
                val entry=base.resolve(LocalTrash.DIR).resolve(name)
                val key=recordKey(records,entry)
                val record=readRecord(key) ?: continue
                if(!expired(record.movedAt,now)) continue
                val original=runCatching { Paths.get(record.original) }.getOrNull() ?: continue
                if(!originalIsSafe(base,original)) continue
                val ok=runCatching {
                    val expectedEntry=node(bin,name)
                    if(!expectedEntry.directory) return@runCatching false
                    bin.newDirectoryStream(name,nofollow).use {
                        val snapshot=snapshot(it,entry,original.fileName,original)
                        if(snapshot.digest!=record.snapshot) return@runCatching false
                    }
                    bin.newDirectoryStream(name,nofollow).use { inside ->
                        val valid=snapshot(inside,entry,original.fileName,original)
                        if(valid.digest!=record.snapshot) return@runCatching false
                        fun remove(parent:SecureDirectoryStream<Path>, rel:Path, target:Node) {
                            if(node(parent,target.name)!=target) throw IOException("Trash changed during expiry")
                            if(target.directory) {
                                parent.newDirectoryStream(target.name,nofollow).use { dir ->
                                    val identity=dir.getFileAttributeView(BasicFileAttributeView::class.java).readAttributes().fileKey()?.toString()
                                    if(identity!=target.key) throw IOException("Concurrent directory change")
                                    val children=valid.nodes.filterKeys { it.parent==rel }
                                    for((key,child) in children) remove(dir,key,child)
                                }
                                parent.deleteDirectory(target.name) // refuses any unexpected undeleted entry
                            } else parent.deleteFile(target.name)
                        }
                        for((rel,n) in valid.nodes.filterKeys { it.parent==null }.entries.sortedBy { it.value.name.toString()==MARKER }) remove(inside,rel,n)
                    }
                    if(node(bin,name).key!=expectedEntry.key) return@runCatching false
                    bin.deleteDirectory(name)
                    true
                }.getOrDefault(false)
                if(ok) {
                    Files.deleteIfExists(key)
                    removed++
                }
            }
            removed
        } }.getOrDefault(0)
    }
}
