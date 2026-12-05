package com.nexus.music

import android.app.Application
import android.util.Log
import com.nexus.music.data.db.NexusDatabase
import com.nexus.music.data.local.LibraryRepository
import com.nexus.music.data.settings.SettingsStore
import com.nexus.music.playback.PlayerController
import com.nexus.music.playback.SixBandEqualizer
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class NexusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Restore the Yandex Music credential before any playback or search touches the source.
        com.nexus.music.data.yandex.YandexMusic.token =
            com.nexus.music.data.yandex.YandexAuth.token(this)
    }

    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e ->
            Log.e("AUVYX", "Unhandled coroutine error", e)
        }
    )

    val equalizer = SixBandEqualizer()
    val database: NexusDatabase by lazy { NexusDatabase.create(this) }
    val settings: SettingsStore by lazy { SettingsStore(this) }
    internal val soundProfiles by lazy { com.nexus.music.playback.SoundProfileResolver(appScope, settings) }
    val library: LibraryRepository by lazy { LibraryRepository(this, database, settings) }
    val offline by lazy { com.nexus.music.data.local.OfflineAudio(this, database.trackDao(), appScope) }
    internal val activeMoment = kotlinx.coroutines.flow.MutableStateFlow<com.nexus.music.data.db.TrackMoment?>(null)
    internal val rangePreview = kotlinx.coroutines.flow.MutableStateFlow<com.nexus.music.data.db.TrackMoment?>(null)
    internal val listeningRecorder by lazy { com.nexus.music.playback.ListeningRecorder(database, appScope) }
    internal val finiteRepeat by lazy { com.nexus.music.playback.FiniteRepeatSession(settings, appScope) }
    val playerController: PlayerController by lazy {
        PlayerController(this, database, settings, appScope, soundProfiles, finiteRepeat, activeMoment, rangePreview)
    }
}
