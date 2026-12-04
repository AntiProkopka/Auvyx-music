package com.nexus.music.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import com.nexus.music.playback.timedLyrics
import com.nexus.music.ui.components.MenuAction
import com.nexus.music.ui.components.TrackRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal data class YouTubeResults(
    val videos: List<YouTubeVideo> = emptyList(),
    val nextToken: String? = null,
    val loading: Boolean = false,
    val error: String? = null
)

private data class YouTubePageRequest(val token: String? = null, val attempt: Int = 0)

/**
 * Dynamic search over the YouTube Music catalogue. A new query restarts the list, a stale
 * response for an older query is dropped because the effect is keyed by the query itself, and
 * "load more" appends the next page through the opaque token handed out by the catalogue.
 */
@Composable
internal fun rememberYouTubeResults(query: String): Pair<YouTubeResults, () -> Unit> {
    var request by remember(query) { mutableStateOf(YouTubePageRequest()) }
    var state by remember(query) { mutableStateOf(YouTubeResults(loading = true)) }
    val page = request
    LaunchedEffect(query, page) {
        if (page == YouTubePageRequest()) delay(450)
        try {
            val result = YouTubeMusicCatalog.searchVideos(query, page.token)
            state = YouTubeResults(
                videos = (state.videos + result.videos).distinctBy(YouTubeVideo::videoId),
                nextToken = result.nextPageToken?.takeUnless { it == page.token },
                loading = false
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            state = state.copy(loading = false, error = failure.message ?: "Поиск YouTube Music недоступен")
        }
    }
    return state to {
        val current = state
        if (!current.loading) {
            request = YouTubePageRequest(
                if (current.error != null) page.token else current.nextToken,
                page.attempt + 1
            )
            state = current.copy(loading = true, error = null)
        }
    }
}

internal fun LazyListScope.youTubeRows(
    state: YouTubeResults,
    load: () -> Unit,
    savedIds: Set<String>,
    favoriteIds: Set<String>,
    currentVideoId: String?,
    onPlay: (YouTubeVideo) -> Unit,
    onDetails: (YouTubeVideo) -> Unit,
    onSave: (YouTubeVideo) -> Unit,
    onFavorite: (YouTubeVideo) -> Unit,
    onPlaylist: (YouTubeVideo) -> Unit
) {
    item {
        Text(
            "YouTube Music${if (state.loading && state.videos.isEmpty()) " · поиск…" else if (state.error == null) " · ${state.videos.size}" else ""}",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 4.dp)
        )
    }
    items(state.videos, key = { "youtube-${it.videoId}" }) { video ->
        val track = remember(video) { NativeCatalog.youtube(video) }
        TrackRow(
            track = track,
            isCurrent = currentVideoId == video.videoId,
            menuItems = buildList {
                add(MenuAction("Воспроизвести") { onPlay(video) })
                if (video.videoId !in savedIds) add(MenuAction("В медиатеку") { onSave(video) })
                add(MenuAction(if (video.videoId in favoriteIds) "Убрать из избранного" else "В избранное") {
                    onFavorite(video)
                })
                add(MenuAction("В плейлист…") { onPlaylist(video) })
                add(MenuAction("Подробнее") { onDetails(video) })
            },
            onClick = { onPlay(video) }
        )
    }
    item {
        when {
            state.loading -> Row(Modifier.padding(18.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            state.error != null -> {
                YouTubeLabel(state.error.orEmpty())
                TextButton(onClick = load) { Text("Повторить") }
            }
            state.nextToken != null -> TextButton(onClick = load) { Text("Загрузить ещё") }
            state.videos.isEmpty() -> YouTubeLabel("Музыка не найдена")
        }
    }
}

@Composable
private fun YouTubeLabel(label: String) {
    Text(
        label,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error
    )
}

@Composable
internal fun YouTubeVideoDetails(
    video: YouTubeVideo,
    findLyrics: suspend (YouTubeVideo) -> String?,
    onPlay: () -> Unit,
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
                if (video.channelTitle.isNotBlank()) Text(video.channelTitle)
                Text("Источник: YouTube Music",
                    modifier = Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(lyrics, Modifier.padding(vertical = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onPlay) { Text("Воспроизвести") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
    )
}
