package app.evafiles.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp

/** Minimum size applies when there is room; on narrower screens keep both panes usable. */
internal fun paneSplitRange(extentDp: Float, minPaneDp: Float): ClosedFloatingPointRange<Float> {
    val low = if (extentDp <= 0f || !extentDp.isFinite()) .45f else
        (minPaneDp / extentDp).coerceIn(.26f, .45f)
    return low..(1f - low)
}

@Composable
internal fun LilacPaneDivider(
    splitAlongX: Boolean,
    ratio: () -> Float,
    range: ClosedFloatingPointRange<Float>,
    usablePixels: Float,
    enabled: Boolean,
    onSettled: () -> Unit,
    onRatio: (Float) -> Unit,
) {
    val current by rememberUpdatedState(ratio)
    val change by rememberUpdatedState(onRatio)
    val settle by rememberUpdatedState(onSettled)
    val color = MaterialTheme.colorScheme.primary
    var dragging by remember { mutableStateOf(false) }
    val touchRegion = if (splitAlongX) Modifier.width(26.dp).fillMaxHeight()
        else Modifier.height(24.dp).fillMaxWidth()
    Box(touchRegion.semantics {
        contentDescription = "Размер панели A. Двойное касание делит поровну."
        progressBarRangeInfo = ProgressBarRangeInfo(current().coerceIn(range), range)
        if (enabled) setProgress { requested ->
            if (!requested.isFinite()) false
            else { change(requested.coerceIn(range)); settle(); true }
        }
    }.pointerInput(enabled) {
        if (enabled) detectTapGestures(onDoubleTap = { change(.5f); settle() })
    }.pointerInput(enabled, splitAlongX, usablePixels, range.start, range.endInclusive) {
        if (enabled && usablePixels > 0f) {
            var accumulated = 0f
            detectDragGestures(
                onDragStart = { accumulated = current().coerceIn(range); dragging = true },
                onDragCancel = { dragging = false; settle() },
                onDragEnd = {
                    dragging = false
                    if (kotlin.math.abs(accumulated - .5f) < .025f) change(.5f)
                    settle()
                },
            ) { event, delta ->
                event.consume()
                accumulated = (accumulated + (if (splitAlongX) delta.x else delta.y) / usablePixels).coerceIn(range)
                change(accumulated)
            }
        }
    }, contentAlignment = Alignment.Center) {
        val handle = if (splitAlongX) Modifier.size(15.dp,37.dp) else Modifier.size(37.dp,15.dp)
        Canvas(handle) {
            val gap = 6.dp.toPx()
            val ink = color.copy(alpha = if (dragging) 1f else .83f)
            for (i in -1..1) drawCircle(
                color = ink, radius = (if (dragging) 1.8.dp else 1.6.dp).toPx(),
                center = if (splitAlongX) Offset(center.x,center.y+i*gap) else Offset(center.x+i*gap,center.y),
            )
        }
    }
}

enum class LilacSource(val title: String) {
    PHONE("Телефон"), NETWORK("Сеть"), TELEGRAM("Telegram")
}

@Composable
internal fun LilacQuickSources(vertical: Boolean, current: LilacSource?, enabled: Boolean, telegramShown:Boolean=true, onPick: (LilacSource) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(11.dp)
    @Composable fun Chip(source: LilacSource, modifier: Modifier) {
        val active = source == current
        val top=androidx.compose.ui.graphics.lerp(colors.surfaceContainerHigh,colors.primary,if(active).19f else .08f)
        val bottom=androidx.compose.ui.graphics.lerp(colors.surface,colors.background,.42f)
        Box(modifier.heightIn(min = 44.dp)
            .background(Brush.verticalGradient(listOf(top,bottom)),shape)
            .clip(shape)
            .border(1.dp, colors.primary.copy(alpha = if (active) .51f else .18f), shape)
            .semantics { selected = active }
            .clickable(enabled = enabled, role = Role.Button) { onPick(source) },
            contentAlignment = Alignment.Center) {
            Text(source.title, style = MaterialTheme.typography.labelMedium, color = colors.onSurface, maxLines = 1)
        }
    }
    if (vertical) Column(Modifier.width(74.dp).padding(top = 3.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        LilacSource.entries.filter{telegramShown || it!=LilacSource.TELEGRAM}.forEach { Chip(it, Modifier.fillMaxWidth()) }
    } else Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        LilacSource.entries.filter{telegramShown || it!=LilacSource.TELEGRAM}.forEach { Chip(it, Modifier.weight(1f)) }
    }
}

