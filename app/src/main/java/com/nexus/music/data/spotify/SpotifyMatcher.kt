package com.nexus.music.data.spotify

import java.util.Locale

/** Which rendition of a song a title describes. */
internal enum class TrackVersion {
    ORIGINAL, REMIX, SLOWED, SPEED_UP, LIVE, ACOUSTIC, COVER, INSTRUMENTAL, REMASTERED, RADIO_EDIT, EXTENDED;

    val isDerivative: Boolean get() = this != ORIGINAL && this != REMASTERED
}

internal data class MatchCandidate(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val durationMs: Long,
    val artwork: String?
)

internal enum class MatchConfidence { CONFIRMED, AMBIGUOUS, NONE }

internal data class MatchResult(
    val confidence: MatchConfidence,
    val best: MatchCandidate?,
    val candidates: List<MatchCandidate>,
    val reason: String
)

/**
 * Matches a Spotify recording to a YouTube Music recording.
 *
 * The rule that matters most is that a derivative rendition is never silently substituted for an
 * original: "Numb" must not resolve to "Numb (Slowed + Reverb)", and a live take must not stand in
 * for the studio version. Everything else — title overlap, artist identity, duration — only decides
 * between candidates that already agree on the rendition.
 *
 * No network access here, so the behaviour is fully covered by offline tests.
 */
internal object SpotifyMatcher {

    private const val CONFIRM_THRESHOLD = 70
    private const val AMBIGUOUS_THRESHOLD = 40

    fun classify(title: String): TrackVersion {
        val t = normalize(title)
        fun has(vararg words: String) = words.any { t.contains(it) }
        return when {
            has("slowed", "reverb", "8d audio") -> TrackVersion.SLOWED
            has("sped up", "speed up", "nightcore") -> TrackVersion.SPEED_UP
            has("remix", "bootleg", "vip mix", "flip") -> TrackVersion.REMIX
            has("instrumental", "no vocals", "karaoke") -> TrackVersion.INSTRUMENTAL
            has("cover", "in the style of", "tribute") -> TrackVersion.COVER
            has("acoustic", "unplugged") -> TrackVersion.ACOUSTIC
            has("live", "concert", "session") -> TrackVersion.LIVE
            has("radio edit") -> TrackVersion.RADIO_EDIT
            has("remaster") -> TrackVersion.REMASTERED
            has("1 hour", "10 hours", "loop", "extended") -> TrackVersion.EXTENDED
            else -> TrackVersion.ORIGINAL
        }
    }

    fun match(wanted: SpotifyCatalog.Track, candidates: List<MatchCandidate>): MatchResult {
        if (candidates.isEmpty()) {
            return MatchResult(MatchConfidence.NONE, null, emptyList(), "YouTube Music не нашёл ни одного варианта")
        }
        val wantedVersion = classify(wanted.title)
        val wantedTitle = stripVersionWords(wanted.title)

        val scored = candidates.map { candidate ->
            candidate to score(wanted, wantedTitle, wantedVersion, candidate)
        }.sortedByDescending { it.second.score }

        val best = scored.first()
        val runnerUp = scored.getOrNull(1)
        val reason = best.second.reason

        // Two candidates that are effectively tied mean the choice is genuinely unclear, so the
        // user is asked rather than shown a guess.
        val tied = runnerUp != null && best.second.score - runnerUp.second.score < 8
        val confidence = when {
            best.second.rejected -> MatchConfidence.NONE
            // A confirmed match must agree on the artist: the same title and length from an
            // unrelated channel is a cover or a re-upload, not the recording.
            best.second.score >= CONFIRM_THRESHOLD && !tied && best.second.artistAgrees ->
                MatchConfidence.CONFIRMED
            best.second.score >= AMBIGUOUS_THRESHOLD -> MatchConfidence.AMBIGUOUS
            else -> MatchConfidence.NONE
        }
        return MatchResult(
            confidence = confidence,
            best = best.first.takeIf { confidence != MatchConfidence.NONE },
            candidates = scored.take(5).map { it.first },
            reason = if (tied && confidence == MatchConfidence.AMBIGUOUS) "$reason; несколько равных вариантов" else reason
        )
    }

