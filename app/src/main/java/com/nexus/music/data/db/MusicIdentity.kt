package com.nexus.music.data.db

import java.time.Instant
import java.time.ZoneId

internal data class IdentityDay(val day: Long, val starts: Long, val listenedMs: Long)
internal data class IdentityStats(
    val starts: Long,
    val listenedMs: Long?,
    val distinctTracks: Int,
    val maxStartsForTrack: Int,
    val hasSoundProfile: Boolean,
    val days: List<IdentityDay>
) {
    val achievements: Int
        get() = listOf(starts > 0, maxStartsForTrack >= 3, hasSoundProfile).count { it }
}

internal fun identityStats(
    trackIds: Set<Long>,
    history: List<HistoryEntity>,
    spans: List<ListeningSpan>,
    profileIds: Set<Long>,
    zone: ZoneId = ZoneId.systemDefault()
): IdentityStats {
    val plays = history.filter { it.trackId in trackIds }
    val measured = spans.filter { it.trackId in trackIds }
    val starts = plays.groupingBy { it.trackId }.eachCount()
    val daysWithStarts = plays.groupingBy {
        Instant.ofEpochMilli(it.playedAt).atZone(zone).toLocalDate().toEpochDay()
    }.eachCount()
    val daysWithTime = measured.groupBy { it.epochDay }.mapValues { (_, rows) -> rows.sumOf { it.listenedMs } }
    val days = (daysWithStarts.keys + daysWithTime.keys).sortedDescending().map { day ->
        IdentityDay(day, daysWithStarts[day]?.toLong() ?: 0L, daysWithTime[day] ?: 0L)
    }
    return IdentityStats(
        starts = plays.size.toLong(),
        listenedMs = measured.takeIf { it.isNotEmpty() }?.sumOf { it.listenedMs },
        distinctTracks = (starts.keys + measured.map { it.trackId }).size,
        maxStartsForTrack = starts.values.maxOrNull() ?: 0,
        hasSoundProfile = trackIds.any { it in profileIds },
        days = days
    )
}
