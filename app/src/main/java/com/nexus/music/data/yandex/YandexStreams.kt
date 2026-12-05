package com.nexus.music.data.yandex

import java.io.IOException

/** Turns a Yandex Music track id into a directly playable audio URL. */
internal fun interface YandexStreamResolver {
    /** @throws IOException when the track cannot be played, with a reason fit for the user. */
    suspend fun resolve(trackId: String): String
}

/**
 * Resolver backed by [YandexMusic].
 *
 * A preview rendition means the account is not signed in, which is a real limitation rather than
 * a playback failure, so it is reported as such instead of handing the player a 30-second clip.
 */
internal object YandexStreams : YandexStreamResolver {
    override suspend fun resolve(trackId: String): String {
        val info = YandexMusic.downloadInfo(trackId)
        if (info.preview) {
            throw IOException("Войдите в Яндекс Музыку, чтобы слушать полные треки")
        }
        return info.directUrl
    }
}
