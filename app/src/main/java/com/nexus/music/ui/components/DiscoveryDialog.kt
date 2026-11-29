package com.nexus.music.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.playback.DiscoveryCandidate
import kotlinx.coroutines.launch

@Composable
internal fun DiscoveryDialog(vm: AppViewModel, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf(emptyList<DiscoveryCandidate>()) }
    var index by remember { mutableIntStateOf(-1) }
    var current by remember { mutableStateOf<TrackEntity?>(null) }
    var busy by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val playback by vm.player.state.collectAsStateWithLifecycle()
    val position by vm.player.position.collectAsStateWithLifecycle()
    val clip by vm.player.rangePreview.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { onDispose { vm.endDiscovery() } }

    fun openAt(next: Int) {
        scope.launch {
            busy = true; error = null; current = null
            try {
                index = next
                if (next in rows.indices) current = vm.playDiscovery(rows[next])
                else vm.endDiscovery()
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (e: Exception) { error = e.localizedMessage ?: "Не удалось запустить фрагмент" }
            finally { busy = false }
        }
    }

    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text("Discovery Mode") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (index < 0) {
                Text("Короткие фрагменты незнакомых композиций. Сохраняйте понравившиеся. При выходе прежняя очередь восстанавливается.")
                OutlinedTextField(query, { query = it.take(160) }, label = { Text("Жанр, трек или исполнитель") }, singleLine = true)
                TextButton(enabled = !busy, onClick = {
                    scope.launch {
                        busy = true; searched = true; error = null
                        try { rows = vm.discoveryCandidates(query) }
                        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                        catch (e: Exception) { error = e.localizedMessage ?: "Поиск недоступен" }
                        finally { busy = false }
                        if (rows.isNotEmpty()) openAt(0)
                    }
                }) { Text("Начать") }
                if (searched && !busy && rows.isEmpty()) Text("Новых треков не найдено. Попробуйте запрос SoundCloud.")
            } else if (index in rows.indices) {
                val row = rows[index]
                Text("${index + 1} / ${rows.size}", style = MaterialTheme.typography.labelLarge)
                Text(row.title, style = MaterialTheme.typography.headlineSmall)
                Text(row.artist)
                val range = clip
                if (range?.endMs != null && range.trackId == current?.id) {
                    val progress = ((position - range.startMs).toFloat() / (range.endMs - range.startMs)).coerceIn(0f,1f)
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
                Row {
                    TextButton(enabled = !busy && current != null, onClick = {
                        current?.let(vm::likeDiscovery); openAt(index + 1)
                    }) { Text("В избранное") }
                    TextButton(enabled = !busy, onClick = { openAt(index + 1) }) { Text("Пропустить") }
                }
                TextButton(enabled = !busy && current != null, onClick = { openAt(index) }) { Text("Повторить фрагмент") }
            } else Text("Подборка закончилась.")
            if (busy) CircularProgressIndicator()
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(enabled = !busy, onClick = close) { Text("Выйти") } })
}
