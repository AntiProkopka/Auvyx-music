package com.nexus.music.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel
import com.nexus.music.R
import com.nexus.music.data.catalog.NativeCatalog
import com.nexus.music.data.catalog.YouTubeMusicBrowse
import com.nexus.music.data.catalog.YouTubeVideo
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.data.yandex.YandexMusic
import com.nexus.music.ui.LocalBottomBarPadding
import com.nexus.music.ui.components.AddToPlaylistDialog
import com.nexus.music.ui.components.MenuAction
import com.nexus.music.ui.components.RemoteArtworkImage
import com.nexus.music.ui.components.TrackRow
import com.nexus.music.ui.components.formatTime
import com.nexus.music.ui.theme.HaloArtwork
import com.nexus.music.ui.theme.isGlass
import kotlinx.coroutines.CancellationException

/** One row of a catalogue page, independent of the provider that produced it. */
private data class CatalogRow(
    val key: String,
    val display: TrackEntity,
    val durationMs: Long,
    val artwork: String?,
    val subtitle: String,
    val isCurrent: Boolean,
    val favorite: Boolean,
    val play: () -> Unit,
    val playNext: () -> Unit,
    val enqueue: () -> Unit,
    val toggleFavorite: () -> Unit,
    val addToPlaylist: () -> Unit,
    val openArtist: (() -> Unit)?
)

@Composable
internal fun CatalogArtistPage(
    vm: AppViewModel,
    target: AppViewModel.ArtistTarget,
    onOpenPlayer: () -> Unit
) {
    when {
        target.yandexId != null -> YandexArtistPage(vm, target.yandexId, target.name, onOpenPlayer)
        target.youtubeId != null -> YouTubeArtistPage(vm, target.youtubeId, target.name, onOpenPlayer)
    }
}

// ----------------------------------------------------------------- Yandex

@Composable
private fun YandexArtistPage(
    vm: AppViewModel,
    artistId: Long,
    fallbackName: String,
    onOpenPlayer: () -> Unit
) {
    var info by remember(artistId) { mutableStateOf<YandexMusic.ArtistPage?>(null) }
    var catalog by remember(artistId) { mutableStateOf(emptyList<YandexMusic.Track>()) }
    var total by remember(artistId) { mutableIntStateOf(0) }
    var requestPage by remember(artistId) { mutableIntStateOf(0) }
    var loadedPages by remember(artistId) { mutableIntStateOf(0) }
    var endReached by remember(artistId) { mutableStateOf(false) }
    var loading by remember(artistId) { mutableStateOf(true) }
    var loadingPage by remember(artistId) { mutableStateOf(false) }
    var error by remember(artistId) { mutableStateOf<String?>(null) }
    var attempt by remember(artistId) { mutableIntStateOf(0) }
    var discography by remember(artistId) { mutableStateOf(emptyList<YandexMusic.Album>()) }
    var playlistTrack by remember { mutableStateOf<TrackEntity?>(null) }

    LaunchedEffect(artistId, attempt) {
        error = null
        loading = true
        try {
            val page = YandexMusic.artistPage(artistId)
            info = page
            discography = page.albums
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.localizedMessage ?: "Профиль недоступен"
        } finally {
            loading = false
        }
    }
    LaunchedEffect(artistId, requestPage, attempt) {
        if (error != null) return@LaunchedEffect
        loadingPage = true
        try {
            val page = YandexMusic.artistTracks(artistId, requestPage)
            catalog = if (requestPage == 0) page.tracks
            else (catalog + page.tracks).distinctBy { it.id }
            total = maxOf(total, page.total)
            loadedPages = requestPage + 1
            if (page.tracks.isEmpty()) endReached = true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            endReached = true
        } finally {
            loadingPage = false
        }
    }

    val playback by vm.player.state.collectAsStateWithLifecycle()
    val known by vm.knownTracks.collectAsStateWithLifecycle()
    val saved = remember(known) { known.filter { it.source == "yandex" }.associateBy { it.sourceId } }
    val name = info?.artist?.name ?: fallbackName
    val currentId = known.firstOrNull { it.id.toString() == playback.mediaId }?.sourceId
    val active = currentId != null && (info?.popular?.any { it.id == currentId } == true || catalog.any { it.id == currentId })

    fun rowsOf(tracks: List<YandexMusic.Track>): List<CatalogRow> = tracks.map { track ->
        val display = NativeCatalog.yandex(track)
        val entry = saved[track.id]
        CatalogRow(
            key = "ya-${track.id}",
            display = display,
            durationMs = track.durationMs,
            artwork = display.artworkUri,
            subtitle = listOfNotNull(track.album?.title, formatTime(track.durationMs))
                .filter { it.isNotBlank() }.joinToString(" · "),
            isCurrent = currentId == track.id,
            favorite = entry?.isFavorite == true,
            play = {
                val list = catalog.ifEmpty { tracks }
                vm.playYandex(list, list.indexOfFirst { it.id == track.id }.coerceAtLeast(0))
                onOpenPlayer()
            },
            playNext = { vm.playNextYandex(track) },
            enqueue = { vm.enqueueYandex(track) },
            toggleFavorite = { vm.toggleYandexFavorite(track) },
            addToPlaylist = { vm.prepareYandex(track) { playlistTrack = it } },
            openArtist = track.artists.firstOrNull()?.let { first ->
                { vm.openYandexArtist(first.id, first.name) }
            }
        )
    }

    val popular = rowsOf(info?.popular.orEmpty().take(10))
    val all = rowsOf(catalog)

    CatalogArtistLayout(
        name = name,
        artwork = YandexMusic.coverUrl(info?.coverUri),
        sourceLabel = "Исполнитель · Яндекс Музыка",
        description = null,
        genres = info?.genres.orEmpty(),
        links = info?.links.orEmpty().map { it.title to it.url },
        albums = discography.map { album ->
            CoverItem(album.id.toString(), album.title, album.year?.toString(), YandexMusic.coverUrl(album.coverUri)) {
                vm.openAlbum(AppViewModel.AlbumTarget.yandex(album.id, album.title, album.artistLine))
            }
        },
        popular = popular,
        catalog = all,
        loading = loading,
        loadingPage = loadingPage,
        error = error,
        active = active,
        showPause = active && playback.showPause,
        playable = all.isNotEmpty() || popular.isNotEmpty(),
        onBack = { vm.artistTarget.value = null },
        onRetry = { attempt++ },
        onPlay = {
            val list = catalog.ifEmpty { info?.popular.orEmpty() }
            if (list.isNotEmpty()) { vm.playYandex(list, 0); onOpenPlayer() }
        },
        onShuffle = {
            val list = catalog.ifEmpty { info?.popular.orEmpty() }
            if (list.isNotEmpty()) { vm.playYandex(list.shuffled(), 0); onOpenPlayer() }
        },
        onPause = { vm.player.pause() },
        onLoadMore = { if (!loadingPage && !endReached) requestPage = loadedPages },
        canLoadMore = !endReached && catalog.isNotEmpty()
    )
    playlistTrack?.let { track -> AddToPlaylistDialog(vm, track, onDismiss = { playlistTrack = null }) }
}

