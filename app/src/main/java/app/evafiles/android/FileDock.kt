package app.evafiles.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal enum class DockGlyph { STACK, A, B, SOURCE, PASTE, MORE, UP, DOWN, TUNE, DONE }

internal fun dockOrder(compact: Boolean, staged: Boolean, showStackToggle: Boolean): List<DockGlyph> = buildList {
    if (showStackToggle) add(DockGlyph.STACK)
    if (compact) { add(DockGlyph.A); add(DockGlyph.B) }
    add(if (staged) DockGlyph.PASTE else DockGlyph.SOURCE)
    add(DockGlyph.MORE)
    add(DockGlyph.DOWN)
}

@Composable
private fun DrawDockGlyph(glyph: DockGlyph, modifier: Modifier = Modifier) {
    val ink = LocalContentColor.current
    Canvas(modifier.size(19.dp)) {
        val u=size.minDimension/24f
        fun p(x:Float,y:Float)=Offset(x*u,y*u)
        fun stroke(x1:Float,y1:Float,x2:Float,y2:Float)=drawLine(ink,p(x1,y1),p(x2,y2),1.65f*u,StrokeCap.Round)
        fun circle(x:Float,y:Float,r:Float)=drawCircle(ink,r*u,p(x,y))
        fun rect(x:Float,y:Float,w:Float,h:Float,r:Float)=drawRoundRect(ink,p(x,y),Size(w*u,h*u),CornerRadius(r*u),style=Stroke(1.65f*u))
        when (glyph) {
            DockGlyph.STACK -> {
                rect(4f,4f,16f,16f,2f)
                stroke(4f,12f,20f,12f)
                stroke(7.5f,8f,11f,8f); stroke(7.5f,16f,11f,16f)
            }
            DockGlyph.A -> {
                stroke(6f,19f,12f,5f); stroke(12f,5f,18f,19f); stroke(8f,15f,16f,15f)
            }
            DockGlyph.B -> {
                stroke(7f,5f,7f,19f)
                val curves=Path().apply {
                    moveTo(7*u,5*u); lineTo(13*u,5*u); cubicTo(19*u,5*u,19*u,12*u,13*u,12*u)
                    lineTo(7*u,12*u); lineTo(14*u,12*u); cubicTo(20*u,12*u,20*u,19*u,14*u,19*u); lineTo(7*u,19*u)
                }
                drawPath(curves,ink,style=Stroke(1.65f*u,cap=StrokeCap.Round))
            }
            DockGlyph.SOURCE -> {
                val folder=Path().apply {
                    moveTo(3*u,7*u); lineTo(9*u,7*u); lineTo(11*u,9*u); lineTo(21*u,9*u)
                    lineTo(21*u,19*u); lineTo(3*u,19*u); close()
                }
                drawPath(folder,ink,style=Stroke(1.65f*u,cap=StrokeCap.Round))
            }
            DockGlyph.PASTE -> {
                rect(6f,6f,12f,14f,2f); rect(9f,4f,6f,4f,1f)
                stroke(9f,12f,15f,12f); stroke(9f,16f,14f,16f)
            }
            DockGlyph.MORE -> for(x in 6..18 step 6) circle(x.toFloat(),12f,1.25f)
            DockGlyph.UP -> { stroke(7f,15f,12f,10f); stroke(12f,10f,17f,15f) }
            DockGlyph.DOWN -> { stroke(7f,10f,12f,15f); stroke(12f,15f,17f,10f) }
            DockGlyph.TUNE -> {
                stroke(5f,7f,19f,7f); stroke(5f,12f,19f,12f); stroke(5f,17f,19f,17f)
                circle(10f,7f,2f);circle(15f,12f,2f);circle(9f,17f,2f)
            }
            DockGlyph.DONE -> { stroke(5f,12f,10f,17f); stroke(10f,17f,19f,7f) }
        }
    }
}

@Composable
internal fun DockButton(
    glyph: DockGlyph, label:String, enabled:Boolean = true, marked:Boolean? = null,
    hitSize: Int = 48, tint: androidx.compose.ui.graphics.Color? = null, onClick: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val trim = RoundedCornerShape(13.dp)
    val bg by animateColorAsState(
        if (marked == true) (tint ?: c.primary).copy(alpha=.29f) else c.surface.copy(alpha=0f), label="dock glyph")
    CompositionLocalProvider(LocalContentColor provides if (enabled) c.onSurface else c.onSurfaceVariant.copy(alpha=.55f)) {
        Box(Modifier.size(hitSize.dp).clip(trim)
            .clickable(enabled=enabled, role=Role.Button, onClick=onClick)
            .semantics { contentDescription=label; if (marked != null) selected=marked },
            contentAlignment=Alignment.Center) {
            Box(Modifier.size(33.dp).background(bg,trim),contentAlignment=Alignment.Center) {
                DrawDockGlyph(glyph)
            }
        }
    }
}