    private class Score(
        val score: Int,
        val rejected: Boolean,
        val reason: String,
        val artistAgrees: Boolean = true
    )

    private fun score(
        wanted: SpotifyCatalog.Track,
        wantedTitle: String,
        wantedVersion: TrackVersion,
        candidate: MatchCandidate
    ): Score {
        val candidateVersion = classify(candidate.title)
        val candidateTitle = stripVersionWords(candidate.title)

        // A different rendition is not the same recording.
        if (candidateVersion != wantedVersion) {
            if (wantedVersion == TrackVersion.ORIGINAL && candidateVersion.isDerivative) {
                return Score(0, rejected = true, reason = "другой вариант записи: ${candidateVersion.name.lowercase()}")
            }
            if (candidateVersion == TrackVersion.ORIGINAL && wantedVersion.isDerivative) {
                return Score(0, rejected = true, reason = "нужен вариант ${wantedVersion.name.lowercase()}")
            }
        }

        var score = 0
        val notes = mutableListOf<String>()

        // Title overlap on the words that carry meaning.
        val wantedTokens = tokens(wantedTitle)
        val candidateTokens = tokens(candidateTitle).toSet()
        if (wantedTokens.isNotEmpty()) {
            val matched = wantedTokens.count { it in candidateTokens }
            val ratio = matched.toDouble() / wantedTokens.size
            score += (55 * ratio).toInt()
            if (ratio >= 0.999) {
                score += 15
                notes += "название совпадает"
            } else if (ratio < 0.5) {
                return Score(0, rejected = true, reason = "название не совпадает")
            } else {
                notes += "название совпадает частично"
            }
        }

        // Artist identity is the strongest signal available from the catalogue.
        val artist = normalize(wanted.artists.firstOrNull().orEmpty())
        val channel = normalize(candidate.channelTitle)
        var artistAgrees = true
        if (artist.isNotEmpty()) {
            when {
                channel == artist || channel == "$artist - topic" -> {
                    score += 35
                    notes += "исполнитель совпадает"
                }
                channel.contains(artist) || artist.contains(channel.takeIf { it.length >= 3 }.orEmpty()) -> {
                    score += 25
                    notes += "исполнитель близок"
                }
                else -> {
                    artistAgrees = false
                    notes += "исполнитель не совпал"
                }
            }
        }

        // Duration separates the studio cut from extended mixes and snippets.
        if (wanted.durationMs > 0 && candidate.durationMs > 0) {
            val delta = kotlin.math.abs(wanted.durationMs - candidate.durationMs)
            when {
                delta <= 2_000 -> { score += 30; notes += "длительность совпадает" }
                delta <= 6_000 -> { score += 20; notes += "длительность близка" }
                delta <= 15_000 -> { score += 5; notes += "длительность отличается" }
                delta > 45_000 -> return Score(0, rejected = true, reason = "длительность отличается на ${delta / 1000} с")
                else -> notes += "длительность отличается на ${delta / 1000} с"
            }
        }

        return Score(score, rejected = false, reason = notes.joinToString(", "), artistAgrees = artistAgrees)
    }

    /** Removes version words so "(Remastered)" does not count as a different title. */
    private fun stripVersionWords(title: String): String {
        var result = title
        for (word in VERSION_WORDS) {
            result = Regex("\\b$word\\b", RegexOption.IGNORE_CASE).replace(result, " ")
        }
        return result
    }

    private val VERSION_WORDS = listOf(
        "slowed", "reverb", "sped up", "speed up", "nightcore", "remix", "bootleg", "vip mix",
        "flip", "instrumental", "karaoke", "cover", "tribute", "acoustic", "unplugged",
        "live", "concert", "session", "radio edit", "remastered", "remaster", "extended",
        "version", "official", "audio", "video", "lyrics", "hd", "hq"
    )

    private fun tokens(value: String): List<String> =
        normalize(value).split(' ').filter { it.length >= 2 }

    internal fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace('ё', 'е')
        .replace(Regex("[\\p{Punct}«»„“”]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
