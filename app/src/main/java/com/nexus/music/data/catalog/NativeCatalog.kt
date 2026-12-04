package com.nexus.music.data.catalog

import androidx.media3.common.MediaItem
import androidx.room.withTransaction
import com.nexus.music.data.db.NexusDatabase
import com.nexus.music.data.db.TrackEntity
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
        sourceUrl = "https://www.youtube.com/watch?v=${entry.videoId}"
    )

    suspend fun persistYouTube(db: NexusDatabase, entry: YouTubeVideo): TrackEntity = db.withTransaction {
        val dao = db.trackDao()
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
        saved.copy(
            uri = candidate.uri,
            durationMs = candidate.durationMs,
            artworkUri = if (artworkChanged) artwork else saved.artworkUri
        )
    }

    suspend fun findYouTubeLyrics(
        entry: YouTubeVideo,
        find: suspend (String, String, Long) -> String? = LyricsRepository::find
    ): String? = find(entry.title, entry.channelTitle, entry.durationMs)

    suspend fun resolve(
        item: MediaItem,
        youtubeResolver: AuthorizedYouTubeStreamResolver = AuthorizedYouTubeStreamResolver { null }
    ): MediaItem {
        val uri = item.localConfiguration?.uri
        if (uri?.scheme == "auvyx-spotify") {
            throw IOException("Этот трек из старой очереди. Открой его через вкладку Spotify.")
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
