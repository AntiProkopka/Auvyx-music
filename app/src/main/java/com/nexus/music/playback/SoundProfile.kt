package com.nexus.music.playback

import com.nexus.music.data.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONArray

internal data class SoundSettings(
    val eqEnabled: Boolean = true,
    val preset: String = "bass_boost",
    val gains: List<Float> = SettingsStore.DEFAULT_EQ_GAINS,
    val speed: Float = 1f,
    val pitch: Float = 1f
) {
    fun apply(overrides: SoundOverrides?) = if (overrides == null) this else copy(
        eqEnabled = overrides.eqEnabled ?: eqEnabled,
        preset = overrides.preset ?: preset,
        gains = overrides.gains ?: gains,
        speed = overrides.speed ?: speed,
        pitch = overrides.pitch ?: pitch
    )
}

internal data class SoundOverrides(
    val eqEnabled: Boolean? = null,
    val preset: String? = null,
    val gains: List<Float>? = null,
    val speed: Float? = null,
    val pitch: Float? = null
)

internal val soundPresets = setOf("default", "bass_boost", "treble", "vocal", "custom")

internal fun readSoundBands(encoded: String): List<Float> {
    val array = JSONArray(encoded)
    require(array.length() == SixBandEqualizer.BAND_COUNT)
    return List(array.length()) { array.getDouble(it).toFloat() }.also { values ->
        require(values.all { it.isFinite() && it in -12f..12f })
    }
}

internal class SoundProfileResolver(scope: CoroutineScope, settings: SettingsStore) {
    private var base = SoundSettings()
    private var spaces = emptyMap<String, SoundSettings>()
    private var deviceWorking: SoundSettings? = null
    private var scene: SoundSettings? = null
    private val _route = MutableStateFlow<Pair<String, String>?>(null)
    val route = _route.asStateFlow()
    private val _spaceActive = MutableStateFlow(false)
    val spaceActive = _spaceActive.asStateFlow()
    private val _sceneActive = MutableStateFlow(false)
    val sceneActive = _sceneActive.asStateFlow()
    private var trackId: Long? = null
    private var profiles = emptyMap<Long, SoundOverrides>()
    private var temporary = SoundOverrides()
    private var variant: Pair<Long, SoundOverrides>? = null
    private val _effective = MutableStateFlow(base)
    val effective = _effective.asStateFlow()
    private val _active = MutableStateFlow<Long?>(null)
    val active = _active.asStateFlow()

    init {
        scope.launch {
            settings.soundSpaces.collect { saved ->
                val key = _route.value?.first
                if (spaces[key] != saved[key]) deviceWorking = saved[key]
                spaces = saved
                resolve()
            }
        }
        scope.launch {
            settings.soundSettings.distinctUntilChanged().collect { saved -> updateBase { saved } }
        }
    }

    fun selectRoute(value: Pair<String, String>?) {
        if (_route.value?.first == value?.first) return
        _route.value = value
        deviceWorking = value?.first?.let(spaces::get)
        resolve()
    }

    fun selectScene(value: SoundSettings?) {
        scene = value
        temporary = SoundOverrides()
        _sceneActive.value = value != null
        resolve()
    }

    fun updateBase(update: SoundSettings.() -> SoundSettings) {
        base = base.update()
        resolve()
    }

    fun updateTemporary(update: SoundOverrides.() -> SoundOverrides): Boolean {
        if (_active.value == null) {
            if (scene != null) scene = scene!!.apply(SoundOverrides().update())
            else if (deviceWorking != null) deviceWorking = deviceWorking!!.apply(SoundOverrides().update())
            else return false
            resolve()
            return true
        }
        temporary = temporary.update()
        resolve()
        return true
    }

    fun replaceProfiles(values: Map<Long, SoundOverrides>) {
        profiles = values
        resolve()
    }

    fun selectVariant(id: Long?, overrides: SoundOverrides?) {
        variant = if (id != null && overrides != null) id to overrides else null
        temporary = SoundOverrides()
        resolve()
    }

    fun select(id: Long?) {
        if (trackId == id) return
        trackId = id
        if (variant?.first != id) variant = null
        temporary = SoundOverrides()
        resolve()
    }

    fun hasProfile(id: Long?) = id in profiles || variant?.first == id && id != null

    private fun resolve() {
        val profile = profiles[trackId]
        val version = variant?.takeIf { it.first == trackId }?.second
        _active.value = trackId.takeIf { profile != null || version != null }
        if (profile == null && version == null) temporary = SoundOverrides()
        _spaceActive.value = deviceWorking != null
        _effective.value = (scene ?: deviceWorking ?: base).apply(profile).apply(version).apply(temporary)
    }
}
