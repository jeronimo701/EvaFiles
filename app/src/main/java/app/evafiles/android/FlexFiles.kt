package app.evafiles.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

internal enum class FlexMode(val title: String) {
    AUTO("Flex: авто"), ON("Flex: вкл"), OFF("Flex: выкл");
    companion object {
        fun load(value: String?) = entries.firstOrNull { it.name == value } ?: AUTO
    }
}

private const val GRID = 12f
private val defaultQuick = setOf("paneA", "paneB", "source", "up", "copy", "paste")
internal fun flexPalette(saved: String?) = saved?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: defaultQuick
private data class ControlPlacement(val x: Float, val y: Float, val scale: Float)
private data class FlexDrag(val id: String, val origin: Rect, val delta: Offset = Offset.Zero)

internal data class FlexAction(val key: String, val label: String, val enabled: Boolean = true, val run: () -> Unit)

internal fun fitFlexControl(x: Float, y: Float, width: Float, height: Float, maxWidth: Float, maxHeight: Float): Rect {
    val w = width.coerceIn(0f, maxWidth)
    val h = height.coerceIn(0f, maxHeight)
    val l = x.coerceIn(0f, maxWidth - w)
    val t = y.coerceIn(0f, maxHeight - h)
    return Rect(l, t, l + w, t + h)
}

internal fun nearestFlexSlot(target: Rect, w: Float, h: Float, taken: Collection<Rect>, grid: Float = GRID): Rect? {
    val width = target.width.coerceAtMost(w)
    val height = target.height.coerceAtMost(h)
    val cols = ((w - width) / grid).toInt().coerceAtLeast(0)
    val rows = ((h - height) / grid).toInt().coerceAtLeast(0)
    var best: Rect? = null
    var distance = Float.POSITIVE_INFINITY
    for (col in 0..cols) for (row in 0..rows) {
        val x = col * grid
        val y = row * grid
        val dx = x - target.left
        val dy = y - target.top
        val cost = dx * dx + dy * dy
        if (cost >= distance) continue
        val box = Rect(x, y, x + width, y + height)
        if (taken.any { it.overlaps(box) }) continue
        best = box
        distance = cost
    }
    return best
}

