package com.nexus.music.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Range selector of the Classic design: one continuous rounded line, a translucent band between
 * the two boundaries and round handles. A missing [end] means a single point bookmark.
 */
@Composable
internal fun TrackRangePicker(
    duration: Long,
    start: Long,
    end: Long?,
    onChange: (Long, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .16f)
    val bandColor = MaterialTheme.colorScheme.primary.copy(alpha = .38f)
    val handleColor = MaterialTheme.colorScheme.primary
    val density = LocalDensity.current
    val total = duration.coerceAtLeast(1L)
    val startF = start.coerceIn(0L, total).toFloat()
    val endF = (end ?: start).coerceIn(0L, total).toFloat()
    var dragging by remember { mutableStateOf(0) }

    fun moveTo(x: Float, width: Float) {
        if (width <= 0f) return
        val value = (x / width * total).roundToLong().coerceIn(0L, total)
        if (end == null) {
            onChange(value, value + 1)
            return
        }
        val pick = when (dragging) {
            1 -> 1
            2 -> 2
            else -> if (abs(value - startF) <= abs(value - endF)) 1 else 2
        }
        dragging = pick
        if (pick == 1) onChange(value.coerceAtMost(endF.toLong() - 1), endF.toLong())
        else onChange(startF.toLong(), value.coerceAtLeast(startF.toLong() + 1))
    }

    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(56.dp)) {
            val widthDp = maxWidth
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(duration, end) {
                        detectTapGestures { offset -> dragging = 0; moveTo(offset.x, size.width.toFloat()) }
                    }
                    .pointerInput(duration, end) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset -> dragging = 0; moveTo(offset.x, size.width.toFloat()) },
                            onDragEnd = { dragging = 0 },
                            onDragCancel = { dragging = 0 }
                        ) { change, _ -> moveTo(change.position.x, size.width.toFloat()) }
                    }
            ) {
                val stroke = 6.dp.toPx()
                val handleRadius = 7.dp.toPx()
                val barWidth = 4.dp.toPx()
                val centerY = size.height / 2f
                val inset = handleRadius + 2.dp.toPx()
                val usable = (size.width - inset * 2).coerceAtLeast(1f)
                fun xOf(value: Float) = inset + (value / total.toFloat()).coerceIn(0f, 1f) * usable

                drawLine(trackColor, Offset(inset, centerY), Offset(inset + usable, centerY), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                if (end != null) {
                    val left = xOf(startF)
                    val right = xOf(endF)
                    drawRoundRect(
                        color = bandColor,
                        topLeft = Offset(left, centerY - 14.dp.toPx()),
                        size = Size((right - left).coerceAtLeast(1f), 28.dp.toPx()),
                        cornerRadius = CornerRadius(6.dp.toPx())
                    )
                    drawLine(handleColor, Offset(left, centerY - 16.dp.toPx()), Offset(left, centerY + 16.dp.toPx()), barWidth, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(handleColor, Offset(right, centerY - 16.dp.toPx()), Offset(right, centerY + 16.dp.toPx()), barWidth, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                } else {
                    val x = xOf(startF)
                    drawCircle(handleColor, handleRadius, Offset(x, centerY))
                }
            }
            // The visible handles are drawn on the canvas; these transparent nodes carry the
            // range semantics so the selector stays accessible and testable like a real slider.
            val handles = if (end == null) listOf(startF) else listOf(startF, endF)
            handles.forEachIndexed { index, value ->
                val fraction = (value / total.toFloat()).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .offset(x = widthDp * fraction)
                        .size(1.dp)
                        .semantics {
                            setProgress { target ->
                                val next = target.roundToLong().coerceIn(0L, total)
                                if (end == null) onChange(next, next + 1)
                                else if (index == 0) onChange(next.coerceAtMost(endF.toLong() - 1), endF.toLong())
                                else onChange(startF.toLong(), next.coerceAtLeast(startF.toLong() + 1))
                                true
                            }
                        }
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(0), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatTime(duration), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
