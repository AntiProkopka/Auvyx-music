package com.nexus.music.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.nexus.music.data.db.HistoryEntity
import com.nexus.music.data.db.NexusDatabase
import com.nexus.music.data.db.QueueEntity
import com.nexus.music.data.db.hasPlayableSource
import com.nexus.music.data.catalog.YOUTUBE_PLAYBACK_UNAVAILABLE
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.data.db.displayMetadata
import com.nexus.music.data.settings.SettingsStore
import com.nexus.music.data.soundcloud.SoundCloudTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class QueueItem(val mediaId: String, val title: String, val artist: String)

data class PlayerState(
    val mediaId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artworkUri: String? = null,
    val sourceUri: String? = null,
    val audioProvider: String? = null,
    val isPlaying: Boolean = false,
    val showPause: Boolean = false,
    val canSeek: Boolean = false,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<QueueItem> = emptyList(),
    val currentIndex: Int = 0,
    val speed: Float = 1f,
    val pitch: Float = 1f
)

/** UI bridge to the MediaSessionService player. */
class PlayerController internal constructor(
    private val context: Context,
    private val db: NexusDatabase,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val soundProfiles: SoundProfileResolver,
    private val repeatSession: FiniteRepeatSession,
    private val activeMoment: MutableStateFlow<com.nexus.music.data.db.TrackMoment?>,
    internal val rangePreview: MutableStateFlow<com.nexus.music.data.db.TrackMoment?>
) {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()
    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val errors = _errors
    internal val replacementRequest = MutableStateFlow<Long?>(null)

    private var controller: MediaController? = null
    private var connecting = false
    private var tickerStarted = false
    private var lastLoggedId: String? = null
    private var queue: List<QueueItem> = emptyList()
    private var saveParametersJob: Job? = null
    private var queueWriteRevision = 0L
    private var discovering = false
    private var discoveryModes: Pair<Boolean, Int>? = null
    private var discoveryPreviewStarted = false
    internal val finiteRepeat = repeatSession.state
    internal val temporaryQueue = settings.temporaryQueue.stateIn(scope, SharingStarted.Eagerly, null)
    private val _queueMemoryBusy = MutableStateFlow(false)
    internal val queueMemoryBusy = _queueMemoryBusy.asStateFlow()
    private val queueStorage = Mutex()
    private val pendingActions = mutableListOf<(MediaController) -> Unit>()

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            lastLoggedId = null
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                val previousQueue = queue
                rebuildQueue()
                if (queue != previousQueue) persistQueue()
                savePlaybackPosition()
            }
            refreshState()
            if (events.contains(Player.EVENT_POSITION_DISCONTINUITY)) savePlaybackPosition()
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                if (player.isPlaying) logHistory() else savePlaybackPosition()
            }
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                if (player.isPlaying) logHistory()
                savePlaybackPosition()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && (controller?.mediaItemCount ?: 0) > 0 &&
                temporaryQueue.value != null && !_queueMemoryBusy.value && !discovering) {
                restorePreviousQueue()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e(TAG, "Ошибка воспроизведения", error)
            _errors.tryEmit("Не удалось воспроизвести трек: ${error.cause?.message ?: error.errorCodeName}")
            if (!discovering && rangePreview.value == null) replacementRequest.value = controller?.currentMediaItem?.mediaId?.toLongOrNull()
        }
    }

    fun connect() {
        if (controller != null || connecting) return
        connecting = true
        scope.launch {
            try {
                val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
                val connected = MediaController.Builder(context, token)
                    .setListener(object : MediaController.Listener {
                        override fun onDisconnected(controller: MediaController) {
                            this@PlayerController.controller = null
                            _state.value = PlayerState()
                            _position.value = 0L
                        }
                    })
                    .buildAsync()
                    .await()
                controller = connected
                connected.shuffleModeEnabled = settings.shuffle.first()
                connected.repeatMode = settings.repeatMode.first()
                restoreQueue(connected)
                connected.addListener(listener)
                rebuildQueue()
                FiniteRepeat.decode(settings.finiteRepeat.first())?.let(repeatSession::restore)
                refreshState()
                val waiting = pendingActions.toList()
                pendingActions.clear()
                waiting.forEach { action -> action(connected) }
                startTicker()
            } catch (e: Exception) {
                pendingActions.clear()
                Log.e(TAG, "Не удалось подключиться к PlaybackService", e)
                _errors.tryEmit("Не удалось запустить аудиоплеер. Перезапусти приложение.")
            } finally {
                connecting = false
            }
        }
    }

    private fun withController(action: (MediaController) -> Unit) {
        if (_queueMemoryBusy.value) {
            _errors.tryEmit("Очередь восстанавливается. Повторите действие после восстановления.")
            return
        }
        val current = controller
        if (current != null && !connecting) action(current) else {
            pendingActions += action
            connect()
        }
    }

    /** Snapshot the normal queue before allowing a new temporary one to replace it. */
    internal fun beginTemporaryQueue() = withController { c ->
        if (c.mediaItemCount == 0) return@withController
        val ids = (0 until c.mediaItemCount).mapNotNull { c.getMediaItemAt(it).mediaId.toLongOrNull() }
        if (ids.size != c.mediaItemCount || c.currentMediaItemIndex !in ids.indices) return@withController
        val snapshot = QueueSnapshot(ids, c.currentMediaItemIndex, c.currentPosition.coerceAtLeast(0L),
            c.shuffleModeEnabled, finiteRepeat.value?.restoreMode ?: c.repeatMode,
            c.playWhenReady && c.playbackState != Player.STATE_ENDED)
        _queueMemoryBusy.value = true
        queueWriteRevision++
        // Pause immediately so the captured position does not move while the snapshot is written.
        c.pause()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                queueStorage.withLock {
                    if (!settings.beginTemporaryQueue(snapshot)) {
                        if (snapshot.wasPlaying) c.play()
                        return@withLock
                    }
                    repeatSession.cancel()
                    activeMoment.value = null
                    rangePreview.value = null
                    c.stop()
                    c.clearMediaItems()
                    c.shuffleModeEnabled = false
                    c.repeatMode = Player.REPEAT_MODE_OFF
                    db.queueDao().replace(emptyList())
                    settings.setPlayback(0, 0)
                    settings.setShuffle(false)
                    settings.setRepeatMode(Player.REPEAT_MODE_OFF)
                    rebuildQueue()
                    refreshState()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                Log.w(TAG, "Could not start temporary queue", failure)
                _errors.tryEmit("Не удалось создать временную очередь")
                if (snapshot.wasPlaying && c.mediaItemCount > 0) c.play()
            } finally {
                _queueMemoryBusy.value = false
            }
        }
    }

    internal fun restorePreviousQueue() = withController { c ->
        _queueMemoryBusy.value = true
        queueWriteRevision++
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                queueStorage.withLock {
                    val snapshot = settings.temporaryQueue.first() ?: return@withLock
                    val tracks = snapshot.ids.distinct().chunked(500)
                        .flatMap { db.trackDao().getByIds(it) }.filter { it.hasPlayableSource }.associateBy { it.id }
                    val restored = snapshot.available(tracks.keys)
                    if (restored == null) {
                        _errors.tryEmit("Прежние треки больше недоступны; временная очередь сохранена")
                        return@withLock
                    }
                    val items = restored.ids.map { tracks.getValue(it) }
                    val duration = items[restored.index].durationMs
                    val pos = if (duration > 0L) restored.positionMs.coerceAtMost(duration - 1L) else restored.positionMs
                    c.pause()
                    repeatSession.cancel()
                    activeMoment.value = null
                    rangePreview.value = null
                    lastLoggedId = null
                    c.shuffleModeEnabled = snapshot.shuffle
                    c.repeatMode = snapshot.repeatMode
                    c.setMediaItems(items.map(::toMediaItem), restored.index, pos)
                    c.prepare()
                    db.queueDao().replace(restored.ids.mapIndexed { index, id -> QueueEntity(index, id) })
                    settings.finishTemporaryQueue(restored.index, pos, snapshot.shuffle, snapshot.repeatMode)
                    if (snapshot.wasPlaying) c.play()
                    rebuildQueue()
                    refreshState()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                Log.w(TAG, "Could not restore previous queue", failure)
                _errors.tryEmit("Не удалось восстановить очередь; её сохранённая копия остаётся доступной")
            } finally {
                _queueMemoryBusy.value = false
            }
        }
    }

    internal suspend fun beginDiscovery(): Boolean {
        if (discovering) return true
        if (_queueMemoryBusy.value || settings.temporaryQueue.first() != null) return false
        val current = controller ?: return false
        if (connecting) return false
        discovering = true
        discoveryModes = current.shuffleModeEnabled to current.repeatMode
        discoveryPreviewStarted = false
        queueWriteRevision++
        if (current.mediaItemCount > 0) {
            beginTemporaryQueue()
            val ready = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                queueMemoryBusy.first { !it }
                settings.temporaryQueue.first() != null && current.mediaItemCount == 0
            } == true
            if (!ready) {
                endDiscovery()
                return false
            }
        }
        return true
    }

    internal fun previewDiscovery(track: TrackEntity) = withController { c ->
        if (!discovering || !track.hasPlayableSource || track.durationMs <= 0) return@withController
        discoveryPreviewStarted = true
        c.pause()
        clearPlaybackOverrides()
        c.shuffleModeEnabled = false
        c.repeatMode = Player.REPEAT_MODE_OFF
        val (start, end) = discoveryRange(track.durationMs)
        rangePreview.value = com.nexus.music.data.db.TrackMoment(
            java.util.UUID.randomUUID().toString(), track.id, start, end, "Discovery")
        c.setMediaItems(listOf(toMediaItem(track)), 0, start)
        c.prepare()
        c.play()
    }

    internal suspend fun endDiscovery() {
        if (!discovering) return
        val c = controller
        if (_queueMemoryBusy.value) queueMemoryBusy.first { !it }
        val hadPreview = discoveryPreviewStarted
        val modes = discoveryModes
        discovering = false
        discoveryPreviewStarted = false
        discoveryModes = null
        if (hadPreview) c?.pause()
        rangePreview.value = null
        if (settings.temporaryQueue.first() != null) {
            restorePreviousQueue()
            queueMemoryBusy.first { !it }
        } else if (c != null && hadPreview) {
            c.stop()
            c.clearMediaItems()
            modes?.let { (shuffle, repeat) ->
                c.shuffleModeEnabled = shuffle
                c.repeatMode = repeat
            }
            rebuildQueue()
            refreshState()
            persistQueue()
        }
    }

    // Local playback
    fun playTracks(tracks: List<TrackEntity>, startIndex: Int, shuffle: Boolean = false, repeatMode: Int? = null) =
        playCollection(tracks, startIndex, shuffle, repeatMode, null)

    internal fun playScenario(tracks: List<TrackEntity>, shuffle: Boolean, repeatMode: Int, scene: SoundSettings) =
        playCollection(tracks, 0, shuffle, repeatMode, scene)

    private fun playCollection(tracks: List<TrackEntity>, startIndex: Int, shuffle: Boolean,
        repeatMode: Int?, scene: SoundSettings?) {
        val selected = tracks.getOrNull(startIndex.coerceIn(0, tracks.lastIndex.coerceAtLeast(0))) ?: return
        if (!shuffle && selected.source == "youtube" && !canPlay(selected)) return
        val available = tracks.filter { it.hasPlayableSource }
        if (available.isEmpty()) return
        withController { c ->
            clearPlaybackOverrides()
            soundProfiles.selectScene(scene)
            val index = if (shuffle) available.indices.random() else available.indexOf(selected).coerceAtLeast(0)
            lastLoggedId = null
            c.shuffleModeEnabled = shuffle
            if (repeatMode != null) c.repeatMode = repeatMode
            c.setMediaItems(available.map(::toMediaItem), index, 0L)
            c.prepare()
            c.play()
            scope.launch {
                settings.setShuffle(shuffle)
                if (repeatMode != null) settings.setRepeatMode(repeatMode)
                settings.setPlayback(index, 0L)
            }
        }
    }

    fun playTrack(track: TrackEntity) = playTrackVariant(track, null)

    internal fun playOriginalVersion(track: TrackEntity) = playTrackVariant(track, null, forceOriginal = true)

    internal fun playSoundVersion(track: TrackEntity, speed: Float, pitch: Float) {
        require(speed in .5f..2f && pitch in .5f..2f)
        playTrackVariant(track, SoundOverrides(speed = speed, pitch = pitch))
    }

    private fun playTrackVariant(track: TrackEntity, overrides: SoundOverrides?, forceOriginal: Boolean = false) {
        if (!canPlay(track)) return
        withController { controller ->
            val id = track.id.toString()
            val changingTrack = controller.currentMediaItem?.mediaId != id
            if (changingTrack || overrides != null || forceOriginal) {
                clearPlaybackOverrides()
                if (changingTrack && (0 until controller.mediaItemCount).none { controller.getMediaItemAt(it).mediaId == id }) {
                    soundProfiles.selectScene(null)
                }
                soundProfiles.selectVariant(track.id, overrides)
            }
            val current = controller.currentMediaItemIndex
            if (controller.currentMediaItem?.mediaId != id) {
                val existing = (0 until controller.mediaItemCount).firstOrNull { controller.getMediaItemAt(it).mediaId == id }
                val index = existing ?: (current + 1).coerceIn(0, controller.mediaItemCount).also {
                    controller.addMediaItem(it, toMediaItem(track))
                }
                controller.seekToDefaultPosition(index)
            } else if (forceOriginal || overrides != null || controller.playbackState == Player.STATE_ENDED) {
                controller.seekToDefaultPosition()
            }
            if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
            controller.play()
        }
    }

    // Transport controls
    fun playQueueIndex(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) {
            clearPlaybackOverrides()
            lastLoggedId = null
            c.seekToDefaultPosition(index)
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun pause() = withController { it.pause() }

    fun stop() = withController { player ->
        savePlaybackPosition()
        player.pause()
        player.stop()
    }

    fun togglePlayPause() = withController { c ->
        if (c.playWhenReady && c.playbackState != Player.STATE_IDLE && c.playbackState != Player.STATE_ENDED) c.pause() else {
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    private fun clearPlaybackOverrides() {
        stopMoment()
        rangePreview.value = null
        repeatSession.cancel()
        soundProfiles.selectVariant(null, null)
    }

    fun next() = withController { clearPlaybackOverrides(); it.seekToNext() }
    fun previous() = withController { clearPlaybackOverrides(); it.seekToPrevious() }

    internal fun playMoment(track: TrackEntity, moment: com.nexus.music.data.db.TrackMoment, loop: Boolean) {
        if (!track.hasPlayableSource || track.id != moment.trackId) return
        withController { c ->
            repeatSession.cancel()
            soundProfiles.selectVariant(null, null)
            if (rangePreview.value?.id != moment.id) rangePreview.value = null
            val id = track.id.toString()
            val index = if (c.currentMediaItem?.mediaId == id) c.currentMediaItemIndex
            else (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == id }
            activeMoment.value = moment.takeIf { loop && it.endMs != null }
            if (index == null) {
                val insertAt = if (c.mediaItemCount == 0) 0 else c.currentMediaItemIndex + 1
                c.addMediaItem(insertAt, toMediaItem(track))
                c.seekTo(insertAt, moment.startMs)
            } else {
                c.seekTo(index, moment.startMs)
            }
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    internal fun previewRange(track: TrackEntity, id: String, start: Long, end: Long) {
        if (end <= start || !canPlay(track)) return
        repeatSession.cancel()
        val clip = com.nexus.music.data.db.TrackMoment(id, track.id, start, end, "")
        rangePreview.value = clip
        playMoment(track, clip, false)
    }

    internal fun stopRangePreview(id: String) {
        if (rangePreview.value?.id != id) return
        rangePreview.value = null
        pause()
    }

    internal fun stopMoment() { activeMoment.value = null }

    fun seekTo(positionMs: Long) {
        withController { c ->
            c.seekTo(positionMs.coerceAtLeast(0L))
            _position.value = positionMs.coerceAtLeast(0L)
        }
    }

    fun toggleShuffle() = withController { c ->
        val value = !c.shuffleModeEnabled
        c.shuffleModeEnabled = value
        scope.launch { settings.setShuffle(value) }
        refreshState()
    }

    internal fun startFiniteRepeat(total: Int) = withController {
        stopMoment()
        repeatSession.start(total)
    }

    internal fun cancelFiniteRepeat() = withController { repeatSession.cancel() }

    fun cycleRepeat() = withController { c ->
        if (finiteRepeat.value != null) {
            repeatSession.cancel()
            return@withController
        }
        val nextMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        c.repeatMode = nextMode
        scope.launch { settings.setRepeatMode(nextMode) }
        refreshState()
    }

    internal fun setRepeatMode(mode: Int) = withController { c ->
        if (mode !in setOf(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ONE, Player.REPEAT_MODE_ALL)) return@withController
        repeatSession.cancel()
        c.repeatMode = mode
        scope.launch { settings.setRepeatMode(mode) }
        refreshState()
    }

    fun setSpeed(value: Float) = setPlaybackParameters(value, _state.value.pitch)
    fun setPitch(value: Float) = setPlaybackParameters(_state.value.speed, value)
    fun resetSpeedLab() = setPlaybackParameters(1f, 1f)
    fun setSpeedAndPitch(speed: Float, pitch: Float) = setPlaybackParameters(speed, pitch)

    private fun setPlaybackParameters(speed: Float, pitch: Float) {
        val safeSpeed = speed.takeIf { it.isFinite() }?.coerceIn(0.5f, 2f) ?: 1f
        val safePitch = pitch.takeIf { it.isFinite() }?.coerceIn(0.5f, 2f) ?: 1f
        if (soundProfiles.updateTemporary { copy(speed = safeSpeed, pitch = safePitch) }) return
        soundProfiles.updateBase { copy(speed = safeSpeed, pitch = safePitch) }
        saveParametersJob?.cancel()
        saveParametersJob = scope.launch {
            delay(300)
            settings.setPlaybackParameters(safeSpeed, safePitch)
        }
    }

    fun enqueue(track: TrackEntity) {
        if (!canPlay(track)) return
        withController { c ->
            val wasEmpty = c.mediaItemCount == 0
            c.addMediaItem(toMediaItem(track))
            if (wasEmpty) {
                c.prepare()
                c.play()
            }
        }
    }

    fun playNext(track: TrackEntity) {
        if (!canPlay(track)) return
        withController { c ->
            if (c.mediaItemCount == 0) {
                c.setMediaItem(toMediaItem(track))
                c.prepare()
                c.play()
            } else {
                val insertAt = (c.currentMediaItemIndex + 1).coerceIn(0, c.mediaItemCount)
                c.addMediaItem(insertAt, toMediaItem(track))
            }
        }
    }

    private fun canPlay(track: TrackEntity): Boolean = track.hasPlayableSource

    fun moveQueueItem(from: Int, to: Int) = withController { controller ->
        if (from != to && from in 0 until controller.mediaItemCount && to in 0 until controller.mediaItemCount) {
            controller.moveMediaItem(from, to)
        }
    }

    fun removeFromQueue(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    internal fun refreshTrackMetadata(track: TrackEntity) = withController { c ->
        if (!track.hasPlayableSource || !c.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return@withController
        val updated = toMediaItem(track)
        for (index in 0 until c.mediaItemCount) {
            val old = c.getMediaItemAt(index)
            if (old.mediaId == updated.mediaId && old.mediaMetadata != updated.mediaMetadata) {
                c.replaceMediaItem(index, updated)
            }
        }
        rebuildQueue()
        refreshState()
    }

    internal fun applyReplacement(track: TrackEntity, retry: Boolean) = withController { c ->
        if (!track.hasPlayableSource || !c.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return@withController
        val updated = toMediaItem(track)
        val current = c.currentMediaItem?.mediaId == updated.mediaId
        val resume = current && c.playWhenReady
        if (current) { c.pause(); clearPlaybackOverrides() }
        for (index in 0 until c.mediaItemCount) {
            if (c.getMediaItemAt(index).mediaId == updated.mediaId) c.replaceMediaItem(index, updated)
        }
        if (current) {
            c.seekToDefaultPosition()
            c.prepare()
            if (retry || resume) c.play()
        }
        rebuildQueue()
        refreshState()
    }

    fun removeTracks(ids: Set<Long>) = withController { c ->
        for (i in c.mediaItemCount - 1 downTo 0) {
            val id = c.getMediaItemAt(i).mediaId.toLongOrNull()
            if (id != null && id in ids) c.removeMediaItem(i)
        }
    }

    // Internal helpers
    private fun toMediaItem(track: TrackEntity): MediaItem {
        val display = track.displayMetadata()
        val metadata = MediaMetadata.Builder()
            .setTitle(display.title)
            .setArtist(display.artist)
            .setAlbumTitle(display.album)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        display.artworkUri?.let { metadata.setArtworkUri(Uri.parse(it)) }

        val mediaUri = if (track.replacementTrackId != null && !track.replacementAudioUri.isNullOrBlank()) {
            Uri.parse(track.replacementAudioUri)
        } else if (track.source == "moment") {
            Uri.parse(requireNotNull(track.momentAudioUri))
        } else if (track.source == "spotify") {
            // Metadata is Spotify's, but the audio is the matched YouTube Music recording, so the
            // video id is taken from the stored URI and resolved by the YouTube backend.
            val videoId = track.uri.substringAfterLast('/').substringBefore('?')
            Uri.Builder().scheme("auvyx-yt").authority("track").appendPath(videoId)
                .appendQueryParameter("duration", track.durationMs.toString()).build()
        } else if (track.source in setOf("youtube", "yandex")) {
            val scheme = if (track.source == "yandex") "auvyx-ya" else "auvyx-yt"
            Uri.Builder().scheme(scheme).authority("track").appendPath(track.sourceId)
                .appendQueryParameter("duration", track.durationMs.toString()).build()
        } else if (track.source == "soundcloud") {
            Uri.Builder()
                .scheme("auvyx-sc")
                .authority("track")
                .appendQueryParameter("url", track.sourceUrl ?: track.uri)
                .build()
        } else {
            Uri.parse(track.uri)
        }

        val builder = MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(mediaUri)
            .setMediaMetadata(metadata.build())
        if (mediaUri.scheme == "auvyx-sc") {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        if (track.source == "moment") {
            builder.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(requireNotNull(track.momentStartMs))
                .setEndPositionMs(requireNotNull(track.momentEndMs)).build())
        }
        return builder.build()
    }

    fun loadImportedQueue() = withController { c ->
        scope.launch {
            if (c.mediaItemCount == 0) restoreQueue(c)
        }
    }

    private suspend fun restoreQueue(c: MediaController) {
        if (c.mediaItemCount > 0) return
        val saved = db.queueDao().getAll()
        if (saved.isEmpty()) return
        val byId = saved.map { it.trackId }.distinct().chunked(500).flatMap { db.trackDao().getByIds(it) }.associateBy { it.id }
        val available = saved.mapNotNull { entry ->
            byId[entry.trackId]?.takeIf { it.hasPlayableSource }?.let { entry.position to it }
        }
        if (available.isEmpty()) return
        val savedIndex = settings.queueIndex.first().coerceAtLeast(0)
        val index = available.indexOfFirst { it.first >= savedIndex }.takeIf { it >= 0 } ?: available.lastIndex
        val requestedPosition = if (available[index].first == savedIndex) settings.queuePosition.first().coerceAtLeast(0L) else 0L
        val ordered = available.map { it.second }
        val duration = ordered[index].durationMs
        val position = if (duration > 0) requestedPosition.coerceAtMost(duration - 1) else requestedPosition
        c.shuffleModeEnabled = settings.shuffle.first()
        c.repeatMode = settings.repeatMode.first()
        if (c.mediaItemCount != 0) return
        c.setMediaItems(ordered.map(::toMediaItem), index, position)
        c.prepare()
        db.queueDao().replace(ordered.mapIndexed { i, track -> QueueEntity(i, track.id) })
        settings.setPlayback(index, position)
    }

    private fun rebuildQueue() {
        val c = controller ?: return
        queue = (0 until c.mediaItemCount).map { i ->
            val item = c.getMediaItemAt(i)
            QueueItem(
                mediaId = item.mediaId,
                title = item.mediaMetadata.title?.toString() ?: "Без названия",
                artist = item.mediaMetadata.artist?.toString() ?: "Неизвестный исполнитель"
            )
        }
    }

    private fun persistQueue() {
        if (_queueMemoryBusy.value || discovering) return
        if (queue.any { it.mediaId.toLongOrNull() == null }) return
        val revision = ++queueWriteRevision
        val rows = queue.mapNotNull { it.mediaId.toLongOrNull() }
            .mapIndexed { index, id -> QueueEntity(position = index, trackId = id) }
        scope.launch {
            queueStorage.withLock {
                if (!_queueMemoryBusy.value && !discovering && revision == queueWriteRevision) {
                    runCatching { db.queueDao().replace(rows) }
                        .onFailure { Log.w(TAG, "Не удалось сохранить очередь", it) }
                }
            }
        }
    }

    private fun refreshState() {
        val c = controller ?: return
        val item = c.currentMediaItem
        val duration = c.duration
        val params = c.playbackParameters
        _state.value = PlayerState(
            mediaId = item?.mediaId,
            title = item?.mediaMetadata?.title?.toString() ?: "",
            artist = item?.mediaMetadata?.artist?.toString() ?: "",
            album = item?.mediaMetadata?.albumTitle?.toString() ?: "",
            artworkUri = item?.mediaMetadata?.artworkUri?.toString(),
            audioProvider = item?.mediaMetadata?.subtitle?.toString(),
            sourceUri = item?.localConfiguration?.uri?.toString(),
            isPlaying = c.isPlaying,
            showPause = c.playWhenReady && c.playbackState != Player.STATE_IDLE && c.playbackState != Player.STATE_ENDED,
            canSeek = c.playbackState == Player.STATE_READY && c.isCurrentMediaItemSeekable && c.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM),
            durationMs = if (duration == C.TIME_UNSET) 0L else duration.coerceAtLeast(0L),
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            queue = queue,
            currentIndex = c.currentMediaItemIndex.coerceAtLeast(0),
            speed = params.speed,
            pitch = params.pitch
        )
        _position.value = c.currentPosition.coerceAtLeast(0L)
    }

    private fun logHistory() {
        val c = controller ?: return
        val item = c.currentMediaItem ?: return
        val id = item.mediaId
        if (discovering || rangePreview.value != null || id == lastLoggedId) return
        lastLoggedId = id
        val trackId = id.toLongOrNull() ?: return
        scope.launch {
            runCatching {
                db.historyDao().insert(HistoryEntity(trackId = trackId, playedAt = System.currentTimeMillis()))
            }.onFailure { Log.w(TAG, "Не удалось записать историю", it) }
        }
    }

    private fun savePlaybackPosition() {
        if (_queueMemoryBusy.value || discovering) return
        val c = controller ?: return
        if (c.currentMediaItemIndex < 0) return
        if (c.currentMediaItem?.mediaId?.startsWith("soundcloud:") == true) return
        val index = c.currentMediaItemIndex
        val position = c.currentPosition.coerceAtLeast(0L)
        scope.launch { runCatching { settings.setPlayback(index, position) } }
    }

    private fun startTicker() {
        if (tickerStarted) return
        tickerStarted = true
        scope.launch {
            var tick = 0
            while (isActive) {
                delay(500)
                val c = controller
                if (c != null) _position.value = c.currentPosition.coerceAtLeast(0L)
                if (c != null && c.isPlaying) {
                    tick++
                    // A fallback guard for OEM/player event ordering: write the current
                    // track once after playback really starts, even if an event was missed.
                    if (tick % 2 == 0) logHistory()
                    if (tick % 10 == 0) savePlaybackPosition()
                }
            }
        }
    }

    private companion object {
        const val TAG = "AuvyxPlayer"
    }
}
