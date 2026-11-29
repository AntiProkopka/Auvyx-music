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
import java.util.UUID

@Composable
internal fun SoundVersionsDialog(vm: AppViewModel, track: TrackEntity, close: () -> Unit) {
    val rows by remember { vm.soundVersions.all() }.collectAsStateWithLifecycle(emptyList())
    val tracks by vm.knownTracks.collectAsStateWithLifecycle()
    val effective by vm.soundSettings.collectAsStateWithLifecycle()
    val root = versionRoot(rows, track.id)
    val group = versionGroup(rows, track.id)
    val byId = remember(tracks, track) { (tracks + track).associateBy { it.id } }
    var query by remember { mutableStateOf("") }
    var candidate by remember { mutableStateOf<TrackEntity?>(null) }
    var saveSpeed by remember { mutableStateOf(false) }
    var label by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text("Sound Versions") },
        text = {
            LazyColumn(Modifier.heightIn(max = 430.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Text("Одна композиция, разные версии. Связи не меняют исходные файлы.", style = MaterialTheme.typography.bodySmall)
                    byId[root]?.let { original ->
                        Text("Original", style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = { vm.player.playOriginalVersion(original); close() }) { Text(original.title) }
                    }
                }
                items(group, key = { it.id }) { row ->
                    val member = byId[row.trackId]
                    Text(row.label, style = MaterialTheme.typography.titleSmall)
                    Text(member?.title ?: "Трек недоступен", style = MaterialTheme.typography.bodySmall)
                    if (row.speed != null) Text("Скорость %.2f× · тон %.2f×".format(row.speed, row.pitch))
                    Row {
                        TextButton(enabled = member != null, onClick = {
                            if (member != null) {
                                if (row.speed != null && row.pitch != null) vm.player.playSoundVersion(member, row.speed, row.pitch)
                                else vm.player.playOriginalVersion(member)
                                close()
                            }
                        }) { Text("Играть") }
                        TextButton(onClick = { vm.saveTrackTools { vm.soundVersions.delete(row) } }) { Text("Убрать") }
                    }
                }
                item {
                    TextButton(onClick = { saveSpeed = true; label = "Speed Lab" }) {
                        Text("Сохранить текущие скорость и тон")
                    }
                    OutlinedTextField(query, { query = it.take(100) }, label = { Text("Добавить версию из медиатеки") }, singleLine = true)
                }
                items(if (query.isBlank()) emptyList() else tracks.filter {
                    it.id != root && group.none { row -> row.trackId == it.id && row.speed == null } &&
                        (it.title.contains(query, true) || it.artist.contains(query, true))
                }.take(30), key = { it.id }) { member ->
                    TextButton(onClick = { candidate = member; label = "" }) { Text("${member.title} · ${member.artist}") }
                }
            }
        }, confirmButton = { TextButton(onClick = close) { Text("Готово") } })
    if (saveSpeed || candidate != null) {
        val selected = candidate ?: track
        val speed = effective.speed
        val pitch = effective.pitch
        AlertDialog(onDismissRequest = { saveSpeed = false; candidate = null }, title = { Text("Название версии") },
            text = { OutlinedTextField(label, { label = it.take(120) }, singleLine = true, label = { Text("Например, Slowed") }) },
            confirmButton = { TextButton(enabled = label.isNotBlank(), onClick = {
                val row = SoundVersion(UUID.randomUUID().toString(), root, selected.id, label.trim(),
                    speed.takeIf { saveSpeed }, pitch.takeIf { saveSpeed })
                vm.saveTrackTools { vm.soundVersions.save(row); saveSpeed = false; candidate = null }
            }) { Text("Сохранить") } },
            dismissButton = { TextButton(onClick = { saveSpeed = false; candidate = null }) { Text("Отмена") } })
    }
}
