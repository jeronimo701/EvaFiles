package app.evafiles.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.flow.drop
import kotlin.math.abs
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

data class PaneFile(val id: String, val name: String, val isDirectory: Boolean, val size: Long? = null, val mime: String? = null, val modifiedAt: Long? = null, val createdAt: Long? = null)
data class PaneUi(val title: String, val path: String, val rows: List<PaneFile>, val canGoBack: Boolean = false, val available: Boolean = false, val writable: Boolean = available, val remote: Boolean = false, val folderTransfers: Boolean = false, val folderSortKey: String? = null)
enum class FoldLayout { COMPACT, SIDE_BY_SIDE, STACKED }
private data class Selected(val side: Int, val file: PaneFile)
private data class Transfer(val selected: Selected, val move: Boolean)
private data class StagedTransfer(val selected: Selected, val move: Boolean)
private data class Drag(val selected: Selected, val point: Offset, val targetCued:Boolean)
private data class SortTarget(val side: Int, val folderKey: String)
internal fun dragGhostOffset(finger: Offset, host: Size, card: Size, gap: Float): IntOffset {
    val x = (finger.x - card.width / 2).coerceIn(0f, (host.width - card.width).coerceAtLeast(0f))
    val below = finger.y + gap
    val y = (if (below + card.height <= host.height) below else finger.y - card.height - gap)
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
fun ExplorerScreen(
    left: PaneUi, right: PaneUi, layout: FoldLayout, busy: Boolean, message: String?,
    onPick: (Int) -> Unit, onOpen: (Int, PaneFile) -> Unit, onBack: (Int) -> Unit,
    onTransfer: (Int, PaneFile, Boolean) -> Unit,
    onPin: (Int, PaneFile) -> Unit,
    onShare: (Int, PaneFile) -> Unit,
    widePaneLayout: Boolean,
    modalOpen: Boolean,
    onExitBack: () -> Unit,
    resetExitBack: () -> Unit,
    hingeBounds: Pair<Int,Int>? = null,
) {
    val view=LocalView.current
    val feedback=rememberFileFeedback()
    var feedbackOpen by rememberSaveable { mutableStateOf(false) }
    fun signal(cue:FileCue)=feedback.signal(view,cue)
    val context=LocalContext.current
    val folderSort=remember(context.applicationContext) { FolderSortStore(context) }
    val rules=folderSort.rules
    val leftOrder=rules.order(left.folderSortKey)
    val rightOrder=rules.order(right.folderSortKey)
    val leftRows=remember(left.rows,leftOrder) { sortedFolderRows(left.rows,leftOrder) }
    val rightRows=remember(right.rows,rightOrder) { sortedFolderRows(right.rows,rightOrder) }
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
    val isFlex = flexMode == FlexMode.ON || (flexMode == FlexMode.AUTO && layout == FoldLayout.STACKED)
    val showStackToggle = !widePaneLayout
    val renderLayout = paneDisplay.resolve(widePaneLayout)
    val stacked = renderLayout == FoldLayout.STACKED
    var flexEdit by rememberSaveable { mutableStateOf(false) }
    var flexFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var menuFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var listTopInWindow by remember { mutableStateOf<Float?>(null) }
    val density = LocalDensity.current
    val splitListHeight = listTopInWindow?.let { top -> hingeBounds?.first?.let { y ->
        with(density) { (y - top).toDp().coerceAtLeast(68.dp) }
    } }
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


    val explorerDialog = about || colorsOpen || feedbackOpen || sortTarget != null ||
        confirmGlobalSort != null || info != null || pending != null
    LaunchedEffect(active,left.folderSortKey,right.folderSortKey,busy,renderLayout,isFlex,flexEdit,
        flexMode,dockCollapsed,selected,clipboard,modalOpen,explorerDialog) { resetExitBack() }
    BackHandler {
        // Explore navigation first. Dialog windows handle Back, including unsaved-editor prompts.
        when {
            modalOpen || explorerDialog || busy -> resetExitBack()
            flexEdit -> { resetExitBack(); flexEdit=false; menuFocus=null }
            bySelection != null || drag != null -> { resetExitBack(); clearSelection(); menuFocus=null }
            panes[active].canGoBack -> { resetExitBack(); onBack(active) }
            else -> onExitBack()
        }
    }

    val hoveredSide = drag?.let { targetFor(it.selected,it.point) }
    @Composable
    fun Pane(side: Int, modifier: Modifier) {
        val hovered = hoveredSide == side
        FolderPane(side, panes[side], palette[side].color, scrollStates[side], modifier.onGloballyPositioned { paneBounds[side] = it.boundsInRoot() },

            highlighted = hovered, busy = busy, selected = bySelection?.takeIf { it.side == side }?.file?.id,
            armed = drag?.selected?.takeIf { it.side==side }?.file?.id,
            flexFocus = (flexFocus ?: panes[side].rows.firstOrNull()?.id).takeIf { isFlex && active == side }, showUp = !isFlex,
            dragEnabled = renderLayout != FoldLayout.COMPACT && !panes[side].remote && !isFlex,
            onPick = { clearSelection(); active = side; onPick(side) },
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
            onDragFinish = { held, moved ->
                val current = drag
                drag = null
                if (held && current != null) {
                    if (moved && targetFor(current.selected,current.point)!=null)
                        pending=Transfer(current.selected,false)
                    else if (!moved) selected=current.selected
                }
            })
    }

    Surface(modifier = Modifier.fillMaxSize(), color = colors.surface) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.fillMaxSize().onGloballyPositioned {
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
                TextButton(onClick = { about = true }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                    EvaMark(Modifier.size(30.dp)); Spacer(Modifier.width(4.dp)); Text("О приложении")
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!message.isNullOrBlank()) Surface(color = colors.secondaryContainer, shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(message, Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSecondaryContainer)
            }
            Spacer(Modifier.height(5.dp))
            val paneArea = (if (isFlex && splitListHeight != null) Modifier.height(splitListHeight) else Modifier.weight(1f))
                .fillMaxWidth().onGloballyPositioned { coordinates ->
                    if (isFlex) listTopInWindow = coordinates.positionInWindow().y
                }
            when (renderLayout) {
                FoldLayout.COMPACT -> {
                    val page = rememberPagerState(initialPage = active) { 2 }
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
                    HorizontalPager(page,paneArea.clipToBounds(),userScrollEnabled=!busy && !flexEdit && bySelection == null) { side ->
                        Pane(side,Modifier.fillMaxSize().graphicsLayer {
                            val turn = (page.currentPage - side + page.currentPageOffsetFraction).coerceIn(-1f,1f)
                            rotationY = -turn * 55f
                            transformOrigin = TransformOrigin(if (turn >= 0f) 1f else 0f,.5f)
                            cameraDistance = 32.dp.toPx()
                            alpha = 1f - abs(turn)*.16f
                        }.drawWithContent {
                            drawContent()
                            val turn = page.currentPage - side + page.currentPageOffsetFraction
                            val shadow = Color.Black.copy(alpha=(abs(turn)*.28f).coerceIn(0f,.28f))
                            if (abs(turn) > .001f) drawRect(
                                Brush.horizontalGradient(if (turn >= 0) listOf(Color.Transparent,shadow)
                                else listOf(shadow,Color.Transparent))
                            )
                        })
                    }
                }
                FoldLayout.SIDE_BY_SIDE -> Row(paneArea, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pane(0, Modifier.weight(1f).fillMaxHeight()); Pane(1, Modifier.weight(1f).fillMaxHeight())
                }
                FoldLayout.STACKED -> Column(paneArea, verticalArrangement = Arrangement.spacedBy(if (isFlex) 5.dp else 10.dp)) {
                    Pane(0, Modifier.weight(1f).fillMaxWidth()); Pane(1, Modifier.weight(1f).fillMaxWidth())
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
                    val canStage=focusRow!=null && (!focusRow.isDirectory || (pane.folderTransfers && panes[1-active].folderTransfers))
                    add(FlexAction("copy","Копировать", !busy && canStage) { focusRow?.let { prepareCopy(it,false) } })
                    add(FlexAction("move","Переместить", !busy && canStage && !pane.remote) { focusRow?.let { prepareCopy(it,true) } })
                    val clip=clipboard
                    val target=clip?.let{1-it.selected.side}
                    val valid=clip!=null && panes[clip.selected.side].rows.any{it.id==clip.selected.file.id}
                    add(FlexAction("paste",if(target==null)"Вставить" else "Вставить в "+tab(target),
                        !busy && valid && clip!=null && allowsTransfer(clip.selected)) {
                        if(clip!=null){ clipboard=null;pending=Transfer(clip.selected,clip.move) }
                    })
                    add(FlexAction("cancelPaste","Очистить буфер",clip!=null){clipboard=null})
                    add(FlexAction("info","Сведения",focusRow!=null) { info=focusRow })
                } else buildList {
                    val item=current.file
                    add(FlexAction("open","Открыть",!busy) { clearSelection();onOpen(current.side,item) })
                    add(FlexAction("info","Сведения") { clearSelection();info=item })
                    if(pane.remote && item.isDirectory)
                        add(FlexAction("pin","Привязать Wi-Fi",!busy){clearSelection();onPin(current.side,item)})
                    else {
                        val supported=!item.isDirectory||(pane.folderTransfers&&panes[1-current.side].folderTransfers)
                        add(FlexAction("copy",if(pane.remote)"Скачать" else "Копировать",!busy&&supported){prepareCopy(item,false)})
                        if(!pane.remote) add(FlexAction("move","Переместить",!busy&&supported){prepareCopy(item,true)})
                        if(!pane.remote&&!item.isDirectory) add(FlexAction("share","Поделиться",!busy){clearSelection();onShare(current.side,item)})
                    }
                    add(FlexAction("close","Закрыть"){clearSelection();menuFocus=null})
                }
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
                        if (showStackToggle) StackDockButton(stacked,busy || flexEdit,::toggleStacked)
                        Text(if(flexEdit)"Сетка Flex" else current?.file?.name ?: focusRow?.name ?: "Папка "+tab(active),
                            Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium)
                        if(flexEdit) TextButton(onClick={flexEdit=false}){Text("Готово")}
                        else DockButton(DockGlyph.TUNE,"Настроить Flex") { clearSelection(); menuFocus=null; flexEdit=true }
                        Box {
                            var flexOverflow by remember{mutableStateOf(false)}
                            DockButton(DockGlyph.MORE,"Все действия Flex"){flexOverflow=true}
                            DropdownMenu(expanded=flexOverflow,onDismissRequest={flexOverflow=false}) {
                                DropdownMenuItem(text={Text(flexMode.title)}, onClick={flexOverflow=false;clearSelection();cycleFlex()})
                                DropdownMenuItem(text={Text("Отклик")},onClick={flexOverflow=false;feedbackOpen=true})
                                DropdownMenuItem(text={Text("Цвета папок А и Б")},
                                    onClick={flexOverflow=false;colorsOpen=true})
                                if(!flexEdit){
                                    HorizontalDivider()
                                    actions.forEach { action ->
                                        DropdownMenuItem(text={Text(action.label)},enabled=action.enabled,onClick={flexOverflow=false;action.run()})
                                    }
                                }
                            }
                        }
                    }
                    FlexFilesControls(actions,flexEdit,current!=null,
                        usable.firstOrNull{it.key==menuFocus}?.key?:usable.firstOrNull()?.key?.takeIf{current!=null},
                        up={step(-1)},left={parent()},right={enter()},down={step(1)},enter={enter()},hold={hold()},
                        modifier=Modifier.weight(1f))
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
                    pasteEnabled = !busy && valid && staged?.let { allowsTransfer(it.selected) }==true,
                    canSort = !busy && panes[sortSide].folderSortKey!=null,
                    sideChange = { side -> clearSelection(); active=side },
                    source = { side -> clearSelection(); active=side; onPick(side) },
                    stack = ::toggleStacked,
                    flex = { clearSelection(); cycleFlex() },
                    sort = { clearSelection(); openSort(sortSide) },
                    feedback = { clearSelection(); feedbackOpen=true },
                    folderColors = { clearSelection(); colorsOpen=true },
                    paste = { if (staged!=null) { clipboard=null; pending=Transfer(staged.selected,staged.move) } },
                    clearClipboard = { clipboard=null }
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
    if(feedbackOpen) FeedbackSettings(feedback) { feedbackOpen=false }
    if(colorsOpen) FolderColors(palette,::setPalette) { colorsOpen=false }
    val sort=sortTarget
    if (sort!=null) {
        val panel=panes[sort.side]
        ModalBottomSheet(onDismissRequest={ sortTarget=null }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=18.dp)) {
                Text("Сортировка",style=MaterialTheme.typography.titleLarge)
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
                if(sortPreview.byTime) Text("По дате изменения. Без даты — в конце списка.",style=MaterialTheme.typography.bodySmall)
                Button(enabled=same,onClick={signal(FileCue.CONFIRM); folderSort.chooseCurrent(sort.folderKey,sortPreview); sortTarget=null},
                    modifier=Modifier.fillMaxWidth().padding(top=8.dp)) {Text("Только в этой папке")}
                TextButton(onClick={confirmGlobalSort=sortPreview; sortTarget=null},
                    modifier=Modifier.fillMaxWidth()) {Text("Применить ко всем папкам")}
            }
        }
    }
    confirmGlobalSort?.let { order ->
        AlertDialog(onDismissRequest={confirmGlobalSort=null},
            title={Text("Изменить порядок во всех папках?")},
            text={Text(order.title()+". Прежние настройки отдельных папок будут заменены.")},
            confirmButton={Button(onClick={signal(FileCue.CONFIRM); folderSort.chooseAll(order); confirmGlobalSort=null}){Text("Для всех")}},
            dismissButton={TextButton(onClick={confirmGlobalSort=null}){Text("Отмена")}})
    }
    bySelection?.takeUnless { isFlex }?.let { pick ->
        val remote = panes[pick.side].remote
        ModalBottomSheet(onDismissRequest={ clearSelection() }) {
            Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=18.dp)) {
                Text(pick.file.name, style=MaterialTheme.typography.titleMedium, maxLines=2, overflow=TextOverflow.Ellipsis)
                TextButton(onClick={ info=pick.file; clearSelection() }) { Text("Информация") }
                if (remote && pick.file.isDirectory) {
                    TextButton(onClick={ onPin(pick.side,pick.file); clearSelection() }, enabled=!busy) { Text("Привязать к текущему Wi-Fi") }
                } else {
                    val folderUnsupported=pick.file.isDirectory &&
                        !(panes[pick.side].folderTransfers && panes[1-pick.side].folderTransfers)
                    TextButton(enabled=!busy && !folderUnsupported, onClick={
                        clipboard=StagedTransfer(pick,false); clearSelection()
                    }) { Text(if(remote) "Скачать в другую панель" else "Копировать") }
                    if(!remote) TextButton(enabled=!busy && !folderUnsupported, onClick={
                        clipboard=StagedTransfer(pick,true); clearSelection()
                    }) { Text("Переместить") }
                    if(folderUnsupported) Text("Для папок открой «Все файлы» в обеих панелях.", style=MaterialTheme.typography.bodySmall)
                    if(!remote && !pick.file.isDirectory) TextButton(enabled=!busy, onClick={
                        clearSelection(); onShare(pick.side,pick.file)
                    }) { Text("Поделиться") }
                }
                TextButton(onClick={ clearSelection() }) { Text("Закрыть") }
            }
        }
    }
    info?.let { file ->
        AlertDialog(onDismissRequest={info=null},
            title={Text("Информация")},
            text={Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Text(file.name, style=MaterialTheme.typography.titleMedium, maxLines=4, overflow=TextOverflow.Ellipsis)
                Text("Тип: " + fileKind(file))
                Text("Создано: " + modificationLabel(file.createdAt))
                Text("Изменено: " + modificationLabel(file.modifiedAt))
                if (!file.isDirectory) Text("Размер: " + sizeLabel(file.size))
            }},
            confirmButton={TextButton(onClick={info=null}) { Text("Закрыть") }})
    }
    pending?.let { transfer ->
        val item = transfer.selected
        val target = panes[1 - item.side]
        val allow = !busy && allowsTransfer(item) && panes[item.side].rows.any { it.id == item.file.id }
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text(if (transfer.move) "Перенести в другую панель?" else "Передать в другую панель?") },
            text = { Text(if (transfer.move) "«" + item.file.name + "» → " + target.path + ". Исходник будет удалён только после успешного переноса."
                else "«" + item.file.name + "» → " + target.path + ". Копирование оставит исходник на месте.") },
            confirmButton = {
                Button(onClick = { signal(FileCue.CONFIRM); pending = null; clearSelection(); onTransfer(item.side, item.file, transfer.move) }, enabled = allow) {
                    Text(if (transfer.move) "Перенести" else "Копировать")
                }
            },
            dismissButton = {
                Row {
                    if (!transfer.move && !panes[item.side].remote) TextButton(onClick = { pending = transfer.copy(move = true) }, enabled = allow) { Text("Перенести…") }
                    TextButton(onClick = { pending = null }) { Text("Отмена") }
                }
            })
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