// ---------------------------------------------------------------- YouTube

@Composable
private fun YouTubeArtistPage(
    vm: AppViewModel,
    channelId: String,
    fallbackName: String,
    onOpenPlayer: () -> Unit
) {
    var artist by remember(channelId) { mutableStateOf<YouTubeMusicBrowse.Artist?>(null) }
    var loading by remember(channelId) { mutableStateOf(true) }
    var error by remember(channelId) { mutableStateOf<String?>(null) }
    var attempt by remember(channelId) { mutableIntStateOf(0) }
    var playlistTrack by remember { mutableStateOf<TrackEntity?>(null) }

    LaunchedEffect(channelId, attempt) {
        loading = true
        error = null
        try {
            artist = YouTubeMusicBrowse.artist(channelId)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.localizedMessage ?: "Профиль недоступен"
        } finally {
            loading = false
        }
    }

    val playback by vm.player.state.collectAsStateWithLifecycle()
    val known by vm.knownTracks.collectAsStateWithLifecycle()
    val saved = remember(known) { known.filter { it.source == "youtube" }.associateBy { it.sourceId } }
    val name = artist?.name ?: fallbackName
    val currentId = known.firstOrNull { it.id.toString() == playback.mediaId }?.sourceId
    val songs = artist?.songs.orEmpty()
    val active = currentId != null && songs.any { it.videoId == currentId }

    val rows = songs.map { video ->
        val display = NativeCatalog.youtube(video)
        CatalogRow(
            key = "yt-${video.videoId}",
            display = display,
            durationMs = video.durationMs,
            artwork = display.artworkUri,
            subtitle = formatTime(video.durationMs),
            isCurrent = currentId == video.videoId,
            favorite = saved[video.videoId]?.isFavorite == true,
            play = {
                val index = songs.indexOfFirst { it.videoId == video.videoId }.coerceAtLeast(0)
                vm.playYouTube(songs, index)
                onOpenPlayer()
            },
            playNext = { vm.playNextYouTube(video) },
            enqueue = { vm.enqueueYouTube(video) },
            toggleFavorite = { vm.toggleYouTubeFavorite(video) },
            addToPlaylist = { vm.prepareYouTube(video) { playlistTrack = it } },
            openArtist = null
        )
    }

    CatalogArtistLayout(
        name = name,
        artwork = artist?.artwork,
        sourceLabel = "Исполнитель · YouTube Music",
        description = artist?.description,
        genres = emptyList(),
        links = emptyList(),
        albums = artist?.albums.orEmpty().map { album ->
            CoverItem(album.id, album.title, album.year, album.artwork) {
                vm.openAlbum(AppViewModel.AlbumTarget(album.title, name, youtubeId = album.id))
            }
        },
        popular = rows.take(10),
        catalog = rows,
        loading = loading,
        loadingPage = false,
        error = error,
        active = active,
        showPause = active && playback.showPause,
        playable = songs.isNotEmpty(),
        onBack = { vm.artistTarget.value = null },
        onRetry = { attempt++ },
        onPlay = { if (songs.isNotEmpty()) { vm.playYouTube(songs, 0); onOpenPlayer() } },
        onShuffle = { if (songs.isNotEmpty()) { vm.playYouTube(songs.shuffled(), 0); onOpenPlayer() } },
        onPause = { vm.player.pause() },
        onLoadMore = {},
        canLoadMore = false
    )
    playlistTrack?.let { track -> AddToPlaylistDialog(vm, track, onDismiss = { playlistTrack = null }) }
}

