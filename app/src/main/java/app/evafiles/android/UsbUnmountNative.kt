package app.evafiles.android

internal object UsbUnmountNative {
    private val available by lazy {
        runCatching { System.loadLibrary("eva_empty_dir"); true }.getOrDefault(false)
    }

    @JvmStatic private external fun emptyAt(parent: Int, name: String, dev: Long, ino: Long, markerDev: Long, markerIno: Long, hasMarker: Boolean): Int

    @JvmStatic private external fun thumbnailAt(parent: Int, name: String, dev: Long, ino: Long, expected: LongArray?): LongArray?

    fun thumbnail(parent: Int, name: String, dev: Long, ino: Long): List<Long>? =
        if(available) thumbnailAt(parent,name,dev,ino,null)?.takeIf{it.size==6}?.toList() else null

    @JvmStatic private external fun smallUnlink(parent: Int, name: ByteArray, dev: Long, ino: Long,
        dir: Boolean, bytes: Long, mtime: Long, mNanos: Long, ctime: Long, cNanos: Long, systemApproved: Boolean): Boolean

    fun removeSmall(parent: Int, name: ByteArray, n: SmallUsbNode, systemApproved: Boolean): Boolean =
        available && smallUnlink(parent,name,n.dev,n.ino,n.directory,n.size,n.mtime,n.mNanos,n.ctime,n.cNanos,systemApproved)

    fun remove(parent: Int, folder: UsbEject.Folder): Int {
        val cache=folder.cache
        if(cache!=null) return if(available) thumbnailAt(parent,folder.name,folder.dev,folder.ino,cache.toLongArray())?.singleOrNull()?.toInt() ?: 0 else 0
        val marker=folder.marker
        return if(available) emptyAt(parent,folder.name,folder.dev,folder.ino,marker?.dev ?: 0L,marker?.ino ?: 0L,marker!=null) else 0
    }
}