package com.nexus.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel
import com.nexus.music.R
import com.nexus.music.data.db.*
import com.nexus.music.ui.LocalBottomBarPadding
import com.nexus.music.ui.components.*
import com.nexus.music.ui.theme.ArtTile

@Composable
internal fun ClassicLibraryOverview(vm: AppViewModel, collection: List<TrackEntity>,
    favorites: List<TrackEntity>, playlists: List<PlaylistSummary>, smartPlaylists: List<SmartCollection>,
    openTab: (Int) -> Unit, openImport: () -> Unit, openPlaylist: (Long) -> Unit,
    openSmartPlaylist: (String) -> Unit, addToPlaylist: (TrackEntity) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val current by vm.player.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val matches = remember(query, collection) {
        collection.filter { it.title.contains(query.trim(), true) || it.artist.contains(query.trim(), true) || it.album.contains(query.trim(), true) }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("library-collections"), contentPadding = PaddingValues(
        start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalBottomBarPadding.current + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Медиатека", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                IconButton(onClick = openImport) { Icon(painterResource(R.drawable.glass_plus), "Добавить в медиатеку") }
            }
            Text("Твоя музыкальная коллекция", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            TextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Поиск в медиатеке") }, leadingIcon = { Icon(painterResource(R.drawable.glass_search), null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(painterResource(R.drawable.glass_close), "Очистить поиск")
                } },
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (query.isNotBlank()) {
            if (matches.isEmpty()) item { Text("Ничего не найдено") }
            itemsIndexed(matches, key = { _, row -> row.id }) { index, row ->
                TrackRow(row, current.mediaId == row.id.toString(), trackMenu(vm, row, addToPlaylist)) {
                    vm.playCollection(matches, index)
                }
            }
        } else {
            item {
                ClassicSection("Моя музыка", "Все треки") { openTab(0) }
                Card(onClick = { openTab(1) }, shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .94f))) {
                    Row(Modifier.fillMaxWidth().padding(9.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = .17f)),
                            contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.glass_heartfill), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Понравившиеся песни", style = MaterialTheme.typography.titleMedium)
                            Text("${favorites.size} треков", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("›", style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
            item {
                ClassicSection("Плейлисты", "Создать +", openImport)
                if (playlists.isEmpty() && smartPlaylists.isEmpty()) {
                    Text("Создайте первый плейлист", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(smartPlaylists, key = { "smart-${it.id}" }) { row ->
                        val tracks by remember(row.id) { vm.smartPlaylistTracks(row.id) }.collectAsStateWithLifecycle(emptyList())
                        ClassicPlaylistTile(row.name, "Умная", tracks.size, row.coverUri ?: tracks.firstNotNullOfOrNull { it.artworkUri }) { openSmartPlaylist(row.id) }
                    }
                    items(playlists, key = { "playlist-${it.id}" }) { row ->
                        val tracks by remember(row.id) { vm.playlistTracks(row.id) }.collectAsStateWithLifecycle(emptyList())
                        ClassicPlaylistTile(row.name, "Плейлист", row.trackCount, tracks.firstNotNullOfOrNull { it.artworkUri }) { openPlaylist(row.id) }
                    }
                }
            }
            item {
                Text("Коллекции", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 8.dp))
                LibraryTrackTools(vm, classicTiles = true)
            }
            item {
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .10f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { openTab(5) }, modifier = Modifier.weight(1f)) {
                        Icon(painterResource(R.drawable.glass_download), null, Modifier.size(19.dp)); Spacer(Modifier.width(6.dp)); Text("Офлайн")
                    }
                    TextButton(onClick = { openTab(3) }, modifier = Modifier.weight(1f)) {
                        Icon(painterResource(R.drawable.glass_history), null, Modifier.size(19.dp)); Spacer(Modifier.width(6.dp)); Text("История")
                    }
                }
                TextButton(onClick = { openTab(6) }) { Text("Исполнители") }
            }
        }
    }
}

@Composable
private fun ClassicSection(title: String, action: String, click: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = click, contentPadding = PaddingValues(horizontal = 2.dp)) { Text(action) }
    }
}
@Composable
private fun ClassicPlaylistTile(title: String, type: String, count: Int, artwork: String?, click: () -> Unit) {
    Card(onClick = click, modifier = Modifier.width(174.dp), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .94f))) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                ArtTile(artwork, null, Modifier.size(63.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Text(type, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text("$count треков", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClassicLibraryImport(onClose: () -> Unit, onFiles: () -> Unit, onFolder: () -> Unit,
    onScan: () -> Unit, onPlaylist: () -> Unit, onSmart: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
            Text("Добавить в медиатеку", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            listOf(
                Triple("Выбрать файлы", "Импорт аудиофайлов", onFiles),
                Triple("Добавить папку", "Импорт музыки из папки", onFolder),
                Triple("Сканировать устройство", "Найти локальные треки", onScan),
                Triple("Новый плейлист", "Создать вручную", onPlaylist),
                Triple("Умная коллекция", "Создать по условиям", onSmart)
            ).forEachIndexed { index, (title, subtitle, action) ->
                ListItem(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = action),
                    leadingContent = { Icon(painterResource(if (index < 3) R.drawable.glass_files else R.drawable.glass_playlist), null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(title) }, supportingContent = { Text(subtitle) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent))
            }
        }
    }
}
