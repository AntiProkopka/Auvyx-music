package com.nexus.music.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel

@Composable
internal fun SoundScheduleDialog(vm: AppViewModel, close: () -> Unit) {
    val rows by remember { vm.soundSchedules.all() }.collectAsStateWithLifecycle(emptyList())
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val state by vm.player.state.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var playlistId by remember { mutableStateOf<Long?>(null) }
    var shuffle by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(0) }
    AlertDialog(onDismissRequest = close, title = { Text("Sound Schedule") }, text = {
        LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("Сценарий объединяет плейлист, текущий EQ, скорость, тон и режим воспроизведения.")
                TextButton(onClick = {
                    name = ""; playlistId = null; shuffle = state.shuffle; repeatMode = state.repeatMode
                    creating = true
                }, enabled = playlists.isNotEmpty()) { Text("Новый сценарий") }
                if (playlists.isEmpty()) Text("Сначала создайте плейлист.")
            }
            items(rows, key = { it.id }) { row ->
                Text(row.name, style = MaterialTheme.typography.titleMedium)
                Text(playlists.firstOrNull { it.id == row.playlistId }?.name ?: "Плейлист недоступен")
                Row {
                    TextButton(onClick = { vm.startSchedule(row); close() }) { Text("Запустить") }
                    TextButton(onClick = { vm.saveTrackTools { vm.soundSchedules.delete(row) } }) { Text("Удалить") }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Готово") } })
    if (creating) AlertDialog(onDismissRequest = { creating = false }, title = { Text("Новый сценарий") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item {
                    OutlinedTextField(name, { name = it.take(120) }, label = { Text("Название") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Перемешивание", Modifier.weight(1f))
                        Switch(shuffle, { shuffle = it })
                    }
                    Row {
                        listOf("Без повтора", "Трек", "Очередь").forEachIndexed { index, label ->
                            TextButton(onClick = { repeatMode = index }) { Text(if (repeatMode == index) "✓ $label" else label) }
                        }
                    }
                    Text("Плейлист")
                }
                items(playlists, key = { it.id }) { row ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(playlistId == row.id, { playlistId = row.id })
                        Text(row.name)
                    }
                }
            }
        }, confirmButton = { TextButton(enabled = playlistId != null && name.isNotBlank(), onClick = {
            playlistId?.let { vm.saveSchedule(name, it, shuffle, repeatMode) }; creating = false
        }) { Text("Сохранить") } }, dismissButton = { TextButton(onClick = { creating = false }) { Text("Отмена") } })
}
