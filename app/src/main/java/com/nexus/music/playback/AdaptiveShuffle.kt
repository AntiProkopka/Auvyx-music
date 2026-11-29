package com.nexus.music.playback

import kotlin.random.Random
import java.util.PriorityQueue

internal enum class ShuffleBias { Balanced, Rare, Familiar }

internal data class ShufflePreferences(
    val adaptive: Boolean = false,
    val bias: ShuffleBias = ShuffleBias.Balanced,
    val diverseArtists: Boolean = true,
    val avoidRecent: Boolean = true
) {
    fun encode() = "$adaptive|${bias.name}|$diverseArtists|$avoidRecent"
    companion object {
        fun decode(raw: String?): ShufflePreferences = runCatching {
            val parts = requireNotNull(raw).split('|')
            require(parts.size == 4)
            ShufflePreferences(parts[0].toBooleanStrict(), ShuffleBias.valueOf(parts[1]),
                parts[2].toBooleanStrict(), parts[3].toBooleanStrict())
        }.getOrDefault(ShufflePreferences())
    }
}

internal data class ShuffleCandidate(val index: Int, val artist: String, val starts: Long, val lastPlayed: Long)

/** Each queue occurrence remains distinct; recent tracks are deferred, never removed. */
internal fun adaptiveOrder(
    tracks: List<ShuffleCandidate>,
    currentIndex: Int,
    options: ShufflePreferences,
    now: Long,
    seed: Long
): IntArray {
    if (tracks.isEmpty()) return intArrayOf()
    val first = tracks.firstOrNull { it.index == currentIndex }
    val rng = Random(seed)
    val ranked = tracks.filter { it.index != first?.index }.map { row ->
        val recent = options.avoidRecent && row.lastPlayed > 0 && row.lastPlayed >= now - 7 * 86_400_000L
        val score = when (options.bias) {
            ShuffleBias.Rare -> row.starts
            ShuffleBias.Familiar -> -row.starts
            ShuffleBias.Balanced -> 0L
        }
        Triple(row, recent, score) to rng.nextLong()
    }.sortedWith(compareBy({ it.first.second }, { it.first.third }, { it.second }))
        .map { it.first.first }
    if (!options.diverseArtists) return (listOfNotNull(first) + ranked).map { it.index }.toIntArray()
    data class Ranked(val rank: Int, val track: ShuffleCandidate)
    data class ArtistQueue(val name: String, val rows: ArrayDeque<Ranked>)
    fun artistKey(track: ShuffleCandidate): String =
        track.artist.trim().lowercase().ifBlank { "#${track.index}" }
    val groups = ranked.mapIndexed { i, row -> Ranked(i, row) }.groupBy { artistKey(it.track) }
    val heap = PriorityQueue<ArtistQueue>(compareBy { it.rows.first().rank })
    groups.forEach { (key, rows) -> heap.add(ArtistQueue(key, ArrayDeque(rows))) }
    val result = mutableListOf<Int>()
    first?.let { result.add(it.index) }
    var previous = first?.let(::artistKey)
    while (heap.isNotEmpty()) {
        val top = heap.remove()
        val chosen = if (top.name == previous && heap.isNotEmpty()) heap.remove().also { heap.add(top) } else top
        val next = chosen.rows.removeFirst().track
        result.add(next.index)
        previous = chosen.name
        if (chosen.rows.isNotEmpty()) heap.add(chosen)
    }
    return result.toIntArray()
}
