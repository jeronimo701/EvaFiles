package app.evafiles.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Leave the display hinge/top pane untouched by the dialog surface. */
internal fun networkModalHeight(availableDp: Float, tabletop: Boolean, requestedDp: Float?): Float {
    if (!availableDp.isFinite() || availableDp <= 0f) return 0f
    val maximum = if (tabletop) availableDp * .49f else availableDp
    return if (requestedDp != null && requestedDp.isFinite() && requestedDp > 0f) minOf(maximum, requestedDp) else maximum
}

internal enum class FileMenuRegion { LOWER, LEFT, RIGHT, UPPER_HALF, LOWER_HALF }

internal data class MenuViewport(val x: Float,val y: Float,val width: Float,val height: Float,val atBottom: Boolean=false)

/** Bounds are derived from the window/hinge, never from the user-resized panes. */
internal fun fileMenuViewport(w: Float,h: Float,region: FileMenuRegion,
    hingeEdges: ClosedFloatingPointRange<Float>? = null): MenuViewport {
    val mx=minOf(6f,w*.035f)
    val my=minOf(6f,h*.035f)
    val middle=w*.5f
    val leftEdge=(hingeEdges?.start ?: middle).coerceIn(w*.08f,w*.92f)
    val rightEdge=(hingeEdges?.endInclusive ?: middle).coerceIn(leftEdge,w*.92f)
    return when(region) {
        FileMenuRegion.LOWER -> MenuViewport(0f,h*.32f,w,h*.68f,true)
        FileMenuRegion.LEFT -> MenuViewport(0f,0f,leftEdge-mx,h)
        FileMenuRegion.RIGHT -> MenuViewport(rightEdge+mx,0f,w-rightEdge-mx,h)
        FileMenuRegion.UPPER_HALF -> MenuViewport(0f,0f,w,h*.5f-my)
        FileMenuRegion.LOWER_HALF -> MenuViewport(0f,h*.5f+my,w,h*.5f-my)
    }
}

/** Network sheet shares EvaFiles' palette without starting a second animated backdrop. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LilacNetworkDialog(
    onDismiss: () -> Unit,
    title: String,
    eyebrow: String,
    bodyKey: Any,
    tabletop: Boolean = false,
    maxPopupHeight: Dp? = null,
    translucent: Boolean = false,
    fileMenuRegion: FileMenuRegion? = null,
    bookHingeX: ClosedFloatingPointRange<Float>? = null,
    confirm: @Composable () -> Unit,
    dismiss: @Composable () -> Unit = {},
    body: @Composable ColumnScope.() -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val look=LocalEvaAppearance.current
    val dismissLatest by rememberUpdatedState(onDismiss)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)).padding(10.dp),
            contentAlignment = if (tabletop) Alignment.BottomCenter else Alignment.Center,
        ) {
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismissLatest() } })
            val density = LocalDensity.current
            val direction = LocalLayoutDirection.current
            val hinges=bookHingeX?.let { seam ->
                with(density) {
                    val origin=WindowInsets.safeDrawing.union(WindowInsets.ime).getLeft(this,direction) + 10.dp.toPx()
                    (seam.start-origin).toDp().value..(seam.endInclusive-origin).toDp().value
                }
            }
            val slot=fileMenuRegion?.let { fileMenuViewport(maxWidth.value,maxHeight.value,it,hinges) }
                ?: MenuViewport(0f,0f,maxWidth.value,maxHeight.value,tabletop)
            val limit=networkModalHeight(slot.height,tabletop,maxPopupHeight?.value).dp
            val cardWidth=minOf(540.dp,slot.width.dp)
            val compact = limit < 430.dp || cardWidth < 360.dp
            val short = limit < 210.dp
            val side = if (compact) 14.dp else 22.dp
            val gap = if (short) 4.dp else if (compact) 8.dp else 12.dp
            val shape = RoundedCornerShape(if (compact) 20.dp else 26.dp)
            Box(Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft).absoluteOffset(x=slot.x.dp,y=slot.y.dp)
                .size(slot.width.dp,slot.height.dp),
                contentAlignment=if(slot.atBottom)Alignment.BottomCenter else Alignment.Center) {
            Surface(
                modifier = Modifier.width(cardWidth).heightIn(max = limit).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
                color = if(translucent) androidx.compose.ui.graphics.Color.Transparent else c.surface, shape = shape, contentColor = c.onSurface,
                shadowElevation = 14.dp,
            ) {
                Column(
                    Modifier.clip(shape)
                        .background(Brush.verticalGradient(if(translucent) listOf(c.surfaceContainerHighest.copy(alpha=look.alpha(.94f,.18f,.80f)),c.surfaceContainer.copy(alpha=look.alpha(.91f,.19f,.78f)),c.surfaceContainerLow.copy(alpha=look.alpha(.94f,.18f,.80f))) else listOf(c.surfaceContainerHigh,c.surface,c.surfaceContainerLow)))
                        .border(1.dp, c.primary.copy(alpha = .43f), shape)
                        .padding(horizontal = side, vertical = if (short) 7.dp else if (compact) 12.dp else 18.dp),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        if (!short) Text(eyebrow, Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelSmall,
                            color = c.primary, textAlign = TextAlign.Center)
                        Text(title, modifier = Modifier.fillMaxWidth().semantics { heading() },
                            style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(color = c.outlineVariant.copy(alpha = .66f))
                    key(bodyKey) {
                        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp), content = body)
                    }
                    HorizontalDivider(color = c.outlineVariant.copy(alpha = .66f))
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        dismiss()
                        confirm()
                    }
                }
            }
            }
        }
    }
}

@Composable
internal fun LilacNetworkSection(title: String) {
    Text(title, modifier = Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun LilacNetworkHint(label: String, alert: Boolean = false) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Text(label, Modifier.fillMaxWidth().clip(shape).background(c.surfaceContainerHighest.copy(alpha = .73f))
        .border(1.dp, c.outlineVariant.copy(alpha = .58f), shape).padding(horizontal = 12.dp, vertical = 9.dp),
        color = if (alert) c.onSurface else c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun LilacNetworkAction(onClick: () -> Unit, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    OutlinedButton(onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .8f)),
        content = content)
}
