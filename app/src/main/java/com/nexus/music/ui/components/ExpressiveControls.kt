package com.nexus.music.ui.components

import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.Modifier
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.VerticalSlider
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
fun ExpressiveFilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        shapes = FilterChipDefaults.shapes(
            shape = MaterialTheme.shapes.medium,
            selectedShape = MaterialTheme.shapes.large,
            pressedShape = MaterialTheme.shapes.small
        ),
        border = null
    )
}

@Composable
fun ExpressiveSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null
) = ClassicCanvasSlider(value, onValueChange, modifier.fillMaxWidth().heightIn(min = 48.dp),
    enabled, valueRange, steps, false, onValueChangeFinished)

internal fun classicFraction(value: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = range.endInclusive - range.start
    return if (span > 0f && span.isFinite() && value.isFinite())
        ((value - range.start) / span).coerceIn(0f, 1f) else 0f
}

internal fun classicSliderValue(fraction: Float, range: ClosedFloatingPointRange<Float>, steps: Int): Float {
    val normalized = fraction.coerceIn(0f, 1f)
    val intervals = steps + 1
    val snap = if (steps > 0) kotlin.math.round(normalized * intervals) / intervals else normalized
    return range.start + (range.endInclusive - range.start) * snap
}

@Composable
private fun ClassicCanvasSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier,
    enabled: Boolean, range: ClosedFloatingPointRange<Float>, steps: Int, vertical: Boolean,
    onFinished: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val active = if (enabled) colors.primary else colors.onSurface.copy(alpha = .38f)
    val inactive = colors.onSurface.copy(alpha = if (enabled) .20f else .10f)
    val fraction = classicFraction(value, range)
    val update by rememberUpdatedState(onValueChange)
    val finish by rememberUpdatedState(onFinished)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val margin = with(density) { 6.dp.toPx() }
    fun applyFraction(f: Float) { update(classicSliderValue(f, range, steps)) }
    fun pointFraction(point: Offset, width: Int, height: Int): Float {
        val length = (if (vertical) height else width).toFloat()
        val extent = (length - 2 * margin).coerceAtLeast(1f)
        val position = if (vertical) length - point.y else if (rtl) length - point.x else point.x
        return ((position - margin) / extent).coerceIn(0f, 1f)
    }
    val gesture = if (!enabled) Modifier else Modifier
        .pointerInput(range, steps, vertical, rtl, margin) {
            detectTapGestures(onTap = { point ->
                applyFraction(pointFraction(point, size.width, size.height))
                finish?.invoke()
            })
        }
        .pointerInput(range, steps, vertical, rtl, margin) {
            if (vertical) detectVerticalDragGestures(
                onDragStart = { applyFraction(pointFraction(it, size.width, size.height)) },
                onDragEnd = { finish?.invoke() },
                onDragCancel = { finish?.invoke() }
            ) { change, _ ->
                applyFraction(pointFraction(change.position, size.width, size.height))
                change.consume()
            } else detectHorizontalDragGestures(
                onDragStart = { applyFraction(pointFraction(it, size.width, size.height)) },
                onDragEnd = { finish?.invoke() },
                onDragCancel = { finish?.invoke() }
            ) { change, _ ->
                applyFraction(pointFraction(change.position, size.width, size.height))
                change.consume()
            }
        }
    Canvas(modifier.then(gesture).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range), range, steps)
        if (!enabled) disabled()
        else setProgress { requested ->
            applyFraction(classicFraction(requested, range)); finish?.invoke(); true
        }
    }) {
        val radius = 6.dp.toPx()
        val rail = 6.dp.toPx()
        val endX = (size.width - radius).coerceAtLeast(radius)
        val endY = (size.height - radius).coerceAtLeast(radius)
        val start = if (vertical) Offset(size.width / 2f, endY)
            else Offset(if (rtl) endX else radius, size.height / 2f)
        val end = if (vertical) Offset(size.width / 2f, radius)
            else Offset(if (rtl) radius else endX, size.height / 2f)
        fun at(f: Float) = Offset(start.x + (end.x-start.x)*f, start.y + (end.y-start.y)*f)
        val thumb = at(fraction)
        val zero = if (vertical) at(classicFraction(0f, range)) else start
        drawLine(inactive, start, end, strokeWidth = rail, cap = StrokeCap.Round)
        if (zero != thumb) drawLine(active, zero, thumb, strokeWidth = rail, cap = StrokeCap.Round)
        if (vertical) drawLine(colors.onSurfaceVariant.copy(alpha = .65f),
            Offset(zero.x - 5.dp.toPx(), zero.y), Offset(zero.x + 5.dp.toPx(), zero.y), 1.dp.toPx())
        drawCircle(active, radius, thumb)
    }
}

@Composable
internal fun ClassicEqualizerSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) = ClassicCanvasSlider(value, onValueChange, modifier.widthIn(min = 48.dp).heightIn(min = 48.dp),
    enabled, -12f..12f, 0, true, null)

@Composable
internal fun ClassicMiniProgress(progress: Float, modifier: Modifier = Modifier) {
    val fraction = classicFraction(progress, 0f..1f)
    val color = MaterialTheme.colorScheme.primary
    val background = MaterialTheme.colorScheme.onSurface.copy(alpha = .16f)
    Canvas(modifier.fillMaxWidth().height(2.5.dp).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
    }) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(background, cornerRadius = radius)
        val width = size.width * fraction
        if (width > 0f) drawRoundRect(color, topLeft = Offset(
            if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f, 0f),
            size = Size(width, size.height), cornerRadius = radius)
    }
}
