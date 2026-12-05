package com.nexus.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.launch

@Composable
internal fun ClassicTransportButton(
    tint: Color,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit
) {
    var anchor by remember { mutableStateOf(Offset.Zero) }
    var open by remember { mutableStateOf(false) }
    Box(Modifier.size(48.dp)) {
    Box(Modifier.size(48.dp)
        .onGloballyPositioned { anchor = it.positionInWindow() + Offset(it.size.width / 2f, it.size.height / 2f) }
        .clip(CircleShape)
        .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = { open = true }),
        contentAlignment = Alignment.Center) {
        icon(tint)
    }
    if (open) AnchoredTransportMenu(anchor, icon, { open = false }, menu)
    }
}

@Composable
private fun AnchoredTransportMenu(
    anchor: Offset,
    icon: @Composable (Color) -> Unit,
    onDismiss: () -> Unit,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit
) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch { progress.animateTo(0f, tween(180)); onDismiss() }
        }
    }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(255)) }
    val provider = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset = IntOffset.Zero
        }
    }
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    Popup(popupPositionProvider = provider, onDismissRequest = close,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true,
            dismissOnClickOutside = false, clippingEnabled = false)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = minOf(272.dp, (maxWidth - 24.dp).coerceAtLeast(1.dp))
            val centerX = with(density) { anchor.x.toDp() }.coerceIn(24.dp, (maxWidth - 24.dp).coerceAtLeast(24.dp))
            val centerY = with(density) { anchor.y.toDp() }.coerceIn(24.dp, (maxHeight - 24.dp).coerceAtLeast(24.dp))
            val maxPanelHeight = (maxHeight - 72.dp).coerceAtLeast(100.dp)
            var panelHeight by remember { mutableStateOf(250.dp) }
            val left = (if (centerX < maxWidth / 2) centerX - 24.dp else centerX + 24.dp - width)
                .coerceIn(12.dp, (maxWidth - width - 12.dp).coerceAtLeast(12.dp))
            val top = (centerY - 30.dp - panelHeight).coerceIn(12.dp,
                (maxHeight - panelHeight - 12.dp).coerceAtLeast(12.dp))
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .58f * progress.value))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close))
            Surface(Modifier.offset(left, top).width(width).heightIn(max = maxPanelHeight)
                .onSizeChanged { panelHeight = with(density) { it.height.toDp() } }
                .graphicsLayer {
                    val p = ((progress.value - .19f) / .81f).coerceIn(0f, 1f)
                    alpha = p
                    scaleX = .16f + .84f * p
                    scaleY = scaleX
                    translationY = (1f - p) * 25.dp.toPx()
                    transformOrigin = TransformOrigin(((centerX - left) / width).coerceIn(0f, 1f), 1f)
                }, shape = RoundedCornerShape(24.dp), color = colors.surfaceContainerHigh,
                shadowElevation = 12.dp) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) { menu(close) }
            }
            Box(Modifier.offset(centerX - 24.dp, centerY - 24.dp).size(48.dp)
                .graphicsLayer {
                    val p = progress.value
                    val scale = if (p < .85f) .06f + (p / .85f) * .995f else 1.055f - ((p - .85f) / .15f) * .055f
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape).background(colors.primary).clickable(onClick = close)
                .clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                icon(colors.onPrimary)
            }
        }
    }
}

@Composable
internal fun TransportMenuItem(title: String, subtitle: String, selected: Boolean = false,
    enabled: Boolean = true, icon: Int? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(if (selected) colors.primary.copy(alpha = .14f) else Color.Transparent)
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        icon?.let {
            Icon(painterResource(it), null, Modifier.size(20.dp),
                tint = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = .38f))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                color = if (!enabled) colors.onSurface.copy(alpha = .38f) else colors.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (selected) Text("✓", color = colors.primary)
    }
}

/** Footer row of the transport menu: a divider and one action with a trailing glyph. */
@Composable
internal fun TransportMenuFooter(label: String, icon: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    HorizontalDivider(color = colors.onSurface.copy(alpha = .10f),
        modifier = Modifier.padding(vertical = 4.dp))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}
