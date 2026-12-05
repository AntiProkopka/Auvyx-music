package com.nexus.music.data.catalog

import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.room.withTransaction
import com.nexus.music.data.db.NexusDatabase
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.data.db.isYandexTrackId
import com.nexus.music.data.yandex.YandexMusic
import com.nexus.music.data.yandex.YandexStreamResolver
import com.nexus.music.playback.LyricsRepository
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException

internal const val YOUTUBE_PLAYBACK_UNAVAILABLE = "Воспроизведение YouTube недоступно"

internal enum class YouTubeStreamKind { Full, Preview }

internal data class YouTubeStream(
    val url: String,
    val kind: YouTubeStreamKind,
    /** Container hint (audio/mp4, audio/webm) so ExoPlayer picks the right extractor. */
    val mimeType: String? = null
)

/** Implementations may return only streams covered by the provider's playback authorization. */
internal fun interface AuthorizedYouTubeStreamResolver {
    suspend fun resolve(videoId: String): YouTubeStream?
}

internal object NativeCatalog {
    /**
     * Every credited artist is kept, not just the first one, so the player can offer a link per
     * name and same-named artists of different providers never collide.
     */
    internal fun artistIds(artists: List<Pair<String, String>>): String? {
        if (artists.isEmpty()) return null
        val array = org.json.JSONArray()
        artists.forEach { (id, name) ->
            if (id.isNotBlank() && name.isNotBlank()) {
                array.put(org.json.JSONObject().put("id", id).put("name", name))
            }
        }
        return array.takeIf { it.length() > 0 }?.toString()
    }

    fun youtube(entry: YouTubeVideo): TrackEntity = TrackEntity(
        uri = "auvyx-yt://track/${entry.videoId}",
        title = entry.title,
        artist = entry.channelTitle,
        album = "",
        durationMs = entry.durationMs,
        addedAt = System.currentTimeMillis(),
        artworkUri = entry.artwork,
        source = "youtube",
        sourceId = entry.videoId,
        sourceUrl = "https://www.youtube.com/watch?v=${entry.videoId}",
        artistId = entry.channelId,
        artistIds = entry.channelId?.let { artistIds(listOf(it to entry.channelTitle)) }
    )

    fun yandex(entry: YandexMusic.Track): TrackEntity = TrackEntity(
        uri = "auvyx-ya://track/${entry.id}",
        title = entry.title,
        artist = entry.artistLine,
        // The catalogue reports a real album; an empty one stays empty.
        album = entry.album?.title.orEmpty(),
        durationMs = entry.durationMs,
        addedAt = System.currentTimeMillis(),
        artworkUri = YandexMusic.coverUrl(entry.coverUri),
        source = "yandex",
        sourceId = entry.id,
        sourceUrl = "https://music.yandex.ru/track/${entry.id}",
        artistId = entry.artists.firstOrNull()?.id?.toString(),
        artistIds = artistIds(entry.artists.map { it.id.toString() to it.name }),
        albumId = entry.album?.id?.takeIf { it > 0 }?.toString()
    )

    suspend fun persistYouTube(db: NexusDatabase, entry: YouTubeVideo): TrackEntity = db.withTransaction {        val dao = db.trackDao()
        val candidate = youtube(entry)
        dao.insertOrIgnore(candidate)
        val saved = requireNotNull(dao.getBySourceId("youtube", entry.videoId))
        if (saved.durationMs != candidate.durationMs || saved.uri != candidate.uri) {
            dao.updateCatalogAudio(saved.id, candidate.uri, candidate.durationMs)
        }
        // Refresh artwork too: an entry saved before the high-resolution thumbnails existed must
        // pick up the sharper image instead of keeping the old 120 px one forever.
        val artwork = candidate.artworkUri
        val artworkChanged = artwork != null && artwork != saved.artworkUri
        if (artworkChanged) dao.updateCatalogArtwork(saved.id, artwork)
        // A row saved before the channel was recorded must still reach the artist page.
        val identityChanged = saved.artistId != candidate.artistId || saved.artistIds != candidate.artistIds
        if (identityChanged) {
            dao.updateCatalogIdentity(saved.id, candidate.artistId, candidate.artistIds, saved.albumId)
        }
        saved.copy(
            uri = candidate.uri,
            durationMs = candidate.durationMs,
            artworkUri = if (artworkChanged) artwork else saved.artworkUri,
            artistId = if (identityChanged) candidate.artistId else saved.artistId,
            artistIds = if (identityChanged) candidate.artistIds else saved.artistIds
        )
    }

    suspend fun findYouTubeLyrics(
        entry: YouTubeVideo,
        find: suspend (String, String, Long) -> String? = LyricsRepository::find
    ): String? = find(entry.title, entry.channelTitle, entry.durationMs)

    suspend fun resolve(
        item: MediaItem,
        // The Yandex resolver comes first so the trailing-lambda form keeps meaning "YouTube
        // resolver", which is how every existing call site and test is written.
        yandexResolver: YandexStreamResolver = YandexStreamResolver {
            throw IOException("Воспроизведение Яндекс Музыки недоступно")
        },
        youtubeResolver: AuthorizedYouTubeStreamResolver = AuthorizedYouTubeStreamResolver { null }
    ): MediaItem {
        val uri = item.localConfiguration?.uri
        if (uri?.scheme == "auvyx-spotify") {
            throw IOException("Этот трек из старой очереди. Открой его через вкладку Spotify.")
        }
        if (uri?.scheme == "auvyx-ya") {
            val trackId = uri.pathSegments?.singleOrNull()?.takeIf { isYandexTrackId(it) }
                ?: throw IOException("Некорректный идентификатор трека Яндекс Музыки")
            val url = yandexResolver.resolve(trackId)
            val destination = try {
                URI(url)
            } catch (_: URISyntaxException) {
                throw IOException("Некорректный адрес аудиопотока Яндекс Музыки")
            }
            if (destination.scheme != "https" || destination.host == null || destination.userInfo != null) {
                throw IOException("Некорректный адрес аудиопотока Яндекс Музыки")
            }
            return item.buildUpon().setUri(url).setMimeType(MimeTypes.AUDIO_MPEG).build()
        }
        val videoId = uri?.pathSegments?.singleOrNull()
        if (uri?.scheme != "auvyx-yt" || uri.encodedAuthority != "track" ||
            videoId == null || !isYouTubeVideoId(videoId)) {
            throw IOException("Некорректный идентификатор видео YouTube")
        }
        val stream = youtubeResolver.resolve(videoId) ?: throw IOException(YOUTUBE_PLAYBACK_UNAVAILABLE)
        if (stream.kind != YouTubeStreamKind.Full) throw IOException("Для YouTube требуется полный аудиопоток")
        val destination = try {
            URI(stream.url)
        } catch (_: URISyntaxException) {
            throw IOException("Некорректный адрес аудиопотока YouTube")
        }
        if (destination.scheme != "https" || destination.host == null || destination.userInfo != null) {
            throw IOException("Некорректный адрес аудиопотока YouTube")
        }
        return item.buildUpon()
            .setUri(stream.url)
            .apply { stream.mimeType?.let { setMimeType(it) } }
            .build()
    }
}
