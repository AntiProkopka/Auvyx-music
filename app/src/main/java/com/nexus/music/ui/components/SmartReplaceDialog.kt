package com.nexus.music.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nexus.music.AppViewModel
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.playback.DiscoveryCandidate
import kotlinx.coroutines.launch

@Composable
internal fun SmartReplaceDialog(vm: AppViewModel, track: TrackEntity, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember(track.id) { mutableStateOf(track.title.take(160)) }
    var results by remember(track.id) { mutableStateOf(emptyList<DiscoveryCandidate>()) }
    var chosen by remember { mutableStateOf<DiscoveryCandidate?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun search() {
        scope.launch {
            busy = true; error = null; chosen = null
            try { results = vm.findReplacements(track, query) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = e.localizedMessage ?: "Поиск недоступен" }
            finally { busy = false }
        }
    }
    LaunchedEffect(track.id) { search() }
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text("Smart Replace") },
        text = {
            LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text("Исходная композиция")
                    Text(track.title, style = MaterialTheme.typography.titleLarge)
                    Text(track.artist)
                    Text("Выберите доступный источник. Избранное, плейлисты, статистика и настройки останутся у исходной записи. Ничего не заменяется автоматически.")
                    OutlinedTextField(query, { query = it.take(160) }, label = { Text("Название / исполнитель") }, singleLine = true)
                    TextButton(enabled = !busy, onClick = ::search) { Text("Поиск") }
                    if (track.replacementTrackId != null) TextButton(enabled = !busy, onClick = { vm.undoReplacement(track); close() }) { Text("Вернуть исходный источник") }
                    if (busy) CircularProgressIndicator()
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (!busy && results.isEmpty()) Text("Нет доступных вариантов. Измените запрос.")
                }
                items(results) { row ->
                    TextButton(enabled = !busy, onClick = { chosen = row }) {
                        Column {
                            Text(row.title)
                            Text("${row.artist} · ${formatTime(row.duration)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(enabled = !busy, onClick = close) { Text("Отмена") } })
    chosen?.let { candidate ->
        AlertDialog(onDismissRequest = { if (!busy) chosen = null }, title = { Text("Подтвердить замену?") },
            text = { Text("${track.title} → ${candidate.title}\nСохранённые отметки времени могут не совпасть с другой версией. Отдельные Moment-композиции сохраняют исходное аудио.") },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                scope.launch {
                    busy = true; error = null
                    try { vm.confirmReplacement(track, candidate); chosen = null; close() }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { error = e.localizedMessage ?: "Не удалось заменить источник"; chosen = null }
                    finally { busy = false }
                }
            }) { Text("Заменить") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { chosen = null }) { Text("Отмена") } })
    }
}
