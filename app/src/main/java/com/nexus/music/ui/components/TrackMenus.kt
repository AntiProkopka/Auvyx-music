package com.nexus.music.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.data.local.OfflineAudio
import com.nexus.music.data.soundcloud.SoundCloudTrack

@Composable
fun AddToPlaylistDialog(vm: AppViewModel, track: TrackEntity, onDismiss: () -> Unit) {
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    PlaylistPickerDialog(
        playlists = playlists,
        onPick = { id ->
            vm.addToPlaylist(id, track.id)
            onDismiss()
        },
        onCreate = { name ->
            vm.createPlaylistWithTrack(name, track.id)
            onDismiss()
        },
        onDismiss = onDismiss
    )
}

@Composable
fun AddSoundCloudToPlaylistDialog(
    vm: AppViewModel,
    track: SoundCloudTrack,
    onDismiss: () -> Unit
) {
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    PlaylistPickerDialog(
        playlists = playlists,
        onPick = { id ->
            vm.addSoundCloudToPlaylist(id, track)
            onDismiss()
        },
        onCreate = { name ->
            vm.createPlaylistWithSoundCloudTrack(name, track)
            onDismiss()
        },
        onDismiss = onDismiss
    )
}

fun trackMenu(
    vm: AppViewModel,
    t: TrackEntity,
    onAddToPlaylist: (TrackEntity) -> Unit
): List<MenuAction> = listOfNotNull(
    if (AppViewModel.AlbumTarget.from(t) != null) MenuAction("Альбом") { vm.openAlbum(t) } else null,
    if (t.source in setOf("local", "soundcloud")) MenuAction("Исполнитель") { vm.openArtist(t) } else null,
    MenuAction(if (t.isFavorite) "Убрать из избранного" else "В избранное") { vm.toggleFavorite(t) },
    if (OfflineAudio.canSave(t) && t.downloadedPath == null) MenuAction("Сохранить офлайн") { vm.saveOffline(t) } else null,
    if (t.source == "local" && t.downloadedPath != null) MenuAction("Удалить офлайн-копию") { vm.removeOffline(t) } else null,
    if (t.source == "local" && t.downloadedPath == null) MenuAction("Выбрать файл заново") { vm.relinkTarget.value = t } else null,
    MenuAction("Инструменты трека") { vm.trackToolsTarget.value = t },
    MenuAction("В плейлист…") { onAddToPlaylist(t) },
    MenuAction("Играть следующим") { vm.player.playNext(t) },
    MenuAction("Добавить в очередь") { vm.player.enqueue(t) },
    MenuAction("Удалить из медиатеки") { vm.deleteTrack(t) }
)

/**
 * The track action sheet of the Classic design: cover header, grouped icon rows and one
 * collapsed group for the rarer actions. It replaces the plain dropdown in the player.
 */
@Composable
internal fun TrackActionSheet(
    vm: AppViewModel,
    track: TrackEntity,
    onDismiss: () -> Unit,
    onIdentity: () -> Unit,
    onTools: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDelete: () -> Unit
) {
    var more by remember { mutableStateOf(false) }
    AuvyxSheet(onDismiss) {
        if (!more) {
            SheetTitle("Композиция")
            SheetHeader(track.artworkUri, track.title, track.artist)
            SheetAction(com.nexus.music.R.drawable.glass_plus, "Добавить в плейлист") {
                onDismiss(); onAddToPlaylist()
            }
            SheetAction(com.nexus.music.R.drawable.glass_queue_add, "Добавить в очередь") {
                vm.player.enqueue(track); onDismiss()
            }
            SheetAction(com.nexus.music.R.drawable.glass_lyrics, "Пропуски и моменты") {
                onDismiss(); onTools()
            }
            SheetAction(com.nexus.music.R.drawable.glass_speed_lab, "Версии композиции") {
                onDismiss(); onTools()
            }
            SheetAction(com.nexus.music.R.drawable.glass_history, "Статистика и достижения") {
                onDismiss(); onIdentity()
            }
            SheetAction(com.nexus.music.R.drawable.glass_profile, "Изменить информацию") {
                onDismiss(); onTools()
            }
            SheetAction(com.nexus.music.R.drawable.glass_share, "Связанные композиции") {
                onDismiss(); onTools()
            }
            SheetAction(com.nexus.music.R.drawable.glass_equalizer, "Музыкальные теги") {
                onDismiss(); onTools()
            }
            SheetAction(com.nexus.music.R.drawable.glass_more, "Другие действия") { more = true }
        } else {
            SheetSubHeader("Другие действия") { more = false }
            SheetHeader(track.artworkUri, track.title, track.artist)
            if (track.source in setOf("local", "soundcloud")) {
                SheetAction(com.nexus.music.R.drawable.glass_artist, "Исполнитель", chevron = false) {
                    vm.openArtist(track); onDismiss()
                }
            }
            if (AppViewModel.AlbumTarget.from(track) != null) {
                SheetAction(com.nexus.music.R.drawable.glass_library, "Альбом", chevron = false) {
                    vm.openAlbum(track); onDismiss()
                }
            }
            SheetAction(com.nexus.music.R.drawable.glass_heartfill,
                if (track.isFavorite) "Убрать из избранного" else "В избранное", chevron = false) {
                vm.toggleFavorite(track); onDismiss()
            }
            if (OfflineAudio.canSave(track) && track.downloadedPath == null) {
                SheetAction(com.nexus.music.R.drawable.glass_download, "Сохранить офлайн", chevron = false) {
                    vm.saveOffline(track); onDismiss()
                }
            }
            if (track.source == "local" && track.downloadedPath != null) {
                SheetAction(com.nexus.music.R.drawable.glass_download, "Удалить офлайн-копию", chevron = false) {
                    vm.removeOffline(track); onDismiss()
                }
            }
            SheetAction(com.nexus.music.R.drawable.glass_close, "Удалить из медиатеки", chevron = false) {
                onDismiss(); onDelete()
            }
        }
    }
}
