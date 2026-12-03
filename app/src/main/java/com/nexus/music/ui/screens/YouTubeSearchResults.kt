package com.nexus.music.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nexus.music.data.catalog.NativeCatalog
import com.nexus.music.data.catalog.YouTubeMusicCatalog
import com.nexus.music.data.catalog.YouTubeVideo
import com.nexus.music.data.catalog.YOUTUBE_PLAYBACK_UNAVAILABLE
import com.nexus.music.playback.timedLyrics
import com.nexus.music.ui.components.MenuAction
import com.nexus.music.ui.components.TrackRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal data class YouTubeResults(
    val videos: List<YouTubeVideo> = emptyList(),
    val nextToken: String? = null,
    val loading: Boolean = false,
    val error: Boolean = false,
    val configured: Boolean = true
)

private data class YouTubePageRequest(val token: String? = null, val attempt: Int = 0)

@Composable
internal fun rememberYouTubeResults(query: String): Pair<YouTubeResults, () -> Unit> {
    val configured = YouTubeMusicCatalog.isConfigured
    var request by remember(query) { mutableStateOf(YouTubePageRequest()) }
    var state by remember(query) {
        mutableStateOf(YouTubeResults(configured = configured, loading = configured))
    }
    val page = request
    LaunchedEffect(query, page) {
        if (!configured) return@LaunchedEffect
        if (page == YouTubePageRequest()) delay(450)
        try {
            val result = YouTubeMusicCatalog.searchVideos(query, page.token)
            state = YouTubeResults(
                videos = (state.videos + result.videos).distinctBy(YouTubeVideo::videoId),
                nextToken = result.nextPageToken?.takeUnless { it == page.token }
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            state = state.copy(loading = false, error = true)
        }
    }
    return state to {
        val current = state
        if (!current.loading) {
            request = YouTubePageRequest(if (current.error) request.token else current.nextToken, request.attempt + 1)
            state = current.copy(loading = true, error = false)
        }
    }
}

internal fun LazyListScope.youTubeRows(
    state: YouTubeResults,
    load: () -> Unit,
    savedIds: Set<String>,
    favoriteIds: Set<String>,
    onDetails: (YouTubeVideo) -> Unit,
    onSave: (YouTubeVideo) -> Unit,
    onFavorite: (YouTubeVideo) -> Unit,
    onPlaylist: (YouTubeVideo) -> Unit
) {
    item { YouTubeLabel("YouTube · Музыкальные видео", heading = true) }
    items(state.videos, key = { "youtube-${it.videoId}" }) { video ->
        val track = remember(video) { NativeCatalog.youtube(video) }
        TrackRow(
            track = track,
            isCurrent = false,
            menuItems = buildList {
                if (video.videoId !in savedIds) add(MenuAction("В медиатеку") { onSave(video) })
                add(MenuAction(if (video.videoId in favoriteIds) "Убрать из избранного" else "В избранное") {
                    onFavorite(video)
                })
                add(MenuAction("В плейлист…") { onPlaylist(video) })
            },
            onClick = { onDetails(video) }
        )
    }
    item {
        when {
            !state.configured -> YouTubeLabel("Поиск YouTube недоступен")
            state.loading -> YouTubeLabel("Поиск…")
            state.error -> {
                YouTubeLabel("Не удалось загрузить результаты YouTube")
                TextButton(onClick = load) { Text("Повторить") }
            }
            state.nextToken != null -> TextButton(onClick = load) { Text("Загрузить ещё") }
            state.videos.isEmpty() -> YouTubeLabel("Музыкальные видео не найдены")
        }
    }
    item { YouTubeLabel("Поиск исполнителей YouTube Music недоступен") }
    item { YouTubeLabel("Поиск альбомов YouTube Music недоступен") }
}

@Composable
private fun YouTubeLabel(label: String, heading: Boolean = false) {
    Text(label,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
        style = if (heading) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall)
}

@Composable
internal fun YouTubeVideoDetails(
    video: YouTubeVideo,
    findLyrics: suspend (YouTubeVideo) -> String?,
    onDismiss: () -> Unit
) {
    var lyrics by remember(video) { mutableStateOf("Поиск текста песни…") }
    LaunchedEffect(video) {
        lyrics = try {
            val text = findLyrics(video)
            if (text == null) "Текст песни не найден" else {
                val timed = timedLyrics(text)
                if (timed.isEmpty()) text else timed.joinToString("\n") { it.second }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            "Не удалось загрузить текст песни"
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(video.title) },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                if (video.channelTitle.isNotBlank()) Text("Канал YouTube · ${video.channelTitle}")
                Text(YOUTUBE_PLAYBACK_UNAVAILABLE, Modifier.padding(vertical = 8.dp))
                Text(lyrics)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
    )
}
