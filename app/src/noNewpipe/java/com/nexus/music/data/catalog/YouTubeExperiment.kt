package com.nexus.music.data.catalog

import androidx.media3.common.MediaItem
import java.io.IOException

internal object YouTubeExperiment {
    const val available = false
    fun catalog(): MusicCatalog = error("NewPipe experiment not enabled")
    suspend fun resolve(item: MediaItem): MediaItem = throw IOException("NewPipe experiment not enabled")
}
