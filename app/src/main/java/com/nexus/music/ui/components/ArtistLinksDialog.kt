package com.nexus.music.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel
import com.nexus.music.data.db.*

@Composable
internal fun ArtistLinksDialog(vm: AppViewModel, target: AppViewModel.ArtistTarget, close: () -> Unit) {
    val tracks by vm.originalArtists.collectAsStateWithLifecycle()
    val links by remember { vm.artistLinks.all() }.collectAsStateWithLifecycle(emptyList())
    val key = if (target.cloud) cloudArtistKey(target.owner) else localArtistKey(target.name)
    val group = linkedArtists(key, links)
    val names = tracks.mapNotNull { track -> track.artistKey()?.let { it to track.artist } }.toMap()
    var query by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text("Artist Links") }, text = {
        LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Text("Свяжите профили одного автора вручную. Статистика объединяется, треки и аккаунты не меняются.")
                if (key == null) Text("Нет стабильного идентификатора автора.")
                OutlinedTextField(query, { query = it.take(120) }, label = { Text("Найти автора") }, singleLine = true)
            }
            items(links.filter { it.firstKey in group && it.secondKey in group }) { row ->
                Text("${names[row.firstKey] ?: row.firstKey} ↔ ${names[row.secondKey] ?: row.secondKey}")
                TextButton(onClick = { vm.saveTrackTools { vm.artistLinks.delete(row) } }) { Text("Разъединить") }
            }
            items(tracks.filter { it.artistKey() != null && it.artistKey() !in group &&
                it.artist.contains(query, true) }.take(50), key = { it.artistKey()!! }) { track ->
                TextButton(enabled = key != null, onClick = {
                    if (key != null) vm.saveTrackTools { vm.artistLinks.put(artistLink(key, track.artistKey()!!)) }
                }) { Text("${track.artist} · ${track.source}") }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Готово") } })
}
