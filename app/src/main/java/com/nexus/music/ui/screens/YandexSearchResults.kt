package com.nexus.music.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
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
import com.nexus.music.data.yandex.YandexMusic
import com.nexus.music.ui.components.MenuAction
import com.nexus.music.ui.components.TrackRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal data class YandexResults(
    val tracks: List<YandexMusic.Track> = emptyList(),
    val nextPage: Int? = null,
    val loading: Boolean = false,
    val error: String? = null
)

private data class YandexRequest(val page: Int = 0, val attempt: Int = 0)

/** Dynamic search over the Yandex Music catalogue with page-based pagination. */
@Composable
internal fun rememberYandexResults(query: String): Pair<YandexResults, () -> Unit> {
    var request by remember(query) { mutableStateOf(YandexRequest()) }
    var state by remember(query) { mutableStateOf(YandexResults(loading = true)) }
    val page = request
    LaunchedEffect(query, page) {
        if (page == YandexRequest()) delay(450)
        try {
            val result = YandexMusic.searchTracks(query, page.page)
            state = YandexResults(
                tracks = (state.tracks + result.tracks).distinctBy { it.id },
                nextPage = if (result.tracks.isEmpty()) null else result.page + 1,
                loading = false
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            state = state.copy(
                loading = false,
                error = failure.message ?: "Поиск Яндекс Музыки недоступен"
            )
        }
    }
    return state to {
        val current = state
        if (!current.loading) {
            val target = if (current.error != null) page.page else current.nextPage
            if (target != null) {
                request = YandexRequest(target, page.attempt + 1)
                state = current.copy(loading = true, error = null)
            }
        }
    }
}

internal fun LazyListScope.yandexRows(
    state: YandexResults,
    load: () -> Unit,
    currentId: String?,
    onPlay: (YandexMusic.Track) -> Unit
) {
    item {
        Text(
            "Яндекс Музыка${if (state.loading && state.tracks.isEmpty()) " · поиск…" else if (state.error == null) " · ${state.tracks.size}" else ""}",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 4.dp)
        )
    }
    items(state.tracks, key = { "yandex-${it.id}" }) { entry ->
        val track = remember(entry) { NativeCatalog.yandex(entry) }
        TrackRow(
            track = track,
            isCurrent = currentId == entry.id,
            menuItems = listOf(MenuAction("Воспроизвести") { onPlay(entry) }),
            onClick = { onPlay(entry) }
        )
    }
    item {
        when {
            state.loading -> Row(Modifier.padding(18.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            state.error != null -> {
                Text(
                    state.error.orEmpty(),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                TextButton(onClick = load) { Text("Повторить") }
            }
            state.nextPage != null -> TextButton(onClick = load) { Text("Загрузить ещё") }
            state.tracks.isEmpty() -> Text(
                "Музыка не найдена",
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
