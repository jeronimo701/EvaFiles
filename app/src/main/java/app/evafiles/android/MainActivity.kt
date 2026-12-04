package app.evafiles.android

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun isWidePaneLayout(widthDp: Int, separatingVertical: Boolean): Boolean =
    separatingVertical || widthDp >= 600

internal fun pickLayout(widthDp: Int, tabletop: Boolean, separatingVertical: Boolean): FoldLayout = when {
    tabletop -> FoldLayout.STACKED
    isWidePaneLayout(widthDp,separatingVertical) -> FoldLayout.SIDE_BY_SIDE
    else -> FoldLayout.COMPACT
}

class MainActivity : ComponentActivity() {
    data class Folder(val uri: Uri, val label: String)
    private val exitBack = ExitBackGate()
    private var exitHint: Toast? = null

    private fun resetExitBack() {
        exitBack.reset()
        exitHint?.cancel()
        exitHint = null
    }

    private fun requestExit() {
        if (exitBack.press(SystemClock.elapsedRealtime())) {
            resetExitBack()
            finish()
        } else {
            exitHint?.cancel()
            exitHint = Toast.makeText(this,"Ещё раз «Назад» для выхода",Toast.LENGTH_SHORT).also { it.show() }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // A navigation-edge gesture may start in the Activity, then get cancelled by Android.
        // Only completed touches count as interaction between system Back invocations.
        if(event.actionMasked == MotionEvent.ACTION_UP) resetExitBack()
        return super.dispatchTouchEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(!hasFocus) resetExitBack()
    }

    override fun onPause() {
        resetExitBack()
        super.onPause()
    }

    private val path = Array(2) { mutableListOf<Folder>() }
    private val files = Array(2) { emptyList<FileRow>() }
    private val loadToken = IntArray(2)
    private val visible = mutableStateListOf(
        PaneUi("Папка A", "", emptyList()),
        PaneUi("Папка Б", "", emptyList())
    )
    private var busy by mutableStateOf(false)
    private var notice by mutableStateOf<String?>(null)
    private var tabletopBounds by mutableStateOf<android.graphics.Rect?>(null)
    private var splitFold by mutableStateOf(false)
    private var chooseSide = 0
    private var sourceSide by mutableStateOf<Int?>(null)
    private var networkSide by mutableStateOf<Int?>(null)
    private val network by lazy { NetworkStorage(applicationContext) }
    private val remote= arrayOfNulls<NetworkSession>(2)
    private val remotePath=Array(2){ mutableListOf<String>() }
    private var pendingPin: Pair<Int,NetworkShare>?=null
    private val wifiPermission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val pending=pendingPin
        pendingPin=null
        if(pending!=null && remote[pending.first]!=null) applyPin(pending.first,pending.second)
    }
    private var volumeChoices by mutableStateOf(emptyList<Pair<Uri,String>>())
    private val sharedSettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (SharedFiles.granted()) {
            volumeChoices = SharedFiles.volumes(this)
            volumeChoices.firstOrNull()?.let { selectLocal(chooseSide,it) }
        } else notice = "Разрешение не включено. Можно выбрать отдельную папку."
    }
    private val roots by lazy { getSharedPreferences("picked-folders", MODE_PRIVATE) }

    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val ix = chooseSide
            val data = requireNotNull(result.data)
            lifecycleScope.launch {
                try {
                    val tree = withContext(Dispatchers.IO) { Storage.persistTree(this@MainActivity, data) }
                    val uri = Storage.root(tree)
                    roots.edit().putString("root" + ix, tree.toString()).apply()
                    remote[ix]=null
                    path[ix].clear()
                    path[ix].add(Folder(uri, rootName(uri)))
                    refresh(ix)
                    notice = null
                } catch (c: CancellationException) { throw c }
                catch (_: SecurityException) { notice = "Android не дал доступ к этой папке. Выбери другую." }
                catch (e: Exception) { notice = e.message ?: "Не удалось открыть папку" }
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        chooseSide = state?.getInt("chooseSide") ?: 0
        for (ix in 0..1) {
            try {
                val stored = roots.getString("root" + ix, null)?.let(Uri::parse)
                val volumes = SharedFiles.volumes(this)
                val local = if(stored == null) volumes.firstOrNull() else volumes.firstOrNull { it.first == stored }
                val root = local?.first ?: stored?.takeIf { it.scheme == "content" }?.let(Storage::root) ?: continue
                path[ix].add(Folder(root, local?.second ?: rootName(root)))
                val links = state?.getStringArrayList("uris" + ix).orEmpty()
                val names = state?.getStringArrayList("names" + ix).orEmpty()
                links.drop(1).take(35).forEachIndexed { n, u ->
                    val uri = Uri.parse(u)
                    if (uri.scheme == root.scheme && uri.authority == root.authority &&
                        (uri.scheme != "file" || runCatching { SharedFiles.file(this,uri).isDirectory }.getOrDefault(false)))
                        path[ix].add(Folder(uri, names.getOrNull(n + 1) ?: "Папка"))
                }
                refresh(ix)
            } catch (_: Exception) {
                path[ix].clear()
                notice = "Один из доступов к папке надо выдать заново."
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    while(true) {
                        for(side in 0..1) {
                            val pinned=remote[side]?.share?.wifiKey
                            if(pinned!=null && network.currentWifiKey()!=pinned) {
                                remote[side]=null
                                remotePath[side].clear()
                                refresh(side)
                            }
                        }
                        kotlinx.coroutines.delay(800)
                    }
                }
                WindowInfoTracker.getOrCreate(this@MainActivity).windowLayoutInfo(this@MainActivity).collect { info ->
                    val hinges = info.displayFeatures.filterIsInstance<FoldingFeature>()
                    tabletopBounds = hinges.firstOrNull { it.orientation == FoldingFeature.Orientation.HORIZONTAL && it.state == FoldingFeature.State.HALF_OPENED }?.bounds
                    splitFold = hinges.any { it.orientation == FoldingFeature.Orientation.VERTICAL && it.isSeparating }
                }
            }
        }
        setContent {
            val dim = isSystemInDarkTheme()
            val colors = if (dim) darkColorScheme(primary=Color(0xffd3baff), secondary=Color(0xffc7bbdc), background=Color(0xff171421), surface=Color(0xff201b2d), surfaceVariant=Color(0xff352c48))
                else lightColorScheme(primary=Color(0xff654091), secondary=Color(0xff6f587f), background=Color(0xfff7f3fc), surface=Color(0xfffffbff), surfaceVariant=Color(0xffe9e0f3))
            MaterialTheme(colorScheme=colors, typography=UbuntuTypography) {
                val widthDp = LocalConfiguration.current.screenWidthDp
                ExplorerScreen(visible[0], visible[1], pickLayout(widthDp, tabletopBounds != null, splitFold), busy, notice,
                    widePaneLayout=isWidePaneLayout(widthDp,splitFold),
                    modalOpen=archiveView!=null || editView!=null || sourceSide!=null || networkSide!=null,
                    onExitBack=::requestExit, resetExitBack=::resetExitBack,
                    onPick={ side -> if (!busy) { volumeChoices=SharedFiles.volumes(this); sourceSide=side } },
                    onOpen={ side, row -> open(side, row.id) },
                    onBack={ side -> goBack(side) },
                    onTransfer={ side, row, move -> transfer(side, row.id, move) },
                    onPin={ side,row -> pinFolder(side,row.id) },
                    onShare={ side,row -> share(side,row.id) }, hingeBounds=tabletopBounds?.let { it.top to it.bottom })
                archiveView?.let { view ->
                    val other=1-view.side
                    ZipBrowser(view,busy,remote[other]==null && path[other].isNotEmpty(),notice,
                        close={archiveView=null;notice=null},
                        open={entry,extract -> zipEntry(view,entry,extract)})
                }
                editView?.let { view ->
                    PlainEditor(view,busy,notice,close={editView=null;notice=null},
                        outside={fileWork{startActivity(android.content.Intent.createChooser(Storage.view(this,view.row),null))}},
                        save={saveText(view,it)})
                }
                sourceSide?.let { side ->
                    SourcePicker(volumeChoices, SharedFiles.supported(), onDismiss={sourceSide=null},
                        onLocal={ selectLocal(side,it); sourceSide=null },
                        onEnable={
                            chooseSide=side; sourceSide=null
                            try { sharedSettings.launch(SharedFiles.settings(this)) }
                            catch (_: ActivityNotFoundException) { notice="Эта система не открыла настройки «Все файлы»." }
                        },
                        onSelect={ chooseSide=side; sourceSide=null; pick.launch(Storage.pickTree()) },
                        onNetwork={sourceSide=null; networkSide=side})
                }
                networkSide?.let { side ->
                    NetworkPicker(network,{networkSide=null}) { session ->
                        remote[side]=session
                        remotePath[side].clear()
                        networkSide=null
                        refresh(side)
                    }
                }
            }
        }
    }


    private var archiveView by mutableStateOf<ArchiveView?>(null)
    private var editView by mutableStateOf<EditView?>(null)

    private fun fileWork(action: suspend ()->Unit) {
        if(busy) return
        busy=true
        notice=null
        lifecycleScope.launch {
            try { action() }
            catch(c: CancellationException) { throw c }
            catch(_: ActivityNotFoundException) { notice="Нет приложения для этого типа файла." }
            catch(_: SecurityException) { notice="Нет доступа к файлу или папке." }
            catch(_: java.util.zip.ZipException) { notice="Не удалось прочитать ZIP. Возможно, он повреждён или защищён паролем." }
            catch(e: Exception) { notice=e.message ?: "Не удалось выполнить операцию." }
            finally { busy=false }
        }
    }

    private fun openZip(side: Int, row: FileRow) = fileWork {
        val entries=withContext(Dispatchers.IO){useArchive(this@MainActivity,row,::zipIndex)}
        archiveView=ArchiveView(side,row,entries)
    }

    private fun zipEntry(view: ArchiveView, entry: ZipItem, extract: Boolean) = fileWork {
        val other=1-view.side
        val dest=if(extract && remote[other]==null) path[other].lastOrNull()?.uri else null
        if(extract && dest==null) throw java.io.IOException("Выбери локальную папку в соседней панели.")
        val result=withContext(Dispatchers.IO) {
            val file=if(extract) java.io.File.createTempFile("zip-extract-", ".tmp", cacheDir)
                else createZipPreviewFile(this@MainActivity,entry.label,entry.size)
            var retain=false
            try {
                useArchive(this@MainActivity,view.row){zip ->
                    if(zipIndex(zip).none { it==entry && !it.directory })
                        throw java.io.IOException("Архив изменился. Открой его заново.")
                    file.outputStream().use { extractZipEntry(zip,entry.path,it,MAX_ARCHIVE_MEMBER) }
                }
                if(dest!=null) Storage.importDownload(this@MainActivity,file,entry.label,dest) to null
                else (null to zipPreviewIntent(this@MainActivity,file)).also { retain=true }
            } finally { if(!retain) file.delete() }
        }
        if(result.second!=null) startActivity(requireNotNull(result.second))
        else {
            notice="Извлечено: "+result.first
            refresh(other)
        }
    }

    private fun openText(side: Int,row: FileRow) = fileWork {
        try {
            val original=withContext(Dispatchers.IO){readText(this@MainActivity,row)}
            editView=EditView(side,row,original)
        } catch(e: java.io.IOException) {
            notice=e.message ?: "Не удалось прочитать текст."
            try { startActivity(android.content.Intent.createChooser(Storage.view(this,row),null)) }
            catch(_: ActivityNotFoundException) { throw e }
        }
    }

    private fun saveText(view: EditView, draft: String) = fileWork {
        val folder=path[view.side].lastOrNull()?.uri ?: throw java.io.IOException("Папка уже недоступна.")
        val saved=withContext(Dispatchers.IO) {
            val tmp=java.io.File.createTempFile("text-edit-", ".tmp", cacheDir)
            try {
                tmp.writeBytes(view.original.bytes(draft))
                Storage.importDownload(this@MainActivity,tmp,view.row.label,folder)
            } finally { tmp.delete() }
        }
        editView=null
        notice="Сохранена копия: "+saved
        refresh(view.side)
    }

    private fun selectLocal(side: Int, volume: Pair<Uri,String>) {
        remote[side]=null
        roots.edit().putString("root"+side,volume.first.toString()).apply()
        path[side].clear()
        path[side].add(Folder(volume.first,volume.second))
        notice=null
        refresh(side)
    }

    override fun onResume() {
        super.onResume()
        if(!SharedFiles.granted()) for(side in 0..1) {
            if(path[side].firstOrNull()?.uri?.scheme != "file") continue
            loadToken[side]++
            path[side].clear()
            files[side]=emptyList()
            visible[side]=PaneUi(if(side==0) "Папка A" else "Папка Б","",emptyList())
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putInt("chooseSide", chooseSide)
        for (ix in 0..1) {
            out.putStringArrayList("uris" + ix, ArrayList(path[ix].map { it.uri.toString() }))
            out.putStringArrayList("names" + ix, ArrayList(path[ix].map(Folder::label)))
        }
        super.onSaveInstanceState(out)
    }

    private fun rootName(uri: Uri): String =
        uri.lastPathSegment.orEmpty().substringAfter(':').trimEnd('/').substringAfterLast('/').ifBlank { "Выбранная папка" }

    private fun refresh(side: Int) {
        val session=remote[side]
        if(session!=null) { refreshRemote(side,session); return }
        val token = ++loadToken[side]
        val at = path[side].lastOrNull()
        if(at==null) {
            files[side]=emptyList()
            visible[side]=PaneUi(if(side==0) "Папка A" else "Папка Б","",emptyList())
            return
        }
        files[side] = emptyList()
        val title = if (side == 0) "Папка A" else "Папка Б"
        val crumb = path[side].takeLast(3).joinToString(" › ") { it.label }
        val sortKey = if (at.uri.scheme=="file") folderSortKey("local",at.uri.path.orEmpty())
            else folderSortKey("saf",at.uri.authority.orEmpty(), android.provider.DocumentsContract.getDocumentId(at.uri))
        visible[side] = PaneUi(title, crumb, emptyList(), path[side].size > 1, true, folderSortKey=sortKey)
        lifecycleScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { Storage.list(this@MainActivity, at.uri) }
                if (loadToken[side] != token) return@launch
                files[side] = list
                visible[side] = PaneUi(title, crumb, list.map {
                    PaneFile(it.uri.toString(), it.label, it.isDir, it.bytes, it.mime, it.modified, it.created)
                }, path[side].size > 1, true, folderTransfers=at.uri.scheme=="file", folderSortKey=sortKey)
            } catch (c: CancellationException) { throw c }
            catch (_: SecurityException) { if (loadToken[side] == token) notice = "Нет доступа. Выбери папку заново." }
            catch (e: Exception) { if (loadToken[side] == token) notice = e.message ?: "Не удалось прочитать папку" }
        }
    }

    private fun open(side: Int, id: String) {
        if (busy) return
        if(remote[side]!=null) {
            val row=visible[side].rows.firstOrNull { it.id==id } ?: return
            if(row.isDirectory) { remotePath[side].add(row.name); refresh(side) }
            else notice="Удержи файл и скопируй его в локальную папку другой панели."
            return
        }
        val file = files[side].firstOrNull { it.uri.toString() == id } ?: return
        if (file.isDir) {
            path[side].add(Folder(file.uri, file.label))
            refresh(side)
        } else if (file.label.endsWith(".zip",ignoreCase=true) || file.mime in setOf("application/zip","application/x-zip-compressed")) {
            openZip(side,file)
        } else if (editableText(file.label,file.mime) && (file.bytes==null || file.bytes<=MAX_TEXT)) {
            openText(side,file)
        } else {
            try { startActivity(Storage.view(this,file)) }
            catch (_: ActivityNotFoundException) { notice = "Нет приложения для открытия файла этого типа." }
            catch (_: SecurityException) { notice = "Нет разрешения на открытие файла." }
            catch (_: java.io.IOException) { notice = "Файл больше недоступен." }
        }
    }


    private fun goBack(side:Int) {
        if(busy) return
        if(remote[side]!=null) {
            if(remotePath[side].isNotEmpty()) remotePath[side].removeAt(remotePath[side].lastIndex)
            refresh(side)
        } else if(path[side].size>1) { path[side].removeAt(path[side].lastIndex); refresh(side) }
    }

    private fun refreshRemote(side:Int, session:NetworkSession) {
        val token=++loadToken[side]
        val nodes=remotePath[side].toList()
        val crumb=(listOf(session.share.label)+nodes).takeLast(3).joinToString(" › ")
        val title=session.share.protocol.name
        val server=session.share
        val sortKey=folderSortKey("network",server.protocol.name,server.host.lowercase(java.util.Locale.ROOT),
            server.port.toString(),server.user,*(networkRoot(server)+nodes).toTypedArray())
        visible[side]=PaneUi(title,crumb,emptyList(),nodes.isNotEmpty(),true,false,true, folderSortKey=sortKey)
        lifecycleScope.launch {
            try {
                val rows=withContext(Dispatchers.IO){network.list(session.share,nodes,session.password)}
                if(loadToken[side]!=token) return@launch
                visible[side]=PaneUi(title,crumb,rows.map {PaneFile(it.name,it.name,it.isDirectory,it.size,modifiedAt=it.modified,createdAt=it.created)},nodes.isNotEmpty(),true,false,true,folderSortKey=sortKey)
            } catch(c:CancellationException){throw c} catch(_:Exception){
                if(loadToken[side]==token) notice="Сетевая папка недоступна. Проверь сеть и подключение."
            }
        }
    }

    private fun pinFolder(side:Int,id:String){
        val session=remote[side] ?: return
        val row=visible[side].rows.firstOrNull{it.id==id && it.isDirectory} ?: return
        val selected=(listOf(session.share.root.trim('/')).filter(String::isNotEmpty)+remotePath[side]+row.name).joinToString("/")
        val share= if(session.share.root==selected) session.share else session.share.copy(id=java.util.UUID.randomUUID().toString(),label=row.name,root=selected)
        if(network.currentWifiKey()!=null) applyPin(side,share)
        else {
            pendingPin=side to share
            wifiPermission.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION,android.Manifest.permission.ACCESS_FINE_LOCATION))
        }
    }

    private fun applyPin(side:Int, share:NetworkShare) {
        val session=remote[side] ?: return
        try {
            val pinned=network.pinToCurrentWifi(share)
            remote[side]=NetworkSession(pinned,session.password)
            remotePath[side].clear()
            refresh(side)
            notice="Папка привязана к текущему Wi-Fi."
        } catch(_:Exception) { notice="Не удалось определить Wi-Fi. Проверь подключение, точную геопозицию и включённую геолокацию." }
    }

    private fun download(side:Int,id:String) {
        val session=remote[side] ?: return
        val row=visible[side].rows.firstOrNull{it.id==id && !it.isDirectory} ?: return
        val to=path[1-side].lastOrNull()?.uri ?: return
        val nodes=remotePath[side].toList()+row.name
        busy=true; notice="Скачиваю файл…"
        lifecycleScope.launch {
            try {
                val name=withContext(Dispatchers.IO){
                    val temp=java.io.File.createTempFile("eva-transfer-",".tmp",cacheDir)
                    try {
                        temp.outputStream().use { network.download(session.share,nodes,session.password,it) }
                        if (row.size!=null && temp.length()!=row.size) throw java.io.IOException("Размер скачанного файла изменился.")
                        if (session.share.wifiKey!=null && session.share.wifiKey!=network.currentWifiKey())
                            throw java.io.IOException("Wi-Fi изменился, копирование остановлено.")
                        Storage.importDownload(this@MainActivity,temp,row.name,to)
                    } finally { temp.delete() }
                }
                notice="Копия готова: "+name
                refresh(1-side)
            } catch(c:CancellationException){throw c} catch(_:Exception){
                notice="Не удалось скачать и проверить файл. Исходник не изменён."
            } finally {busy=false}
        }
    }

    private fun share(side: Int, id: String) {
        if (busy || remote[side] != null) return
        val row = files[side].firstOrNull { it.uri.toString()==id && !it.isDir } ?: return
        try { startActivity(Storage.share(this,row)) }
        catch (_: Exception) { notice = "Файл больше недоступен для отправки." }
    }

    private fun transfer(side: Int, id: String, move: Boolean) {
        if (busy || remote[1-side]!=null) return
        if(remote[side]!=null) { download(side,id); return }
        val file = files[side].firstOrNull { it.uri.toString() == id } ?: return
        val from = path[side].lastOrNull()?.uri ?: return
        val to = path[1-side].lastOrNull()?.uri ?: return
        busy = true
        notice = if (move) "Переношу…" else "Копирую…"
        lifecycleScope.launch {
            try {
                val result = kotlinx.coroutines.runInterruptible(Dispatchers.IO) { Storage.transfer(this@MainActivity, file, from, to, move) }
                notice = result.warning ?: if (move && result.sourceRemoved) "Файл перенесён: " + result.label else "Копия готова: " + result.label
                refresh(0); refresh(1)
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { notice = e.message ?: "Не удалось перенести файл. Проверь доступ и свободное место." }
            finally { busy = false }
        }
    }
}
