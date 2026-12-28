package app.evafiles.android

import androidx.activity.compose.BackHandler
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.flow.drop
import kotlin.math.abs
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

data class PaneFile(val id: String, val name: String, val isDirectory: Boolean, val size: Long? = null, val mime: String? = null, val modifiedAt: Long? = null, val createdAt: Long? = null, val opening: Boolean = false, val openPercent: Int? = null, val contentsModifiedAt: Long? = null, val showModificationDate:Boolean = false)
data class PaneUi(val title: String, val path: String, val rows: List<PaneFile>, val canGoBack: Boolean = false, val available: Boolean = false, val writable: Boolean = available, val remote: Boolean = false, val folderTransfers: Boolean = false, val folderSortKey: String? = null, val telegram:Boolean=false)
internal data class PaneMark(val side:Int,val success:Boolean,val serial:Long)
internal const val TELEGRAM_READ_ONLY = "Диск Telegram только для чтения. Отправь файл в тему «Входящие» через Telegram."
enum class FoldLayout { COMPACT, SIDE_BY_SIDE, STACKED }

internal enum class PaneDragAxis(val x: Boolean,val direction: Float) {
    RIGHT(true,1f), LEFT(true,-1f), DOWN(false,1f), UP(false,-1f);
    /** Ignore jitter and diagonal movements that are not headed toward the other pane. */
    fun begins(dx: Float,dy: Float,minimum: Float): Boolean {
        val forward=(if(x)dx else dy)*direction
        val cross=abs(if(x)dy else dx)
        return forward>=minimum && cross<=forward*1.3f
    }
}

private data class Selected(val side: Int, val file: PaneFile)
private data class Transfer(val selected: Selected, val move: Boolean)
private data class StagedTransfer(val selected: Selected, val move: Boolean)
private data class Drag(val selected: Selected, val point: Offset, val targetCued:Boolean)
private data class SortTarget(val side: Int, val folderKey: String)
internal fun dragGhostOffset(finger: Offset, host: Size, card: Size, gap: Float): IntOffset {
    val x = (finger.x - card.width / 2).coerceIn(0f, (host.width - card.width).coerceAtLeast(0f))
    val y = (finger.y - card.height - gap)
        .coerceIn(0f, (host.height - card.height).coerceAtLeast(0f))
    return IntOffset(x.roundToInt(),y.roundToInt())
}
private fun tab(side: Int) = if (side == 0) "A" else "B"

internal enum class PaneDisplay {
    AUTO, STACKED, SINGLE;

    fun resolve(wide: Boolean): FoldLayout = when {
        wide -> FoldLayout.SIDE_BY_SIDE
        this == STACKED -> FoldLayout.STACKED
        else -> FoldLayout.COMPACT
    }

    fun toggle() = if (this == STACKED) SINGLE else STACKED

