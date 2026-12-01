package com.nexus.music.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nexus.music.AppViewModel
import com.nexus.music.data.catalog.*
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.ui.components.TrackRow
import com.nexus.music.ui.components.MenuAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

@Composable
internal fun ProviderReviewConfiguration() {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Экспериментальные источники") }
    if (open) {
        val initial = ProviderReviewSession.credentials.value
        var youtube by remember { mutableStateOf(initial.youtubeKey) }
        var yandex by remember { mutableStateOf(initial.yandexToken) }
        var vk by remember { mutableStateOf(initial.vkToken) }
        var grant by remember { mutableStateOf(initial.vkNativeGranted) }
        var yandexGrant by remember { mutableStateOf(initial.yandexNativeGranted) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Доступ к каталогам") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Только выданные auvyx ключи доступа. Хранятся до завершения процесса.")
                    OutlinedTextField(youtube, { youtube = it }, label = { Text("YouTube Data API") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(yandex, { yandex = it }, label = { Text("Яндекс OAuth") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(vk, { vk = it }, label = { Text("VK Audio OAuth") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    Row {
                        Checkbox(checked = grant, onCheckedChange = { grant = it })
                        Text("VK предоставил разрешение auvyx на полное нативное воспроизведение и обработку звука")
                    }
                    Row {
                        Checkbox(checked = yandexGrant, onCheckedChange = { yandexGrant = it })
                        Text("Яндекс предоставил разрешение auvyx на полное нативное воспроизведение и обработку звука")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    ProviderReviewSession.credentials.value = ProviderReviewCredentials(youtube.trim(), yandex.trim(), vk.trim(), grant, yandexGrant)
                    open = false
                }) { Text("Применить") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Отмена") } }
        )
    }
}

internal data class ReviewRows(val result: CatalogSearchResult? = null, val loading: Boolean = false)

@Composable
internal fun providerReviewResults(query: String, enabled: Boolean): ReviewRows {
    val config by ProviderReviewSession.credentials.collectAsState()
    var rows by remember(query, config, enabled) { mutableStateOf(ReviewRows()) }
    LaunchedEffect(query, config, enabled) {
        if (!enabled || query.isBlank()) return@LaunchedEffect
        rows = ReviewRows(loading = true)
        delay(500)
        rows = ReviewRows(MusicCatalogSearch(ProviderReviewSession.catalogs(config)).search(query))
    }
    return rows
}

internal fun LazyListScope.providerReviewRows(
    rows: ReviewRows, vm: AppViewModel, query: String,
    selectedSource: String, onAddToPlaylist: (TrackEntity) -> Unit
) {
    if (rows.loading) item { Text("Поиск по экспериментальным источникам…", Modifier.padding(16.dp)) }
    val result = rows.result ?: return
    val labels = mapOf(ProviderId.YOUTUBE to if (YouTubeExperiment.available) "YouTube Music (эксперимент)" else "YouTube (каталог)", ProviderId.YANDEX to "Яндекс Музыка", ProviderId.VK to "VK Музыка")
    for ((provider, title) in labels) {
        if (selectedSource != "all" && selectedSource != provider.name.lowercase(java.util.Locale.ROOT)) continue
        item { Text(title, Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall) }
        if (provider in result.failed) item { Text("Источник отклонил запрос или недоступен", Modifier.padding(horizontal = 16.dp)) }
        else if (provider !in result.tracks) item { Text("Не настроен доступ к каталогу", Modifier.padding(horizontal = 16.dp)) }
        val entries = result.tracks[provider].orEmpty()
        val native = entries.distinctBy { it.recording.ref.id }.mapNotNull(ProviderReviewSession::nativeTrack)
        items(entries.distinctBy { it.recording.ref.id }, key = { "review-${provider.name}-${it.recording.ref.id}" }) { entry ->
            val uriHandler = LocalUriHandler.current
            val track = ProviderReviewSession.nativeTrack(entry)
            val index = native.indexOfFirst { it.sourceId == entry.recording.ref.id }
            val page = entry.pageUrl
            if (track != null && index >= 0) {
                val known by vm.knownTracks.collectAsStateWithLifecycle()
                val current by vm.player.state.collectAsStateWithLifecycle()
                val saved = known.firstOrNull { it.source == track.source && it.sourceId == track.sourceId }
                TrackRow(
                    track = saved ?: track,
                    isCurrent = saved != null && current.mediaId == saved.id.toString(),
                    menuItems = listOf(
                        MenuAction(if (saved?.isFavorite == true) "Убрать из избранного" else "В избранное") {
                            vm.withReviewCatalog(track) { vm.toggleFavorite(it) }
                        },
                        MenuAction("В плейлист…") { vm.withReviewCatalog(track, onAddToPlaylist) },
                        MenuAction("Играть следующим") { vm.withReviewCatalog(track) { vm.player.playNext(it) } },
                        MenuAction("Добавить в очередь") { vm.withReviewCatalog(track) { vm.player.enqueue(it) } }
                    ),
                    onClick = {
                        // YouTube licensing is checked at resolve time; do not enqueue unrelated unchecked results.
                        if (provider == ProviderId.YOUTUBE) vm.playCatalog(listOf(track), 0, query)
                        else vm.playCatalog(native, index, query)
                    }
                )
            } else {
                ListItem(
                    headlineContent = { Text(entry.recording.title) },
                    supportingContent = { Text(entry.recording.artists.joinToString(", ").ifBlank { "Исполнитель не указан" }) },
                    trailingContent = {
                        if (page != null) TextButton(onClick = { uriHandler.openUri(page) }) { Text("Открыть") }
                        else Text("Аудио недоступно")
                    }
                )
            }
        }
    }
}
