package app.evafiles.android

import android.content.Context
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Blocking network operations. Invoke from an I/O thread. No password is persisted. */
class NetworkStorage(context: Context) {
    private val app = context.applicationContext
    private val profiles = NetworkProfiles(app)

    fun currentWifiKey(): String? = profiles.currentWifiKey()
    fun currentWifiNetworkId(): String? = profiles.wifiNetwork()?.toString()
    fun saved(): List<NetworkShare> = profiles.saved()
    fun visible(): List<NetworkShare> = profiles.visible()
    fun save(share: NetworkShare) = profiles.save(share)
    fun remove(id: String) = profiles.remove(id)
    fun pinToCurrentWifi(share: NetworkShare): NetworkShare = profiles.pin(share)
    fun discover(onError: () -> Unit = {}, onFound: (String) -> Unit): AutoCloseable = discoverSmb(app, profiles, onError, onFound)

    fun list(share: NetworkShare, path: List<String>, password: String): List<NetworkEntry> {
        validateEndpoint(share)
        require(path.all(::isNetworkName)) { "Некорректная папка." }
        val scope = profiles.scope(share)
        val segments = networkRoot(share) + path
        val rows = when (share.protocol) {
            NetworkProtocol.SMB -> withSmb(scope, share, password) { session ->
                if (segments.isEmpty()) {
                    ServerService(SMBTransportFactories.SRVSVC.getTransport(session)).getShares1()
                        .filter { it.type == 0 }
                        .map { NetworkEntry(it.netName, true, null, null) }
                } else {
                    val tree = session.connectShare(segments.first()) as? DiskShare
                        ?: throw IOException("Этот ресурс SMB не является папкой.")
                    tree.use {
                        it.list(smbPath(segments.drop(1))).mapNotNull { row ->
                            val attrs = row.fileAttributes
                            if (attrs and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L) return@mapNotNull null
                            val dir = attrs and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
                            NetworkEntry(row.fileName, dir, if (dir) null else row.endOfFile, row.lastWriteTime.toEpochMillis(), row.creationTime.toEpochMillis().takeIf { it > 0L })
                        }
                    }
                }
            }
            NetworkProtocol.SFTP -> sftpList(scope, share, segments, password)
            NetworkProtocol.FTP, NetworkProtocol.FTPS -> ftpList(scope, share, segments, password)
        }
        scope.check()
        return rows.asSequence().filter { isNetworkName(it.name) }.take(10_000)
            .sortedWith(compareByDescending<NetworkEntry> { it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) }.thenBy { it.name })
            .toList()
    }

    fun download(share: NetworkShare, path: List<String>, password: String, output: OutputStream): Long {
        validateEndpoint(share)
        require(path.isNotEmpty() && path.all(::isNetworkName)) { "Выбери файл." }
        val scope = profiles.scope(share)
        val segments = networkRoot(share) + path
        val bytes = when (share.protocol) {
            NetworkProtocol.SMB -> withSmb(scope, share, password) { session ->
                require(segments.size >= 2) { "Выбери файл внутри папки SMB." }
                val tree = session.connectShare(segments.first()) as? DiskShare
                    ?: throw IOException("Этот ресурс SMB не является папкой.")
                tree.use {
                    it.openFile(smbPath(segments.drop(1)), EnumSet.of(AccessMask.GENERIC_READ),
                        null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN,
                        EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE, SMB2CreateOptions.FILE_OPEN_REPARSE_POINT)
                    ).use { file -> file.inputStream.use { stream -> guardedCopy(scope, stream, output) } }
                }
            }
            NetworkProtocol.SFTP -> sftpDownload(scope, share, segments, password, output)
            NetworkProtocol.FTP, NetworkProtocol.FTPS -> ftpDownload(scope, share, segments, password, output)
        }
        scope.check()
        return bytes
    }

    fun deleteOrdinaryFile(share: NetworkShare, path: List<String>, password: String) {
        validateEndpoint(share)
        val segments=networkRoot(share)+path
        require((share.protocol!=NetworkProtocol.SMB || segments.size>=2) && path.isNotEmpty() && segments.all(::isNetworkName)) { "Выбери обычный файл." }
        val scope=profiles.scope(share)
        scope.check()
        when(share.protocol) {
            NetworkProtocol.SMB -> withSmb(scope,share,password) { session ->
                val tree=session.connectShare(segments.first()) as? DiskShare ?: throw IOException("Ресурс SMB недоступен.")
                tree.use {
                    val parent=smbPath(segments.drop(1).dropLast(1))
                    val row=it.list(parent).firstOrNull { entry -> entry.fileName==segments.last() }
                        ?: throw IOException("Файл SMB больше недоступен.")
                    val attrs=row.fileAttributes
                    if((attrs and (FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value or FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value))!=0L)
                        throw IOException("SMB: удаляются только обычные файлы.")
                    scope.check()
                    it.rm(smbPath(segments.drop(1)))
                }
            }
            NetworkProtocol.SFTP -> sftpDeleteFile(scope,share,segments,password)
            NetworkProtocol.FTP,NetworkProtocol.FTPS -> ftpDeleteFile(scope,share,segments,password)
        }
    }

    private fun smbPath(parts: List<String>): String {
        require(parts.none { it.any { ch -> ch in ":*?<>|\"" } }) { "Имя не поддерживается SMB." }
        return parts.joinToString("\\")
    }

    private inline fun <T> withSmb(scope: NetworkScope, share: NetworkShare, password: String,
        block: (Session) -> T): T {
        scope.check()
        // Explicitly selected server only: never follow DFS to another destination.
        val config = SmbConfig.builder().withDfsEnabled(false).withMultiProtocolNegotiate(false)
            .withSigningRequired(share.user.isNotEmpty()).withSocketFactory(scope.socketFactory())
            .withTimeout(8, TimeUnit.SECONDS).withSoTimeout(8, TimeUnit.SECONDS).build()
        val user = share.user.substringAfter('\\')
        val domain = share.user.substringBefore('\\', "")
        val chars = password.toCharArray()
        try {
            return SMBClient(config).use { client ->
                client.connect(share.host, share.port).use { connection ->
                    scope.check()
                    val auth = if (user.isBlank()) AuthenticationContext.guest()
                        else AuthenticationContext(user, chars, domain.ifBlank { null })
                    connection.authenticate(auth).use { session ->
                        scope.check()
                        block(session)
                    }
                }
            }
        } finally {
            chars.fill('\u0000')
        }
    }
}

internal fun guardedCopy(scope: NetworkScope, incoming: InputStream, outgoing: OutputStream): Long {
    val buffer = ByteArray(64 * 1024)
    var bytes = 0L
    while (true) {
        scope.check()
        val n = incoming.read(buffer)
        scope.check()
        if (n < 0) break
        if (n == 0) continue
        outgoing.write(buffer, 0, n)
        bytes = Math.addExact(bytes, n.toLong())
    }
    outgoing.flush()
    scope.check()
    return bytes
}
