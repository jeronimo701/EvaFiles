package app.evafiles.android

import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.Settings
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import java.io.File

internal data class UsbDisk(val uri: Uri, val label: String, val uuid: String, val bus: List<String>, val writable: Boolean, val named: Boolean = false, val manual: Boolean = false)

internal object UsbEject {
    private val mounted = setOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)
    data class Folder internal constructor(val name: String, internal val dev: Long, internal val ino: Long, val marker: Marker? = null, val modified: Long = 0, val cache: List<Long>? = null)
    data class Plan internal constructor(internal val disk: UsbDisk, internal val dev: Long, internal val ino: Long, val folders: List<Folder>, val inventory: List<InventoryRow>)
    enum class Blocked { PROTECTED, NON_STANDARD, HAS_CONTENTS, UNAVAILABLE, UNSAFE_MARKER }
    data class InventoryRow(val name: String, val modified: Long, val blocked: Blocked?, val folder: Folder? = null, val count: Int? = null)
    data class Marker(val dev: Long, val ino: Long, val modified: Long)
    data class Result(val removed: List<String>, val skipped: List<String>, val markerOnly: List<String> = emptyList(), val partialCache: Map<String,Int> = emptyMap(), val partialSmall: List<String> = emptyList())

    fun detect(context: Context): List<UsbDisk> {
        if (Build.VERSION.SDK_INT < 30) return emptyList()
        return runCatching {
            val sm = context.getSystemService(StorageManager::class.java) ?: return emptyList()
            val usb = context.getSystemService(UsbManager::class.java) ?: return emptyList()
            val bus = usb.deviceList.values.filter { d ->
                d.deviceClass == UsbConstants.USB_CLASS_MASS_STORAGE ||
                    (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE }
            }.map { d -> "${d.deviceName}:${d.deviceId}:${d.vendorId}:${d.productId}" }.sorted()
            if (bus.isEmpty()) return emptyList()
            val volumes = sm.storageVolumes.filter { !it.isPrimary && !it.isEmulated && it.isRemovable && it.state in mounted }
            val disks = volumes.mapNotNull { v ->
                val label = v.getDescription(context)
                val named=UsbEjectPolicy.namedEligible(label,volumes.size,bus.size,v.uuid)
                if (!UsbEjectPolicy.diskLabel(label) && !named) return@mapNotNull null
                val root = v.directory ?: return@mapNotNull null
                val uuid = v.uuid?.takeUnless(String::isBlank) ?: return@mapNotNull null
                UsbDisk(Uri.fromFile(root.absoluteFile), label, uuid, bus, v.state == Environment.MEDIA_MOUNTED,named)
            }
            if (!UsbEjectPolicy.associationIsUnambiguous(volumes.size, disks.size, bus.size) ||
                disks.map { it.uri }.distinct().size != disks.size || disks.map { it.uuid }.distinct().size != disks.size) emptyList()
            else disks
        }.getOrDefault(emptyList())
    }

    fun manualTarget(context: Context, location: Uri?): UsbDisk? {
        if(Build.VERSION.SDK_INT<30 || location?.scheme!="file" || !location.authority.isNullOrEmpty()) return null
        return runCatching {
            val here=File(requireNotNull(location.path)).absoluteFile
            if(here.canonicalFile!=here) return null
            val volumes=context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty()
            volumes.mapNotNull { v ->
                if(v.isPrimary || v.isEmulated || !v.isRemovable || v.state != Environment.MEDIA_MOUNTED) return@mapNotNull null
                val uuid=v.uuid?.takeUnless(String::isBlank) ?: return@mapNotNull null
                val dir=v.directory ?: return@mapNotNull null
                val disk=UsbDisk(Uri.fromFile(dir.absoluteFile),v.getDescription(context),uuid,emptyList(),
                    v.state==Environment.MEDIA_MOUNTED,named=true,manual=true)
                val base=runCatching { root(disk) }.getOrNull() ?: return@mapNotNull null
                if(!UsbEjectPolicy.within(here.path,base.path)) return@mapNotNull null
                disk
            }.singleOrNull()
        }.getOrNull()
    }

    fun connected(context: Context, disk: UsbDisk): Boolean =
        if(disk.manual) manualTarget(context,disk.uri)==disk else detect(context).any { it==disk }

    fun systemEject(context: Context) {
        // Android decides what it can show. This never asks for privileged unmount.
        for (action in listOf(Settings.ACTION_MEMORY_CARD_SETTINGS, Settings.ACTION_INTERNAL_STORAGE_SETTINGS, Settings.ACTION_SETTINGS)) {
            if (runCatching { context.startActivity(Intent(action)); true }.getOrDefault(false)) return
        }
    }

    private fun current(context: Context, disk: UsbDisk) =
        UsbEjectPolicy.canPlan(SharedFiles.granted(),disk.writable) { connected(context,disk) }

    private fun root(disk: UsbDisk): File {
        val given = File(requireNotNull(disk.uri.path)).absoluteFile
        require(given.parentFile?.path == "/storage" && given.canonicalFile == given && given.name.equals(disk.uuid,true))
        return given
    }

    private fun same(stat: StructStat, dev: Long, ino: Long) =
        OsConstants.S_ISDIR(stat.st_mode) && stat.st_dev == dev && stat.st_ino == ino

    private inline fun <T> withRoot(root: File, action: (File, StructStat, Int) -> T): T {
        val fd = Os.open(root.path, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK or OsConstants.O_NOFOLLOW or OsConstants.O_CLOEXEC, 0)
        try {
            ParcelFileDescriptor.dup(fd).use { mount ->
                val stat = Os.fstat(fd)
                check(same(Os.lstat(root.path),stat.st_dev,stat.st_ino))
                // Pin the actual filesystem so a mount replacement cannot redirect the unlink.
                val held = File("/proc/self/fd/${mount.fd}")
                check(same(Os.stat(held.path),stat.st_dev,stat.st_ino))
                return action(held,stat,mount.fd)
            }
        } finally {
            Os.close(fd)
        }
    }

    private fun heldListing(child: File, expected: StructStat): Array<String>? = runCatching {
        val fd=Os.open(child.path,OsConstants.O_RDONLY or OsConstants.O_NONBLOCK or OsConstants.O_NOFOLLOW or OsConstants.O_CLOEXEC,0)
        try {
            if(!same(Os.fstat(fd),expected.st_dev,expected.st_ino)) return null
            ParcelFileDescriptor.dup(fd).use { pfd ->
                val anchored=File("/proc/self/fd/${pfd.fd}")
                val listing=anchored.list() ?: return null
                if(!same(Os.lstat(child.path),expected.st_dev,expected.st_ino)) return null
                listing
            }
        } finally { Os.close(fd) }
    }.getOrNull()

    private fun inspectChild(canonicalRoot: File, pinned: File, name: String, mountDev: Long, rootFd: Int): Folder? = runCatching {
        UsbEjectPolicy.directChild(canonicalRoot,name) ?: return null
        val child = File(pinned,name)
        val st = Os.lstat(child.path)
        if (!OsConstants.S_ISDIR(st.st_mode) || st.st_dev != mountDev) return null
        val entries=heldListing(child,st) ?: return null
        if(UsbEjectPolicy.thumbnailPattern(name,entries)) {
            val cache=UsbUnmountNative.thumbnail(rootFd,name,st.st_dev,st.st_ino) ?: return null
            return Folder(name,st.st_dev,st.st_ino,modified=st.st_mtime,cache=cache)
        }
        val marker=if(entries.isEmpty()) null else {
            if(!UsbEjectPolicy.markerAllowed(name,entries)) return null
            val m=Os.lstat(File(child,".nomedia").path)
            if(!OsConstants.S_ISREG(m.st_mode) || m.st_size!=0L || m.st_nlink.toLong()!=1L || m.st_dev!=mountDev) return null
            Marker(m.st_dev,m.st_ino,m.st_mtime)
        }
        Folder(name,st.st_dev,st.st_ino,marker,st.st_mtime)
    }.getOrNull()

    private fun inventoryRow(base: File, pinned: File, name: String, dev: Long, rootFd: Int): InventoryRow? {
        val child=File(pinned,name)
        val st=runCatching { Os.lstat(child.path) }.getOrNull()
            ?: return InventoryRow(name,0,Blocked.UNAVAILABLE)
        if(!OsConstants.S_ISDIR(st.st_mode)) {
            return if(OsConstants.S_ISLNK(st.st_mode)) InventoryRow(name,st.st_mtime,Blocked.PROTECTED) else null
        }
        val mtime=st.st_mtime
        if(UsbEjectPolicy.protection(name)) return InventoryRow(name,mtime,Blocked.PROTECTED)
        val standard=runCatching { UsbEjectPolicy.directChild(base,name) }.getOrNull()
        if(standard==null) return InventoryRow(name,mtime,Blocked.NON_STANDARD)
        if(st.st_dev!=dev) return InventoryRow(name,mtime,Blocked.UNAVAILABLE)
        val entries=heldListing(child,st)
            ?: return InventoryRow(name,mtime,Blocked.UNAVAILABLE)
        if(!UsbEjectPolicy.eligibleContents(name,entries) && !UsbEjectPolicy.thumbnailPattern(name,entries))
            return InventoryRow(name,mtime,Blocked.HAS_CONTENTS,count=entries.size)
        val candidate=inspectChild(base,pinned,name,dev,rootFd)
        if(candidate==null) return InventoryRow(name,mtime,if(entries.isEmpty()) Blocked.UNAVAILABLE else if(UsbEjectPolicy.thumbnailPattern(name,entries)) Blocked.HAS_CONTENTS else Blocked.UNSAFE_MARKER)
        if(candidate.dev!=st.st_dev || candidate.ino!=st.st_ino)
            return InventoryRow(name,mtime,Blocked.UNAVAILABLE)
        return InventoryRow(name,mtime,null,candidate)
    }

    fun inspect(context: Context, disk: UsbDisk): Plan? = runCatching {
        if (!current(context,disk)) return null
        val root = root(disk)
        withRoot(root) { pinned, st, fd ->
            val names = pinned.list() ?: return null
            val rows=names.mapNotNull { inventoryRow(root,pinned,it,st.st_dev,fd) }
                .sortedWith(compareBy<InventoryRow>{it.folder==null}.thenBy{it.name.lowercase(java.util.Locale.ROOT)})
            if(!current(context,disk) || !same(Os.lstat(root.path),st.st_dev,st.st_ino)) return null
            Plan(disk,st.st_dev,st.st_ino,rows.mapNotNull{it.folder},rows)
        }
    }.getOrNull()

    fun inspectSmall(context: Context,disk: UsbDisk,limitKiB: Int): SmallUsbPlan? = runCatching {
        if(!SharedFiles.granted() || !connected(context,disk)) return null
        val limit=SmallUsbPolicy.limit(limitKiB) ?: return null
        val root=root(disk)
        withRoot(root){ held,st,_ ->
            val plan=UsbSmallFolder.inspect(held,disk,st,limit)
            if(!SharedFiles.granted() || !connected(context,disk)||!same(Os.lstat(root.path),st.st_dev,st.st_ino)) return null
            if(disk.writable) plan else plan.copy(rows=plan.rows.map{it.copy(eligible=false,reason="Только чтение",autoChecked=false)},trees=emptyMap())
        }
    }.getOrNull()

    fun removeSmall(context: Context,plan:SmallUsbPlan,selected:Set<String>,systemApproved:Boolean):Result = runCatching {
        val disk=plan.disk
        check(current(context,disk))
        val root=root(disk)
        withRoot(root){ held,st,fd ->
            check(same(st,plan.dev,plan.ino))
            UsbSmallFolder.delete(held,fd,plan,selected,systemApproved) {
                current(context,disk)&&same(Os.lstat(root.path),plan.dev,plan.ino)
            }
        }
    }.getOrElse{Result(emptyList(),plan.trees.keys.filter{it in selected})}

    fun removeChecked(context: Context, plan: Plan, selected: Set<String>): Result {
        val chosen = plan.folders.filter { it.name in selected }
        if (chosen.isEmpty()) return Result(emptyList(),emptyList())
        val removed = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val markerOnly = mutableListOf<String>()
        val partialCache=linkedMapOf<String,Int>()
        try {
            if (!current(context,plan.disk)) return Result(emptyList(),chosen.map { it.name })
            val root = root(plan.disk)
            withRoot(root) { pinned, st, fd ->
                check(same(st,plan.dev,plan.ino))
                chosen.forEach { candidate ->
                    val status = runCatching {
                        check(current(context,plan.disk))
                        check(same(Os.lstat(root.path),plan.dev,plan.ino))
                        val actual=checkNotNull(inspectChild(root,pinned,candidate.name,plan.dev,fd))
                        check(actual.dev==candidate.dev && actual.ino==candidate.ino &&
                            actual.marker?.dev==candidate.marker?.dev && actual.marker?.ino==candidate.marker?.ino && actual.cache==candidate.cache)
                        val path = File(pinned,candidate.name).path
                        check(same(Os.lstat(path),candidate.dev,candidate.ino))
                        // Atomic directory-only removal. Nonempty, symlink, file => OS rejects.
                        UsbUnmountNative.remove(fd,candidate)
                    }.getOrDefault(0)
                    when(status){1 -> removed.add(candidate.name); 2 -> markerOnly.add(candidate.name); else -> if(status>=4) partialCache[candidate.name]=status else skipped.add(candidate.name)}
                }
            }
        } catch (_: Exception) {
            skipped.addAll(chosen.map { it.name }.filterNot { it in removed || it in skipped || it in markerOnly || it in partialCache })
        }
        return Result(removed,skipped,markerOnly,partialCache)
    }
}