@Composable
private fun FolderPane(
    side: Int, pane: PaneUi, accent: Color, scroll: LazyListState, modifier: Modifier, highlighted: Boolean, busy: Boolean,
    selected: String?, armed: String?, dragEnabled: Boolean, flexFocus: String?, showUp: Boolean, onPick: () -> Unit, onBack: () -> Unit,
    onOpen: (PaneFile) -> Unit, onSelect: (PaneFile) -> Unit, onHoldFeedback: () -> Unit,
    onDrag: (PaneFile, Offset) -> Unit, onDragFinish: (Boolean,Boolean) -> Unit,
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
    Surface(modifier = modifier, shape = RoundedCornerShape(17.dp),
        color = colors.surfaceVariant.copy(alpha = .52f),
        border = BorderStroke((1f+2f*glow).dp, androidx.compose.ui.graphics.lerp(colors.outlineVariant, accent, glow))) {
        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(Modifier.size(26.dp), shape = RoundedCornerShape(9.dp), color = accent) {
                    Box(contentAlignment = Alignment.Center) { Text(tab(side), color = Color.White, fontWeight = FontWeight.Bold) }
                }
                Column(Modifier.weight(1f).padding(start = 7.dp)) {
                    Text(pane.title.ifBlank { "Панель " + tab(side) }, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (highlighted) "Отпусти для выбора действия" else pane.path.ifBlank { "Папка не выбрана" },
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

            }
            if (!pane.available || pane.rows.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(5.dp)) {
                        if (!pane.available) {
                            FolderGlyph(true, accent, Modifier.size(29.dp))
                            Text("Выбери папку для панели " + tab(side), modifier = Modifier.padding(vertical = 4.dp),
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = onPick, enabled = !busy, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Выбрать") }
                        } else Text("Папка пуста", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            } else LazyColumn(Modifier.weight(1f).graphicsLayer { alpha = listOpacity.value },
                state = scroll,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 6.dp)) {
                items(pane.rows, key = { it.id }) { item ->
                    FileEntry(item, accent, selected == item.id || flexFocus == item.id, armed == item.id, busy, dragEnabled,
                        { onOpen(item) }, { onSelect(item) }, onHoldFeedback, { onDrag(item, it) }, onDragFinish)
                }
            }
            if (showUp && pane.canGoBack) Row(Modifier.fillMaxWidth().padding(bottom = 5.dp),
                horizontalArrangement = Arrangement.End) {
                UpBubble(accent, !busy, onBack)
            }
        }
    }
}

@Composable
private fun UpBubble(accent: Color, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Box(Modifier.heightIn(min = 48.dp)
        .clip(shape)
        .background(Brush.verticalGradient(listOf(colors.primary.copy(alpha=.23f), colors.surface.copy(alpha=.58f))))
        .border(1.dp, accent.copy(alpha=.58f), shape)
        .clickable(enabled=enabled, role=Role.Button, onClick=onClick)
        .padding(horizontal=13.dp), contentAlignment=Alignment.Center) {
        Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            Text("↑", style=MaterialTheme.typography.titleMedium, color=if(enabled) colors.primary else colors.onSurfaceVariant)
            Text("Выше", style=MaterialTheme.typography.labelLarge, color=if(enabled) colors.onSurface else colors.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileEntry(
    item: PaneFile, accent: Color, selected: Boolean, armed: Boolean, busy: Boolean, dragEnabled: Boolean,
    onOpen: () -> Unit, onSelect: () -> Unit, onHoldFeedback: () -> Unit, onDrag: (Offset) -> Unit, onDragFinish: (Boolean,Boolean) -> Unit,
) {
    var coords by remember(item.id) { mutableStateOf<LayoutCoordinates?>(null) }
    val change by rememberUpdatedState(onDrag)
    val holdSignal by rememberUpdatedState(onHoldFeedback)
    val finish by rememberUpdatedState(onDragFinish)
    val canDrag = dragEnabled && !busy
    val colors = MaterialTheme.colorScheme
    val marked by animateFloatAsState(if (selected || armed) .17f else 0f, tween(145), label="row highlight")
    val date = remember(item.createdAt,item.modifiedAt) { entryDateLabel(item.createdAt,item.modifiedAt) }
    val size = remember(item.size,item.isDirectory) { if (item.isDirectory) "Папка" else sizeLabel(item.size) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .onGloballyPositioned { coords = it }
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(colors.surface.copy(alpha=.70f),colors.surface.copy(alpha=.52f))))
            .background(accent.copy(alpha = marked))
            .then(if(armed) Modifier.border(1.dp,accent,RoundedCornerShape(12.dp)) else Modifier)
            .pointerInput(item.id, canDrag) {
                if (canDrag) {
                    var point = Offset.Zero
                    var origin = Offset.Zero
                    var moved = false
                    var started = false
                    fun rootPoint(position: Offset): Offset? =
                        coords?.takeIf { it.isAttached }?.localToRoot(position)?.takeIf { it.isSpecified }
                    try {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { start ->
                                rootPoint(start)?.let {
                                    point=it; origin=point; moved=false; started=true; holdSignal(); change(point)
                                }
                            },
                            onDragEnd = { if(started) { started=false; finish(true,moved) } },
                            onDragCancel = { if(started) { started=false; finish(false,moved) } },
                            onDrag = { move, _ ->
                                if(started) {
                                    move.consume()
                                    rootPoint(move.position)?.let {
                                        point=it
                                        if ((point-origin).getDistance()>=viewConfiguration.touchSlop) moved=true
                                        change(point)
                                    }
                                }
                            }
                        )
                    } finally {
                        if(started) finish(false,moved)
                    }
                }
            }
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp)
            .clickable(enabled = !busy, onClickLabel = "Действия: " + item.name,
                role = Role.Button, onClick = onSelect),
            contentAlignment = Alignment.Center) {
            Surface(Modifier.size(31.dp), shape = RoundedCornerShape(9.dp), color = accent.copy(alpha = .14f)) {
                FolderGlyph(item.isDirectory, accent, Modifier.padding(6.dp))
            }
        }
        Column(Modifier.weight(1f).heightIn(min=48.dp)
            .combinedClickable(enabled = !busy, onClick = onOpen, onClickLabel = if (item.isDirectory) "Открыть папку" else "Открыть файл",
                onLongClick = if(canDrag) null else { { onHoldFeedback(); onSelect() } }, hapticFeedbackEnabled=false, onLongClickLabel = "Действия")
            .semantics { customActions = if (busy) emptyList() else listOf(CustomAccessibilityAction("Действия") { onHoldFeedback(); onSelect(); true }) }
            .padding(vertical = 4.dp),
            verticalArrangement=Arrangement.Center) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(item.name, Modifier.weight(1f).padding(end=4.dp), maxLines=2, overflow=TextOverflow.Ellipsis,
                    style=MaterialTheme.typography.bodyMedium, fontWeight=if (selected) FontWeight.Bold else FontWeight.Medium)
                Column(Modifier.widthIn(min=66.dp, max=92.dp).padding(start=3.dp,end=5.dp),
                    horizontalAlignment=Alignment.End) {
                    Text(date, maxLines=1, overflow=TextOverflow.Ellipsis,
                        style=MaterialTheme.typography.labelSmall, color=colors.onSurfaceVariant)
                    Text(size, maxLines=1, overflow=TextOverflow.Ellipsis,
                        style=MaterialTheme.typography.labelSmall, color=colors.onSurfaceVariant)
                }
                Box(Modifier.width(10.dp), contentAlignment=Alignment.CenterEnd) {
                    if (item.isDirectory) Text("›", color=colors.primary)
                }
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
internal fun SourcePicker(volumes: List<Pair<android.net.Uri,String>>, canEnable: Boolean,
    onDismiss: ()->Unit, onLocal: (Pair<android.net.Uri,String>)->Unit, onEnable: ()->Unit,
    onSelect: ()->Unit, onNetwork: ()->Unit) {
    AlertDialog(onDismissRequest=onDismiss, title={Text("Источник панели")},
        text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                volumes.forEach { volume -> TextButton(onClick={ onLocal(volume) }) { Text(volume.second) } }
                if(canEnable && volumes.isEmpty()) {
                    Text("Открой память телефона без выбора каждой папки. Android попросит отдельное разрешение.")
                    TextButton(onClick=onEnable) { Text("Включить «Все файлы»") }
                }
                TextButton(onClick=onSelect) { Text("Выбрать отдельную папку") }
                TextButton(onClick=onNetwork) { Text("Сеть · SMB, SFTP, FTP") }
            }
        }, confirmButton={TextButton(onClick=onDismiss){Text("Закрыть")}})
}