internal fun flexNextId(ids: List<String>, current: String?, direction: Int): String? {
    if (ids.isEmpty()) return null
    val found = ids.indexOf(current)
    // The first visible item is pre-highlighted even before the first hardware or UI arrow.
    return ids[((if (found < 0) 0 else found) + direction).coerceIn(0, ids.lastIndex)]
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FlexFilesControls(
    controls: List<FlexAction>, edit: Boolean, contextMode: Boolean,
    selected: String?, up: () -> Unit, left: () -> Unit, right: () -> Unit,
    down: () -> Unit, enter: () -> Unit, hold: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember(context.applicationContext) { context.getSharedPreferences("eva-files-flex", 0) }
    val prefix = if (contextMode) "context." else "quick."
    val positions = remember(prefs, prefix) {
        mutableStateMapOf<String, ControlPlacement>().apply {
            prefs.all.forEach { (key, value) ->
                if (!key.startsWith(prefix) || value !is String) return@forEach
                val fields = value.split(',').mapNotNull { it.toFloatOrNull()?.takeIf(Float::isFinite) }
                if (fields.size == 3) put(key.removePrefix(prefix), ControlPlacement(fields[0], fields[1], fields[2]))
            }
        }
    }
    var palette by remember(prefs) { mutableStateOf(flexPalette(prefs.getString("palette.v1",null))) }
    var choose by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable(contextMode) { mutableStateOf<String?>(null) }
    var drag by remember { mutableStateOf<FlexDrag?>(null) }
    val visible = if (contextMode) controls else controls.filter { it.key in palette }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    fun save(id: String, placement: ControlPlacement) {
        positions[id] = placement
        prefs.edit().putString(prefix + id, "${placement.x},${placement.y},${placement.scale}").apply()
    }
    fun reset() {
        val update = prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach { update.remove(it) }
        update.apply()
        positions.clear()
        editing = null
        drag = null
    }
    LaunchedEffect(edit, prefix) { if (!edit) { choose = false; editing = null; drag = null } }
    if (edit && choose && !contextMode) AlertDialog(
        onDismissRequest = { choose = false },
        title = { Text("Кнопки Flex") },
        text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            controls.forEach { action ->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp), verticalAlignment=Alignment.CenterVertically) {
                    Text(action.label, Modifier.weight(1f))
                    Switch(action.key in palette, onCheckedChange = { checked ->
                        palette = if (checked) palette + action.key else palette - action.key
                        prefs.edit().putString("palette.v1", palette.sorted().joinToString(",")).apply()
                        if (!checked && editing == action.key) editing = null
                    })
                }
            }
        } },
        confirmButton = { TextButton(onClick = { choose=false }) { Text("Готово") } }
    )
    Column(modifier.fillMaxSize().clip(shape)
        .background(Brush.verticalGradient(listOf(colors.primaryContainer.copy(alpha=.53f), colors.surfaceVariant.copy(alpha=.25f))))
        .border(1.dp, colors.primary.copy(alpha=.35f), shape).padding(5.dp)) {
        if (edit) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment=Alignment.CenterVertically) {
            if (!contextMode) TextButton(onClick={ choose=true }, contentPadding=PaddingValues(horizontal=8.dp)){ Text("+ Кнопки") }
            TextButton(onClick={ reset() }, contentPadding=PaddingValues(horizontal=8.dp)){ Text("Сбросить позиции") }
            Text("Шаг сетки 12", modifier=Modifier.padding(horizontal=6.dp), style=MaterialTheme.typography.labelSmall)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val w=maxWidth.value.coerceAtLeast(1f)
            val h=maxHeight.value.coerceAtLeast(1f)
            val density=LocalDensity.current.density
            val padBase=minOf(144f,h,w)
            val bWidth=if(w<400f) 72f else 96f
            val bHeight=48f
            val rawPad = positions["pad"] ?: ControlPlacement((w-padBase)/w,((h-padBase)/2f)/h,1f)
            fun baseWidth(id:String)=if(id=="pad") padBase else bWidth
            fun baseHeight(id:String)=if(id=="pad") padBase else bHeight
            fun minScale(id:String)=if(id=="pad") (120f/padBase).coerceAtMost(1f) else 1f
            fun estimate(id:String, p:ControlPlacement):Rect {
                val scale=p.scale.coerceIn(minScale(id),1.5f)
                // Keep the directional cluster square on short or narrow lower panels.
                val pw=if(id=="pad") minOf(baseWidth(id)*scale,w,h) else baseWidth(id)*scale
                val ph=if(id=="pad") pw else baseHeight(id)*scale
                return fitFlexControl(p.x*w,p.y*h,pw,ph,w,h)
            }
            val placed=linkedMapOf<String,Rect>()
            val padBox=estimate("pad",rawPad)
            placed["pad"]=nearestFlexSlot(padBox,w,h,emptyList()) ?: padBox
            val columns=((w-placed.getValue("pad").width)/bWidth).toInt().coerceAtLeast(1)
            visible.forEachIndexed { index,action ->
                val relative=positions[action.key] ?: ControlPlacement((index%columns*bWidth)/w,(index/columns*bHeight)/h,1f)
                val ideal=estimate(action.key,relative)
                val taken=placed.values
                // Try the preferred size, then the unscaled size before treating the action as overflow.
                val slot=nearestFlexSlot(ideal,w,h,taken)
                    ?: nearestFlexSlot(estimate(action.key,relative.copy(scale=1f)),w,h,taken)
                if(slot!=null) placed[action.key]=slot
            }
            fun place(id:String,x:Float,y:Float,scale:Float){
                val relative=ControlPlacement(x/w,y/h,scale.coerceIn(minScale(id),1.5f))
                nearestFlexSlot(estimate(id,relative),w,h,placed.filterKeys{it!=id}.values)?.let {
                    save(id,relative.copy(x=it.left/w,y=it.top/h))
                }
            }
            if(edit) Canvas(Modifier.fillMaxSize()) {
                val inc=GRID.dp.toPx()
                val stroke=colors.primary.copy(alpha=.22f)
                var x=0f
                while(x<size.width){drawLine(stroke,Offset(x,0f),Offset(x,size.height),1.dp.toPx());x+=inc}
                var y=0f
                while(y<size.height){drawLine(stroke,Offset(0f,y),Offset(size.width,y),1.dp.toPx());y+=inc}
            }
            @Composable fun Frame(id:String, content:@Composable BoxScope.()->Unit){
                val home=placed[id] ?: return
                val preview=drag?.takeIf { it.id==id }?.let {
                    fitFlexControl(it.origin.left+it.delta.x,it.origin.top+it.delta.y,it.origin.width,it.origin.height,w,h)
                } ?: home
                val body=RoundedCornerShape(if(id=="pad") 14.dp else 30.dp)
                val begin by rememberUpdatedState { drag=FlexDrag(id,home);editing=id }
                val update by rememberUpdatedState<(Offset)->Unit> { delta ->
                    drag?.takeIf { it.id==id }?.let { drag=it.copy(delta=it.delta+delta) }
                }
                val finish by rememberUpdatedState {
                    drag?.takeIf { it.id==id }?.let {
                        val scale=positions[id]?.scale ?: 1f
                        place(id,it.origin.left+it.delta.x,it.origin.top+it.delta.y,scale)
                    }
                    drag=null
                }
                Box(Modifier.zIndex(if(drag?.id==id) 5f else if(id=="pad") 2f else 1f)
                    .offset(preview.left.dp,preview.top.dp).size(preview.width.dp,preview.height.dp).clip(body)
                    .then(if(edit) Modifier.border(if(editing==id) 2.dp else 1.dp,colors.primary,body)
                        .pointerInput(id,density) {
                            detectDragGestures(onDragStart={begin()},onDragEnd={finish()},onDragCancel={drag=null}){ change,delta ->
                                change.consume();update(delta/density)
                            }
                        } else Modifier),contentAlignment=Alignment.Center,content=content)
            }
            visible.forEach { action -> key(action.key) {
                Frame(action.key) {
                    val hilite=selected==action.key
                    val bg by animateColorAsState(if(hilite) colors.primary.copy(alpha=.85f)
                        else colors.primaryContainer.copy(alpha=.63f), label="Flex action selection")
                    Box(Modifier.fillMaxSize().background(bg)
                        .then(if(edit) Modifier.clickable{editing=action.key}
                        else Modifier.clickable(enabled=action.enabled,role=Role.Button,onClick=action.run))
                        .padding(horizontal=4.dp),contentAlignment=Alignment.Center) {
                        Text(action.label,maxLines=2,overflow=TextOverflow.Ellipsis,
                            style=MaterialTheme.typography.labelSmall,
                            color=if(hilite&&!edit) colors.onPrimary else if(action.enabled||edit) colors.onSurface else colors.onSurfaceVariant)
                    }
                }
            } }
            Frame("pad") {
                Box(Modifier.fillMaxSize().background(colors.surface.copy(alpha=.82f))) {
                    val s=(placed.getValue("pad").width/3f).dp
                    @Composable fun Arrow(glyph:String,spoken:String,at:Alignment,action:()->Unit,long:(()->Unit)?=null){
                        val keyShape=RoundedCornerShape(10.dp)
                        Box(Modifier.align(at).size(s).padding(1.dp).clip(keyShape)
                            .background(colors.primaryContainer.copy(alpha=.88f))
                            .semantics{contentDescription=spoken}
                            .then(if(edit) Modifier.clickable{editing="pad"}
                                else Modifier.combinedClickable(role=Role.Button,onClick=action,onLongClick=long,
                                    onLongClickLabel=if(long==null)null else "Действия с файлом")),contentAlignment=Alignment.Center){
                            Text(glyph,style=MaterialTheme.typography.titleLarge)
                        }
                    }
                    Arrow("↑","Вверх",Alignment.TopCenter,up)
                    Arrow("↓","Вниз",Alignment.BottomCenter,down)
                    Arrow("←","Влево",Alignment.CenterStart,left)
                    Arrow("→","Вправо",Alignment.CenterEnd,right)
                    Arrow("✓","Открыть",Alignment.Center,enter,hold)
                }
            }
            if(edit && editing!=null && drag==null){
                val id=editing!!
                placed[id]?.let { box ->
                    fun scale(delta:Float) { place(id,box.left,box.top,(positions[id]?.scale?:1f)+delta) }
                    Row(Modifier.align(Alignment.BottomStart).zIndex(8f).background(colors.surface,RoundedCornerShape(12.dp))) {
                        TextButton(onClick={scale(-.12f)},contentPadding=PaddingValues(horizontal=7.dp)){Text("−")}
                        TextButton(onClick={scale(.12f)},contentPadding=PaddingValues(horizontal=7.dp)){Text("+")}
                        TextButton(onClick={editing=null},contentPadding=PaddingValues(horizontal=7.dp)){Text("Убрать выделение")}
                    }
                }
            }
        }
    }
}