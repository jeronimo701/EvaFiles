package app.evafiles.android

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.UserInfo
import java.io.IOException
import java.io.OutputStream
import java.net.Socket
import java.net.InetAddress
import javax.net.SocketFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient

internal fun ftpList(scope: NetworkScope, share: NetworkShare, path: List<String>, password: String): List<NetworkEntry> =
    withFtp(scope, share, password) { ftp ->
        if (!ftp.changeWorkingDirectory(unixPath(path))) throw ftpError("Папка недоступна", ftp)
        var rows = ftp.mlistDir()
        if (ftp.replyCode in setOf(500, 501, 502, 504)) rows = ftp.listFiles()
        if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw ftpError("Не удалось прочитать папку", ftp)
        rows.asSequence().filter { it.isDirectory || it.isFile }.take(10_000).map {
            NetworkEntry(it.name, it.isDirectory, if (it.isDirectory) null else it.size, it.timestamp?.timeInMillis)
        }.toList()
    }

internal fun ftpDownload(scope: NetworkScope, share: NetworkShare, path: List<String>, password: String, output: OutputStream): Long =
    withFtp(scope, share, password) { ftp ->
        val stream = ftp.retrieveFileStream(unixPath(path)) ?: throw ftpError("Файл недоступен", ftp)
        val size = stream.use { guardedCopy(scope, it, output) }
        if (!ftp.completePendingCommand()) throw ftpError("Сервер не подтвердил завершение передачи", ftp)
        size
    }

internal fun ftpDeleteFile(scope: NetworkScope, share: NetworkShare, path:List<String>, password:String) =
    withFtp(scope,share,password) { ftp ->
        if (!ftp.changeWorkingDirectory(unixPath(path.dropLast(1)))) throw ftpError("Папка недоступна",ftp)
        var rows=ftp.mlistDir()
        if (ftp.replyCode in setOf(500,501,502,504)) rows=ftp.listFiles()
        if (!FTPReply.isPositiveCompletion(ftp.replyCode) || rows.none { it.isFile && it.name==path.last() })
            throw ftpError("Выбери обычный файл",ftp)
        scope.check()
        if(!ftp.deleteFile(unixPath(path))) throw ftpError("Не удалось удалить файл",ftp)
    }

private fun ftpError(why: String, ftp: FTPClient): IOException = IOException("FTP: " + why + " (" + ftp.replyCode + ").")

@Suppress("DEPRECATION")
private inline fun <T> withFtp(scope: NetworkScope, share: NetworkShare, password: String, block: (FTPClient) -> T): T {
    scope.check()
    require(password.none(Char::isISOControl)) { "FTP credential contains control characters." }
    val ftp = if (share.protocol == NetworkProtocol.FTPS) {
        object : FTPSClient(false) {
            override fun _openDataConnection_(command: String, arg: String?): Socket? {
                scope.check()
                val socket = super._openDataConnection_(command, arg) ?: return null
                try {
                    val control = _socket_ as? SSLSocket
                    if (control == null || socket !is SSLSocket ||
                        control.session.peerCertificates.first() != socket.session.peerCertificates.first()) {
                        throw IOException("FTPS data peer differs from the verified control peer.")
                    }
                    scope.check()
                    return socket
                } catch (e: Exception) {
                    runCatching { socket.close() }
                    throw e
                }
            }
            override fun execPROT(prot: String?) {
                super.execPROT(prot)
                val tlsFactory = _socketFactory_
                // A Passive FTPS connection must use the TLS socket factory established by
                // PROT P; bind its unconnected sockets rather than substituting raw sockets.
                setSocketFactory(object : SocketFactory() {
                    override fun createSocket(): Socket = scope.bind(tlsFactory.createSocket())
                    override fun createSocket(host: String, port: Int): Socket = error("Use an unconnected FTPS socket")
                    override fun createSocket(host: InetAddress, port: Int): Socket = error("Use an unconnected FTPS socket")
                    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket =
                        error("Use an unconnected FTPS socket")
                    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket =
                        error("Use an unconnected FTPS socket")
                })
            }
        }.apply {
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            trust.init(null as KeyStore?)
            setTrustManager(trust.trustManagers.filterIsInstance<X509TrustManager>().first())
            setEndpointCheckingEnabled(true)
        }
    } else FTPClient()
    ftp.setSocketFactory(scope.socketFactory())
    ftp.connectTimeout = 8000
    ftp.defaultTimeout = 8000
    ftp.setDataTimeout(8000)
    ftp.controlEncoding = "UTF-8"
    ftp.setIpAddressFromPasvResponse(false)
    ftp.isRemoteVerificationEnabled = true
    try {
        if (ftp is FTPSClient) ftp.connect(share.host, share.port) else ftp.connect(scope.resolve(share.host), share.port)
        scope.check()
        if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw ftpError("Нет подключения", ftp)
        if (!ftp.login(share.user.ifBlank { "anonymous" }, password)) throw ftpError("Не удалось войти", ftp)
        if (ftp is FTPSClient) {
            ftp.execPBSZ(0)
            ftp.execPROT("P")
        }
        ftp.enterLocalPassiveMode()
        if (!ftp.setFileType(FTP.BINARY_FILE_TYPE)) throw ftpError("Сервер не разрешил двоичный режим", ftp)
        scope.check()
        return block(ftp)
    } finally {
        if (ftp.isConnected) runCatching { ftp.disconnect() }
    }
}

