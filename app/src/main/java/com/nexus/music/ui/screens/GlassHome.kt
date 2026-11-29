package com.nexus.music.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel
import com.nexus.music.R
import com.nexus.music.ui.LocalBottomBarPadding
import com.nexus.music.ui.theme.*

internal data class CoverItem(val key: String, val title: String, val subtitle: String?, val artwork: String?, val onClick: () -> Unit)

@Composable
internal fun CoverCarousel(title: String, items: List<CoverItem>, labels: Boolean = true, empty: String, tileWidth: androidx.compose.ui.unit.Dp = 116.dp) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, Modifier.padding(horizontal = 18.dp), style = MaterialTheme.typography.titleLarge)
        if (items.isEmpty()) Text(empty, Modifier.padding(horizontal = 18.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        else LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { it.key }) { item ->
                Column(Modifier.width(tileWidth).clip(RoundedCornerShape(17.dp)).clickable(onClick = item.onClick)) {
                    ArtTile(item.artwork, item.title, Modifier.fillMaxWidth().aspectRatio(1f))
                    if (labels) {
                        Text(item.title, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall)
                        item.subtitle?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun GlassHome(vm: AppViewModel) {
    val history by vm.recent.collectAsStateWithLifecycle()
    val followed by vm.followed.collectAsStateWithLifecycle()
    val labels by vm.recentLabels.collectAsStateWithLifecycle()
    val known by vm.knownTracks.collectAsStateWithLifecycle()
    val disliked by vm.dislikedTracks.collectAsStateWithLifecycle()
    val eligible = remember(known, disliked) { known.filter { it.id.toString() !in disliked && it.source != "moment" } }
    var discovery by remember { mutableStateOf(false) }
    if (discovery) com.nexus.music.ui.components.DiscoveryDialog(vm) { discovery = false }
    LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = LocalBottomBarPadding.current + 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { HomeBanner("welcome back", groupPhoto(vm), false) }
        item { CoverCarousel("Recently Played", history.distinctBy { it.id }.map {
            CoverItem(it.id.toString(), it.title, it.artist, it.artworkUri) { vm.player.playTracks(history, history.indexOfFirst { row -> row.id == it.id }) }
        }, labels, "Здесь появятся прослушанные песни") }
        item { HomeBanner("here's music for you now", groupPhoto(vm, alternate = true), true,
            play = if (eligible.isNotEmpty()) ({ vm.player.playTracks(eligible, 0, shuffle = true) }) else null) }
        item {
            Card(onClick = { discovery = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .94f))) {
                Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(54.dp).clip(RoundedCornerShape(17.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = .14f)),
                        contentAlignment = Alignment.Center) {
                        Icon(androidx.compose.material.icons.Icons.Default.AutoAwesome, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Discovery Mode", style = MaterialTheme.typography.titleMedium)
                        Text("Открой новую музыку", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("›", style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        item { CoverCarousel("Followed Artists", followed.map {
            CoverItem(it.key, it.name, null, it.avatar) { vm.artistTarget.value = AppViewModel.ArtistTarget(it.name, it.cloud, it.owner, it.permalink) }
        }, empty = "Здесь появятся исполнители, на которых ты подпишешься") }
    }
}

@Composable
private fun HomeBanner(title: String, photo: String?, mix: Boolean, play: (() -> Unit)? = null) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(if (mix) 108.dp else 146.dp)
        .clip(RoundedCornerShape(23.dp))) {
        GlassPhoto(photo, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(if (mix) listOf(Color.Black.copy(alpha=.52f), Color.Transparent, Color.Black.copy(alpha=.24f)) else listOf(Color.Transparent,Color.Black.copy(alpha=.08f), Color.Black.copy(alpha=.72f)))))
        Text(title, Modifier.align(if (mix) Alignment.TopStart else Alignment.BottomStart).padding(20.dp),
            style = if (mix) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineLarge, color = Color.White)
        if (mix) IconButton(onClick = { play?.invoke() }, enabled = play != null, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)) {
            Icon(painterResource(R.drawable.glass_play), "Слушать подборку")
        }
    }
}
