package app.evafiles.android

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale

internal data class SmallUsbRow(val name: String,val bytes: Long?,val eligible: Boolean,val reason: String,val count: Int?=null,val system:Boolean=false,val complete:Boolean=true,val autoChecked:Boolean=false,val modified:Long=0)
internal data class SmallUsbPlan internal constructor(
    val rows: List<SmallUsbRow>,
    internal val disk: UsbDisk,
    internal val dev: Long,
    internal val ino: Long,
    internal val limit: Long,
    internal val trees: Map<String,SmallUsbNode>, val truncated:Boolean=false,
)
internal data class SmallUsbNode(
    val name: String,val directory: Boolean,val dev: Long,val ino: Long,val size: Long,
    val mtime: Long,val mNanos: Long,val ctime: Long,val cNanos: Long,val links: Long,val digest: String?,val children: List<SmallUsbNode>,
)
internal object SmallUsbPolicy {
    fun limit(kib: Int): Long? = if(kib in setOf(16,32,64)) kib*1024L else null
    fun boundedBytes(total:Long,next:Long,limit:Long):Long? =
        if(total<0L || limit<total || next<0L || next>limit-total) null else total+next
    fun autoCheck(bytes:Long, cutoff:Long, eligible:Boolean, system:Boolean) =
        eligible && !system && bytes in 0..cutoff
    fun protectedName(name: String): Boolean = name.lowercase(Locale.ROOT) in setOf(
        "android", ".android_secure", "\$recycle.bin", "system volume information", ".evafilestrash",
        "lost.dir", "lost+found", ".trash", ".trashes", "recycler", "recycled")
    fun component(name: String): ByteArray? = runCatching {
        if(name.isEmpty() || name=="." || name==".." || name.any {it=='/' || it=='\\' || it=='\u0000' || it=='\uFFFD'}) return null
        val encoded=Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(name))
        if(encoded.remaining() !in 1..255) return null
        ByteArray(encoded.remaining()).also { encoded.get(it) }
    }.getOrNull()
}
internal object UsbSmallFolder {
    private const val MAX_DEPTH=8
    private const val MAX_NODES=384
    private const val MAX_ROOT=192
    private const val MAX_SELECTED=32
    private class Reject(val why: String): RuntimeException()
    private class Budget(val deadline:Long) {
        var reason: String? = null
        var system=false
        var incomplete=false
        fun note(why:String,partial:Boolean){if(reason==null)reason=why;if(partial)incomplete=true}
        var entries=0
        var bytes=0L
        var files=0
        fun time(){if(SystemClock.elapsedRealtime()>deadline || Thread.currentThread().isInterrupted) throw Reject("Проверка не завершена")}
        fun node(depth:Int){time();if(depth>MAX_DEPTH || ++entries>MAX_NODES) throw Reject("Слишком много вложений")}
        fun add(size:Long){
            bytes=SmallUsbPolicy.boundedBytes(bytes,size,Long.MAX_VALUE) ?: throw Reject("Размер не удалось полностью измерить")
            files++
        }
    }
    private fun stat(parent:File,n:String)=Os.lstat(File(parent,n).path)
    private fun same(s:StructStat,n:SmallUsbNode,version:Boolean=true): Boolean =
        s.st_dev==n.dev && s.st_ino==n.ino &&
        if(n.directory) OsConstants.S_ISDIR(s.st_mode) && (!version || s.st_mtime==n.mtime && s.st_mtim.tv_nsec==n.mNanos && s.st_ctime==n.ctime && s.st_ctim.tv_nsec==n.cNanos)
        else OsConstants.S_ISREG(s.st_mode) && s.st_size==n.size &&
            s.st_nlink.toLong()==n.links && n.links==1L && s.st_mtime==n.mtime && s.st_mtim.tv_nsec==n.mNanos && s.st_ctime==n.ctime && s.st_ctim.tv_nsec==n.cNanos
    private inline fun <T> pinned(parent:File,name:String,expected:SmallUsbNode,version:Boolean=true,action:(File,ParcelFileDescriptor)->T):T{
        val raw=Os.open(File(parent,name).path,OsConstants.O_RDONLY or OsConstants.O_NONBLOCK or OsConstants.O_NOFOLLOW or OsConstants.O_CLOEXEC,0)
        try{
            check(same(Os.fstat(raw),expected,version))
            ParcelFileDescriptor.dup(raw).use { fd ->
                val held=File("/proc/self/fd/${fd.fd}")
                check(same(Os.stat(held.path),expected,version))
                return action(held,fd)
            }
        }finally{Os.close(raw)}
    }
    private fun children(dir:File,limit:Int,budget:Budget,truncate:Boolean=false): List<String> {
        val names=ArrayList<String>()
        Files.newDirectoryStream(dir.toPath()).use { stream ->
            for(path in stream){budget.time();if(names.size>=limit){if(truncate) break else throw Reject("Слишком много записей")};names.add(path.fileName.toString())}
        }
        return names.sorted()
    }
    private fun hash(fd:ParcelFileDescriptor,node:SmallUsbNode,budget:Budget):String {
        val md=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(4096)
        if(node.size>256L*1024){
            if(node.mNanos==0L && node.cNanos==0L) throw Reject("Размер известен, но нет точных меток для проверки большого файла")
            ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(fd.fileDescriptor)).use { reader ->
            val fileChannel=reader.channel
            // Positional reads through the owned descriptor; never move the caller's offset.
            val block=java.nio.ByteBuffer.allocate(4096)
            for(offset in listOf(0L,node.size/2,node.size-4096)) {
                budget.time();block.clear();var at=offset
                while(block.hasRemaining()){val got=fileChannel.read(block,at);check(got>0);at+=got}
                md.update(block.array())
            }
            }
            check(same(Os.fstat(fd.fileDescriptor),node))
            return md.digest().joinToString(""){ "%02x".format(it) }
        }
        var remain=node.size.toInt()
        ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(fd.fileDescriptor)).use { input ->
            while(remain>0){budget.time();val count=input.read(buffer,0,minOf(remain,buffer.size));check(count>0);md.update(buffer,0,count);remain-=count}
            check(input.read()==-1)
            check(same(Os.fstat(fd.fileDescriptor),node))
        }
        return md.digest().joinToString(""){ "%02x".format(it) }
    }
    private fun scan(parent:File,name:String,dev:Long,depth:Int,budget:Budget): SmallUsbNode {
        budget.node(depth)
        if(SmallUsbPolicy.protectedName(name)) budget.system=true
        if(SmallUsbPolicy.component(name)==null) throw Reject("Не удалось проверить имя")
        val st=stat(parent,name)
        val dir=OsConstants.S_ISDIR(st.st_mode)
        if(st.st_dev!=dev || (!dir && (!OsConstants.S_ISREG(st.st_mode) || st.st_nlink.toLong()!=1L)))
            throw Reject("Ссылка, точка монтирования или спецфайл")
        if(!dir) budget.add(st.st_size)
        val snapshot=SmallUsbNode(name,dir,st.st_dev,st.st_ino,if(dir)0L else st.st_size,st.st_mtime,st.st_mtim.tv_nsec,st.st_ctime,st.st_ctim.tv_nsec,st.st_nlink.toLong(),null,emptyList())
        return pinned(parent,name,snapshot){ held,fd ->
            val node=if(dir) snapshot.copy(children=children(held,MAX_NODES,budget).mapNotNull{ child ->
                try { scan(held,child,dev,depth+1,budget) }
                catch(e:Reject){budget.note(e.why,true);null}
                catch(_:Exception){budget.note("Есть недоступные или изменившиеся записи",true);null}
            }) else snapshot.copy(digest=try{hash(fd,snapshot,budget)}catch(e:Reject){budget.note(e.why,false);null})
            check(same(Os.fstat(fd.fileDescriptor),snapshot) && same(stat(parent,name),snapshot))
            node
        }
    }
    fun inspect(root:File,disk:UsbDisk,rootStat:StructStat,limit:Long):SmallUsbPlan {
        val deadline=SystemClock.elapsedRealtime()+2500L
        val prefix=children(root,MAX_ROOT+1,Budget(deadline),truncate=true)
        val list=prefix.take(MAX_ROOT)
        val trees=linkedMapOf<String,SmallUsbNode>()
        val rows=list.mapNotNull { name ->
            val top=runCatching { stat(root,name) }.getOrNull()
                ?: return@mapNotNull SmallUsbRow(name,null,false,"Не удалось проверить",complete=false)
            if(!OsConstants.S_ISDIR(top.st_mode)) return@mapNotNull null
            val budget=Budget(deadline)
            try{
                val node=scan(root,name,rootStat.st_dev,0,budget)
                if(!node.directory) return@mapNotNull null
                // Per-run ceiling prevents a later confirmation from deleting an unbounded aggregate.
                if(trees.size>=MAX_ROOT) throw Reject("Слишком много папок")
                val ok=budget.reason==null
                if(ok) trees[name]=node
                SmallUsbRow(name,budget.bytes,ok,budget.reason ?: if(budget.system) "Нужно отдельное подтверждение" else "Размер проверен",
                    budget.files,budget.system,!budget.incomplete,SmallUsbPolicy.autoCheck(budget.bytes,limit,ok,budget.system), top.st_mtime)
            }catch(e:Reject){SmallUsbRow(name,budget.bytes.takeIf{budget.files>0},false,e.why,budget.files,budget.system,false,modified=top.st_mtime)}
            catch(_:Exception){SmallUsbRow(name,budget.bytes.takeIf{budget.files>0},false,"Не удалось прочитать полностью",budget.files,budget.system,false,modified=top.st_mtime)}
        }
        return SmallUsbPlan(rows,disk,rootStat.st_dev,rootStat.st_ino,limit,trees.toMap(),prefix.size>MAX_ROOT)
    }
    fun delete(root:File,fd:Int,plan:SmallUsbPlan,selected:Set<String>,systemApproved:Boolean,stillValid:()->Boolean):UsbEject.Result {
        val chosen=plan.trees.values.filter { it.name in selected }
        val removed=mutableListOf<String>();val skipped=mutableListOf<String>();val partial=mutableListOf<String>()
        if(chosen.size>MAX_SELECTED) return UsbEject.Result(emptyList(),chosen.map{it.name})
        val preflightDeadline=SystemClock.elapsedRealtime()+5000L
        // Recheck every selected tree before any mutation. Changed trees are never silently pruned.
        fun matches(n:SmallUsbNode,end:Long): Boolean {
            val check=Budget(end)
            val current=scan(root,n.name,plan.dev,0,check)
            return check.reason==null && (systemApproved || !check.system) && current==n
        }
        val checked=chosen.filter { n ->
            val ok=runCatching { stillValid() && matches(n,preflightDeadline) }.getOrDefault(false)
            if(!ok) skipped.add(n.name)
            ok
        }
        val deadline=SystemClock.elapsedRealtime()+8000L
        for(n in checked) {
            var progress=0
            val budget=Budget(deadline)
            fun remove(parent:File,parentFd:Int,node:SmallUsbNode,ancestors:()->Boolean) {
                budget.time()
                val linked={ancestors() && same(stat(parent,node.name),node,false)}
                check(linked())
                val name=checkNotNull(SmallUsbPolicy.component(node.name))
                pinned(parent,node.name,node) { held,nodeFd ->
                    if(node.directory){
                        check(children(held,MAX_NODES,budget)==node.children.map{it.name})
                        node.children.forEach{remove(held,nodeFd.fd,it,linked)}
                        check(children(held,MAX_NODES,budget).isEmpty())
                    }else check(hash(nodeFd,node,budget)==node.digest)
                    check(linked() && same(Os.fstat(nodeFd.fileDescriptor),node,!node.directory))
                    check(UsbUnmountNative.removeSmall(parentFd,name,node,systemApproved))
                    progress++
                }
            }
            val ok=runCatching {
                check(matches(n,deadline))
                remove(root,fd,n,stillValid)
            }.isSuccess
            when {ok->removed.add(n.name);progress>0->partial.add(n.name);else->skipped.add(n.name)}
        }
        return UsbEject.Result(removed,skipped,partialSmall=partial)
    }
}