    companion object {
        fun restore(value: String?): PaneDisplay = entries.firstOrNull { it.name == value } ?: AUTO
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExplorerScreen(
    left: PaneUi, right: PaneUi, layout: FoldLayout, busy: Boolean, message: String?,
    onPick: (Int) -> Unit, onCleanupHeader: (Int) -> Unit = {}, onOpen: (Int, PaneFile) -> Unit, onBack: (Int) -> Unit,
    refreshingPanels: List<Boolean> = emptyList(), onRefresh:(Int)->Unit = {},
    paneMark:PaneMark?=null, onDeniedTransfer:(Int)->Unit={},
    onTransfer: (Int, PaneFile, Boolean) -> Unit,
    onPin: (Int, PaneFile) -> Unit,
    onShare: (Int, PaneFile) -> Unit,
    deleteMode: (Int, PaneFile) -> Int = { _,_->0 },
    onDelete: (Int, PaneFile, Boolean) -> Unit = { _,_,_-> },
    onRestore: (Int, PaneFile) -> Unit = { _,_-> },
    widePaneLayout: Boolean,
    modalOpen: Boolean,
    onExitBack: () -> Unit,
    resetExitBack: () -> Unit,
    hingeBounds: Pair<Int,Int>? = null,
    bookFold: Boolean = false,
    bookHingeX: ClosedFloatingPointRange<Float>? = null,
    pinnedPlaces: List<EvaPlace> = emptyList(),
    savedProfiles: () -> List<NetworkShare> = { emptyList() },
    currentPlace: (Int) -> EvaPlace? = { null },
    onPinCurrent: (Int) -> Unit = {},
    onPinProfile: (NetworkShare) -> Unit = {},
    onUnpin: (EvaPlace) -> Unit = {},
    onOpenPlace: (Int,EvaPlace) -> Unit = {_,_->},
    telegramShown:Boolean = true, onTelegramShown:(Boolean)->Unit = {}, onTelegramSettings:(Int)->Unit = {},
    quickSources: List<LilacSource> = emptyList(),
    onQuickSource: ((Int, LilacSource) -> Unit)? = null,
    onDismissNotice: (() -> Unit)? = null,
    folderSort: FolderSortStore,
    onSortChanged: (Int?) -> Unit = {},
) {
    val view=LocalView.current
    val feedback=rememberFileFeedback()
    var feedbackOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var appearanceOpen by rememberSaveable { mutableStateOf(false) }
    val appearanceStore=LocalEvaAppearanceStore.current
    fun signal(cue:FileCue)=feedback.signal(view,cue)
    val context=LocalContext.current
    val aboutFace = remember(context.applicationContext) { EvaFaceCycle.drawable(context) }
    val rules=folderSort.rules
    val leftOrder=rules.order(left.folderSortKey)
    val rightOrder=rules.order(right.folderSortKey)
    fun sortedDisplay(rows:List<PaneFile>,order:FolderOrder)=sortedFolderRows(rows,order,rules.foldersFirst).let{sorted->
        if(order.byTime)sorted.map{it.copy(showModificationDate=true)} else sorted
    }
    val leftRows=remember(left.rows,leftOrder,rules.foldersFirst) { sortedDisplay(left.rows,leftOrder) }
    val rightRows=remember(right.rows,rightOrder,rules.foldersFirst) { sortedDisplay(right.rows,rightOrder) }
    val panes = listOf(left.copy(rows=leftRows),right.copy(rows=rightRows))
    var sortTarget by remember { mutableStateOf<SortTarget?>(null) }
    var sortPreview by remember { mutableStateOf(FolderOrder.NAME_ASC) }
    var confirmGlobalSort by remember { mutableStateOf<FolderOrder?>(null) }
    fun openSort(side:Int) {
        val key=panes[side].folderSortKey ?: return
        sortPreview=rules.order(key)
        sortTarget=SortTarget(side,key)
    }
    var active by rememberSaveable { mutableStateOf(0) }
    var clipboard by remember { mutableStateOf<StagedTransfer?>(null) }
    var removal by remember { mutableStateOf<Selected?>(null) }
    val stylePrefs = remember(context.applicationContext) { context.getSharedPreferences("eva-files-appearance",0) }
    var paletteA by remember { mutableStateOf(PaneTint.restore(0, stylePrefs.getString("folder_a",null))) }
    var paletteB by remember { mutableStateOf(PaneTint.restore(1, stylePrefs.getString("folder_b",null))) }
    var colorsOpen by rememberSaveable { mutableStateOf(false) }
    val palette = listOf(paletteA,paletteB)
    fun setPalette(side: Int, tint: PaneTint) {
        if (side == 0) paletteA = tint else paletteB = tint
        stylePrefs.edit().putString(if (side == 0) "folder_a" else "folder_b",tint.name).apply()
    }
    val scrollStates = listOf(rememberLazyListState(),rememberLazyListState())
    val flexPrefs = remember(context.applicationContext) { context.getSharedPreferences("eva-files-flex",0) }
    var flexMode by remember { mutableStateOf(FlexMode.load(flexPrefs.getString("mode",null))) }
    var paneDisplay by remember { mutableStateOf(PaneDisplay.restore(flexPrefs.getString("pane.display",null))) }
    fun cycleFlex() {
        flexMode = FlexMode.entries[(flexMode.ordinal + 1) % FlexMode.entries.size]
        flexPrefs.edit().putString("mode",flexMode.name).apply()
    }
    var dockCollapsed by remember { mutableStateOf(flexPrefs.getBoolean("regular.dock.collapsed", false)) }
    fun collapseDock(value: Boolean) {
        dockCollapsed = value
        flexPrefs.edit().putBoolean("regular.dock.collapsed", value).apply()
    }
    val isFlex = !bookFold && (flexMode == FlexMode.ON || (flexMode == FlexMode.AUTO && layout == FoldLayout.STACKED))
    var railExpanded by rememberSaveable { mutableStateOf(flexPrefs.getBoolean("rail.expanded",false)) }
    var pinOpen by rememberSaveable { mutableStateOf(false) }
    var flexOverflow by rememberSaveable { mutableStateOf(false) }
    var pinProfiles by remember { mutableStateOf(emptyList<NetworkShare>()) }
    fun managePlaces() {
        pinProfiles = savedProfiles()
        pinOpen = true
    }
    val showStackToggle = !widePaneLayout
    var flexExpanded by rememberSaveable { mutableStateOf(false) }
    val flexTwoPanes = isFlex && !flexExpanded
    val renderLayout = if (isFlex) {
        if (flexTwoPanes) FoldLayout.SIDE_BY_SIDE else FoldLayout.COMPACT
    } else paneDisplay.resolve(widePaneLayout)
    var landscapeRatio by rememberSaveable { mutableStateOf(flexPrefs.getFloat("divider.landscape", .5f)) }
    var flexRatio by rememberSaveable { mutableStateOf(flexPrefs.getFloat("divider.flex", .5f)) }
    var stackedRatio by rememberSaveable { mutableStateOf(flexPrefs.getFloat("divider.stacked", .5f)) }
    fun savePaneRatios() {
        flexPrefs.edit().putFloat("divider.landscape",landscapeRatio)
            .putFloat("divider.flex",flexRatio).putFloat("divider.stacked",stackedRatio).apply()
    }
    val stacked = renderLayout == FoldLayout.STACKED
    var flexEdit by rememberSaveable { mutableStateOf(false) }
    var flexFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var menuFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var listTopInWindow by remember { mutableStateOf<Float?>(null) }
    val density = LocalDensity.current
    val splitListHeight = listTopInWindow?.let { top -> hingeBounds?.first?.let { y ->
        with(density) { (y - top).toDp().coerceAtLeast(68.dp) }
    } }
    val flexMenuHeight = hingeBounds?.let {
        with(density){(androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp - it.second.toDp()).coerceAtLeast(104.dp)}
    }
    val hingeGap = with(density) { ((hingeBounds?.let { it.second - it.first } ?: 0).toDp() + 6.dp) }
    LaunchedEffect(active,left.path,right.path) { flexFocus = null; menuFocus = null }
    LaunchedEffect(isFlex) { if (!isFlex) flexEdit = false }
    var selected by remember { mutableStateOf<Selected?>(null) }
    var info by remember { mutableStateOf<PaneFile?>(null) }
    var pending by remember { mutableStateOf<Transfer?>(null) }
    var drag by remember { mutableStateOf<Drag?>(null) }
    var about by rememberSaveable { mutableStateOf(false) }
    val paneBounds = remember(renderLayout) { mutableStateMapOf<Int, Rect>() }
    var ghostHost by remember { mutableStateOf(Rect.Zero) }
    fun targetFor(pick: Selected, point: Offset): Int? {
        val other = 1-pick.side
        return other.takeIf { renderLayout != FoldLayout.COMPACT && !busy &&
            allowsFileDrop(panes[pick.side],panes[other],pick.file) &&
            paneBounds[other]?.contains(point)==true }
    }
    LaunchedEffect(renderLayout,busy,left.path,right.path,left.available,right.available) { drag = null }
    val bySelection = selected?.takeIf { pick -> panes[pick.side].rows.any { it.id == pick.file.id } }
    val colors = MaterialTheme.colorScheme
    fun clearSelection() { selected = null; drag = null }
    fun toggleStacked() {
        if (!showStackToggle || busy) return
        clearSelection()
        menuFocus = null
        paneDisplay = paneDisplay.toggle()
        flexPrefs.edit().putString("pane.display",paneDisplay.name).apply()
    }
    fun allowsTransfer(pick: Selected): Boolean =
        allowsFileDrop(panes[pick.side],panes[1-pick.side],pick.file)
    fun tryPaste(staged:StagedTransfer) {
        val item=staged.selected
        val destination=1-item.side
        if (panes[destination].telegram) {onDeniedTransfer(destination);return}
        if (staged.move && panes[item.side].telegram) {onDeniedTransfer(item.side);return}
        if (allowsTransfer(item)) {
            clipboard=null
            pending=Transfer(item,staged.move)
        }
    }
    fun shareHint(pick: Selected): String? = when {
        pick.file.isDirectory -> "Чтобы поделиться папкой, собери её в ZIP."
        panes[pick.side].remote || panes[pick.side].telegram -> "Чтобы поделиться, сначала скопируй файл на телефон."
        else -> null
    }
    fun contextActions(pick: Selected, flex: Boolean): List<FlexAction> = buildList {
        val pane = panes[pick.side]
        val item = pick.file
        val other = panes[1-pick.side]
        val supported = !item.isDirectory || (!pane.remote && pane.folderTransfers && other.folderTransfers)
        val canStage = !busy && supported && deleteMode(pick.side,item) != 3
        val captured = clipboard
        val canPasteHere = captured != null && !busy && 1-captured.selected.side == pick.side &&
            panes[captured.selected.side].rows.any { it.id == captured.selected.file.id } &&
            allowsTransfer(captured.selected) && !pane.telegram &&
            (!captured.move || !panes[captured.selected.side].telegram)
        fun finish() { clearSelection(); menuFocus=null }
        add(FlexAction("info","Информация") { info=item; finish() })
        add(FlexAction("share","Поделиться",!busy && shareHint(pick)==null) { finish(); onShare(pick.side,item) })
        add(FlexAction("move","Вырезать",canStage && !pane.remote && !pane.telegram) {
            clipboard=StagedTransfer(pick,true); finish()
        })
        add(FlexAction("copy","Копировать",canStage) {
            clipboard=StagedTransfer(pick,false); finish()
        })
        add(FlexAction("paste","Вставить",canPasteHere) {
            if (captured != null && clipboard == captured) { finish(); tryPaste(captured) }
        })
        if(flex) add(FlexAction("open","Открыть",!busy) { finish(); onOpen(pick.side,item) })
        if(pane.remote && item.isDirectory)
            add(FlexAction("pin","Привязать к текущему Wi-Fi",!busy) { finish(); onPin(pick.side,item) })
        if(deleteMode(pick.side,item)==3)
            add(FlexAction("restore","Восстановить в исходную папку",!busy) { finish(); onRestore(pick.side,item) })
        if(flex) add(FlexAction("close","Закрыть") { finish() })
        if(deleteMode(pick.side,item) in 1..2)
            add(FlexAction("delete","Удалить…",!busy) { removal=pick; finish() })
    }
    val shake=remember { Animatable(0f) }
    LaunchedEffect(paneMark?.serial) {
        shake.snapTo(0f)
        if(paneMark?.success==false)shake.animateTo(0f,keyframes {
            durationMillis=250
            0f at 0
            6f at 40
            -5f at 87
            4f at 134
            -2.5f at 181
            0f at 250
        })
    }



    val explorerDialog = pinOpen || flexOverflow || about || colorsOpen || feedbackOpen || settingsOpen || appearanceOpen || sortTarget != null ||
        confirmGlobalSort != null || info != null || pending != null
    LaunchedEffect(active,left.folderSortKey,right.folderSortKey,busy,renderLayout,isFlex,flexEdit,
        flexMode,dockCollapsed,selected,clipboard,modalOpen,explorerDialog) { resetExitBack() }
    BackHandler {
        // Explore navigation first. Dialog windows handle Back, including unsaved-editor prompts.
        when {
            pinOpen -> { resetExitBack(); pinOpen=false }
            flexOverflow -> { resetExitBack(); flexOverflow=false }
            modalOpen || explorerDialog || busy -> resetExitBack()
            flexEdit -> { resetExitBack(); flexEdit=false; menuFocus=null }
            removal != null || bySelection != null || drag != null -> { resetExitBack(); removal=null; clearSelection(); menuFocus=null }
            panes[active].canGoBack -> { resetExitBack(); onBack(active) }
            else -> onExitBack()
        }
    }

    val hoveredSide = drag?.let { targetFor(it.selected,it.point) }
    @Composable
    fun Pane(side: Int, modifier: Modifier) {
        val hovered = hoveredSide == side
        val goesRight=(side == 0) == (LocalLayoutDirection.current == LayoutDirection.Ltr)
        val dragAxis=if (renderLayout == FoldLayout.STACKED) {
            if (side == 0) PaneDragAxis.DOWN else PaneDragAxis.UP
        } else if (goesRight) PaneDragAxis.RIGHT else PaneDragAxis.LEFT
        FolderPane(side, panes[side], palette[side].color, scrollStates[side], modifier.onGloballyPositioned { paneBounds[side] = it.boundsInRoot() },

            highlighted = hovered, busy = busy,mark=paneMark?.takeIf{it.side==side},
            refreshing=refreshingPanels.getOrNull(side)==true,onRefresh={ if(!busy && drag==null) onRefresh(side) },selected = bySelection?.takeIf { it.side == side }?.file?.id,
            armed = drag?.selected?.takeIf { it.side==side }?.file?.id,
            flexFocus = (flexFocus ?: panes[side].rows.firstOrNull()?.id).takeIf { isFlex && active == side }, showUp = !isFlex,
            dragAxis = dragAxis.takeIf { renderLayout != FoldLayout.COMPACT && !panes[side].remote && !isFlex },
            onPick = { clearSelection(); active = side; onPick(side) }, onHeaderTap={onCleanupHeader(side)},
            onBack = { clearSelection(); active = side; onBack(side) },
            onOpen = { row -> clearSelection(); active = side; onOpen(side, row) },
            onSelect = { row -> active = side; menuFocus = null; flexFocus = row.id; selected = Selected(side, row) },
            onHoldFeedback = { signal(FileCue.HOLD) },
            onDrag = { row, point ->
                active = side
                val file = Selected(side, row)
                val alreadyCued=drag?.targetCued==true
                val valid=targetFor(file,point)!=null
                if(valid && !alreadyCued) signal(FileCue.TARGET)
                drag = Drag(file, point, alreadyCued || valid)
            },
            onDragFinish = { released ->
                val current = drag
                drag = null
                if (released && current != null) {
                    val other=1-current.selected.side
                    if(panes[other].telegram && paneBounds[other]?.contains(current.point)==true)
                        onDeniedTransfer(other)
                    else if (targetFor(current.selected,current.point)!=null)
                        pending=Transfer(current.selected,false)
                }
            })
    }

    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        EvaWallpaperSurface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationX=shake.value.dp.toPx() }.onGloballyPositioned {
            val start=it.positionInRoot()
            ghostHost=Rect(start,Size(it.size.width.toFloat(),it.size.height.toFloat()))
        }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(11.dp), color = colors.primaryContainer, modifier = Modifier.size(36.dp)) {
                    FolderGlyph(true, colors.onPrimaryContainer, Modifier.padding(7.dp))
                }
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("Eva Files", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Две папки рядом", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
                val aboutShape = RoundedCornerShape(15.dp)
                Box(Modifier.size(48.dp).clip(aboutShape)
                    .clickable(role=Role.Button,onClick={about=true})
                    .semantics { contentDescription = "О приложении" },contentAlignment=Alignment.Center) {
                    Image(painterResource(aboutFace), contentDescription = null, modifier = Modifier.size(44.dp))
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val visibleNotice = if(paneMark?.success==false)TELEGRAM_READ_ONLY else message
            if (!visibleNotice.isNullOrBlank()) Surface(color = if(paneMark?.success==false)colors.errorContainer else colors.secondaryContainer, shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(visibleNotice, Modifier.weight(1f).semantics{liveRegion=LiveRegionMode.Polite}
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if(paneMark?.success==false) colors.onErrorContainer else colors.onSecondaryContainer)
                    if(paneMark?.success!=false && onDismissNotice!=null) IconButton(
                        onClick=onDismissNotice, modifier=Modifier.size(48.dp)
                            .semantics { contentDescription="Закрыть уведомление" }
                    ){Text("×",color=colors.onSecondaryContainer,style=MaterialTheme.typography.titleLarge)}
                }
            }
            Spacer(Modifier.height(8.dp))
            val paneArea = (if (isFlex && splitListHeight != null) Modifier.height(splitListHeight) else Modifier.weight(1f))
                .fillMaxWidth().onGloballyPositioned { coordinates ->
                    if (isFlex) listTopInWindow = coordinates.positionInWindow().y
                }
            when (renderLayout) {
                FoldLayout.COMPACT -> {
                    val page = rememberPagerState(initialPage = active) { 2 }
                    var neighborReady by remember(page) { mutableStateOf(false) }
                    LaunchedEffect(page) {
                        // Let the first pane draw first, then prepare the second while idle.
                        withFrameNanos { }
                        withFrameNanos { }
                        snapshotFlow { page.isScrollInProgress }.first { !it }
                        neighborReady = true
                    }
                    LaunchedEffect(active) {
                        if (page.settledPage != active) page.animateScrollToPage(active)
                    }
                    LaunchedEffect(page) {
                        snapshotFlow { page.settledPage }.drop(1).collect { settled ->
                            if (settled != active) {
                                clearSelection()
                                active = settled
                            }
                        }
                    }
                    HorizontalPager(page,paneArea.clipToBounds(),
                        beyondViewportPageCount=if(neighborReady) 1 else 0,
                        userScrollEnabled=!busy && !flexEdit && bySelection == null) { side ->
                        Pane(side,Modifier.fillMaxSize().graphicsLayer {
                            val turn = (page.currentPage - side + page.currentPageOffsetFraction).coerceIn(-1f,1f)
                            rotationY = -turn * 55f
                            transformOrigin = TransformOrigin(if (turn >= 0f) 1f else 0f,.5f)
                            cameraDistance = 32.dp.toPx()
                            alpha = 1f - abs(turn)*.16f
                        }.drawWithCache {
                            val rightShade = Brush.horizontalGradient(listOf(Color.Transparent,Color.Black))
                            val leftShade = Brush.horizontalGradient(listOf(Color.Black,Color.Transparent))
                            onDrawWithContent {
                                drawContent()
                                val turn = page.currentPage - side + page.currentPageOffsetFraction
                                val shade = (abs(turn) * .28f).coerceIn(0f, .28f)
                                if (abs(turn) > .001f) drawRect(if (turn >= 0f) rightShade else leftShade, alpha=shade)
                            }
                        })
                    }
                }
                FoldLayout.SIDE_BY_SIDE -> BoxWithConstraints(paneArea) {
                    val rail = !isFlex && onQuickSource != null && maxWidth >= 530.dp
                    val railWidth = if(railExpanded) 118.dp else EvaGlassRailWidth
                    val span = (maxWidth - 26.dp - if (rail) railWidth+6.dp else 0.dp).coerceAtLeast(1.dp)
                    val range = paneSplitRange(span.value, 132f)
                    val currentRatio: () -> Float = { if (isFlex) flexRatio else landscapeRatio }
                    Row(Modifier.fillMaxSize()) {
                        if (rail && onQuickSource != null) {
                            EvaPlacesRail(railExpanded, {
                                railExpanded=!railExpanded
                                flexPrefs.edit().putBoolean("rail.expanded",railExpanded).apply()
                            },quickSources.getOrNull(active),busy,pinnedPlaces,{
                                clearSelection();onQuickSource(active,it)
                            },{ place -> clearSelection();onOpenPlace(active,place) },::managePlaces,
                                modifier=Modifier.width(railWidth),telegramShown=telegramShown)
                            Spacer(Modifier.width(6.dp))
                        }
                        MeasuredPaneSplit(Modifier.weight(1f).fillMaxHeight(), true, 26.dp, range, currentRatio) {
                            Pane(0, Modifier.fillMaxSize())
                            LilacPaneDivider(true, currentRatio, range, with(density) { span.toPx() },
                                enabled = !busy && !flexEdit && drag == null, onSettled = ::savePaneRatios) {
                                if (isFlex) flexRatio = it else landscapeRatio = it
                            }
                            Pane(1, Modifier.fillMaxSize())
                        }
                    }
                }
                FoldLayout.STACKED -> BoxWithConstraints(paneArea) {
                    val span = (maxHeight - 24.dp).coerceAtLeast(1.dp)
                    val range = paneSplitRange(span.value, 125f)
                    val currentRatio: () -> Float = { stackedRatio }
                    MeasuredPaneSplit(Modifier.fillMaxSize(), false, 24.dp, range, currentRatio) {
                        Pane(0, Modifier.fillMaxSize())
                        LilacPaneDivider(false, currentRatio, range, with(density) { span.toPx() },
                            enabled = !busy && drag == null, onSettled = ::savePaneRatios) {
                            stackedRatio = it
                        }
                        Pane(1, Modifier.fillMaxSize())
                    }
                }
            }
            if (isFlex) {
                Spacer(Modifier.height(hingeGap))
                val pane = panes[active]
                val focusRow = pane.rows.firstOrNull { it.id == flexFocus } ?: pane.rows.firstOrNull()
                val current = bySelection?.takeIf { it.side == active && !flexEdit }
                fun choosePane(side: Int) {
                    clearSelection(); menuFocus=null; active=side
                }
                fun prepareCopy(row: PaneFile, move: Boolean) {
                    clipboard=StagedTransfer(Selected(active,row),move)
                    clearSelection(); menuFocus=null
                }
                val actions = if (current == null) buildList {
                    add(FlexAction("paneA","Панель A", !busy && active!=0) { choosePane(0) })
                    add(FlexAction("paneB","Панель B", !busy && active!=1) { choosePane(1) })
                    add(FlexAction("source","Источник "+tab(active), !busy) { clearSelection(); onPick(active) })
                    add(FlexAction("folderA","Выбрать папку A", !busy) { choosePane(0); onPick(0) })
                    add(FlexAction("folderB","Выбрать папку B", !busy) { choosePane(1); onPick(1) })
                    add(FlexAction("sort","Сортировка", !busy && pane.folderSortKey!=null) { openSort(active) })
                    add(FlexAction("up","↑ Выше", !busy && pane.canGoBack) { clearSelection(); onBack(active) })
                    if(onQuickSource!=null){
                        add(FlexAction("quick.phone","Телефон",!busy){ clearSelection();onQuickSource(active,LilacSource.PHONE) })
                        add(FlexAction("quick.net","Сеть / SMB",!busy){ clearSelection();onQuickSource(active,LilacSource.NETWORK) })
                        if(telegramShown) add(FlexAction("quick.tg","Telegram",!busy){ clearSelection();onQuickSource(active,LilacSource.TELEGRAM) })
                    }
                    add(FlexAction("quick.pin","Закреплённое",!busy){managePlaces()})
                    for(place in pinnedPlaces) add(FlexAction("place."+place.id,place.label,!busy){
                        clearSelection();onOpenPlace(active,place)
                    })
                    val canStage=focusRow!=null && (!focusRow.isDirectory || (pane.folderTransfers && panes[1-active].folderTransfers))
                    add(FlexAction("copy","Копировать", !busy && canStage) { focusRow?.let { prepareCopy(it,false) } })
                    add(FlexAction("move","Вырезать", !busy && canStage && !pane.remote && !pane.telegram) { focusRow?.let { prepareCopy(it,true) } })
                    val clip=clipboard
                    val target=clip?.let{1-it.selected.side}
                    val valid=clip!=null && panes[clip.selected.side].rows.any{it.id==clip.selected.file.id}
                    add(FlexAction("paste",if(target==null)"Вставить" else "Вставить в "+tab(target),
                        !busy && valid && clip!=null && (allowsTransfer(clip.selected)||panes[1-clip.selected.side].telegram)) {
                        if(clip!=null)tryPaste(clip)
                    })
                    add(FlexAction("cancelPaste","Очистить буфер",clip!=null){clipboard=null})
                    add(FlexAction("info","Сведения",focusRow!=null) { info=focusRow })
                } else contextActions(current, flex=true)
                val usable=actions.filter{it.enabled}
                fun step(direction:Int){
                    if(busy||flexEdit)return
                    if(current!=null) menuFocus=flexNextId(usable.map{it.key},menuFocus,direction)
                    else flexFocus=flexNextId(pane.rows.map{it.id},focusRow?.id,direction)
                }
                fun enter(){
                    if(busy||flexEdit)return
                    if(current!=null)(usable.firstOrNull{it.key==menuFocus}?:usable.firstOrNull())?.run?.invoke()
                    else if(focusRow!=null){clearSelection();onOpen(active,focusRow)}
                    else if(!pane.available)onPick(active)
                }
                fun parent(){
                    if(busy||flexEdit)return
                    if(current!=null){clearSelection();menuFocus=null}
                    else if(pane.canGoBack){clearSelection();onBack(active)}
                }
                fun hold(){
                    if(busy||flexEdit)return
                    if(current!=null){parent();return}
                    if(focusRow==null)return
                    flexFocus=focusRow.id
                    signal(FileCue.HOLD);menuFocus=null;selected=Selected(active,focusRow)
                }
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().heightIn(min=40.dp),verticalAlignment=Alignment.CenterVertically) {
                        TextButton(enabled = !busy && !flexEdit, onClick = {
                            clearSelection(); menuFocus = null; flexExpanded = !flexExpanded
                        }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text(if (flexExpanded) "Обе панели" else "Развернуть панель",
                                style = MaterialTheme.typography.labelMedium)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(if(flexEdit)"Сетка Flex" else current?.file?.name ?: focusRow?.name ?: "Папка "+tab(active),
                            Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium)
                        if(flexEdit) TextButton(onClick={flexEdit=false}){Text("Готово")}
                        else DockButton(DockGlyph.TUNE,"Настроить Flex") { clearSelection(); menuFocus=null; flexEdit=true }
                        DockButton(DockGlyph.MORE,"Все действия Flex"){
                            flexOverflow=!flexOverflow
                        }
                    }
                    when {
                        pinOpen -> LilacFlexPanel("Закреплённое", Modifier.weight(1f),{ pinOpen=false }) {
                            PinMenuContent(currentPlace(active),pinProfiles,pinnedPlaces,
                                {onPinCurrent(active); pinOpen=false},{onPinProfile(it);pinOpen=false},onUnpin)
                        }
                        flexOverflow -> LilacFlexPanel("Действия Flex",Modifier.weight(1f),{flexOverflow=false}){
                            TextButton(onClick={flexOverflow=false;clearSelection();cycleFlex()}){Text(flexMode.title)}
                            TextButton(onClick={flexOverflow=false;managePlaces()}){Text("Закреплённое")}
                            TextButton(onClick={flexOverflow=false;settingsOpen=true}){Text("Настройки")}
                            TextButton(onClick={flexOverflow=false;feedbackOpen=true}){Text("Отклик")}
                            TextButton(onClick={flexOverflow=false;colorsOpen=true}){Text("Цвета папок A и Б")}
                            if(!flexEdit) {
                                HorizontalDivider()
                                actions.forEach { action ->
                                    if (current != null && (action.key=="move" || action.key=="delete"))
                                        Spacer(Modifier.height(5.dp))
                                    TextButton(onClick={ flexOverflow=false;action.run() },enabled=action.enabled){Text(action.label)}
                                    if (current != null && action.key=="share") shareHint(current)?.let { LilacNetworkHint(it) }
                                }
                            }
                        }
                        else -> FlexFilesControls(actions,flexEdit,current!=null,
                            usable.firstOrNull{it.key==menuFocus}?.key?:usable.firstOrNull()?.key?.takeIf{current!=null},
                            up={step(-1)},left={parent()},right={enter()},down={step(1)},enter={enter()},hold={hold()},
                            modifier=Modifier.weight(1f))
                    }
                }
            } else {
                val staged = clipboard
                val valid = staged?.let { clip -> panes[clip.selected.side].rows.any { it.id == clip.selected.file.id } } ?: false
                val sortSide = if (renderLayout==FoldLayout.COMPACT || panes[active].folderSortKey!=null) active else 1-active
                FileDock(
                    palette = palette, compact = renderLayout==FoldLayout.COMPACT, stacked = stacked,
                    showStackToggle = showStackToggle,
                    active = active, busy = busy,
                    collapsed = dockCollapsed, setCollapsed = { collapseDock(it) },
                    flexLabel = flexMode.title, stagedName = staged?.selected?.file?.name,
                    stagedDestination = staged?.let { 1-it.selected.side },
                    pasteEnabled = !busy && valid && staged?.let { allowsTransfer(it.selected)||panes[1-it.selected.side].telegram }==true,
                    canSort = !busy && panes[sortSide].folderSortKey!=null,
                    sideChange = { side -> clearSelection(); active=side },
                    source = { side -> clearSelection(); active=side; onPick(side) },
                    stack = ::toggleStacked,
                    flex = { clearSelection(); cycleFlex() },
                    sort = { clearSelection(); openSort(sortSide) },
                    feedback = { clearSelection(); feedbackOpen=true },
                    settings = { clearSelection(); settingsOpen=true },
                    folderColors = { clearSelection(); colorsOpen=true },
                    paste = { if (staged!=null)tryPaste(staged) },
                    clearClipboard = { clipboard=null }, sideDock=widePaneLayout
                )
            }
        }
        drag?.let { held ->
            if (!busy && ghostHost.width > 0f && ghostHost.height > 0f) {
                DragGhost(held.selected.file, held.point-ghostHost.topLeft,
                    Size(ghostHost.width,ghostHost.height), targetFor(held.selected,held.point), palette)
            }
        }
        }
    }
    }
    if(pinOpen && !isFlex) LilacNetworkDialog(onDismiss={pinOpen=false},title="Закреплённое",
        eyebrow="Eva Files · быстрый доступ",bodyKey="pinned-places",translucent=true,
        confirm={TextButton(onClick={pinOpen=false}){Text("Готово")}}) {
        PinMenuContent(currentPlace(active),pinProfiles,pinnedPlaces,{onPinCurrent(active);pinOpen=false},
            {onPinProfile(it);pinOpen=false},onUnpin)
    }
    if(settingsOpen) SourceSettings(telegramShown,onTelegramShown,onTelegramSettings={settingsOpen=false;onTelegramSettings(active)},
        onAppearance={settingsOpen=false;appearanceOpen=true},
        lower=isFlex,lowerHeight=if(isFlex)flexMenuHeight else null){settingsOpen=false}
    if(appearanceOpen && appearanceStore!=null) EvaAppearanceDialog(appearanceStore,isFlex,
        if(isFlex)flexMenuHeight else null){appearanceOpen=false}
    if(feedbackOpen) FeedbackSettings(feedback,lower=isFlex,lowerHeight=if(isFlex) flexMenuHeight else null) { feedbackOpen=false }
    if(colorsOpen) FolderColors(palette,::setPalette,lower=isFlex,lowerHeight=if(isFlex) flexMenuHeight else null) { colorsOpen=false }
    val sort=sortTarget
    if (sort!=null) {
        val panel=panes[sort.side]
        @Composable fun SortFields() {
                if (renderLayout!=FoldLayout.COMPACT) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    for (side in 0..1) FilterChip(selected=sort.side==side,onClick={openSort(side)},
                        enabled=panes[side].folderSortKey!=null,label={Text("Панель "+tab(side))})
                }
                val same=panel.folderSortKey==sort.folderKey
                Text(if(same) panel.path else "Папка больше недоступна.",style=MaterialTheme.typography.bodySmall,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
                for (choice in FolderOrder.entries) {
                    Row(Modifier.fillMaxWidth().clickable { sortPreview=choice }.heightIn(min=44.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        RadioButton(selected=sortPreview==choice,onClick={sortPreview=choice})
                        Text(choice.title())
                    }
                }
                Row(Modifier.fillMaxWidth().clickable { folderSort.chooseFoldersFirst(!rules.foldersFirst) }.heightIn(min=44.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked=rules.foldersFirst,onCheckedChange={folderSort.chooseFoldersFirst(it)})
                    Column {
                        Text("Папки всегда сверху")
                        Text("Для всех папок и обеих панелей",style=MaterialTheme.typography.bodySmall)
                    }
                }
                if(sortPreview.byTime) Text("Для локальных папок учитывается изменение содержимого. Без даты — внизу"+(if(rules.foldersFirst)" своей группы." else " списка."),style=MaterialTheme.typography.bodySmall)
                Button(enabled=same,onClick={signal(FileCue.CONFIRM); folderSort.chooseCurrent(sort.folderKey,sortPreview); sortTarget=null; onSortChanged(sort.side)},
                    modifier=Modifier.fillMaxWidth().padding(top=8.dp)) {Text("Только в этой папке")}
                TextButton(onClick={confirmGlobalSort=sortPreview; sortTarget=null},
                    modifier=Modifier.fillMaxWidth()) {Text("Применить ко всем папкам")}
        }
        if(isFlex) LilacFlexDockDialog("Сортировка",flexMenuHeight,{sortTarget=null}) { SortFields() }
        else ModalBottomSheet(onDismissRequest={ sortTarget=null }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=18.dp)) {
                Text("Сортировка",style=MaterialTheme.typography.titleLarge)
                SortFields()
            }
        }
    }
    confirmGlobalSort?.let { order ->
        val applyAll = { signal(FileCue.CONFIRM); folderSort.chooseAll(order); confirmGlobalSort=null; onSortChanged(null) }
        val details = order.title()+". Другие настройки отдельных папок будут заменены."
        if(isFlex) LilacFlexDockDialog("Применить ко всем папкам?",flexMenuHeight,{confirmGlobalSort=null}){
            Text(details,style=MaterialTheme.typography.bodyMedium)
            Button(onClick=applyAll) { Text("Для всех") }
        } else AlertDialog(onDismissRequest={confirmGlobalSort=null},
            title={Text("Применить порядок ко всем папкам?", Modifier.fillMaxWidth(), textAlign=TextAlign.Center)},
            text={Text(details)},
            confirmButton={Button(onClick=applyAll){Text("Для всех")}},
            dismissButton={TextButton(onClick={confirmGlobalSort=null}){Text("Отмена")}})
    }
    bySelection?.takeUnless { isFlex }?.let { pick ->
        val leftSide=(pick.side==0)==(LocalLayoutDirection.current==LayoutDirection.Ltr)
        val region=when(renderLayout) {
            FoldLayout.COMPACT -> FileMenuRegion.LOWER
            FoldLayout.SIDE_BY_SIDE -> if(leftSide)FileMenuRegion.LEFT else FileMenuRegion.RIGHT
            FoldLayout.STACKED -> if(pick.side==0)FileMenuRegion.UPPER_HALF else FileMenuRegion.LOWER_HALF
        }
        LilacNetworkDialog(onDismiss={clearSelection()},title=pick.file.name,eyebrow="Eva Files · действия",
            bodyKey=pick.file.id,translucent=true,fileMenuRegion=region,bookHingeX=bookHingeX,
            confirm={TextButton(onClick={clearSelection()}){Text("Закрыть")}}) {
            val actions=contextActions(pick, flex=false)
            val rows = listOf(listOf("info","share"), listOf("move","copy","paste"))
            rows.forEach { keys ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions.filter { it.key in keys }.forEach { action ->
                        FileActionTile(action, Modifier.weight(1f))
                    }
                }
            }
            val hints = listOfNotNull(shareHint(pick), if (!busy && actions.any { it.key=="paste" && !it.enabled }) {
                val staged=clipboard
                when {
                    staged==null -> "Сначала вырежи или скопируй файл."
                    1-staged.selected.side!=pick.side -> "Для вставки открой другую панель."
                    else -> null
                }
            } else null)
            if (hints.isNotEmpty()) Text(hints.joinToString("\n"), Modifier.padding(horizontal=3.dp),
                style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            actions.filter { action -> rows.none { action.key in it } }.forEach { action ->
                if (action.key == "delete") {
                    Spacer(Modifier.height(3.dp))
                    FileActionTile(action, Modifier.fillMaxWidth(), vertical = false)
                } else LilacNetworkAction(enabled=action.enabled,onClick=action.run) { Text(action.label) }
            }
        }
    }
    removal?.let { p ->
        val mode=deleteMode(p.side,p.file)
        val allowed=!busy && mode>0 && panes[p.side].rows.any{it.id==p.file.id}
        LilacNetworkDialog(onDismiss={removal=null},title="Удаление",eyebrow="Eva Files · действия",
            bodyKey=p.file.id,tabletop=isFlex,maxPopupHeight=flexMenuHeight,translucent=true,
            confirm={if(mode==2) Button(enabled=allowed,onClick={removal=null;onDelete(p.side,p.file,false)}){Text("В корзину")}},
            dismiss={TextButton(onClick={removal=null}){Text("Отмена")}}) {
            Text(p.file.name,style=MaterialTheme.typography.titleMedium)
            if(mode==2) LilacNetworkHint("Откройте «Источник панели → Корзина EvaFiles», чтобы восстановить файл в исходную папку.")
            else LilacNetworkHint("У этого источника нет корзины. Удаление необратимо.",alert=true)
            if(!p.file.isDirectory) OutlinedButton(enabled=allowed,onClick={removal=null;onDelete(p.side,p.file,true)}) {
                Text("Удалить навсегда",color=colors.error)
            }
        }
    }
    info?.let { file ->
        @Composable fun Details() {
            Text(file.name, style=MaterialTheme.typography.titleMedium, maxLines=4, overflow=TextOverflow.Ellipsis)
            Text("Тип: " + fileKind(file))
            Text("Создано: " + modificationLabel(file.createdAt))
            Text("Изменено: " + modificationLabel(file.modifiedAt))
            if (!file.isDirectory) Text("Размер: " + sizeLabel(file.size))
        }
        LilacNetworkDialog(onDismiss={info=null},title="Информация",eyebrow="Eva Files · свойства",
            bodyKey=file.id,tabletop=isFlex,maxPopupHeight=flexMenuHeight,translucent=true,
            confirm={TextButton(onClick={info=null}){Text("Закрыть")}}) { Details() }
    }
    pending?.let { transfer ->
        val item = transfer.selected
        val target = panes[1 - item.side]
        val allow = !busy && allowsTransfer(item) && panes[item.side].rows.any { it.id == item.file.id }
        val title=if(transfer.move)"Перенос в другую панель?" else "Копирование в другую панель?"
        val explanation="${item.file.name} → ${target.path}. " +
            if(transfer.move) "Исходник будет удалён только после успешного переноса." else "Копирование оставит исходник на месте."
        @Composable fun Confirm(){
            Button(onClick={signal(FileCue.CONFIRM);pending=null;clearSelection();onTransfer(item.side,item.file,transfer.move)},enabled=allow){
                Text(if(transfer.move)"Перенести" else "Копировать")
            }
        }
        @Composable fun ChangeMode(){
            if (!transfer.move && !panes[item.side].remote)
                TextButton(onClick={pending=transfer.copy(move=true)},enabled=allow){Text("Перенести")}
        }
        if(isFlex) LilacFlexDockDialog(title,flexMenuHeight,{pending=null}){
            Text(explanation,style=MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Confirm();ChangeMode()}
        } else AlertDialog(onDismissRequest={pending=null},title={Text(title, Modifier.fillMaxWidth(), textAlign=TextAlign.Center)},text={Text(explanation)},
            confirmButton={Confirm()},dismissButton={Row{ChangeMode();TextButton(onClick={pending=null}){Text("Отмена")}}})
    }
    if (about) EvaAbout { about=false }
}

