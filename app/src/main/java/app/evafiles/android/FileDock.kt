package app.evafiles.android

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal enum class DockGlyph {
    STACK, A, B, SOURCE, SOURCE_A, SOURCE_B, PASTE, CLEAR, MORE, LEFT, RIGHT, TUNE,
    DONE, FLEX, COLORS, SORT, FEEDBACK
}

internal fun dockOrder(compact: Boolean, staged: Boolean, showStackToggle: Boolean, wide: Boolean = false): List<DockGlyph> = buildList {
    if (wide) {
        add(DockGlyph.SOURCE_A)
        add(DockGlyph.SOURCE_B)
        if (staged) { add(DockGlyph.PASTE); add(DockGlyph.CLEAR) }
        addAll(listOf(DockGlyph.FLEX, DockGlyph.COLORS, DockGlyph.SORT, DockGlyph.TUNE, DockGlyph.FEEDBACK))
    } else {
        if (showStackToggle) add(DockGlyph.STACK)
        if (compact) { add(DockGlyph.A); add(DockGlyph.B) }
        add(if (staged) DockGlyph.PASTE else DockGlyph.SOURCE)
        add(DockGlyph.MORE)
    }
}

private fun DrawScope.drawDockGlyph(glyph: DockGlyph, ink: Color, extent: Float) {
    translate((size.width-extent)/2f,(size.height-extent)/2f) {
        val u=extent/24f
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
            DockGlyph.SOURCE, DockGlyph.SOURCE_A, DockGlyph.SOURCE_B -> {
                val folder=Path().apply {
                    moveTo(3*u,7*u); lineTo(9*u,7*u); lineTo(11*u,9*u); lineTo(21*u,9*u)
                    lineTo(21*u,19*u); lineTo(3*u,19*u); close()
                }
                drawPath(folder,ink,style=Stroke(1.65f*u,cap=StrokeCap.Round))
                if (glyph==DockGlyph.SOURCE_A) {
                    stroke(9f,16.5f,12f,11.5f); stroke(12f,11.5f,15f,16.5f); stroke(10.5f,15f,13.5f,15f)
                } else if (glyph==DockGlyph.SOURCE_B) {
                    stroke(10f,11.5f,10f,16.5f); stroke(10f,11.5f,14f,11.5f); stroke(14f,11.5f,14f,16.5f)
                    stroke(10f,14f,14f,14f); stroke(10f,16.5f,14f,16.5f)
                }
            }
            DockGlyph.PASTE -> {
                rect(6f,6f,12f,14f,2f); rect(9f,4f,6f,4f,1f)
                stroke(9f,12f,15f,12f); stroke(9f,16f,14f,16f)
            }
            DockGlyph.MORE -> for(x in 6..18 step 6) circle(x.toFloat(),12f,1.25f)
            DockGlyph.CLEAR -> { stroke(7f,7f,17f,17f); stroke(17f,7f,7f,17f) }
            DockGlyph.FLEX -> { rect(4f,4f,16f,10f,1.5f); stroke(4f,15f,2.5f,19f); stroke(20f,15f,21.5f,19f); stroke(2.5f,19f,21.5f,19f) }
            DockGlyph.COLORS -> { circle(8f,8f,2.8f); circle(16f,10.5f,2.8f); circle(10.5f,16.5f,2.8f) }
            DockGlyph.SORT -> { stroke(4f,7f,12f,7f); stroke(4f,12f,10f,12f); stroke(4f,17f,8f,17f); stroke(17f,6f,17f,18f); stroke(14f,15f,17f,18f); stroke(17f,18f,20f,15f) }
            DockGlyph.FEEDBACK -> { rect(3.5f,5f,17f,12f,3.5f); stroke(8f,17f,6f,20f); stroke(8f,10f,16f,10f); stroke(8f,13f,14f,13f) }
            DockGlyph.LEFT -> { stroke(15f,6f,9f,12f); stroke(9f,12f,15f,18f) }
            DockGlyph.RIGHT -> { stroke(9f,6f,15f,12f); stroke(15f,12f,9f,18f) }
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
    hitSize: Int = 48, tint: Color? = null, railAppearance: Boolean = false, onClick: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val glow by animateFloatAsState(if (pressed && enabled) .28f else 0f,
        tween(if (pressed) 75 else 220), label="dock press")
    val bg = (tint ?: c.primary).copy(alpha=.26f)
    val ink = if (!enabled) c.onSurfaceVariant.copy(alpha=.55f)
        else if (railAppearance) c.primary else c.onSurface
    Box(Modifier.size(hitSize.dp).drawBehind {
            if(marked==true) {
                val w=size.width-8.dp.toPx()
                val h=32.dp.toPx().coerceAtMost(size.height)
                drawRoundRect(bg,topLeft=Offset((size.width-w)/2,(size.height-h)/2),
                    size=Size(w,h),cornerRadius=CornerRadius(h/2))
            }
            if (glow > 0f) {
                val halo = size.minDimension * .45f
                drawCircle(Brush.radialGradient(listOf(c.primary.copy(alpha=glow), Color.Transparent),
                    center=center, radius=halo), radius=halo)
            }
            drawDockGlyph(glyph,ink,(if(railAppearance)22.dp else 19.dp).toPx())
        }.clickable(interactionSource=interaction,indication=null,enabled=enabled,role=Role.Button,onClick=onClick)
            .semantics { contentDescription=label; if (marked != null) selected=marked })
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
    clearClipboard: () -> Unit, modifier: Modifier = Modifier, sideDock: Boolean = false, settings: () -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    fun closeAnd(action: () -> Unit) { open=false; action() }

    @Composable fun Actions(wide: Boolean) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            for (glyph in dockOrder(compact,stagedName != null,showStackToggle,wide)) when(glyph) {
                DockGlyph.STACK -> StackDockButton(stacked,busy,stack)
                DockGlyph.A -> DockButton(glyph,"Панель A",!busy,active==0,tint=palette[0].color) { sideChange(0) }
                DockGlyph.B -> DockButton(glyph,"Панель B",!busy,active==1,tint=palette[1].color) { sideChange(1) }
                DockGlyph.SOURCE -> DockButton(glyph,"Выбор источника панели " + if(active==0) "A" else "B",!busy) { source(active) }
                DockGlyph.SOURCE_A -> DockButton(glyph,"Источник панели A",!busy) { source(0) }
                DockGlyph.SOURCE_B -> DockButton(glyph,"Источник панели B",!busy) { source(1) }
                DockGlyph.PASTE -> DockButton(glyph,"Вставить в панель " + if(stagedDestination==0) "A" else "B",pasteEnabled,onClick=paste)
                DockGlyph.CLEAR -> DockButton(glyph,"Отменить перенос",onClick=clearClipboard)
                DockGlyph.FLEX -> DockButton(glyph,flexLabel,onClick=flex)
                DockGlyph.COLORS -> DockButton(glyph,"Цвета панелей A и B",onClick=folderColors)
                DockGlyph.SORT -> DockButton(glyph,"Сортировка",canSort,onClick=sort)
                DockGlyph.TUNE -> DockButton(glyph,"Настройки",onClick=settings)
                DockGlyph.FEEDBACK -> DockButton(glyph,"Отклик",onClick=feedback)
                DockGlyph.MORE -> Box {
                    DockButton(glyph,"Другие действия",onClick={open=true})
                    DropdownMenu(expanded=open,onDismissRequest={open=false}) {
                        if(stagedName!=null) {
                            DropdownMenuItem(text={Text("Вставить: $stagedName",maxLines=1)},enabled=pasteEnabled,onClick={closeAnd(paste)})
                            DropdownMenuItem(text={Text("Отменить перенос")},onClick={closeAnd(clearClipboard)})
                            HorizontalDivider()
                        }
                        if (!compact || stagedName != null) for(side in 0..1) {
                            DropdownMenuItem(text={Text("Источник " + if(side==0) "A" else "B")},enabled=!busy,
                                onClick={closeAnd { source(side) }})
                        }
                        DropdownMenuItem(text={Text(flexLabel)},onClick={closeAnd(flex)})
                        DropdownMenuItem(text={Text("Цвета панелей A и B")},onClick={closeAnd(folderColors)})
                        DropdownMenuItem(text={Text("Сортировка")},enabled=canSort,onClick={closeAnd(sort)})
                        DropdownMenuItem(text={Text("Настройки")},onClick={closeAnd(settings)})
                        DropdownMenuItem(text={Text("Отклик")},onClick={closeAnd(feedback)})
                    }
                }
                else -> Unit
            }
        }
    }

    // The arrow is the first cell of the same shell as the wide actions.
    // When closed it has exactly the rail cell's width, height and glass.
    Box(modifier.fillMaxWidth().height(68.dp)
        .padding(start=if(sideDock) 0.dp else 4.dp,end=4.dp,top=8.dp,bottom=8.dp),
        contentAlignment=if(sideDock) Alignment.CenterStart else Alignment.Center) {
        Row(Modifier.evaGlassControl()
            .padding(horizontal=if(sideDock) 0.dp else 2.dp),
            verticalAlignment=Alignment.CenterVertically) {
            if (sideDock) {
                Box(Modifier.width(EvaGlassRailWidth),contentAlignment=Alignment.Center) {
                    DockButton(if(collapsed)DockGlyph.RIGHT else DockGlyph.LEFT,
                        if(collapsed)"Развернуть нижнюю панель" else "Свернуть нижнюю панель",
                        railAppearance=true) {
                        open=false
                        setCollapsed(!collapsed)
                    }
                }
                AnimatedVisibility(visible=!collapsed,
                    enter=expandHorizontally(tween(215),expandFrom=Alignment.Start)+fadeIn(tween(150)),
                    exit=shrinkHorizontally(tween(180),shrinkTowards=Alignment.Start)+fadeOut(tween(120))) {
                    Box(Modifier.horizontalScroll(rememberScrollState())) { Actions(wide=true) }
                }
            } else {
                Actions(wide=false)
            }
        }
    }
}
