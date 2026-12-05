package com.nexus.music.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.data.spotify.SpotifyAuth
import com.nexus.music.data.spotify.SpotifyCatalog
import com.nexus.music.ui.components.MenuAction
import com.nexus.music.ui.components.TrackRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal data class SpotifyResults(
    val tracks: List<SpotifyCatalog.Track> = emptyList(),
    val nextOffset: Int? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val signedIn: Boolean = SpotifyAuth.isSignedIn
)

private data class SpotifyRequest(val offset: Int = 0, val attempt: Int = 0)

/** Dynamic search over the Spotify catalogue. Requires the user's own Spotify sign-in. */
@Composable
internal fun rememberSpotifyResults(query: String): Pair<SpotifyResults, () -> Unit> {
    val signedIn = SpotifyAuth.isSignedIn
    var request by remember(query) { mutableStateOf(SpotifyRequest()) }
    var state by remember(query) {
        mutableStateOf(SpotifyResults(loading = signedIn, signedIn = signedIn))
    }
    val page = request
    LaunchedEffect(query, page, signedIn) {
        if (!signedIn) return@LaunchedEffect
        if (page == SpotifyRequest()) delay(450)
        try {
            val result = SpotifyCatalog.searchTracks(SpotifyAuth.token.orEmpty(), query, page.offset)
            state = SpotifyResults(
                tracks = (state.tracks + result.tracks).distinctBy { it.id },
                nextOffset = result.nextOffset,
                loading = false,
                signedIn = true
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            state = state.copy(
                loading = false,
                error = failure.message ?: "Поиск Spotify недоступен",
                signedIn = SpotifyAuth.isSignedIn
            )
        }
    }
    return state to {
        val current = state
        if (!current.loading) {
            val target = if (current.error != null) page.offset else current.nextOffset
            if (target != null) {
                request = SpotifyRequest(target, page.attempt + 1)
                state = current.copy(loading = true, error = null)
            }
        }
    }
}

/** Display-only projection of a Spotify entry: no playable URI until a match is confirmed. */
internal fun SpotifyCatalog.Track.asRow(): TrackEntity = TrackEntity(
    uri = "",
    title = title,
    artist = artistLine,
    album = album,
    durationMs = durationMs,
    addedAt = 0L,
    artworkUri = coverUrl,
    source = "spotify",
    sourceId = id,
    sourceUrl = "https://open.spotify.com/track/$id"
)

internal fun LazyListScope.spotifyRows(
    state: SpotifyResults,
    load: () -> Unit,
    currentSpotifyId: String?,
    onPlay: (SpotifyCatalog.Track) -> Unit
) {
    item {
        Text(
            "Spotify${if (state.loading && state.tracks.isEmpty()) " · поиск…" else if (state.error == null) " · ${state.tracks.size}" else ""}",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 4.dp)
        )
    }
    items(state.tracks, key = { "spotify-${it.id}" }) { entry ->
        TrackRow(
            track = remember(entry) { entry.asRow() },
            isCurrent = currentSpotifyId == entry.id,
            menuItems = listOf(MenuAction("Воспроизвести через YouTube Music") { onPlay(entry) }),
            onClick = { onPlay(entry) }
        )
    }
    item {
        when {
            !state.signedIn -> Text(
                "Войдите в Spotify в настройках, чтобы искать по его каталогу",
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
            state.nextOffset != null -> TextButton(onClick = load) { Text("Загрузить ещё") }
            state.tracks.isEmpty() -> Text(
                "Музыка не найдена",
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/** Asks the user which YouTube Music recording should play for an unclear Spotify match. */
@Composable
internal fun SpotifyChoiceDialog(vm: AppViewModel) {
    val pending by vm.spotifyChoice.collectAsStateWithLifecycle()
    val choice = pending ?: return
    AlertDialog(
        onDismissRequest = vm::dismissSpotifyChoice,
        title = { Text("Выберите запись") },
        text = {
            androidx.compose.foundation.layout.Column(
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)
            ) {
                Text("Для «${choice.track.title}» найдено несколько похожих записей.",
                    style = MaterialTheme.typography.bodySmall)
                choice.result.candidates.forEach { candidate ->
                    TextButton(onClick = { vm.chooseSpotify(candidate) }) {
                        Text("${candidate.title} · ${candidate.channelTitle}")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = vm::dismissSpotifyChoice) { Text("Отмена") } }
    )
}
