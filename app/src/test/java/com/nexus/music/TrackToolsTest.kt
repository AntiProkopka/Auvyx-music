package com.nexus.music

import androidx.room.Room
import com.nexus.music.data.db.*
import com.nexus.music.playback.attenuation
import com.nexus.music.playback.mergedRanges
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class TrackToolsTest {
    @Test fun momentRestrictionIsExclusiveAndReversible() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), NexusDatabase::class.java).build()
        try {
            val id = db.trackDao().insertOrIgnore(TrackEntity(uri = "content://test/moment", title = "Song",
                artist = "Artist", album = "", addedAt = 1, durationMs = 4000))
            val tools = db.trackTools()
            val a = TrackMoment("a", id, 100, 1000, "A")
            val b = TrackMoment("b", id, 1500, 2500, "B")
            val skip = SkipRange(id, 50, 90, "", true)
            tools.putRange(skip)
            tools.restrictToMoment(a)
            tools.restrictToMoment(b)
            assertEquals(listOf(b.copy(restrictPlayback = true)), tools.restrictedMoments().first())
            assertEquals(2, tools.moments(id).first().size)
            tools.clearMomentRestriction(id)
            assertTrue(tools.restrictedMoments().first().isEmpty())
            assertEquals(listOf(skip), tools.ranges(id).first())
        } finally { db.close() }
    }

    @Test fun soundVersionsAreGroupedAndRemovingLinkKeepsAudio() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), NexusDatabase::class.java).build()
        try {
            fun item(n: Int) = TrackEntity(uri = "content://test/version/$n", title = "Song $n",
                artist = "Artist", album = "", addedAt = 1, durationMs = 4000)
            val a = db.trackDao().insertOrIgnore(item(1))
            val b = db.trackDao().insertOrIgnore(item(2))
            val versions = db.soundVersions()
            val linked = SoundVersion("link", a, b, "Remix")
            val lab = SoundVersion("lab", a, a, "Slowed", .8f, .8f)
            versions.save(linked)
            versions.save(lab)
            assertEquals(a, versionRoot(versions.all().first(), b))
            assertEquals(setOf(linked, lab), versionGroup(versions.all().first(), b).toSet())
            versions.delete(linked)
            assertEquals(2, db.trackDao().getAll().size)
            assertEquals(listOf(lab), versions.all().first())
        } finally { db.close() }
    }

    @Test fun personalMetadataDoesNotOverwriteProviderValues() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), NexusDatabase::class.java).build()
        try {
            val dao = db.trackDao()
            val id = dao.insertOrIgnore(TrackEntity(uri = "content://test/meta", title = "Original", artist = "Artist",
                album = "Album", addedAt = 1, durationMs = 4000))
            dao.setPersonalMetadata(id, "Custom", "Alias", null, "content://test/cover")
            val original = dao.observeTrack(id).first()!!
            assertEquals("Original", original.title)
            assertEquals("Custom", original.displayMetadata().title)
            assertEquals("Alias", original.displayMetadata().artist)
            assertEquals("Album", original.displayMetadata().album)
            dao.setPersonalMetadata(id, null, null, null, null)
            assertEquals("Original", dao.observeTrack(id).first()!!.displayMetadata().title)
        } finally { db.close() }
    }

    @Test fun favoriteMomentHasIndependentIdentityAndNeverDeletesOriginal() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), NexusDatabase::class.java).build()
        try {
            val dao = db.trackDao()
            val id = dao.insertOrIgnore(TrackEntity(uri = "content://test/source", title = "Full song",
                artist = "Artist", album = "", addedAt = 1, durationMs = 4000))
            val source = dao.getByIds(listOf(id)).single()
            val moment = TrackMoment("moment-id", id, 1000, 2500, "My moment")
            val virtualId = dao.saveFavoriteMoment(source, moment)
            assertNotEquals(id, virtualId)
            val virtual = dao.observeFavorites().first().single()
            assertEquals(1500L, virtual.durationMs)
            assertEquals(id, virtual.momentSourceId)
            assertEquals(source.uri, virtual.momentAudioUri)
            assertTrue(virtual.hasEnabledSource)
            assertFalse(virtual.copy(momentStartMs = -1).hasEnabledSource)
            assertFalse(virtual.copy(durationMs = 0).hasEnabledSource)
            assertEquals(virtualId, dao.saveFavoriteMoment(source, moment))
            dao.deleteByIds(listOf(virtualId))
            assertEquals(listOf(id), dao.getAll().map { it.id })
        } finally { db.close() }
    }

    @Test fun artistLinksConnectAndDisconnectWithoutGuessingNames() {
        val a = localArtistKey("Artist")!!
        val b = cloudArtistKey(12)!!
        val c = cloudArtistKey(13)!!
        val links = listOf(artistLink(a,b), artistLink(b,c))
        assertEquals(setOf(a,b,c), linkedArtists(a, links))
        assertEquals(setOf(a,b), linkedArtists(a, links.take(1)))
        assertEquals(setOf(c), linkedArtists(c, links.take(1)))
    }

    @Test fun discoveryClipsStayInsideActualDuration() {
        assertEquals(0L to 5000L, com.nexus.music.playback.discoveryRange(5000L))
        assertEquals(10000L to 22000L, com.nexus.music.playback.discoveryRange(30000L))
        assertEquals(0L to 12000L, com.nexus.music.playback.discoveryRange(12000L))
    }

    @Test fun smartReplaceKeepsOriginalIdFavoriteAndHistory() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), NexusDatabase::class.java).build()
        try {
            val dao = db.trackDao()
            val original = dao.insertOrIgnore(TrackEntity(uri = "content://test/missing", title = "Original",
                artist = "Artist", album = "", addedAt = 1, durationMs = 4000, isFavorite = true))
            val replacement = dao.insertOrIgnore(TrackEntity(uri = "content://test/alternative", title = "Alternative",
                artist = "Artist", album = "", addedAt = 1, durationMs = 4000))
            db.historyDao().insert(HistoryEntity(trackId = original, playedAt = 1))
            val list = db.playlistDao().insertPlaylist(PlaylistEntity(name = "Keep", createdAt = 1))
            db.playlistDao().insertLink(PlaylistTrackEntity(playlistId = list, trackId = original, position = 0))
            dao.replaceAudio(original, replacement)
            val row = dao.observeFavorites().first().single()
            assertEquals(original, row.id)
            assertEquals(replacement, row.replacementTrackId)
            assertEquals("content://test/alternative", row.replacementAudioUri)
            assertEquals(original, db.historyDao().observeRecent(5).first().single().id)
            assertEquals(original, db.playlistDao().observeTracks(list).first().single().id)
            dao.deleteByIds(listOf(replacement))
            assertNull(dao.observeFavorites().first().single().replacementTrackId)
        } finally { db.close() }
    }

    @Test fun removingTrackAlsoRemovesItsDerivedMomentFromPersistedQueue() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), NexusDatabase::class.java).build()
        try {
            val dao = db.trackDao()
            fun item(n: Int) = TrackEntity(uri = "content://test/delete/$n", title = "Song $n",
                artist = "Artist", album = "", addedAt = 1, durationMs = 4000)
            val a = dao.insertOrIgnore(item(1))
            val b = dao.insertOrIgnore(item(2))
            val derived = dao.saveFavoriteMoment(dao.getByIds(listOf(a)).single(), TrackMoment("derived", a, 100, 1000, "Clip"))
            db.queueDao().replace(listOf(QueueEntity(0, a), QueueEntity(1, derived), QueueEntity(2, b)))
            dao.deleteByIds(listOf(a))
            assertEquals(listOf(b), db.queueDao().getAll().map { it.trackId })
            assertEquals(listOf(b), dao.getAll().map { it.id })
        } finally { db.close() }
    }

    @Test fun overlappingRangesAreMergedAndCannotConsumeTheWholeTrack() {
        fun range(start: Long, end: Long) = SkipRange(1, start, end, "", true)
        assertEquals(listOf(0L until 1_900), mergedRanges(listOf(range(200, 1_200), range(0, 500),
            range(1_200, 1_900), range(1_910, 3_000).copy(enabled = false)), 2_000))
        assertTrue(mergedRanges(listOf(range(0, 1_000), range(1_000, 2_000)), 2_000).isEmpty())
        assertTrue(mergedRanges(listOf(range(0, 4_000)), 2_000).isEmpty())
    }

    @Test fun finiteRepeatUsesBaseModeForFinalPassAndRestoresEncodedEntry() {
        val repeat = com.nexus.music.playback.FiniteRepeat(listOf("7", "7", "8"), 1, 3, 3,
            androidx.media3.common.Player.REPEAT_MODE_OFF)
        val next = repeat.afterRepeat()!!
        assertEquals(2, next.iteration)
        assertEquals(next, com.nexus.music.playback.FiniteRepeat.decode(next.encode()))
        val last = next.afterRepeat()!!
        assertEquals(3, last.iteration)
        assertEquals(1, last.index)
        assertEquals(androidx.media3.common.Player.REPEAT_MODE_OFF, last.playerMode)
        assertNull(last.afterRepeat())
        val single = last.copy(queue = listOf("7"), index = 0, restoreMode = androidx.media3.common.Player.REPEAT_MODE_ALL)
        assertEquals(androidx.media3.common.Player.REPEAT_MODE_OFF, single.playerMode)
    }

    @Test fun gainsAttenuateWithoutExceedingUnity() {
        assertEquals(.630957f, attenuation(-4f), .0001f)
        assertEquals(1f, attenuation(0f))
        assertEquals(1f, attenuation(6f))
        assertEquals(1f, attenuation(Float.NaN))
    }

    @Test fun tagsLinksAndEditedRangesUseStableTrackIdentity() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), NexusDatabase::class.java).build()
        try {
            val tracks = db.trackDao()
            fun track(uri: String) = TrackEntity(uri = uri, title = "Same title", artist = "Artist", album = "", addedAt = 1, durationMs = 2_000)
            val a = tracks.insertOrIgnore(track("content://test/a"))
            val b = tracks.insertOrIgnore(track("content://test/b"))
            val tools = db.trackTools()
            assertNotEquals(a, b)
            tools.assignTag(a, "  Ночной   микс  ")
            tools.assignTag(a, "НОЧНОЙ микс")
            tools.assignTag(b, "Ночной микс")
            tools.assignTag(b, "Фонк")
            val night = tools.findTag("ночной микс")!!
            val phonk = tools.findTag("фонк")!!
            assertEquals("Ночной микс", night.name)
            assertEquals(setOf(b), taggedTrackIds(tools.tags().first(), setOf(night.id, phonk.id), true))
            assertEquals(setOf(a, b), taggedTrackIds(tools.tags().first(), setOf(night.id, phonk.id), false))
            tools.selectTag(a, phonk.id, true)
            tools.selectTag(a, phonk.id, true)
            assertEquals(setOf(night.id, phonk.id), tools.tags(a).first().map { it.id }.toSet())
            tools.selectTag(a, phonk.id, false)
            assertEquals(listOf(night.id), tools.tags(a).first().map { it.id })
            assertEquals(2, tools.catalog().first().size)
            tools.renameTag(night, "Ночь")
            assertEquals(night.id, tools.findTag("ночь")!!.id)
            tools.deleteTag(TrackTag(a, night.id))
            assertEquals(night.id, tools.findTag("ночь")!!.id)
            val link = TrackLink(a, b, "Атмосфера", 1)
            tools.putLink(link)
            assertEquals(a, tools.links(b).first().single().other(b))
            assertEquals(b, tools.links(a).first().single().other(a))
            tools.deleteLink(link)
            assertTrue(tools.links(a).first().isEmpty())
            val range = SkipRange(a, 10, 500, "Вступление", true)
            tools.putRange(range)
            tools.replaceRange(range, range.copy(startMs = 200))
            assertEquals(200L, tools.activeRanges(a).first().single().startMs)
            tools.disableSkip(SkipDisabled(a))
            assertTrue(tools.allActiveRanges().first().isEmpty())
            tools.enableSkip(SkipDisabled(a))
            assertEquals(1, tools.allActiveRanges().first().size)
        } finally {
            db.close()
        }
    }
    @Test fun forgottenTracksRespectFrequencyAndMostRecentStart() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), NexusDatabase::class.java).build()
        try {
            fun item(n: Int) = TrackEntity(uri = "content://test/$n", title = "Song $n", artist = "Artist",
                album = "", durationMs = 1000, addedAt = 1)
            val forgotten = db.trackDao().insertOrIgnore(item(1))
            val recent = db.trackDao().insertOrIgnore(item(2))
            val rare = db.trackDao().insertOrIgnore(item(3))
            val now = java.time.Instant.parse("2026-11-28T08:00:00Z").toEpochMilli()
            val cutoff = now - REDISCOVER_DAYS * DAY_MILLIS
            assertTrue(db.historyDao().forgotten(cutoff, REDISCOVER_MIN_STARTS).first().isEmpty())
            (0L..2L).forEach { offset ->
                val time = cutoff - offset * DAY_MILLIS
                db.historyDao().insert(HistoryEntity(trackId = forgotten, playedAt = time))
                db.historyDao().insert(HistoryEntity(trackId = recent, playedAt = time))
            }
            db.historyDao().insert(HistoryEntity(trackId = recent, playedAt = cutoff + 1))
            db.historyDao().insert(HistoryEntity(trackId = rare, playedAt = cutoff - DAY_MILLIS))
            val rows = db.historyDao().forgotten(cutoff, REDISCOVER_MIN_STARTS).first()
            assertEquals(forgotten, rows.single().track.id)
            assertEquals(3L, rows.single().starts)
            assertEquals(cutoff, rows.single().lastPlayed)
            db.historyDao().insert(HistoryEntity(trackId = forgotten, playedAt = now))
            assertTrue(db.historyDao().forgotten(cutoff, REDISCOVER_MIN_STARTS).first().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test fun collectionCombinesTagAndFavoriteAndRejectsUnknownRules() {
        val id = "sample"
        fun item(n: Long, favorite: Boolean) = TrackEntity(id = n, uri = "content://test/$n",
            title = "Song $n", artist = "Artist", album = "", addedAt = 1, durationMs = 1000, isFavorite = favorite)
        val tag = java.util.UUID.randomUUID().toString()
        val list = SmartCollection(id, "Подборка", true, 50)
        val rules = listOf(CollectionCondition(id, 0, "FAVORITE", ""), CollectionCondition(id, 1, "TAG", tag))
        val tracks = listOf(item(1, true), item(2, true), item(3, false))
        val links = listOf(TrackTag(1, tag), TrackTag(3, tag))
        fun matching(collection: SmartCollection, conditions: List<CollectionCondition>, tags: List<TrackTag>) =
            collectionTracks(collection, conditions, tracks, tags, emptySet(), emptyMap(), 100).map { it.id }
        assertEquals(listOf(1L), matching(list, rules, links))
        assertEquals(listOf(1L, 2L, 3L), matching(list.copy(matchAll = false), rules, links))
        assertTrue(matching(list, rules, emptyList()).isEmpty())
        assertTrue(matching(list, listOf(rules[0].copy(kind = "unknown")), links).isEmpty())
    }

}
