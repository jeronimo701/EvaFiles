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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.darkColorScheme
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
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN -> { usbGestureX=event.rawX;usbGestureY=event.rawY }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> resetUsbHeader()
            MotionEvent.ACTION_MOVE -> if(kotlin.math.abs(event.rawX-usbGestureX)>24 || kotlin.math.abs(event.rawY-usbGestureY)>24) resetUsbHeader()
            MotionEvent.ACTION_UP -> resetExitBack()
        }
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
    private data class TelegramOpen(val id: String, val percent: Int?)
    private var telegramOpen by mutableStateOf<TelegramOpen?>(null)
    private fun PaneUi.withTelegramOpen(): PaneUi {
        val pending=telegramOpen ?: return this
        if(rows.none { it.id==pending.id }) return this
        return copy(rows=rows.map { row ->
            if(row.id==pending.id) row.copy(opening=true,openPercent=pending.percent) else row
        })
    }
    private var transferProgress by mutableStateOf<TransferState?>(null)
    private fun transferReporter(title: String,name:String): TransferReporter {
        val token=Any()
        transferProgress=TransferState(token,title,name,0,null,null,null,false)
        return TransferReporter(token,title,name) { state ->
            runOnUiThread { if(transferProgress?.token===token) transferProgress=state }
        }
    }
    private var busy by mutableStateOf(false)
    private var displayedNotice by mutableStateOf<String?>(null)
    private var dismissibleNotice by mutableStateOf(false)
    private var noticeRevision = 0L
    private var notice: String?
        get() = displayedNotice
        set(value) {
            noticeRevision++
            dismissibleNotice = false
            displayedNotice = value
        }

    private fun showDeletionSuccess(text: String) = showTransientNotice(text,4_000)

    private fun showTransientNotice(text: String, millis: Long = 7_000) {
        notice = text
        dismissibleNotice = true
        val revision = noticeRevision
        lifecycleScope.launch {
            kotlinx.coroutines.delay(millis)
            if (noticeRevision == revision) notice = null
        }
    }
    private val refreshingPanels = mutableStateListOf(false,false)
    private var paneMark by mutableStateOf<PaneMark?>(null)
    private var paneMarkSerial=0L
    private fun markPane(side:Int, success:Boolean) {
        val mark=PaneMark(side,success,++paneMarkSerial)
        paneMark=mark
        lifecycleScope.launch {
            kotlinx.coroutines.delay(if(success)1300L else 5000L)
            if(paneMark==mark)paneMark=null
        }
    }
    private var tabletopBounds by mutableStateOf<android.graphics.Rect?>(null)
    private var bookHingeBounds by mutableStateOf<android.graphics.Rect?>(null)
    private var splitFold by mutableStateOf(false)
    private var chooseSide = 0
    private var sourceSide by mutableStateOf<Int?>(null)
    private var networkSide by mutableStateOf<Int?>(null)
    private var networkInitial by mutableStateOf<NetworkShare?>(null)
    private var networkPendingPath = emptyList<String>()
    private val placeStore by lazy { EvaPlacesStore(this) }
    private val folderSort by lazy { FolderSortStore(this) }
    private var savedPlaces by mutableStateOf(emptyList<EvaPlace>())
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
    private var usbEjectDisk by mutableStateOf<UsbDisk?>(null)
    private var usbDisks by mutableStateOf(emptyList<UsbDisk>())
    private var manualUsbConnected by mutableStateOf(false)
    private var usbGestureX=0f
    private var usbGestureY=0f
    private var usbHeaderCount=0
    private var usbHeaderSide=-1
    private var usbHeaderPath: Uri?=null
    private var usbHeaderSince=0L

    private fun resetUsbHeader() {usbHeaderCount=0;usbHeaderSide=-1;usbHeaderPath=null;usbHeaderSince=0L}
    private fun usbHeaderTap(side: Int) {
        val uri=path[side].lastOrNull()?.uri
        if(busy || remote[side]!=null || uri?.scheme!="file"){resetUsbHeader();return}
        val now=SystemClock.elapsedRealtime()
        if(side!=usbHeaderSide || uri!=usbHeaderPath || now-usbHeaderSince>2200L){
            resetUsbHeader();usbHeaderSide=side;usbHeaderPath=uri;usbHeaderSince=now
        }
        if(++usbHeaderCount<5)return
        resetUsbHeader()
        lifecycleScope.launch {
            val target=withContext(Dispatchers.IO){ UsbEject.manualTarget(this@MainActivity,uri) }
            if(target!=null && !busy && remote[side]==null && path[side].lastOrNull()?.uri==uri) {
                manualUsbConnected=true
                usbEjectDisk=target
            }
        }
    }
    private val sharedSettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (SharedFiles.granted()) {
            volumeChoices = SharedFiles.volumes(this)
            volumeChoices.firstOrNull()?.let { selectLocal(chooseSide,it) }
        } else notice = "Разрешение не включено. Можно выбрать отдельную папку."
    }
    private val telegramSetup = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val tree = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && tree != null && app.evafiles.android.telegram.TelegramProvider.owns(this,tree)) {
            showTelegramTree(chooseSide,tree)
        }
    }

    private fun showTelegramTree(side:Int,tree:Uri) {
        roots.edit().putString("root"+side,tree.toString()).apply()
        remote[side]=null
        remotePath[side].clear()
        path[side].clear()
        path[side].add(Folder(Storage.root(tree),"Telegram · личный диск"))
        notice=null
        refresh(side)
        updateTelegram()
    }

    private fun showTelegramSettings(side:Int) {
        if(!telegramShown || busy)return
        chooseSide=side
        telegramSetup.launch(android.content.Intent(this,app.evafiles.android.telegram.TelegramSetupActivity::class.java))
    }

    private fun openTelegram(side:Int) {
        if(!telegramShown || busy)return
        val tree=app.evafiles.android.telegram.TelegramProvider.linkedTree(this)
        if(tree==null)showTelegramSettings(side)
        else if(app.evafiles.android.telegram.TelegramProvider.owns(this,path[side].firstOrNull()?.uri))updateTelegram()
        else showTelegramTree(side,tree)
    }


    private fun showNetwork(side: Int, profile: NetworkShare? = null, subPath: List<String> = emptyList()) {
        networkInitial = profile
        networkPendingPath = subPath
        networkSide = side
    }

    private fun pinnedFolder(side: Int): EvaPlace? {
        val session=remote[side]
        if(session!=null) {
            val segments=remotePath[side].toList()
            val label=segments.lastOrNull() ?: session.share.label.ifBlank { session.share.host }
            return EvaPlace(label=label,profileId=session.share.id,segments=segments)
        }
        val folder=path[side].lastOrNull() ?: return null
        return EvaPlace(label=folder.label, uri=folder.uri.toString())
    }

    private fun keepPlace(place: EvaPlace) {
        if (savedPlaces.none { it.signature==place.signature } && savedPlaces.size>=40) {
            notice="В закреплённом уже 40 мест."; return
        }
        savedPlaces=(savedPlaces+place).distinctBy{it.signature}
        placeStore.save(savedPlaces)
        notice="Закреплено: " + place.label
    }

    private fun keepFolder(side:Int) {
        val pin=pinnedFolder(side) ?: return
        val session=remote[side]
        if (pin.isNetwork && session!=null && runCatching { network.saved().none{it.id==session.share.id} }.getOrDefault(true)) {
            try { network.save(session.share) }
            catch(e:Exception) { notice=e.message ?: "Не удалось сохранить подключение."; return }
        }
        keepPlace(pin)
    }

    private fun openPlace(side:Int, place:EvaPlace) {
        if(busy)return
        if(place.isNetwork) {
            val profile=runCatching { network.visible().firstOrNull { it.id==place.profileId } }.getOrNull()
            if(profile==null){notice="Подключение недоступно. Проверьте Wi-Fi и сохранённый профиль.";return}
            val current=remote.filterNotNull().firstOrNull{it.share==profile}
            if(current==null){ showNetwork(side,profile,place.segments);return }
            remote[side]=current
            remotePath[side].clear()
            remotePath[side].addAll(place.segments)
        } else {
            val uri=Uri.parse(place.uri)
            if(uri.scheme!="content" && uri.scheme!="file"){notice="Эта папка недоступна.";return}
            remote[side]=null
            remotePath[side].clear()
            path[side].clear()
            path[side].add(Folder(uri,place.label))
        }
        notice=null
        refresh(side)
    }

    private fun updateTelegram() {
        if(!telegramShown)return
        app.evafiles.android.telegram.TelegramSource.get(this).sync {
            if (!isDestroyed) for (i in 0..1) {
                if (app.evafiles.android.telegram.TelegramProvider.owns(this,path[i].firstOrNull()?.uri)) refresh(i)
            }
        }
    }


    private val sourcePrefs by lazy { getSharedPreferences("eva-files-sources",MODE_PRIVATE) }
    private var telegramShown by mutableStateOf(false)

    private fun showTelegramSource(shown: Boolean) {
        telegramShown=shown
        sourcePrefs.edit().putBoolean("telegram",shown).apply()
        if(!shown) for(side in 0..1) {
            if(app.evafiles.android.telegram.TelegramProvider.owns(this,path[side].firstOrNull()?.uri)){
                loadToken[side]++
                path[side].clear()
                files[side]=emptyList()
                visible[side]=PaneUi(if(side==0) "Папка A" else "Папка Б","",emptyList())
                roots.edit().remove("root"+side).apply()
                returnToPhone(side)
            }
        }
        if(!shown)sourceSide=null
    }
    private val roots by lazy { getSharedPreferences("picked-folders", MODE_PRIVATE) }

    private fun rememberPhonePath(side: Int) {
        val first = path[side].firstOrNull() ?: return
        if (app.evafiles.android.telegram.TelegramProvider.owns(this, first.uri)) return
        if (first.uri.scheme != "file" && first.uri.scheme != "content") return
        val value = org.json.JSONArray().apply {
            path[side].take(36).forEach { put(org.json.JSONObject().put("uri", it.uri.toString()).put("label", it.label)) }
        }.toString()
        val key = "last-phone-path-$side"
        if (roots.getString(key, null) != value) roots.edit().putString(key, value).apply()
    }

    private fun returnToPhone(side: Int) {
        val remembered = runCatching {
            val a = org.json.JSONArray(roots.getString("last-phone-path-$side", "[]") ?: "[]")
            (0 until a.length().coerceAtMost(36)).map { i ->
                a.getJSONObject(i).let { Folder(Uri.parse(it.getString("uri")), it.getString("label")) }
            }
        }.getOrDefault(emptyList())
        val first = remembered.firstOrNull()?.uri
        val backing = if (first == null) null else when (first.scheme) {
            "file" -> first.takeIf { SharedFiles.granted() && runCatching {
                remembered.all { SharedFiles.file(this,it.uri).isDirectory }
            }.getOrDefault(false) }
            "content" -> runCatching {
                if (app.evafiles.android.telegram.TelegramProvider.owns(this, first)) null else {
                    val authority = requireNotNull(first.authority)
                    val treeId = android.provider.DocumentsContract.getTreeDocumentId(first)
                    val tree = android.provider.DocumentsContract.buildTreeDocumentUri(authority, treeId)
                    val valid = remembered.all { it.uri.scheme == "content" && it.uri.authority == authority &&
                        android.provider.DocumentsContract.getTreeDocumentId(it.uri) == treeId }
                    tree.takeIf { valid && contentResolver.persistedUriPermissions.any { p -> p.isReadPermission && p.uri == tree } }
                }
            }.getOrNull()
            else -> null
        }
        if (backing != null) {
            remote[side] = null
            remotePath[side].clear()
            path[side].clear()
            path[side].addAll(remembered)
            roots.edit().putString("root" + side, backing.toString()).apply()
            notice = null
            refresh(side)
            return
        }
        volumeChoices = SharedFiles.volumes(this)
        val volume = volumeChoices.firstOrNull()
        if (volume != null) selectLocal(side, volume) else sourceSide = side
    }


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
        telegramShown=sourcePrefs.getBoolean("telegram",
            getSharedPreferences("telegram_private_v1",MODE_PRIVATE).contains("setup") ||
            (0..1).any{app.evafiles.android.telegram.TelegramProvider.owns(this,roots.getString("root"+it,null)?.let(Uri::parse))})
        savedPlaces = placeStore.load()
        chooseSide = state?.getInt("chooseSide") ?: 0
        for (ix in 0..1) {
            try {
                val stored = roots.getString("root" + ix, null)?.let(Uri::parse)
                val volumes = SharedFiles.volumes(this)
                val local = if(stored == null) volumes.firstOrNull() else volumes.firstOrNull { it.first == stored }
                val root = local?.first ?: stored?.takeIf { it.scheme == "content" }?.let(Storage::root) ?: continue
                path[ix].add(Folder(root, local?.second ?: if(app.evafiles.android.telegram.TelegramProvider.owns(this,root)) "Telegram · личный диск" else rootName(root)))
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
                    bookHingeBounds = hinges.firstOrNull { it.orientation == FoldingFeature.Orientation.VERTICAL && it.isSeparating }?.bounds
                    splitFold = bookHingeBounds != null
                }
            }
        }
        setContent {
            val colors = darkColorScheme(
                primary = Color(0xffdfc2ff), onPrimary = Color(0xff352044),
                primaryContainer = Color(0xff533767), onPrimaryContainer = Color(0xfff3e2fe),
                secondary = Color(0xffd9c4e9), secondaryContainer = Color(0xff493653),
                onSecondaryContainer = Color(0xfff5e9ff), background = Color(0xff211829),
                surface = Color(0xff291f33), onSurface = Color(0xfffaf2ff),
                surfaceVariant = Color(0xff43334f), onSurfaceVariant = Color(0xffd9cce3),
                outline = Color(0xffa18cab), outlineVariant = Color(0xff776282),
                surfaceContainerLowest = Color(0xff211829), surfaceContainerLow = Color(0xff2e2338),
                surfaceContainer = Color(0xff35283f), surfaceContainerHigh = Color(0xff3b2c46),
                surfaceContainerHighest = Color(0xff43334f)
            )
            val appearance=remember { EvaAppearanceStore(this@MainActivity) }
            val look=appearance.value
            CompositionLocalProvider(LocalEvaAppearanceStore provides appearance, LocalEvaAppearance provides look,
                LocalEvaBaseColors provides colors) {
            MaterialTheme(colorScheme=look.theme.scheme(colors), typography=UbuntuTypography,
                shapes=Shapes(extraSmall=RoundedCornerShape(11.dp),small=RoundedCornerShape(13.dp),
                    medium=RoundedCornerShape(17.dp),large=RoundedCornerShape(22.dp),extraLarge=RoundedCornerShape(25.dp))) {
                transferProgress?.let { TransferProgressDialog(it) }
                val widthDp = LocalConfiguration.current.screenWidthDp
                val shownPins = savedPlaces.filter { telegramShown || it.isNetwork ||
                    !app.evafiles.android.telegram.TelegramProvider.owns(this,Uri.parse(it.uri)) }
                ExplorerScreen(visible[0].withTelegramOpen(), visible[1].withTelegramOpen(), pickLayout(widthDp, tabletopBounds != null, splitFold), busy, notice,
                    onDismissNotice=if(dismissibleNotice) ({ notice=null }) else null,
                    folderSort=folderSort,
                    onSortChanged={ side ->
                        for(i in 0..1) if((side==null||i==side)&&visible[i].available&&remote[i]==null)
                            refresh(i,keepRows=true)
                    },
                    widePaneLayout=isWidePaneLayout(widthDp,splitFold),
                    modalOpen=archiveView!=null || editView!=null || sourceSide!=null || networkSide!=null,
                    onExitBack=::requestExit, resetExitBack=::resetExitBack,
                    onCleanupHeader={usbHeaderTap(it)}, onPick={ side -> resetUsbHeader(); if (!busy) { volumeChoices=SharedFiles.volumes(this); sourceSide=side } },
                    onOpen={ side, row -> open(side, row.id) },
                    onBack={ side -> goBack(side) }, refreshingPanels=refreshingPanels,onRefresh=::refreshByGesture,
                    paneMark=paneMark,onDeniedTransfer={markPane(it,false)},
                    onTransfer={ side, row, move -> transfer(side, row.id, move) },
                    deleteMode=::deleteMode, onDelete=::deleteSelected, onRestore=::restoreSelected,
                    onPin={ side,row -> pinFolder(side,row.id) },
                    onShare={ side,row -> share(side,row.id) }, hingeBounds=tabletopBounds?.let { it.top to it.bottom },
                    bookFold=splitFold,bookHingeX=bookHingeBounds?.let { it.left.toFloat()..it.right.toFloat() },
                    pinnedPlaces=shownPins,
                    telegramShown=telegramShown,onTelegramShown=::showTelegramSource,onTelegramSettings=::showTelegramSettings,
                    savedProfiles={ runCatching { network.visible() }.getOrDefault(emptyList()) },
                    currentPlace=::pinnedFolder,
                    onPinCurrent=::keepFolder,
                    onPinProfile={ p -> keepPlace(EvaPlace(label=p.label.ifBlank { p.host },profileId=p.id)) },
                    onUnpin={ p -> savedPlaces=savedPlaces.filterNot{it.id==p.id};placeStore.save(savedPlaces) },
                    onOpenPlace=::openPlace,
                    quickSources=List(2){ side ->
                        when {
                            remote[side]!=null -> LilacSource.NETWORK
                            app.evafiles.android.telegram.TelegramProvider.owns(this,path[side].firstOrNull()?.uri) -> LilacSource.TELEGRAM
                            else -> LilacSource.PHONE
                        }
                    },
                    onQuickSource={ side, source -> if(!busy) {
                        when(source) {
                            LilacSource.PHONE -> returnToPhone(side)
                            LilacSource.NETWORK -> showNetwork(side)
                            LilacSource.TELEGRAM -> openTelegram(side)
                        }
                    } })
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
                val lowerMenus = !splitFold && (tabletopBounds!=null || getSharedPreferences("eva-files-flex",MODE_PRIVATE).getString("mode",null)=="ON")
                val lowerHeight = tabletopBounds?.let { b ->
                    with(androidx.compose.ui.platform.LocalDensity.current) {
                        (LocalConfiguration.current.screenHeightDp.dp - b.bottom.toDp()).coerceAtLeast(104.dp)
                    }
                }
                LaunchedEffect(sourceSide,usbEjectDisk) {
                    if(sourceSide==null && usbEjectDisk==null) {usbDisks=emptyList();return@LaunchedEffect}
                    while(true) {
                        val (detected,available,hasManual)=withContext(Dispatchers.IO){
                            val activeManual=usbEjectDisk?.takeIf { it.manual && UsbEject.connected(this@MainActivity,it) }
                            Triple(UsbEject.detect(this@MainActivity), if(sourceSide!=null) {
                                runCatching { SharedFiles.volumes(this@MainActivity) }.getOrDefault(emptyList())
                            } else null,activeManual!=null)
                        }
                        manualUsbConnected=hasManual
                        usbDisks=detected
                        if(available!=null) volumeChoices=available
                        kotlinx.coroutines.delay(850)
                    }
                }
                usbEjectDisk?.let { disk ->
                    UsbEjectDialog(disk,if(disk.manual) manualUsbConnected else disk in usbDisks,busy,lowerMenus,lowerHeight,
                        onDismiss={usbEjectDisk=null},
                        onSmallDelete={plan,selected,systemApproved,done ->
                            if(!busy && (if(disk.manual) manualUsbConnected else disk in usbDisks) && usbEjectDisk==disk && plan.disk==disk) fileWork {
                                done(withContext(Dispatchers.IO){UsbEject.removeSmall(this@MainActivity,plan,selected,systemApproved)})
                            }
                        },
                        onSystem={usbEjectDisk=null;UsbEject.systemEject(this)},
                    )
                }
                sourceSide?.let { side ->
                    SourcePicker(volumeChoices, SharedFiles.supported(), onDismiss={sourceSide=null},
                        onLocal={ selectLocal(side,it); sourceSide=null },
                        usbDisks=usbDisks,onUsbSettings={if(!busy){sourceSide=null;UsbEject.systemEject(this)}},onUsbEject={ disk ->
                            if(!busy && disk in usbDisks){usbEjectDisk=disk;sourceSide=null}
                        },
                        onEnable={
                            chooseSide=side; sourceSide=null
                            try { sharedSettings.launch(SharedFiles.settings(this)) }
                            catch (_: ActivityNotFoundException) { notice="Эта система не открыла настройки «Все файлы»." }
                        },
                        onSelect={ chooseSide=side; sourceSide=null; pick.launch(Storage.pickTree()) },
                        onNetwork={sourceSide=null; showNetwork(side)},
                        telegramShown=telegramShown,
                        onTelegram={ sourceSide=null; openTelegram(side) }, lower=lowerMenus, lowerHeight=lowerHeight,
                        quickPins=shownPins.takeIf { !lowerMenus && !isWidePaneLayout(widthDp,splitFold) },
                        currentPin=pinnedFolder(side),
                        onQuickPinOpen={ place -> sourceSide=null; openPlace(side,place) },
                        onQuickPinAdd={ keepFolder(side) },
                        onQuickPinMove={ id, neighbour ->
                            val reordered = swapPinnedPlaces(savedPlaces, id, neighbour)
                            if (reordered !== savedPlaces) { savedPlaces = reordered; placeStore.save(reordered) }
                        },
                        onQuickPinRemove={ place ->
                            savedPlaces = savedPlaces.filterNot { it.id == place.id }
                            placeStore.save(savedPlaces)
                        },
                        onTrash=if(!SharedFiles.granted()) null else { {
                            val trash=LocalTrash.roots(this)
                            val current=path[side].lastOrNull()?.uri?.path.orEmpty()
                            val entry=trash.firstOrNull{ current.startsWith(it.first.path.orEmpty().substringBeforeLast('/')+"/") } ?: trash.firstOrNull()
                            sourceSide=null
                            if(entry==null) notice="Корзина EvaFiles пока пуста." else selectLocal(side,entry)
                        } })
                }
                networkSide?.let { side ->
                    NetworkPicker(network, {
                        networkSide=null
                        networkInitial=null
                        networkPendingPath=emptyList()
                    }, initialProfile=networkInitial, tabletop=lowerMenus, maxPopupHeight=lowerHeight) { session ->
                        remote[side]=session
                        remotePath[side].clear()
                        remotePath[side].addAll(networkPendingPath)
                        networkSide=null
                        networkInitial=null
                        networkPendingPath=emptyList()
                        refresh(side)
                    }
                }
            }
            }
        }
    }


    private var archiveView by mutableStateOf<ArchiveView?>(null)
    private var editView by mutableStateOf<EditView?>(null)

    private fun deleteMode(side:Int, file:PaneFile):Int {
        if (remote[side]!=null) return if(!file.isDirectory) 1 else 0
        val uri=files[side].firstOrNull{it.uri.toString()==file.id}?.uri ?: return 0
        if(app.evafiles.android.telegram.TelegramProvider.owns(this,uri)) return 0
        if(uri.scheme=="file") {
            if(!SharedFiles.granted() || uri.lastPathSegment==LocalTrash.DIR) return 0
            return if(LocalTrash.isEntry(this,uri)) 3 else if(LocalTrash.contains(this,uri)) {if(file.isDirectory || uri.lastPathSegment==".eva-original-path") 0 else 1} else 2
        }
        return if(file.isDirectory) 0 else 1
    }

    private fun deleteSelected(side:Int, file:PaneFile, permanently:Boolean) {
        val mode=deleteMode(side,file)
        if(mode==0 || mode==3 || !permanently && mode!=2 || permanently && file.isDirectory) return
        val session=remote[side]
        val segments=remotePath[side].toList()
        val row=files[side].firstOrNull{it.uri.toString()==file.id}
        fileWork(transientFailure=true) {
            withContext(Dispatchers.IO) {
                if (session!=null) network.deleteOrdinaryFile(session.share,segments+file.name,session.password)
                else {
                    val chosen=requireNotNull(row)
                    if(!permanently) LocalTrash.move(this@MainActivity,chosen.uri)
                    else if(chosen.uri.scheme=="file")
                        java.nio.file.Files.delete(SharedFiles.file(this@MainActivity,chosen.uri).toPath())
                    else if(!android.provider.DocumentsContract.deleteDocument(contentResolver,chosen.uri))
                        throw java.io.IOException("Источник не удалил файл.")
                }
            }
            refresh(side)
            showDeletionSuccess(if(permanently) "Файл удалён навсегда." else "Перемещено в корзину EvaFiles. Откройте её через «Источник панели».")
        }
    }

    private fun restoreSelected(side:Int, file:PaneFile) {
        if(deleteMode(side,file)!=3) return
        val uri=files[side].firstOrNull{it.uri.toString()==file.id}?.uri ?: return
        fileWork(transientFailure=true) {
            withContext(Dispatchers.IO) { LocalTrash.restore(this@MainActivity,uri) }
            refresh(side)
            notice="Восстановлено в исходную папку."
        }
    }

    private fun fileWork(transientFailure: Boolean = false, action: suspend ()->Unit) {
        if(busy) return
        busy=true
        notice=null
        fun failure(text: String) {
            if(transientFailure) showTransientNotice(text) else notice=text
        }
        lifecycleScope.launch {
            try { action() }
            catch(c: CancellationException) { throw c }
            catch(_: ActivityNotFoundException) { failure("Нет приложения для этого типа файла.") }
            catch(_: SecurityException) { failure("Нет доступа к файлу или папке.") }
            catch(_: java.util.zip.ZipException) { failure("Не удалось прочитать ZIP. Возможно, он повреждён или защищён паролем.") }
            catch(e: Exception) { failure(e.message ?: "Не удалось выполнить операцию.") }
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
        val other=1-view.side
        val sibling=visible[other]
        if(sibling.available&&remote[other]==null&&folderSort.rules.order(sibling.folderSortKey).byTime)refresh(other,keepRows=true)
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
        lifecycleScope.launch(Dispatchers.IO) { runCatching { LocalTrash.expire(applicationContext) } }
        updateTelegram()
        if(!SharedFiles.granted()) for(side in 0..1) {
            if(path[side].firstOrNull()?.uri?.scheme != "file") continue
            loadToken[side]++
            path[side].clear()
            files[side]=emptyList()
            visible[side]=PaneUi(if(side==0) "Папка A" else "Папка Б","",emptyList())
        }
        if(!busy)for(side in 0..1) {
            val pane=visible[side]
            if(pane.available&&files[side].isNotEmpty()&&remote[side]==null&&!pane.telegram&&folderSort.rules.order(pane.folderSortKey).byTime)
                refresh(side,keepRows=true)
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

    private fun refreshByGesture(side:Int) {
        if (busy || refreshingPanels[side] || !visible[side].available) return
        refreshingPanels[side]=true
        notice=null
        val started=android.os.SystemClock.elapsedRealtime()
        val at=path[side].lastOrNull()?.uri
        fun finish() {
            lifecycleScope.launch {
                kotlinx.coroutines.delay((370-(android.os.SystemClock.elapsedRealtime()-started)).coerceAtLeast(0L))
                refreshingPanels[side]=false
            }
        }
        if(telegramShown && app.evafiles.android.telegram.TelegramProvider.owns(this,at)){
            val source=app.evafiles.android.telegram.TelegramSource.get(this)
            source.sync {
                if(isDestroyed)return@sync
                if(at!=path[side].lastOrNull()?.uri){finish();return@sync}
                source.lastSyncError()?.let { notice=it }
                refresh(side,keepRows=true,done=::finish)
            }
        } else refresh(side,keepRows=true,done=::finish)
    }

    private fun refresh(side: Int, keepRows: Boolean = false, done: () -> Unit = {}) {
        val session=remote[side]
        if(session!=null) { refreshRemote(side,session,keepRows,done); return }
        rememberPhonePath(side)
        val token = ++loadToken[side]
        val at = path[side].lastOrNull()
        if(at==null) {
            files[side]=emptyList()
            visible[side]=PaneUi(if(side==0) "Папка A" else "Папка Б","",emptyList())
            done()
            return
        }
        if(!keepRows) files[side] = emptyList()
        val telegram = app.evafiles.android.telegram.TelegramProvider.owns(this,at.uri)
        val title = if (side == 0) "Папка A" else "Папка Б"
        val crumb = path[side].takeLast(3).joinToString(" › ") { it.label }
        val sortKey = if (at.uri.scheme=="file") folderSortKey("local",at.uri.path.orEmpty())
            else folderSortKey("saf",at.uri.authority.orEmpty(), android.provider.DocumentsContract.getDocumentId(at.uri))
        if(!keepRows) visible[side] = PaneUi(title, crumb, emptyList(), path[side].size > 1, true, writable=!telegram,folderSortKey=sortKey, telegram=telegram)
        val scanContents=!telegram&&folderSort.rules.order(sortKey).byTime
        lifecycleScope.launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    val scope=kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]
                    val rows=Storage.list(this@MainActivity,at.uri,scanContents){scope?.isActive==false}
                    if(at.uri.scheme=="file" && LocalTrash.isEntry(this@MainActivity,at.uri))
                        rows.filterNot{it.label==".eva-original-path"}
                    else if(at.uri.scheme=="file" && LocalTrash.contains(this@MainActivity,at.uri)) rows.map{row ->
                        LocalTrash.displayName(this@MainActivity,row.uri)?.let{row.copy(label=it)} ?: row
                    }
                    else rows
                }
                if (loadToken[side] != token) return@launch
                files[side] = list
                visible[side] = PaneUi(title, crumb, list.map {
                    PaneFile(it.uri.toString(), it.label, it.isDir, it.bytes, it.mime, it.modified, it.created,contentsModifiedAt=it.contentsModified)
                }, path[side].size > 1, true, writable=!telegram,folderTransfers=at.uri.scheme=="file", folderSortKey=sortKey,telegram=telegram)
            } catch (c: CancellationException) { throw c }
            catch (_: SecurityException) { if (loadToken[side] == token) notice = "Нет доступа. Выбери папку заново." }
            catch (e: Exception) { if (loadToken[side] == token) notice = e.message ?: "Не удалось прочитать папку" }
            finally { done() }
        }
    }

    private fun apkPermissionReady():Boolean {
        val allowed=try{packageManager.canRequestPackageInstalls()}catch(_:SecurityException){false}
        if(allowed)return true
        notice="Разрешите EvaFiles установку неизвестных приложений в настройках Android, затем снова откройте APK."
        try{startActivity(installPermissionIntent(this))}
        catch(_:ActivityNotFoundException){ notice="Откройте системные настройки → Установка неизвестных приложений → EvaFiles." }
        catch(_:SecurityException){ notice="Android ограничивает установку из EvaFiles. Проверьте системные настройки." }
        return false
    }

    private fun launchApk(viewer:android.content.Intent){
        if(!apkPermissionReady())return
        try { startActivity(installerIntent(viewer)) }
        catch(_:ActivityNotFoundException) {
            try{startActivity(installerViewFallback(viewer))}
            catch(_:ActivityNotFoundException){notice="Системный установщик APK недоступен."}
            catch(_:SecurityException){notice="Android запретил открытие APK. Проверьте разрешение и политику устройства."}
        }
        catch(_:SecurityException){notice="Android запретил открытие APK. Проверьте разрешение и политику устройства."}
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
        val installing=isApkFile(file.label,file.isDir)
        if (file.isDir) {
            path[side].add(Folder(file.uri, file.label))
            refresh(side)
        } else if(app.evafiles.android.telegram.TelegramProvider.owns(this,file.uri)) {
            if((installing||!file.mime.startsWith("video/")) && (file.bytes ?: Long.MAX_VALUE)>128L*1024*1024) {
                notice="Большой файл. Скопируй его в выбранную папку другой панели."
                return
            }
            if(installing&&!apkPermissionReady())return
            fileWork {
                val intent=app.evafiles.android.telegram.TelegramProvider.view(this,file.uri,file.label,if(installing)APK_MIME else file.mime)
                if(installing||!file.mime.startsWith("video/")) {
                    telegramOpen=TelegramOpen(id,null)
                    try {
                        val expected=file.bytes ?: 0L
                        withContext(Dispatchers.IO) {
                            var lastPercent=-1
                            app.evafiles.android.telegram.TelegramProvider.preparePreview(this@MainActivity,requireNotNull(intent.data)) { bytes ->
                                val pct=if(expected>0) ((bytes.coerceIn(0L,expected)*100L)/expected).toInt() else -1
                                if(pct>=0 && pct!=lastPercent) {
                                    lastPercent=pct
                                    runOnUiThread {
                                        if(telegramOpen?.id==id) telegramOpen=TelegramOpen(id,pct)
                                    }
                                }
                            }
                        }
                    } finally { telegramOpen=null }
                }
                if(installing)launchApk(intent) else startActivity(intent)
            }
        } else if (installing) {
            if(!apkPermissionReady())return
            try{launchApk(Storage.view(this,file))}
            catch(_:java.io.IOException){notice="APK больше недоступен."}
            catch(_:SecurityException){notice="Нет доступа к выбранному APK."}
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

    private fun refreshRemote(side:Int, session:NetworkSession,keepRows:Boolean=false,done:()->Unit={}) {
        val token=++loadToken[side]
        val nodes=remotePath[side].toList()
        val crumb=(listOf(session.share.label)+nodes).takeLast(3).joinToString(" › ")
        val title=session.share.protocol.name
        val server=session.share
        val sortKey=folderSortKey("network",server.protocol.name,server.host.lowercase(java.util.Locale.ROOT),
            server.port.toString(),server.user,*(networkRoot(server)+nodes).toTypedArray())
        if(!keepRows) visible[side]=PaneUi(title,crumb,emptyList(),nodes.isNotEmpty(),true,false,true, folderSortKey=sortKey)
        lifecycleScope.launch {
            try {
                val rows=withContext(Dispatchers.IO){network.list(session.share,nodes,session.password)}
                if(loadToken[side]!=token) return@launch
                visible[side]=PaneUi(title,crumb,rows.map {PaneFile(it.name,it.name,it.isDirectory,it.size,modifiedAt=it.modified,createdAt=it.created)},nodes.isNotEmpty(),true,false,true,folderSortKey=sortKey)
            } catch(c:CancellationException){throw c} catch(_:Exception){
                if(loadToken[side]==token) notice="Сетевая папка недоступна. Проверь сеть и подключение."
            } finally { done() }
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
        val report=transferReporter("Копирование из сети",row.name)
        busy=true; notice="Скачиваю файл…"
        lifecycleScope.launch {
            try {
                val name=withContext(Dispatchers.IO){
                    val temp=java.io.File.createTempFile("eva-transfer-",".tmp",cacheDir)
                    try {
                        temp.outputStream().use { stream -> network.download(session.share,nodes,session.password,report.counting(stream,row.size)) }
                        if (row.size!=null && temp.length()!=row.size) throw java.io.IOException("Размер скачанного файла изменился.")
                        if (session.share.wifiKey!=null && session.share.wifiKey!=network.currentWifiKey())
                            throw java.io.IOException("Wi-Fi изменился, копирование остановлено.")
                        report.finishPhase()
                        Storage.importDownload(this@MainActivity,temp,row.name,to)
                    } finally { temp.delete() }
                }
                notice="Копия готова: "+name
                markPane(1-side,true)
                refresh(1-side)
            } catch(c:CancellationException){throw c} catch(_:Exception){
                notice="Не удалось скачать и проверить файл. Исходник не изменён."
            } finally {transferProgress=null;busy=false}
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
        val to = path[1-side].lastOrNull()?.uri ?: return
        if(app.evafiles.android.telegram.TelegramProvider.owns(this,to)){markPane(1-side,false);return}
        if(remote[side]!=null) { download(side,id); return }
        val file = files[side].firstOrNull { it.uri.toString() == id } ?: return
        val from = path[side].lastOrNull()?.uri ?: return
        val copyOnly = app.evafiles.android.telegram.TelegramProvider.owns(this,from)
        if(move&&copyOnly){markPane(side,false);return}
        val report=transferReporter(if(move && !copyOnly) "Перемещение" else "Копирование",file.label)
        busy = true
        notice = if (move) "Переношу…" else "Копирую…"
        lifecycleScope.launch {
            try {
                val result = kotlinx.coroutines.runInterruptible(Dispatchers.IO) { Storage.transfer(this@MainActivity, file, from, to, move && !copyOnly, report::update, report::finishPhase) }
                notice = result.warning ?: if (move && result.sourceRemoved) "Файл перенесён: " + result.label else "Копия готова: " + result.label
                if(result.warning==null)markPane(1-side,true)
                refresh(0); refresh(1)
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { notice = e.message ?: "Не удалось перенести файл. Проверь доступ и свободное место." }
            finally { transferProgress=null;busy = false }
        }
    }
}
