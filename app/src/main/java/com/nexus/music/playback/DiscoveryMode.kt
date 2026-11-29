package com.nexus.music.playback

import com.nexus.music.data.db.TrackEntity
import com.nexus.music.data.soundcloud.SoundCloudTrack

internal data class DiscoveryCandidate(val saved: TrackEntity? = null, val online: SoundCloudTrack? = null) {
    val title get() = saved?.title ?: online?.title.orEmpty()
    val artist get() = saved?.artist ?: online?.artist.orEmpty()
    val duration get() = saved?.durationMs ?: online?.durationMs ?: 0L
}

internal fun discoveryRange(duration: Long): Pair<Long, Long> {
    require(duration > 0)
    val length = minOf(12_000L, duration)
    val start = minOf(duration / 3, duration - length)
    return start to start + length
}
