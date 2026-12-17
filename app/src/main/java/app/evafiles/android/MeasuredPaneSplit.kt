package app.evafiles.android

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt

internal fun firstPanePixels(available: Int, ratio: Float, range: ClosedFloatingPointRange<Float>): Int {
    val total = available.coerceAtLeast(0)
    val bounded = (if (ratio.isFinite()) ratio else .5f).coerceIn(range)
    return (total * bounded).roundToInt().coerceIn(0, total)
}

/** The live ratio is read in measure, not in composition of the two file trees. */
@Composable
internal fun MeasuredPaneSplit(
    modifier: Modifier,
    horizontal: Boolean,
    divider: Dp,
    range: ClosedFloatingPointRange<Float>,
    ratio: () -> Float,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { children, constraints ->
        check(children.size == 3)
        check(constraints.hasBoundedWidth && constraints.hasBoundedHeight)
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val extent = if (horizontal) width else height
        val middle = divider.roundToPx().coerceIn(0, extent)
        val available = extent - middle
        val first = firstPanePixels(available, ratio(), range)
        val last = available - first
        fun sized(value: Int): Constraints =
            if (horizontal) Constraints.fixed(value, height) else Constraints.fixed(width, value)
        val a = children[0].measure(sized(first))
        val bar = children[1].measure(sized(middle))
        val b = children[2].measure(sized(last))
        layout(width, height) {
            a.placeRelative(0, 0)
            if (horizontal) {
                bar.placeRelative(first, 0)
                b.placeRelative(first + middle, 0)
            } else {
                bar.placeRelative(0, first)
                b.placeRelative(0, first + middle)
            }
        }
    }
}
