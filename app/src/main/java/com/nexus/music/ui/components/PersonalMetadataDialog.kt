package com.nexus.music.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel
import com.nexus.music.data.db.TrackEntity

@Composable
internal fun PersonalMetadataDialog(vm: AppViewModel, track: TrackEntity, close: () -> Unit) {
    val original by remember(track.id) { vm.originalTrack(track.id) }.collectAsStateWithLifecycle(null)
    val raw = original
    if (raw == null) {
        AlertDialog(onDismissRequest = close, title = { Text("Personal Metadata") },
            text = { Text("Загрузка данных трека…") },
            confirmButton = { TextButton(onClick = close) { Text("Закрыть") } })
        return
    }
    var title by remember(raw.id) { mutableStateOf(raw.personalTitle ?: "") }
    var artist by remember(raw.id) { mutableStateOf(raw.personalArtist ?: "") }
    var album by remember(raw.id) { mutableStateOf(raw.personalAlbum ?: "") }
    var artwork by remember(raw.id) { mutableStateOf(raw.personalArtworkUri) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.keepCollectionCover(uri)?.let { artwork = it }
    }
    AlertDialog(onDismissRequest = close, title = { Text("Personal Metadata") }, text = {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Изменения видны только в auvyx. Данные источника и аудиофайл остаются прежними.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(title, { title = it.take(240) }, label = { Text("Название") }, placeholder = { Text(raw.title) }, singleLine = true)
            OutlinedTextField(artist, { artist = it.take(240) }, label = { Text("Исполнитель") }, placeholder = { Text(raw.artist) }, singleLine = true)
            OutlinedTextField(album, { album = it.take(240) }, label = { Text("Альбом") }, placeholder = { Text(raw.album) }, singleLine = true)
            TextButton(onClick = { picker.launch(arrayOf("image/*")) }) { Text(if (artwork == null) "Выбрать обложку" else "Заменить обложку") }
            if (artwork != null) TextButton(onClick = { artwork = null }) { Text("Вернуть исходную обложку") }
            Text("Оригинал: ${raw.title} · ${raw.artist}", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { title = ""; artist = ""; album = ""; artwork = null }) { Text("Сбросить все поля") }
        }
    }, confirmButton = { TextButton(onClick = {
        vm.savePersonalMetadata(raw.id, title.trim().takeIf { it.isNotEmpty() },
            artist.trim().takeIf { it.isNotEmpty() }, album.trim().takeIf { it.isNotEmpty() }, artwork)
        close()
    }) { Text("Сохранить") } }, dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}
