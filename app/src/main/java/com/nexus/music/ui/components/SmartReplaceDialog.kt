package com.nexus.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nexus.music.AppViewModel
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.playback.DiscoveryCandidate
import kotlinx.coroutines.launch

/**
 * Smart Replace surface of the Classic design: an unavailable record stays in the library, the
 * user chooses whether to search for another rendition, and nothing is replaced automatically.
 */
@Composable
internal fun SmartReplaceDialog(vm: AppViewModel, track: TrackEntity, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember(track.id) { mutableStateOf(track.title.take(160)) }
    var results by remember(track.id) { mutableStateOf(emptyList<DiscoveryCandidate>()) }
    var searching by remember { mutableStateOf(false) }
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

    Dialog(onDismissRequest = { if (!busy) close() }) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Трек недоступен", style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                        ArtworkImage(track.artworkUri, track.title, Modifier.fillMaxWidth().height(56.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(track.artist, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(
                    "Запись больше недоступна в источнике. Она останется в твоей медиатеке, " +
                        "пока не найдётся другая версия.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (track.replacementTrackId != null) {
                    TextButton(enabled = !busy, onClick = { vm.undoReplacement(track); close() }) {
                        Text("Вернуть исходный источник")
                    }
                }
                if (!searching) {
                    Button(
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { searching = true; search() }
                    ) { Text("Найти замену") }
                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = close) { Text("Не сейчас") }
                } else {
                    OutlinedTextField(
                        query, { query = it.take(160) },
                        label = { Text("Название / исполнитель") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(shapes = ButtonDefaults.shapes(), enabled = !busy, onClick = ::search) {
                            Text("Искать")
                        }
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall) }
                    if (!busy && results.isEmpty()) {
                        Text("Нет доступных вариантов. Измените запрос.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LazyColumn(Modifier.heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(results) { row ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                    Text("${row.artist} · ${formatTime(row.duration)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(enabled = !busy, onClick = { chosen = row }) { Text("Заменить") }
                            }
                        }
                    }
                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = close) { Text("Не сейчас") }
                }
            }
        }
    }
    chosen?.let { candidate ->
        Dialog(onDismissRequest = { if (!busy) chosen = null }) {
            Surface(shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Подтвердить замену?", style = MaterialTheme.typography.titleLarge)
                    Text("${track.title} → ${candidate.title}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Сохранённые отметки времени могут не совпасть с другой версией. " +
                            "Отдельные Moment-композиции сохраняют исходное аудио.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(shapes = ButtonDefaults.shapes(), enabled = !busy, onClick = {
                            scope.launch {
                                busy = true; error = null
                                try { vm.confirmReplacement(track, candidate); chosen = null; close() }
                                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) {
                                    error = e.localizedMessage ?: "Не удалось заменить источник"
                                    chosen = null
                                } finally { busy = false }
                            }
                        }) { Text("Заменить") }
                        TextButton(enabled = !busy, onClick = { chosen = null }) { Text("Отмена") }
                    }
                }
            }
        }
    }
}
