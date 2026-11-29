package com.nexus.music.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.Locale

@Entity(tableName = "artist_links", primaryKeys = ["firstKey", "secondKey"])
data class ArtistLink(val firstKey: String, val secondKey: String)

internal fun localArtistKey(name: String): String? = name.trim().lowercase(Locale.ROOT)
    .takeIf { it.isNotBlank() }?.let { "local:$it" }

internal fun cloudArtistKey(id: Long?): String? = id?.takeIf { it > 0 }?.let { "soundcloud:$it" }

internal fun TrackEntity.artistKey(): String? = when (source) {
    "local" -> localArtistKey(artist)
    "soundcloud" -> cloudArtistKey(artistId?.toLongOrNull())
    else -> null
}

internal fun artistLink(a: String, b: String): ArtistLink {
    require(a != b && a.length <= 512 && b.length <= 512)
    require(listOf(a,b).all { it.startsWith("local:") && it.length > 6 ||
        it.startsWith("soundcloud:") && it.substringAfter(':').toLongOrNull()?.let { n -> n > 0 } == true })
    return if (a < b) ArtistLink(a,b) else ArtistLink(b,a)
}

internal fun linkedArtists(key: String?, rows: List<ArtistLink>): Set<String> {
    if (key == null) return emptySet()
    val found = mutableSetOf(key)
    do {
        val size = found.size
        rows.forEach { if (it.firstKey in found || it.secondKey in found) {
            found.add(it.firstKey); found.add(it.secondKey)
        } }
    } while (size != found.size)
    return found
}

@Dao
interface ArtistLinksDao {
    @Query("SELECT * FROM artist_links")
    fun all(): Flow<List<ArtistLink>>
    @Upsert suspend fun put(link: ArtistLink)
    @Delete suspend fun delete(link: ArtistLink)
}