internal fun sftpList(scope: NetworkScope, share: NetworkShare, path: List<String>, password: String): List<NetworkEntry> =
    withSftp(scope, share, password) { channel ->
        val out = ArrayList<NetworkEntry>()
        channel.cd(sftpPath(path))
        channel.ls(".") { entry ->
            scope.check()
            if ((entry.attrs.isDir || entry.attrs.isReg) && isNetworkName(entry.filename)) {
                out += NetworkEntry(entry.filename, entry.attrs.isDir,
                    if (entry.attrs.isDir) null else entry.attrs.size,
                    entry.attrs.mTime.toLong() * 1000L)
            }
            if (out.size >= 10_000) ChannelSftp.LsEntrySelector.BREAK else ChannelSftp.LsEntrySelector.CONTINUE
        }
        out
    }

internal fun sftpDownload(scope: NetworkScope, share: NetworkShare, path: List<String>, password: String, output: OutputStream): Long =
    withSftp(scope, share, password) { channel ->
        val resolved = sftpPath(path)
        if (!channel.lstat(resolved).isReg) throw IOException("SFTP: выбери обычный файл.")
        channel.get(resolved).use { guardedCopy(scope, it, output) }
    }

internal fun sftpDeleteFile(scope: NetworkScope, share: NetworkShare, path:List<String>, password:String) =
    withSftp(scope,share,password) { channel ->
        val target=sftpPath(path)
        if(!channel.lstat(target).isReg) throw IOException("SFTP: удаляются только обычные файлы.")
        scope.check()
        channel.rm(target)
    }

private inline fun <T> withSftp(scope: NetworkScope, share: NetworkShare, password: String, block: (ChannelSftp) -> T): T {
    scope.check()
    val expected = share.expectedHostKey?.trim()?.takeIf { it.matches(Regex("^SHA256:[A-Za-z0-9+/]{43}=?$")) }?.trimEnd('=')
        ?: throw IOException("Укажи SHA256-отпечаток SSH-сервера из доверенного источника.")
    if (share.user.isBlank()) throw IOException("Укажи пользователя SSH.")
    val jsch = JSch()
    var mismatched = false
    jsch.hostKeyRepository = object : HostKeyRepository {
        override fun check(host: String, key: ByteArray): Int {
            val found = fingerprintSshKey(key)
            val same = MessageDigest.isEqual(expected.toByteArray(), found.toByteArray())
            mismatched = !same
            return if (same) HostKeyRepository.OK else HostKeyRepository.CHANGED
        }
        override fun add(hostKey: HostKey?, ui: UserInfo?) = Unit
        override fun remove(host: String?, type: String?) = Unit
        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
        override fun getKnownHostsRepositoryID() = "EvaFiles explicit fingerprint"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }
    val session = jsch.getSession(share.user, share.host, share.port)
    val factory = scope.socketFactory()
    session.setSocketFactory(object : com.jcraft.jsch.SocketFactory {
        override fun createSocket(host: String, port: Int) = factory.createSocket(host, port)
        override fun getInputStream(socket: Socket) = socket.getInputStream()
        override fun getOutputStream(socket: Socket) = socket.getOutputStream()
    })
    session.setConfig("StrictHostKeyChecking", "yes")
    session.setConfig("PreferredAuthentications", "password")
    val pass = password.toByteArray()
    try {
        session.setPassword(pass)
        session.connect(8000)
        session.timeout = 8000
        scope.check()
        val channel = session.openChannel("sftp") as ChannelSftp
        try {
            channel.connect(8000)
            return block(channel)
        } finally { channel.disconnect() }
    } catch (e: com.jcraft.jsch.JSchException) {
        if (mismatched) throw IOException("Отпечаток SSH не совпал. Подключение заблокировано.", e)
        throw IOException("Не удалось подключиться по SFTP.", e)
    } finally {
        pass.fill(0)
        session.disconnect()
    }
}

internal fun fingerprintSshKey(key: ByteArray): String = "SHA256:" +
    Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(key))
internal fun unixPath(path: List<String>): String = "/" + path.joinToString("/")
internal fun sftpPath(path: List<String>): String = unixPath(path).replace("*", "\\*").replace("?", "\\?")
