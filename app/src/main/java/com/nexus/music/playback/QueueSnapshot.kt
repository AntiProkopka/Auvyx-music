package com.nexus.music.playback

import androidx.media3.common.Player
import org.json.JSONArray
import org.json.JSONObject

/** Device-local snapshot. Duplicate queue entries and the active entry index are preserved. */
internal data class QueueSnapshot(
    val ids: List<Long>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeatMode: Int,
    val wasPlaying: Boolean
) {
    init {
        require(ids.isNotEmpty() && ids.all { it > 0 } && index in ids.indices)
        require(positionMs >= 0 && repeatMode in setOf(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ONE, Player.REPEAT_MODE_ALL))
    }

    fun encode(): String = JSONObject()
        .put("ids", JSONArray(ids)).put("index", index).put("position", positionMs)
        .put("shuffle", shuffle).put("repeat", repeatMode).put("playing", wasPlaying).toString()

    fun available(allowedIds: Set<Long>): RestoredQueue? {
        val remaining = ids.mapIndexedNotNull { i, id -> if (id in allowedIds) i to id else null }
        if (remaining.isEmpty()) return null
        val next = remaining.indexOfFirst { it.first >= index }.takeIf { it >= 0 } ?: remaining.lastIndex
        return RestoredQueue(remaining.map { it.second }, next,
            if (remaining[next].first == index) positionMs else 0L)
    }

    companion object {
        fun decode(raw: String?): QueueSnapshot? = runCatching {
            val value = JSONObject(raw ?: return null)
            val ids = value.getJSONArray("ids")
            QueueSnapshot(List(ids.length(), ids::getLong), value.getInt("index"),
                value.getLong("position"), value.getBoolean("shuffle"),
                value.getInt("repeat"), value.getBoolean("playing"))
        }.getOrNull()
    }
}

internal data class RestoredQueue(val ids: List<Long>, val index: Int, val positionMs: Long)