// ------------------------------------------------------------- shared body

@Composable
private fun CatalogArtistLayout(
    name: String,
    artwork: String?,
    sourceLabel: String,
    description: String?,
    genres: List<String>,
    links: List<Pair<String, String>>,
    albums: List<CoverItem>,
    popular: List<CatalogRow>,
    catalog: List<CatalogRow>,
    loading: Boolean,
    loadingPage: Boolean,
    error: String?,
    active: Boolean,
    showPause: Boolean,
    playable: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onPause: () -> Unit,
    onLoadMore: () -> Unit,
    canLoadMore: Boolean
) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = LocalBottomBarPadding.current + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { TextButton(onClick = onBack) { Text("← Назад") } }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ArtistAvatar(artwork, name, Modifier.size(216.dp).align(Alignment.CenterHorizontally))
                Text(name, style = MaterialTheme.typography.headlineLarge)
                Text(sourceLabel, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (genres.isNotEmpty()) Text(genres.joinToString(" · "), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 8, overflow = TextOverflow.Ellipsis)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(onClick = onShuffle, enabled = playable,
                        modifier = Modifier.size(48.dp), shape = CircleShape) {
                        Icon(painterResource(R.drawable.glass_shuffle), "Перемешать")
                    }
                    FilledIconButton(
                        onClick = { if (active) onPause() else onPlay() },
                        enabled = active || playable,
                        modifier = Modifier.size(64.dp, 48.dp),
                        shape = CircleShape
                    ) {
                        Icon(painterResource(if (showPause) R.drawable.glass_pause else R.drawable.glass_play),
                            if (showPause) "Пауза" else "Слушать")
                    }
                    Spacer(Modifier.width(4.dp))
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                if (links.isNotEmpty()) {
                    Text(links.joinToString("  ·  ") { it.first }, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onRetry) { Text("Повторить") }
                }
            }
        }
        if (popular.isNotEmpty()) {
            item { Text("Популярные композиции", Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.titleLarge) }
            itemsIndexed(popular, key = { _, row -> row.key }) { _, row ->
                CatalogTrackRow(row)
            }
        }
        if (albums.isNotEmpty()) {
            item { CoverCarousel("Альбомы и синглы", albums, empty = "Нет релизов") }
        }
        item { Text("Каталог композиций", Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.titleLarge) }
        if (catalog.isEmpty() && !loading) {
            item { Text("Нет композиций", Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        itemsIndexed(catalog, key = { _, row -> "cat-${row.key}" }) { _, row ->
            CatalogTrackRow(row)
        }
        item {
            when {
                loadingPage -> Row(Modifier.padding(16.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
                canLoadMore -> TextButton(onClick = onLoadMore) { Text("Загрузить ещё") }
            }
        }
    }
}

@Composable
private fun CatalogTrackRow(row: CatalogRow) {
    val menu = buildList {
        add(MenuAction("Воспроизвести") { row.play() })
        add(MenuAction("Играть следующим") { row.playNext() })
        add(MenuAction("В очередь") { row.enqueue() })
        add(MenuAction(if (row.favorite) "Убрать из избранного" else "В избранное") { row.toggleFavorite() })
        add(MenuAction("В плейлист") { row.addToPlaylist() })
        row.openArtist?.let { open -> add(MenuAction("Перейти к исполнителю", open)) }
    }
    TrackRow(track = row.display, isCurrent = row.isCurrent, menuItems = menu, onClick = row.play)
}

// ------------------------------------------------------------- album pages

@Composable
internal fun YandexAlbumPage(vm: AppViewModel, albumId: Long) {
    var album by remember(albumId) { mutableStateOf<YandexMusic.Album?>(null) }
    var tracks by remember(albumId) { mutableStateOf(emptyList<YandexMusic.Track>()) }
    var loading by remember(albumId) { mutableStateOf(true) }
    var error by remember(albumId) { mutableStateOf<String?>(null) }
    var attempt by remember(albumId) { mutableIntStateOf(0) }
    var playlistTrack by remember { mutableStateOf<TrackEntity?>(null) }

    LaunchedEffect(albumId, attempt) {
        loading = true
        error = null
        try {
            val (loaded, list) = YandexMusic.albumWithTracks(albumId)
            album = loaded
            tracks = list
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.localizedMessage ?: "Альбом недоступен"
        } finally {
            loading = false
        }
    }

    val playback by vm.player.state.collectAsStateWithLifecycle()
    val known by vm.knownTracks.collectAsStateWithLifecycle()
    val saved = remember(known) { known.filter { it.source == "yandex" }.associateBy { it.sourceId } }
    val currentId = known.firstOrNull { it.id.toString() == playback.mediaId }?.sourceId
    val artist = album?.artists?.firstOrNull()
    val duration = tracks.sumOf { it.durationMs }

    CatalogAlbumLayout(
        title = album?.title ?: "Альбом",
        artist = album?.artistLine.orEmpty(),
        onArtist = artist?.let { first -> { vm.openYandexArtist(first.id, first.name) } },
        artwork = YandexMusic.coverUrl(album?.coverUri),
        details = listOfNotNull(
            album?.year?.toString(),
            album?.trackCount?.takeIf { it > 0 }?.let { "$it трек(ов)" },
            formatTime(duration).takeIf { duration > 0 },
            album?.label
        ),
        loading = loading,
        error = error,
        playable = tracks.isNotEmpty(),
        onBack = { vm.albumTarget.value = null },
        onRetry = { attempt++ },
        onPlay = { if (tracks.isNotEmpty()) vm.playYandex(tracks, 0) },
        onShuffle = { if (tracks.isNotEmpty()) vm.playYandex(tracks.shuffled(), 0) }
    ) {
        itemsIndexed(tracks, key = { _, track -> "ya-album-${track.id}" }) { index, track ->
            val display = NativeCatalog.yandex(track)
            val entry = saved[track.id]
            TrackRow(
                track = display,
                isCurrent = currentId == track.id,
                menuItems = buildList {
                    add(MenuAction("Воспроизвести") { vm.playYandex(tracks, index) })
                    add(MenuAction("Играть следующим") { vm.playNextYandex(track) })
                    add(MenuAction("В очередь") { vm.enqueueYandex(track) })
                    add(MenuAction(if (entry?.isFavorite == true) "Убрать из избранного" else "В избранное") {
                        vm.toggleYandexFavorite(track)
                    })
                    add(MenuAction("В плейлист") { vm.prepareYandex(track) { playlistTrack = it } })
                    track.artists.firstOrNull()?.let { first ->
                        add(MenuAction("Перейти к исполнителю") { vm.openYandexArtist(first.id, first.name) })
                    }
                },
                onClick = { vm.playYandex(tracks, index) }
            )
        }
    }
    playlistTrack?.let { track -> AddToPlaylistDialog(vm, track, onDismiss = { playlistTrack = null }) }
}

@Composable
internal fun YouTubeAlbumPage(vm: AppViewModel, albumId: String) {
    var album by remember(albumId) { mutableStateOf<YouTubeMusicBrowse.Album?>(null) }
    var loading by remember(albumId) { mutableStateOf(true) }
    var error by remember(albumId) { mutableStateOf<String?>(null) }
    var attempt by remember(albumId) { mutableIntStateOf(0) }
    var playlistTrack by remember { mutableStateOf<TrackEntity?>(null) }

    LaunchedEffect(albumId, attempt) {
        loading = true
        error = null
        try {
            album = YouTubeMusicBrowse.album(albumId)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.localizedMessage ?: "Альбом недоступен"
        } finally {
            loading = false
        }
    }

    val playback by vm.player.state.collectAsStateWithLifecycle()
    val known by vm.knownTracks.collectAsStateWithLifecycle()
    val saved = remember(known) { known.filter { it.source == "youtube" }.associateBy { it.sourceId } }
    val currentId = known.firstOrNull { it.id.toString() == playback.mediaId }?.sourceId
    val tracks = album?.tracks.orEmpty()
    val duration = tracks.sumOf { it.durationMs }

    CatalogAlbumLayout(
        title = album?.title ?: "Альбом",
        artist = album?.artist.orEmpty(),
        onArtist = album?.artistId?.let { id -> { vm.openYoutubeArtist(id, album?.artist.orEmpty()) } },
        artwork = album?.artwork,
        details = listOfNotNull(
            album?.year,
            tracks.size.takeIf { it > 0 }?.let { "$it трек(ов)" },
            formatTime(duration).takeIf { duration > 0 }
        ),
        loading = loading,
        error = error,
        playable = tracks.isNotEmpty(),
        onBack = { vm.albumTarget.value = null },
        onRetry = { attempt++ },
        onPlay = { if (tracks.isNotEmpty()) vm.playYouTube(tracks, 0) },
        onShuffle = { if (tracks.isNotEmpty()) vm.playYouTube(tracks.shuffled(), 0) }
    ) {
        itemsIndexed(tracks, key = { _, video -> "yt-album-${video.videoId}" }) { index, video ->
            val display = NativeCatalog.youtube(video)
            val entry = saved[video.videoId]
            TrackRow(
                track = display,
                isCurrent = currentId == video.videoId,
                menuItems = buildList {
                    add(MenuAction("Воспроизвести") { vm.playYouTube(tracks, index) })
                    add(MenuAction("Играть следующим") { vm.playNextYouTube(video) })
                    add(MenuAction("В очередь") { vm.enqueueYouTube(video) })
                    add(MenuAction(if (entry?.isFavorite == true) "Убрать из избранного" else "В избранное") {
                        vm.toggleYouTubeFavorite(video)
                    })
                    add(MenuAction("В плейлист") { vm.prepareYouTube(video) { playlistTrack = it } })
                },
                onClick = { vm.playYouTube(tracks, index) }
            )
        }
    }
    playlistTrack?.let { track -> AddToPlaylistDialog(vm, track, onDismiss = { playlistTrack = null }) }
}

@Composable
private fun CatalogAlbumLayout(
    title: String,
    artist: String,
    onArtist: (() -> Unit)?,
    artwork: String?,
    details: List<String>,
    loading: Boolean,
    error: String?,
    playable: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    tracks: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp,
            bottom = 16.dp + LocalBottomBarPadding.current),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { TextButton(onClick = onBack) { Text("← Назад") } }
        item {
            androidx.compose.material3.Card(
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.then(if (isGlass) Modifier.clip(MaterialTheme.shapes.extraLarge) else Modifier)
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isGlass) {
                        HaloArtwork(artwork, "Обложка $title",
                            Modifier.size(206.dp).align(Alignment.CenterHorizontally))
                    } else {
                        Box(Modifier.size(144.dp).clip(MaterialTheme.shapes.large)) {
                            RemoteArtworkImage(artwork, "Обложка $title", Modifier.fillMaxSize())
                        }
                    }
                    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 3,
                        overflow = TextOverflow.Ellipsis)
                    if (artist.isNotBlank()) {
                        if (onArtist != null) TextButton(onClick = onArtist) { Text(artist, maxLines = 2) }
                        else Text(artist, style = MaterialTheme.typography.titleMedium)
                    }
                    if (details.isNotEmpty()) {
                        Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Button(
                            shapes = ButtonDefaults.shapes(), enabled = playable, onClick = onPlay
                        ) { Text("Воспроизвести") }
                        FilledTonalIconButton(onClick = onShuffle, enabled = playable,
                            modifier = Modifier.size(48.dp), shape = CircleShape) {
                            Icon(painterResource(R.drawable.glass_shuffle), "Перемешать")
                        }
                        if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    if (error != null) {
                        Text(error, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = onRetry) { Text("Повторить") }
                    }
                }
            }
        }
        tracks()
    }
}

@Composable
private fun ArtistAvatar(uri: String?, name: String, modifier: Modifier) {
    com.nexus.music.ui.theme.ArtistAvatarImage(uri, name, modifier)
}
