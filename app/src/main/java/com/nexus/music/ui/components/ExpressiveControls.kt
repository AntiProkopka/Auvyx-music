package com.nexus.music.ui.components

import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpressiveSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val state = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    state.value = value
    Slider(
        state = state,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        thumb = { ClassicThumb(enabled) },
        track = { ClassicTrack(classicFraction(it.value, valueRange), enabled) }
    )
}


internal fun classicFraction(value: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = range.endInclusive - range.start
    return if (span > 0f && span.isFinite() && value.isFinite())
        ((value - range.start) / span).coerceIn(0f, 1f) else 0f
}

@Composable
private fun ClassicThumb(enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.wrapContentSize(androidx.compose.ui.Alignment.Center).size(12.dp).background(
        if (enabled) colors.primary else colors.onSurface.copy(alpha = .38f), CircleShape
    ))
}

@Composable
private fun ClassicTrack(fraction: Float, enabled: Boolean, vertical: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val inactive = colors.onSurface.copy(alpha = if (enabled) .20f else .10f)
    val active = if (enabled) colors.primary else colors.onSurface.copy(alpha = .25f)
    val modifier = if (vertical) Modifier.fillMaxHeight().wrapContentSize(androidx.compose.ui.Alignment.Center).width(6.dp)
        else Modifier.fillMaxWidth().height(6.dp)
    Canvas(modifier) {
        val corner = CornerRadius(minOf(size.width, size.height) / 2f)
        drawRoundRect(inactive, cornerRadius = corner)
        if (vertical) {
            val valueY = (1f - fraction) * size.height
            val zeroY = size.height / 2f
            val height = kotlin.math.abs(valueY - zeroY)
            if (height > 0f) drawRoundRect(active, topLeft = Offset(0f, minOf(valueY, zeroY)),
                size = Size(size.width, height), cornerRadius = corner)
            drawLine(colors.onSurfaceVariant.copy(alpha = .65f), Offset(0f, zeroY),
                Offset(size.width, zeroY), strokeWidth = 1.dp.toPx())
        } else {
            val width = fraction * size.width
            val x = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
            if (width > 0f) drawRoundRect(active, topLeft = Offset(x, 0f),
                size = Size(width, size.height), cornerRadius = corner)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClassicEqualizerSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val range = -12f..12f
    val state = remember { SliderState(0f, 0, range) }
    state.value = value.coerceIn(range)
    VerticalSlider(
        state = state,
        onValueChange = onValueChange,
        modifier = modifier.widthIn(min = 48.dp),
        enabled = enabled,
        topToBottom = false,
        thumb = { ClassicThumb(enabled) },
        track = { ClassicTrack(classicFraction(it.value, range), enabled, vertical = true) }
    )
}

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
