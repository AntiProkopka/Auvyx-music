package com.nexus.music.data.spotify

import com.nexus.music.data.catalog.YouTubeMusicCatalog
import com.nexus.music.data.db.NexusDatabase
import com.nexus.music.data.db.SpotifyLink

/** What happened when a Spotify recording was looked up in YouTube Music. */
internal sealed interface MatchOutcome {
    data class Matched(val link: SpotifyLink) : MatchOutcome
    data class Choose(val result: MatchResult) : MatchOutcome
    data class Missing(val reason: String) : MatchOutcome
    data class Failed(val reason: String) : MatchOutcome
}

/**
 * Resolves a Spotify recording to the YouTube Music video that will actually play.
 *
 * A confirmed correspondence is cached, so the second play of the same song costs no search.
 * A manual choice is never overwritten by a later automatic run.
 */
internal object SpotifySource {

    suspend fun resolve(
        db: NexusDatabase,
        track: SpotifyCatalog.Track,
        refresh: Boolean = false
    ): MatchOutcome {
        val stored = db.spotifyLinks().get(track.id)
        if (stored != null && !refresh) return MatchOutcome.Matched(stored)

        val query = listOf(track.title, track.artists.firstOrNull().orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")

        val videos = try {
            YouTubeMusicCatalog.searchVideos(query).videos
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            return MatchOutcome.Failed(failure.message ?: "Не удалось найти запись в YouTube Music")
        }

        val candidates = videos.map {
            MatchCandidate(it.videoId, it.title, it.channelTitle, it.durationMs, it.artwork)
        }
        val result = SpotifyMatcher.match(track, candidates)

        return when (result.confidence) {
            MatchConfidence.CONFIRMED -> {
                val best = requireNotNull(result.best)
                val link = link(track, best, manual = false)
                db.spotifyLinks().put(link)
                MatchOutcome.Matched(link)
            }
            MatchConfidence.AMBIGUOUS -> MatchOutcome.Choose(result)
            MatchConfidence.NONE -> MatchOutcome.Missing(result.reason)
        }
    }

    /** Stores a match the user picked by hand; it wins over any later automatic result. */
    suspend fun confirm(
        db: NexusDatabase,
        track: SpotifyCatalog.Track,
        candidate: MatchCandidate
    ): SpotifyLink {
        val link = link(track, candidate, manual = true)
        db.spotifyLinks().put(link)
        return link
    }

    private fun link(track: SpotifyCatalog.Track, candidate: MatchCandidate, manual: Boolean) =
        SpotifyLink(
            spotifyId = track.id,
            youtubeVideoId = candidate.videoId,
            title = track.title,
            artist = track.artistLine,
            album = track.album,
            durationMs = track.durationMs,
            artworkUri = track.coverUrl,
            confirmedAt = System.currentTimeMillis(),
            manual = manual
        )
}
