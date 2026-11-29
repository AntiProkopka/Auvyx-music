package com.nexus.music.playback

import kotlinx.coroutines.*
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.nexus.music.NexusApp
import com.nexus.music.data.soundcloud.SoundCloudRepository

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var crossfade: LocalCrossfade? = null
    private var session: MediaSession? = null
    @Volatile private var trackBoosts = emptyMap<String, Float>()
    @Volatile private var playingId: String? = null

    private var exoPlayer: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()

        val mediaSourceFactory = DefaultMediaSourceFactory(this).setDataSourceFactory(playbackSource(this))

        val equalizer = (application as NexusApp).equalizer
        val player = ExoPlayer.Builder(this)
            .setRenderersFactory(AuvyxRenderersFactory(this, equalizer.newProcessor { trackBoosts[playingId] ?: 1f }))
            .setMediaSourceFactory(CatalogMediaFactory(mediaSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        crossfade = LocalCrossfade(player) { next ->
            ExoPlayer.Builder(this)
                .setRenderersFactory(AuvyxRenderersFactory(this, equalizer.newProcessor { trackBoosts[next.mediaId] ?: 1f }))
                .setMediaSourceFactory(mediaSourceFactory)
                .setAudioAttributes(player.audioAttributes, false)
                .build().also { PlaybackAudioRouting.routeOverlay(it) }
        }
        val app = application as NexusApp
        val settings = app.settings
        val profiles = app.soundProfiles
        val audioManager = getSystemService(android.media.AudioManager::class.java)
        serviceScope.launch {
            while (isActive) {
                val device = currentSoundDevice(audioManager, player.isPlaying)
                profiles.selectRoute(device?.let { soundSpaceKey(it) to it.productName.toString() })
                delay(500L)
            }
        }
        var shuffleOptions = ShufflePreferences()
        var historyReady = false
        var optionsReady = false
        var shuffleHistory = emptyMap<Long, com.nexus.music.data.db.ShuffleHistory>()
        var appliedOrder: Pair<ShufflePreferences, List<String>>? = null
        var usedAdaptive = false
        fun refreshShuffleOrder() {
            if (!player.shuffleModeEnabled) {
                appliedOrder = null
                return
            }
            if (!historyReady || !optionsReady || player.mediaItemCount == 0) return
            val ids = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
            val signature = shuffleOptions to ids
            if (appliedOrder == signature) return
            appliedOrder = signature
            val seed = System.nanoTime()
            val current = player.currentMediaItemIndex
            if (shuffleOptions.adaptive) {
                val rows = ids.mapIndexed { index, id ->
                    val history = id.toLongOrNull()?.let(shuffleHistory::get)
                    ShuffleCandidate(index, player.getMediaItemAt(index).mediaMetadata.artist?.toString().orEmpty(),
                        history?.starts ?: 0L, history?.lastPlayed ?: 0L)
                }
                val order = adaptiveOrder(rows, current, shuffleOptions, System.currentTimeMillis(), seed)
                player.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(order, seed))
                usedAdaptive = true
            } else if (usedAdaptive) {
                val order = (listOf(current).filter { it in ids.indices } +
                    ids.indices.filter { it != current }.shuffled(kotlin.random.Random(seed))).toIntArray()
                player.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(order, seed))
                usedAdaptive = false
            }
        }
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { refreshShuffleOrder() }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { refreshShuffleOrder() }
        })
        serviceScope.launch {
            settings.shufflePreferences.collect {
                shuffleOptions = it
                optionsReady = true
                refreshShuffleOrder()
            }
        }
        serviceScope.launch {
            app.database.historyDao().observeShuffleHistory().collect {
                shuffleHistory = it.associateBy { row -> row.trackId }
                if (!historyReady) {
                    historyReady = true
                    refreshShuffleOrder()
                }
            }
        }
        fun sampleListening() {
            val id = player.currentMediaItem?.mediaId?.toLongOrNull()
                ?.takeIf { player.isPlaying && app.rangePreview.value == null }
            app.listeningRecorder.sample(id)
        }
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onEvents(player: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) {
                sampleListening()
            }
        })
        serviceScope.launch {
            while (isActive) {
                delay(1_000L)
                sampleListening()
            }
        }
        serviceScope.launch { app.rangePreview.collect { sampleListening() } }
        app.finiteRepeat.attach(player)
        serviceScope.launch { settings.crossfade.collect { crossfade?.seconds = it } }
        serviceScope.launch {
            profiles.effective.collect { effective ->
                equalizer.setEnabled(effective.eqEnabled)
                equalizer.setGains(effective.gains)
                val params = PlaybackParameters(effective.speed, effective.pitch)
                if (player.playbackParameters != params) player.setPlaybackParameters(params)
            }
        }
        serviceScope.launch {
            app.database.soundProfiles().enabledProfiles().collect { rows ->
                profiles.replaceProfiles(rows.mapNotNull { row ->
                    runCatching { row.trackId to row.overrides() }.getOrNull()
                }.toMap())
            }
        }
        val tools = app.database.trackTools()
        val trackPlayback = TrackPlaybackTools(player, serviceScope, app.activeMoment, app.rangePreview,
            setSkipGain = { crossfade?.setSkipGain(it) }) { app.activeMoment.value = null }
        player.addListener(trackPlayback)
        serviceScope.launch { tools.restrictedMoments().collect { rows ->
            trackPlayback.restrictions = rows.associateBy { it.trackId }
        } }
        serviceScope.launch { app.rangePreview.collect { trackPlayback.schedulePreviewEnd() } }
        var skips = emptyMap<Long, List<com.nexus.music.data.db.SkipRange>>()
        fun updateRanges() {
            trackPlayback.ranges = skips[player.currentMediaItem?.mediaId?.toLongOrNull()].orEmpty()
        }
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                playingId = mediaItem?.mediaId
                profiles.select(mediaItem?.mediaId?.toLongOrNull())
                updateRanges()
            }
        })
        crossfade?.canMixTrack = { id ->
            val trackId = id.toLongOrNull()
            trackId !in skips && trackId !in trackPlayback.restrictions && !profiles.hasProfile(trackId) && app.activeMoment.value?.trackId?.toString() != id && app.rangePreview.value == null
        }
        serviceScope.launch { tools.allActiveRanges().collect { rows -> skips = rows.groupBy { it.trackId }; updateRanges() } }
        serviceScope.launch { tools.gains().collect { rows ->
            trackBoosts = rows.filter { it.decibels > 0f }.associate { it.trackId.toString() to trackBoost(it.decibels) }
            crossfade?.setAttenuation(rows.associate { it.trackId.toString() to attenuation(it.decibels) })
        } }
        exoPlayer = player
        PlaybackAudioRouting.attach(player)
        session = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        (application as NexusApp).listeningRecorder.sample(null, force = true)
        serviceScope.cancel()
        (application as NexusApp).rangePreview.value = null
        (application as NexusApp).finiteRepeat.detach()
        (application as NexusApp).soundProfiles.select(null)
        crossfade?.release()
        exoPlayer?.let { PlaybackAudioRouting.detach(it) }
        session?.run {
            player.release()
            release()
        }
        exoPlayer = null
        session = null
        super.onDestroy()
    }
}