internal fun allowsFileDrop(from: PaneUi, to: PaneUi, row: PaneFile): Boolean =
    to.writable && (!row.isDirectory || from.folderTransfers && to.folderTransfers)

@Composable
private fun DragGhost(file: PaneFile, point: Offset, host: Size, target: Int?, palette: List<PaneTint>) {
    var cardSize by remember { mutableStateOf(Size.Zero) }
    val colors = MaterialTheme.colorScheme
    val tint = target?.let { palette[it].color } ?: colors.primary
    Surface(
        modifier = Modifier.offset {
            val fallback=Size(176.dp.toPx().coerceAtMost(host.width),46.dp.toPx())
            dragGhostOffset(point,host,if(cardSize==Size.Zero) fallback else cardSize,20.dp.toPx())
        }.widthIn(max=192.dp).onGloballyPositioned {
            cardSize=Size(it.size.width.toFloat(),it.size.height.toFloat())
        }.clearAndSetSemantics { testTag="eva-drag-ghost" },
        shape=RoundedCornerShape(14.dp), border=BorderStroke(2.dp,tint),
        color=colors.surfaceContainerHigh, shadowElevation=8.dp
    ) {
        Row(Modifier.padding(horizontal=10.dp,vertical=7.dp),
            horizontalArrangement=Arrangement.spacedBy(7.dp), verticalAlignment=Alignment.CenterVertically) {
            FolderGlyph(file.isDirectory,tint,Modifier.size(23.dp))
            Text(file.name, modifier=Modifier.weight(1f,fill=false), maxLines=1,
                overflow=TextOverflow.Ellipsis, style=MaterialTheme.typography.labelLarge)
            if(target!=null) Text("→ "+tab(target),color=tint,style=MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderPane(
    side: Int, pane: PaneUi, accent: Color, scroll: LazyListState, modifier: Modifier, highlighted: Boolean, busy: Boolean,
    refreshing:Boolean,onRefresh:()->Unit,mark:PaneMark?,
    selected: String?, armed: String?, dragAxis: PaneDragAxis?, flexFocus: String?, showUp: Boolean, onPick: () -> Unit, onBack: () -> Unit,
    onOpen: (PaneFile) -> Unit, onSelect: (PaneFile) -> Unit, onHoldFeedback: () -> Unit, onHeaderTap: ()->Unit,
    onDrag: (PaneFile, Offset) -> Unit, onDragFinish: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val glow by animateFloatAsState(if (highlighted) 1f else 0f, tween(150), label="target glow")
    val listOpacity = remember(side) { Animatable(1f) }
    LaunchedEffect(flexFocus, pane.rows) {
        val index = pane.rows.indexOfFirst { it.id == flexFocus }
        if (index >= 0 && scroll.layoutInfo.visibleItemsInfo.none { it.index == index })
            scroll.animateScrollToItem(index)
    }
    var shownPath by remember(side) { mutableStateOf(pane.path) }
    LaunchedEffect(pane.path) {
        if (shownPath != pane.path) {
            shownPath = pane.path
            listOpacity.snapTo(.68f)
            listOpacity.animateTo(1f, tween(170))
        }
    }
    val glass = RoundedCornerShape(18.dp)
    val response=remember(side){Animatable(0f)}
    LaunchedEffect(mark?.serial) {
        when(mark?.success) {
            true -> {response.snapTo(1f);response.animateTo(0f,tween(1200))}
            false -> response.snapTo(.95f)
            null -> response.animateTo(0f,tween(150))
        }
    }
    val light=if(mark?.success==false)Color(0xffff808a) else Color(0xff80f6b8)
    val pulse=if(mark==null)0f else response.value
    fun edge(base:Color,strength:Float):Color {
        val resting=androidx.compose.ui.graphics.lerp(base,accent,glow)
        return androidx.compose.ui.graphics.lerp(resting,light,pulse*strength)
    }
    val look=LocalEvaAppearance.current
    val isLilac=look.theme==EvaTheme.LILAC
    val rim = Brush.linearGradient(listOf(
        edge(if(isLilac)Color(0xffc1a6d7) else colors.primary,.92f),
        edge(if(isLilac)Color(0xff8b749e) else colors.outline,1f),
        edge(if(isLilac)Color(0xff473757) else colors.outlineVariant,.78f)))
    val paneTint=if(isLilac)Color(0xff3a2b4a) else colors.surfaceContainer
    Surface(modifier = modifier, shape = glass,
        color = Color.Transparent, contentColor = colors.onSurface,
        shadowElevation = (12f + glow * 2f).dp,
        border = BorderStroke((1.15f+1.85f*glow+1.5f*pulse).dp,rim)) {
        val metadataWidth = with(LocalDensity.current) { 285.dp.roundToPx() }
        var fullFileMetadata by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().onSizeChanged { size ->
            val fits = size.width >= metadataWidth
            if (fits != fullFileMetadata) fullFileMetadata = fits
        }) {
        Column(Modifier.fillMaxSize().clip(glass).evaFrostedWallpaper()
            .background(paneTint.copy(alpha=look.alpha(.84f,.79f,.29f)))
            .background(Brush.linearGradient(listOf(
            (if(isLilac)Color(0xffefd5ff) else colors.primary).copy(alpha=.27f-.14f*look.frost),
            colors.primary.copy(alpha=.04f),
            colors.background.copy(alpha=.28f)
        ))).background(light.copy(alpha=pulse*(if(mark?.success==false).14f else .05f))).padding(horizontal = 8.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(Modifier.size(26.dp), shape = RoundedCornerShape(9.dp), color = accent) {
                    Box(contentAlignment = Alignment.Center) { Text(tab(side), color = Color.White, fontWeight = FontWeight.Bold) }
                }
                Column(Modifier.weight(1f).clickable(interactionSource=null, indication=null, enabled=!busy, onClick=onHeaderTap).padding(start = 7.dp)) {
                    Text(pane.title.ifBlank { "Панель " + tab(side) }, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (highlighted) "Отпусти для выбора действия" else pane.path.ifBlank { "Папка не выбрана" },
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

            }
            val pull = rememberPullToRefreshState()
            val upVisible = showUp && pane.canGoBack
            PullToRefreshBox(isRefreshing=refreshing,state=pull,
                onRefresh={if(pane.available && !busy)onRefresh()},modifier=Modifier.weight(1f).fillMaxWidth(),
                indicator={
                    PullToRefreshDefaults.Indicator(state=pull,isRefreshing=refreshing,
                        color=accent,containerColor=colors.surfaceContainerHigh,
                        modifier=Modifier.align(Alignment.TopCenter).semantics { testTag="refresh-"+side })
                }) {
            if (!pane.available || pane.rows.isEmpty()) {
                Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(5.dp)) {
                        if (!pane.available) {
                            FolderGlyph(true, accent, Modifier.size(29.dp))
                            Text("Выбери папку для панели " + tab(side), modifier = Modifier.padding(vertical = 4.dp),
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = onPick, enabled = !busy, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Выбрать") }
                        } else Text("Папка пуста", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            } else LazyColumn(Modifier.fillMaxSize().graphicsLayer { alpha = listOpacity.value },
                state = scroll,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = if (upVisible) 56.dp else 6.dp)) {
                items(pane.rows, key = { it.id }) { item ->
                    FileEntry(item, accent, selected == item.id || flexFocus == item.id, armed == item.id, busy, dragAxis,
                        { onOpen(item) }, { onSelect(item) }, onHoldFeedback, { onDrag(item, it) }, onDragFinish,
                        showMetadata = fullFileMetadata)
                }
            }
            // Top-level hit area is only the bubble; the list remains visible and scrollable on the left.
            if (upVisible) Box(Modifier.align(Alignment.BottomEnd).padding(bottom = 5.dp)) {
                UpBubble(accent, !busy, onBack)
            }
            }
        }
    }
}

}

@Composable
private fun FileActionTile(action: FlexAction, modifier: Modifier, vertical: Boolean = true) {
    val c = MaterialTheme.colorScheme
    val tint = when {
        !action.enabled -> c.onSurfaceVariant.copy(alpha = .48f)
        action.key == "delete" -> c.error
        else -> c.primary
    }
    val tile = modifier.heightIn(min = if (vertical) 57.dp else 48.dp).evaGlassControl()
        .clickable(enabled = action.enabled, role = Role.Button, onClick = action.run)
        .padding(horizontal = 4.dp, vertical = 6.dp)
    @Composable fun Mark() {
        Spacer(Modifier.size(20.dp).drawBehind {
            val u = size.minDimension / 24f
            fun pt(x: Float, y: Float) = Offset(x*u,y*u)
            fun line(x:Float,y:Float,a:Float,b:Float) = drawLine(tint,pt(x,y),pt(a,b),1.65f*u,
                androidx.compose.ui.graphics.StrokeCap.Round)
            fun circle(x:Float,y:Float,r:Float) = drawCircle(tint,r*u,pt(x,y),
                style=androidx.compose.ui.graphics.drawscope.Stroke(1.55f*u))
            fun rect(x:Float,y:Float,w:Float,h:Float) = drawRoundRect(tint,pt(x,y),Size(w*u,h*u),
                androidx.compose.ui.geometry.CornerRadius(1.5f*u),style=androidx.compose.ui.graphics.drawscope.Stroke(1.55f*u))
            when(action.key) {
                "info" -> { circle(12f,12f,8.5f); line(12f,11f,12f,16f); drawCircle(tint,1f*u,pt(12f,8f)) }
                "share" -> { line(8f,10f,15f,6f);line(8f,14f,15f,18f);circle(6f,12f,2.3f);circle(18f,5f,2.3f);circle(18f,19f,2.3f) }
                "move" -> { circle(6f,7f,2.7f);circle(6f,17f,2.7f);line(8.5f,8.5f,20f,19f);line(8.5f,15.5f,20f,5f) }
                "copy" -> { rect(8f,8f,11f,12f);line(5f,16f,5f,4f);line(5f,4f,15f,4f) }
                "paste" -> { rect(5f,5f,14f,15f);rect(9f,3f,6f,4f);line(9f,11f,15f,11f);line(9f,15f,15f,15f) }
                "delete" -> { line(5f,6f,19f,6f);line(10f,3.5f,14f,3.5f);rect(7f,7f,10f,13f);line(11f,10f,11f,17f);line(14f,10f,14f,17f) }
            }
        })
    }
    @Composable fun Label() {
        Text(action.label, color = if (action.enabled && action.key != "delete") c.onSurface else tint,
            style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
            fontSize = (if (vertical) 11 else 13).sp, letterSpacing = 0.sp,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
    if (vertical) Column(tile, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) { Mark(); Label() }
    else Row(tile, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) { Mark(); Label() }
}

@Composable
private fun UpBubble(accent: Color, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.size(48.dp)
        .clip(shape)
        .background(Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(colors.surface, colors.primary, .24f).copy(alpha=.95f), colors.surface.copy(alpha=.97f))))
        .border(1.dp, accent.copy(alpha=.58f), shape)
        .clickable(enabled=enabled, role=Role.Button, onClick=onClick)
        .semantics { contentDescription = "Выше" }, contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(22.dp)) {
            val tint=if(enabled) colors.primary else colors.onSurfaceVariant
            val stroke=2.dp.toPx()
            val cap=androidx.compose.ui.graphics.StrokeCap.Round
            val middle=size.width*.5f
            val tip=size.height*.22f
            val wing=size.height*.48f
            drawLine(tint,Offset(middle,tip),Offset(middle,size.height*.78f),stroke,cap)
            drawLine(tint,Offset(size.width*.25f,wing),Offset(middle,tip),stroke,cap)
            drawLine(tint,Offset(middle,tip),Offset(size.width*.75f,wing),stroke,cap)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileEntry(
    item: PaneFile, accent: Color, selected: Boolean, armed: Boolean, busy: Boolean, dragAxis: PaneDragAxis?,
    onOpen: () -> Unit, onSelect: () -> Unit, onHoldFeedback: () -> Unit, onDrag: (Offset) -> Unit, onDragFinish: (Boolean) -> Unit,
    showMetadata: Boolean,
) {
    var coords by remember(item.id) { mutableStateOf<LayoutCoordinates?>(null) }
    val change by rememberUpdatedState(onDrag)
    val holdSignal by rememberUpdatedState(onHoldFeedback)
    val finish by rememberUpdatedState(onDragFinish)
    val canDrag = dragAxis != null && !busy
    val colors = MaterialTheme.colorScheme
    val glassLook=LocalEvaAppearance.current
    val rowPress = remember(item.id) { MutableInteractionSource() }
    val tapPaint = remember(item.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val busyNow by rememberUpdatedState(busy)
    val openNow by rememberUpdatedState(onOpen)
    val selectNow by rememberUpdatedState(onSelect)
    var waitingTap by remember(item.id) { mutableStateOf(false) }
    val timeout = LocalViewConfiguration.current.longPressTimeoutMillis
    var downAt by remember(item.id) { mutableLongStateOf(0L) }
    var upAt by remember(item.id) { mutableLongStateOf(0L) }
    var holdClaimed by remember(item.id) { mutableStateOf(false) }
    var holdWasDrag by remember(item.id) { mutableStateOf(false) }
    var holdMenuShown by remember(item.id) { mutableStateOf(false) }
    var holdEpoch by remember(item.id) { mutableIntStateOf(0) }

    fun claimHold() {
        if (holdClaimed) return
        holdClaimed=true
        holdEpoch++
        holdSignal()
    }

    fun finishHoldAsMenu() {
        if (holdWasDrag || holdMenuShown || busyNow) return
        holdMenuShown=true
        selectNow()
    }

    fun flashThen(action: () -> Unit) {
        if (waitingTap || busyNow) return
        if (canDrag && upAt>0 && SystemClock.uptimeMillis()-upAt in 0L..220L) {
            // If a child click sees UP before the drag recognizer does, a stationary hold
            // is still an action-menu request, never a plain tap on the row.
            if (holdClaimed) return
            if (upAt-downAt>=timeout) {
                claimHold()
                finishHoldAsMenu()
                return
            }
        }
        val tapEpoch=holdEpoch
        waitingTap = true
        scope.launch {
            try {
                // A folder can replace the whole row on the first frame after navigate.
                // Paint a visible press before allowing the navigation to replace it.
                tapPaint.snapTo(.60f)
                tapPaint.animateTo(1f,tween(60))
                delay(62)
                if (!busyNow && tapEpoch==holdEpoch) action()
                tapPaint.animateTo(0f,tween(155))
            } finally { waitingTap=false }
        }
    }
    val depth = remember(item.id) { Animatable(0f) }
    LaunchedEffect(rowPress) {
        rowPress.interactions.collectLatest { gesture ->
            when (gesture) {
                is PressInteraction.Press -> depth.animateTo(1f, tween(135))
                is PressInteraction.Release -> {
                    if (depth.value < .38f) depth.snapTo(.38f)
                    depth.animateTo(0f, spring(dampingRatio=.72f, stiffness=470f))
                }
                is PressInteraction.Cancel -> depth.animateTo(0f, tween(90))
            }
        }
    }

    val marked by animateFloatAsState(if (selected || armed) .17f else 0f, tween(145), label="row highlight")
    val shownCreated=if(item.showModificationDate)null else item.createdAt
    val shownModified=if(item.showModificationDate)item.sortModifiedAt() else item.modifiedAt
    val date = remember(shownCreated,shownModified) { entryDateLabel(shownCreated,shownModified) }
    val size = remember(item.size,item.isDirectory) { if (item.isDirectory) "Папка" else sizeLabel(item.size) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .onGloballyPositioned { coords = it }
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(colors.surface.copy(alpha=glassLook.alpha(.70f,.29f)),colors.surface.copy(alpha=glassLook.alpha(.52f,.26f)))))
            .background(accent.copy(alpha = marked))
            .drawWithContent {
                val p=maxOf(depth.value,tapPaint.value).coerceIn(0f,1f)
                if (p>0f) {
                    drawRect(accent.copy(alpha=.26f*p))
                    drawRect(Brush.radialGradient(listOf(accent.copy(alpha=.46f*p), accent.copy(alpha=0f)),
                        center=Offset(this.size.width*.30f,this.size.height/2), radius=(this.size.width*(.23f+.42f*p)).coerceAtLeast(1f)))
                    val render=this
                    scale(scaleX=1f-.016f*p,scaleY=1f-.045f*p) { render.drawContent() }
                } else drawContent()
            }
            .then(if(armed) Modifier.border(1.dp,accent,RoundedCornerShape(12.dp)) else Modifier)
            .pointerInput(item.id, canDrag) {
                if (canDrag) awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                    downAt=down.uptimeMillis
                    upAt=0L
                    holdClaimed=false
                    holdWasDrag=false
                    holdMenuShown=false
                    do {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        val finished=event.changes.none { it.pressed }
                        if (finished) {
                            upAt=event.changes.maxOfOrNull { it.uptimeMillis } ?: 0L
                            // A no-motion hold need not produce any drag callback on release.
                            // Handle a real UP before the child click can interpret it as a tap.
                            if (upAt-downAt>=timeout && event.changes.any { it.previousPressed && !it.isConsumed }) {
                                claimHold()
                                finishHoldAsMenu()
                            }
                        }
                    } while (!finished)
                }
            }
            .pointerInput(item.id, canDrag, dragAxis) {
                if (canDrag && dragAxis != null) {
                    var origin: Offset? = null
                    var dragging = false
                    val minimumDrag = maxOf(30.dp.toPx(), viewConfiguration.touchSlop * 3f)
                    fun rootPoint(position: Offset): Offset? =
                        coords?.takeIf { it.isAttached }?.localToRoot(position)?.takeIf { it.isSpecified }
                    fun end(released: Boolean) {
                        val wasHeld = origin != null
                        origin = null
                        if (dragging) {
                            dragging = false
                            finish(released)
                        } else if (released && wasHeld) {
                            finishHoldAsMenu()
                        }
                    }
                    try {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { start ->
                                origin = rootPoint(start)
                                dragging = false
                                if (origin != null) claimHold()
                            },
                            onDragEnd = { end(true) },
                            onDragCancel = { end(false) },
                            onDrag = { move, _ ->
                                val from = origin
                                val point = rootPoint(move.position)
                                if (from != null && point != null) {
                                    // Jitter during a hold does not create a preview or arm a transfer.
                                    val intent=point-from
                                    if (dragging || dragAxis.begins(intent.x,intent.y,minimumDrag)) {
                                        dragging = true
                                        holdWasDrag = true
                                        change(point)
                                    }
                                }
                            }
                        )
                    } finally {
                        end(false)
                    }
                }
            }
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp)
            .clickable(enabled = !busy, interactionSource=rowPress, indication=null, onClickLabel = "Действия: " + item.name,
                role = Role.Button, onClick = { flashThen { selectNow() } }),
            contentAlignment = Alignment.Center) {
            EntryBadge(item,accent)

        }
        Column(Modifier.weight(1f).heightIn(min=48.dp)
            .combinedClickable(enabled = !busy, interactionSource=rowPress, indication=null, onClick = { flashThen { openNow() } }, onClickLabel = if (item.isDirectory) "Открыть папку" else "Открыть файл",
                onLongClick = if(canDrag) null else { { onHoldFeedback(); onSelect() } }, hapticFeedbackEnabled=false, onLongClickLabel = "Действия")
            .semantics { customActions = if (busy) emptyList() else listOf(CustomAccessibilityAction("Действия") { onHoldFeedback(); onSelect(); true }) }
            .padding(vertical = 4.dp),
            verticalArrangement=Arrangement.Center) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(item.name, Modifier.weight(1f).padding(end=4.dp), maxLines=2, overflow=TextOverflow.Ellipsis,
                    style=MaterialTheme.typography.bodyMedium, fontWeight=if (selected) FontWeight.Bold else FontWeight.Medium)
                if (showMetadata) Column(Modifier.width(78.dp).padding(start=3.dp,end=5.dp),
                    horizontalAlignment=Alignment.End) {
                    if (shownCreated!=null || shownModified!=null) Text(date.substringAfter(' '), maxLines=1, overflow=TextOverflow.Clip,
                        style=MaterialTheme.typography.labelSmall, color=colors.onSurfaceVariant)
                    Text(size, maxLines=1, overflow=TextOverflow.Ellipsis,
                        style=MaterialTheme.typography.labelSmall, color=colors.onSurfaceVariant)
                }
                Box(Modifier.width(10.dp), contentAlignment=Alignment.CenterEnd) {
                    if (item.isDirectory) Text("›", color=colors.primary)
                }
            }
            if (item.opening) {
                val progress=item.openPercent
                Row(Modifier.fillMaxWidth().padding(top=3.dp,end=10.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    val bar=Modifier.weight(1f).height(3.dp)
                    if(progress==null) LinearProgressIndicator(modifier=bar)
                    else LinearProgressIndicator(progress={progress/100f},modifier=bar)
                    Text(if(progress==null) "Подключение…" else "$progress%",
                        style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable private fun EntryBadge(item:PaneFile,accent:Color) {
    val colors=MaterialTheme.colorScheme
    val format=remember(item.name,item.mime,item.isDirectory){formatFor(item.name,item.mime,item.isDirectory)}
    if(item.isDirectory) {
        Surface(Modifier.size(31.dp),shape=RoundedCornerShape(9.dp),color=accent.copy(alpha=.14f)) {
            FolderGlyph(true,accent,Modifier.padding(6.dp))
        }
        return
    }
    val style=fileBadgeStyle(format.kind,accent,colors.surface,colors.onSurface)
    Surface(Modifier.size(38.dp),shape=RoundedCornerShape(9.dp),color=style.background) {
        if(format.label==null) {
            Box(contentAlignment=Alignment.Center) {
                FileTypeGlyph(format.kind,style.foreground,Modifier.size(22.dp))
            }
        } else Column(Modifier.fillMaxSize().padding(horizontal=1.dp,vertical=2.dp),
            horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.Center) {
            FileTypeGlyph(format.kind,style.foreground,Modifier.size(19.dp))
            // A distinct label slot prevents the glyph and label from overlapping.
            // Filename remains the full accessible label, even with enlarged system fonts.
            val fontScale=LocalDensity.current.fontScale.coerceAtLeast(1f)
            Box(Modifier.fillMaxWidth().height(14.dp).clipToBounds(),contentAlignment=Alignment.Center) {
                Text(format.label,fontSize=(9f/fontScale.coerceAtLeast(1f)*fontScale.coerceAtMost(1.35f)).sp,
                    lineHeight=(10f/fontScale*fontScale.coerceAtMost(1.35f)).sp,
                    fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis,
                    color=colors.onSurface)
            }
        }
    }
}

@Composable private fun FolderGlyph(folder: Boolean, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val silhouette = Path().apply {
            if (folder) {
                moveTo(w*.07f,h*.24f); lineTo(w*.38f,h*.24f); lineTo(w*.48f,h*.34f); lineTo(w*.93f,h*.34f)
                lineTo(w*.93f,h*.81f); quadraticBezierTo(w*.93f,h*.88f,w*.85f,h*.88f)
                lineTo(w*.15f,h*.88f); quadraticBezierTo(w*.07f,h*.88f,w*.07f,h*.79f); close()
            } else {
                moveTo(w*.22f,h*.1f); lineTo(w*.62f,h*.1f); lineTo(w*.82f,h*.32f); lineTo(w*.82f,h*.88f)
                lineTo(w*.17f,h*.88f); lineTo(w*.17f,h*.16f); close()
            }
        }
        drawPath(silhouette, tint)
        if (!folder) repeat(2) { row ->
            drawLine(Color.White.copy(alpha = .72f), Offset(w*.31f,h*(.48f+row*.15f)), Offset(w*.68f,h*(.48f+row*.15f)), strokeWidth = w*.063f)
        }
    }
}

@Composable
private fun UsbDriveWithEject(label: String, onOpen: (() -> Unit)?, onEject: () -> Unit) {
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(if(onOpen!=null) (-6).dp else 0.dp)) {
        Box(Modifier.fillMaxWidth().zIndex(1f)){
            if(onOpen!=null) LilacNetworkAction(onClick=onOpen){Text(label)}
            else LilacNetworkHint(label)
        }
        val shape=RoundedCornerShape(topStart=4.dp,topEnd=4.dp,bottomStart=12.dp,bottomEnd=12.dp)
        val tuck=if(onOpen!=null) 6.dp else 0.dp
        val tones=MaterialTheme.colorScheme
        val light=tones.surface.luminance()>.48
        val tint=if(light) Color(0xffb86576) else Color(0xffa75b70)
        val fill=lerp(tones.surfaceVariant,tint,if(light) .17f else .21f)
        val stroke=lerp(tones.outlineVariant,tint,.29f)
        val tapShape=RoundedCornerShape(12.dp)
        Box(Modifier.fillMaxWidth(.92f).height(48.dp+tuck)){
            Box(Modifier.fillMaxWidth().height(24.dp+tuck).clip(shape).background(
                Brush.verticalGradient(listOf(lerp(fill,tones.onSurface,.06f),fill)))
                .border(1.dp,stroke,shape).padding(top=tuck),
                contentAlignment=Alignment.Center){
                Text("Извлечь",modifier=Modifier.clearAndSetSemantics {},color=tones.onSurface,style=MaterialTheme.typography.labelMedium,maxLines=1)
            }
            Box(Modifier.fillMaxSize().padding(top=tuck).clip(tapShape)
                .clickable(role=Role.Button,onClick=onEject)
                .semantics { contentDescription="Извлечь" })
        }
    }
}

@Composable
internal fun SourcePicker(volumes: List<Pair<android.net.Uri,String>>, canEnable: Boolean,
    onDismiss: ()->Unit, onLocal: (Pair<android.net.Uri,String>)->Unit, onEnable: ()->Unit,
    onSelect: ()->Unit, onNetwork: ()->Unit, onTelegram: ()->Unit, telegramShown:Boolean=true, lower:Boolean=false,
    lowerHeight: androidx.compose.ui.unit.Dp?=null, onTrash: (() -> Unit)?=null,
    quickPins: List<EvaPlace>? = null, currentPin: EvaPlace? = null,
    onQuickPinOpen: (EvaPlace) -> Unit = {}, onQuickPinAdd: () -> Unit = {},
    onQuickPinMove: (String, String) -> Unit = {_,_->}, onQuickPinRemove: (EvaPlace) -> Unit = {},
    usbDisks: List<UsbDisk> = emptyList(), onUsbEject: (UsbDisk)->Unit = {}, onUsbSettings: ()->Unit = {}) {
    LilacNetworkDialog(onDismiss=onDismiss,title="Источник панели",eyebrow="Eva Files · подключение",
        bodyKey="pick-source",tabletop=lower,maxPopupHeight=lowerHeight,
        confirm={ TextButton(onClick=onDismiss){Text("Закрыть")} }) {
        quickPins?.let { SourcePinStrip(it,currentPin,onQuickPinOpen,onQuickPinAdd,onQuickPinMove,onQuickPinRemove) }
        fun diskFor(uri: android.net.Uri) = usbDisks.singleOrNull { it.uri==uri }
        volumes.forEach { volume ->
            val disk=diskFor(volume.first)
            if(disk==null) LilacNetworkAction(onClick={onLocal(volume)}) {Text(volume.second)}
            else UsbDriveWithEject(volume.second,{onLocal(volume)}){onUsbEject(disk)}
        }
        usbDisks.filter { disk -> volumes.none { it.first==disk.uri } }.forEach { disk ->
            UsbDriveWithEject("${disk.label} · ${disk.uuid}",null){onUsbEject(disk)}
        }
        if(usbDisks.isEmpty()) LilacNetworkAction(onClick=onUsbSettings){Text("Извлечение в настройках Android")}
        if (onTrash!=null) LilacNetworkAction(onClick=onTrash){Text("Корзина EvaFiles")}
        if(canEnable && volumes.isEmpty()) {
            LilacNetworkHint("Разреши доступ к памяти или выбери отдельную папку.")
            LilacNetworkAction(onClick=onEnable){Text("Разрешить доступ к файлам")}
        }
        LilacNetworkAction(onClick=onSelect){Text("Выбрать отдельную папку")}
        if(telegramShown) LilacNetworkAction(onClick=onTelegram){Text("Telegram · личный диск")}
        LilacNetworkAction(onClick=onNetwork){Text("Сеть · SMB, SFTP, FTP")}
    }
}
