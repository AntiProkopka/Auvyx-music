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

internal fun LazyListScope.providerReviewRows(rows: ReviewRows, vm: AppViewModel) {
    if (rows.loading) item { Text("Поиск по экспериментальным источникам…", Modifier.padding(16.dp)) }
    val result = rows.result ?: return
    val labels = mapOf(ProviderId.YOUTUBE to if (YouTubeExperiment.available) "YouTube Music (эксперимент)" else "YouTube (каталог)", ProviderId.YANDEX to "Яндекс Музыка", ProviderId.VK to "VK Музыка")
    for ((provider, title) in labels) {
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
            ListItem(
                headlineContent = { Text(entry.recording.title) },
                supportingContent = { Text(entry.recording.artists.joinToString(", ").ifBlank { "Исполнитель не указан" }) },
                trailingContent = {
                    if (track != null && index >= 0) TextButton(onClick = { vm.playCatalog(native, index) }) { Text(if (provider == ProviderId.YOUTUBE) "Проверить и играть" else "Играть") }
                    else if (page != null) TextButton(onClick = { uriHandler.openUri(page) }) { Text("Открыть") }
                    else Text("Аудио недоступно")
                }
            )
        }
    }
}
