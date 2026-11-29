package com.nexus.music.playback

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

internal fun SoundSettings.encodeSound(): JSONObject = JSONObject()
    .put("enabled", eqEnabled).put("preset", preset).put("gains", JSONArray(gains))
    .put("speed", speed.toDouble()).put("pitch", pitch.toDouble())

internal fun decodeSound(value: JSONObject): SoundSettings {
    val preset = value.getString("preset")
    val speed = value.getDouble("speed").toFloat()
    val pitch = value.getDouble("pitch").toFloat()
    require(preset in soundPresets && speed in .5f..2f && pitch in .5f..2f)
    return SoundSettings(value.getBoolean("enabled"), preset, readSoundBands(value.getJSONArray("gains").toString()), speed, pitch)
}

internal fun soundSpaceKey(device: AudioDeviceInfo): String {
    val name = device.productName.toString().trim()
    val address = runCatching { device.address }.getOrDefault("").orEmpty()
    val identity = when (device.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired"
        else -> "${device.type}:${address.ifBlank { name }}"
    }
    return java.util.UUID.nameUUIDFromBytes(identity.toByteArray(Charsets.UTF_8)).toString()
}

internal fun currentSoundDevice(manager: AudioManager, playing: Boolean): AudioDeviceInfo? {
    val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isSink }
    PlaybackAudioRouting.preferredDeviceId?.let { preferred ->
        outputs.firstOrNull { it.id == preferred }?.let { return it }
    }
    if (Build.VERSION.SDK_INT >= 31 && playing) {
        runCatching {
            manager.activePlaybackConfigurations.filter { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA }
                .mapNotNull { it.audioDeviceInfo }.distinctBy { it.id }.singleOrNull()
        }.getOrNull()?.let { return it }
    }
    if (Build.VERSION.SDK_INT >= 33) {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        runCatching { manager.getAudioDevicesForAttributes(attributes).singleOrNull() }.getOrNull()?.let { route ->
            outputs.firstOrNull { it.type == route.type && it.address == route.address }?.let { return it }
        }
    }
    val external = outputs.filter { it.type in setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE) }
    return if (external.isEmpty()) outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    else if (!playing) null else external.singleOrNull()
}
