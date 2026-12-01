package com.nexus.music.data.catalog

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Catalog identity only. A match never grants access to audio or permission to replace it. */
internal data class CatalogRecording(
    val ref: ProviderTrackRef,
    val title: String,
    val artists: List<String>,
    val durationMs: Long,
    val version: String? = null,
    val isrc: String? = null
)

internal enum class RecordingMatch { NONE, AMBIGUOUS, METADATA, ISRC }
internal data class RecordingCandidate(val recording: CatalogRecording?, val match: RecordingMatch)

internal object TrackMatcher {
    private fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)
        .lowercase(Locale.ROOT).replace(Regex("[\\p{Z}\\s]+"), " ").trim()

    private fun credits(recording: CatalogRecording): Set<String> =
        recording.artists.map(::normalize).filter { it.isNotBlank() }.toSet()

    private fun code(value: String?): String? = value?.trim()?.uppercase(Locale.ROOT)
        ?.replace("-", "")?.takeIf { it.matches(Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")) }

    private fun match(target: CatalogRecording, candidate: CatalogRecording): RecordingMatch {
        if (target.ref.provider == candidate.ref.provider) return RecordingMatch.NONE
        if (target.durationMs <= 0L || candidate.durationMs <= 0L) return RecordingMatch.NONE
        val tolerance = minOf(2000L, maxOf(500L, target.durationMs / 100L))
        if (abs(target.durationMs - candidate.durationMs) > tolerance) return RecordingMatch.NONE
        val title = normalize(target.title)
        if (title.isBlank() || title != normalize(candidate.title)) return RecordingMatch.NONE
        val artists = credits(target)
        if (artists.isEmpty() || artists != credits(candidate)) return RecordingMatch.NONE
        // Preserve edition qualifiers: no removal of remaster, live, slowed or remix tags.
        if (normalize(target.version.orEmpty()) != normalize(candidate.version.orEmpty())) return RecordingMatch.NONE
        val a = code(target.isrc)
        val b = code(candidate.isrc)
        if (a != null && b != null && a != b) return RecordingMatch.NONE
        return if (a != null && a == b) RecordingMatch.ISRC else RecordingMatch.METADATA
    }

    fun select(target: CatalogRecording, candidates: List<CatalogRecording>): RecordingCandidate {
        val matches = candidates.mapNotNull { candidate ->
            val quality = match(target, candidate)
            if (quality == RecordingMatch.NONE) null else candidate to quality
        }
        val best = if (matches.any { it.second == RecordingMatch.ISRC }) RecordingMatch.ISRC else RecordingMatch.METADATA
        // Identical duplicate rows are harmless. Conflicting rows or different IDs remain ambiguous.
        val eligible = matches.filter { it.second == best }.map { it.first }.distinct()
        return when (eligible.size) {
            0 -> RecordingCandidate(null, RecordingMatch.NONE)
            1 -> RecordingCandidate(eligible.single(), best)
            else -> RecordingCandidate(null, RecordingMatch.AMBIGUOUS)
        }
    }
}