@Composable
internal fun StackDockButton(stacked: Boolean, busy: Boolean, toggle: () -> Unit) {
    DockButton(DockGlyph.STACK,
        if (stacked) "Показать одну папку" else "Показать папки А и Б друг над другом",
        enabled = !busy, marked = stacked, onClick = toggle)
}

@Composable
internal fun FileDock(
    compact: Boolean, stacked: Boolean, showStackToggle: Boolean, active: Int, busy: Boolean, palette: List<PaneTint>,
    collapsed: Boolean, setCollapsed: (Boolean) -> Unit,
    flexLabel: String, stagedName: String?, stagedDestination: Int?, pasteEnabled: Boolean,
    canSort: Boolean, sideChange: (Int) -> Unit, source: (Int) -> Unit, stack: () -> Unit,
    flex: () -> Unit, sort: () -> Unit, feedback: () -> Unit, folderColors: () -> Unit, paste: () -> Unit,
    clearClipboard: () -> Unit, modifier: Modifier = Modifier,
) {
    val c=MaterialTheme.colorScheme
    val capsule=RoundedCornerShape(50)
    var open by remember { mutableStateOf(false) }
    fun closeAnd(action: () -> Unit) { open=false; action() }

    Box(modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        if (collapsed) {
            // Clickable supplies the platform minimum touch target; draw only a tiny glass handle.
            Box(Modifier.width(64.dp).height(34.dp).semantics { contentDescription="Показать нижнюю панель" }
                .clickable(role=Role.Button) { setCollapsed(false) },contentAlignment=Alignment.Center) {
                Box(Modifier.width(43.dp).height(18.dp).background(c.primaryContainer.copy(alpha=.64f),capsule)
                    .border(1.dp,c.primary.copy(alpha=.42f),capsule), contentAlignment=Alignment.Center) {
                    DrawDockGlyph(DockGlyph.UP, Modifier.size(14.dp))
                }
            }
        } else {
            Box(contentAlignment=Alignment.Center) {
                // Paint behind the 48 dp hit targets, without reserving four full text rows.
                Box(Modifier.matchParentSize().padding(vertical=5.dp).background(
                    Brush.verticalGradient(listOf(c.primaryContainer.copy(alpha=.83f),c.surfaceVariant.copy(alpha=.71f))),capsule)
                    .border(1.dp,c.primary.copy(alpha=.42f),capsule))
                Row(verticalAlignment=Alignment.CenterVertically) {
                    for (glyph in dockOrder(compact,stagedName != null,showStackToggle)) when(glyph) {
                        DockGlyph.STACK -> StackDockButton(stacked,busy,stack)
                        DockGlyph.A -> DockButton(glyph,"Панель A",!busy,active==0,tint=palette[0].color) { sideChange(0) }
                        DockGlyph.B -> DockButton(glyph,"Панель B",!busy,active==1,tint=palette[1].color) { sideChange(1) }
                        DockGlyph.SOURCE -> DockButton(glyph,"Выбрать источник панели " + if(active==0) "A" else "B",!busy) { source(active) }
                        DockGlyph.PASTE -> DockButton(glyph,"Вставить в панель " + if(stagedDestination==0) "A" else "B",pasteEnabled,onClick=paste)
                        DockGlyph.MORE -> Box {
                            DockButton(glyph,"Другие действия",onClick={open=true})
                            DropdownMenu(expanded=open,onDismissRequest={open=false}) {
                                if(stagedName!=null) {
                                    DropdownMenuItem(text={Text("Вставить: $stagedName",maxLines=1)}, enabled=pasteEnabled,
                                        onClick={closeAnd(paste)})
                                    DropdownMenuItem(text={Text("Отменить перенос")},onClick={closeAnd(clearClipboard)})
                                    HorizontalDivider()
                                }
                                if (!compact || stagedName != null) for(side in 0..1) {
                                    DropdownMenuItem(text={Text("Источник " + if(side==0) "A" else "B")},enabled=!busy,
                                        onClick={closeAnd { source(side) }})
                                }
                                DropdownMenuItem(text={Text(flexLabel)},onClick={closeAnd(flex)})
                                DropdownMenuItem(text={Text("Цвета папок А и Б")},onClick={closeAnd(folderColors)})
                                DropdownMenuItem(text={Text("Сортировка")},enabled=canSort,onClick={closeAnd(sort)})
                                DropdownMenuItem(text={Text("Отклик")},onClick={closeAnd(feedback)})
                            }
                        }
                        DockGlyph.DOWN -> DockButton(glyph,"Свернуть нижнюю панель",onClick={open=false;setCollapsed(true)})
                        else -> Unit
                    }
                }
            }
        }
    }
}

