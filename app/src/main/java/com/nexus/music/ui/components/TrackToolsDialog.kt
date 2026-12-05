package com.nexus.music.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel
import com.nexus.music.data.db.*
import com.nexus.music.playback.MIN_TRACK_GAIN
import com.nexus.music.playback.MAX_TRACK_GAIN
import kotlin.math.roundToInt
import com.nexus.music.playback.mergedRanges
import java.util.UUID

private enum class Tool(val label: String) {
    Gain("Индивидуальная громкость"), Fragments("Музыкальные фрагменты"), Moments("Моменты"),
    Tags("Музыкальные теги"), Links("Связанные композиции"), Rediscover("Когда-то на повторе"),
    SoundProfile("Звуковой профиль трека"), Versions("Sound Versions"), Metadata("Personal Metadata"), Replace("Smart Replace")
}

@Composable
internal fun TrackToolsHost(vm: AppViewModel) {
    val track by vm.trackToolsTarget.collectAsStateWithLifecycle()
    track?.let { selected ->
        key(selected.id) {
            var tool by remember { mutableStateOf<Tool?>(null) }
            val close = { vm.trackToolsTarget.value = null }
            if (tool == null) AlertDialog(
                onDismissRequest = close,
                title = { Text(selected.title) },
                text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) { Tool.entries.filterNot { it == Tool.Rediscover || it == Tool.Moments }.forEach { item -> TextButton(onClick = { tool = item }) { Text(item.label) } } } },
                confirmButton = { TextButton(onClick = close) { Text("Закрыть") } }
            )
            when (tool) {
                Tool.Gain -> GainDialog(vm, selected) { tool = null }
                Tool.Fragments -> RangeDialog(vm, selected) { tool = null }
                Tool.Tags -> TagsDialog(vm, selected) { tool = null }
                Tool.Links -> LinksDialog(vm, selected) { tool = null }
                Tool.SoundProfile -> SoundProfileDialog(vm, selected) { tool = null }
                Tool.Versions -> SoundVersionsDialog(vm, selected) { tool = null }
                Tool.Metadata -> PersonalMetadataDialog(vm, selected) { tool = null }
                Tool.Replace -> SmartReplaceDialog(vm, selected) { tool = null }
                Tool.Rediscover, Tool.Moments, null -> Unit
            }
        }
    }
}

@Composable
private fun GainDialog(vm: AppViewModel, track: TrackEntity, close: () -> Unit) {
    val saved by remember(track.id) { vm.trackTools.gain(track.id) }.collectAsStateWithLifecycle(null)
    var draft by remember { mutableStateOf<Float?>(null) }
    val gain = draft ?: saved?.decibels ?: 0f
    AlertDialog(
        onDismissRequest = close,
        title = { Text(Tool.Gain.label) },
        text = {
            Column {
                Text("Громкость трека · %+.0f дБ".format(gain))
                ExpressiveSlider(gain.coerceIn(MIN_TRACK_GAIN, MAX_TRACK_GAIN), { draft = it.roundToInt().toFloat() },
                    valueRange = MIN_TRACK_GAIN..MAX_TRACK_GAIN, steps = 17)
                TextButton(onClick = { draft = 0f }) { Text("Сбросить") }
            }
        },
        confirmButton = { TextButton(onClick = {
            vm.saveTrackTools { vm.trackTools.putGain(TrackGain(track.id, gain)); close() }
        }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = close) { Text("Отмена") } }
    )
}

@Composable
private fun TagsDialog(vm: AppViewModel, track: TrackEntity, close: () -> Unit) {
    val assigned by remember(track.id) { vm.trackTools.tags(track.id) }.collectAsStateWithLifecycle(emptyList())
    val catalog by remember { vm.trackTools.catalog() }.collectAsStateWithLifecycle(emptyList())
    var query by remember { mutableStateOf("") }
    val normalized = remember(query) { runCatching { canonicalTag(query) }.getOrDefault("") }
    val visible = remember(catalog, normalized) { catalog.filter { normalized in it.normalized } }
    val selected = remember(assigned) { assigned.mapTo(hashSetOf()) { it.id } }
    ToolList(Tool.Tags.label, close) {
        item {
            OutlinedTextField(query, { query = it.take(40) }, label = { Text("Найти или создать тег") }, singleLine = true)
            if (normalized.isNotEmpty() && catalog.none { it.normalized == normalized }) {
                TextButton(onClick = {
                    val entered = query
                    vm.saveTrackTools { vm.trackTools.assignTag(track.id, entered); query = "" }
                }) { Text("Создать «${query.trim()}»") }
            }
            if (catalog.isEmpty()) Text("Создайте первый тег для медиатеки.")
            else if (visible.isEmpty()) Text("Совпадений нет.")
        }
        items(visible, key = { it.id }) { tag ->
            val checked = tag.id in selected
            Row(
                Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = { value ->
                    vm.saveTrackTools { vm.trackTools.selectTag(track.id, tag.id, value) }
                }).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked, onCheckedChange = null)
                Spacer(Modifier.width(12.dp))
                Text(tag.name, color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun LinksDialog(vm: AppViewModel, track: TrackEntity, close: () -> Unit) {
    val tracks by vm.knownTracks.collectAsStateWithLifecycle()
    val rows by remember(track.id) { vm.trackTools.links(track.id) }.collectAsStateWithLifecycle(emptyList())
    val byId = remember(tracks) { tracks.associateBy { it.id } }
    val links = remember(rows) { rows.associateBy { it.other(track.id) } }
    var query by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf<TrackEntity?>(null) }
    ToolList(Tool.Links.label, close) {
        if (rows.isEmpty()) item { Text("Найдите композицию из медиатеки и создайте взаимную связь.") }
        items(rows, key = { it.other(track.id) }) { row ->
            val other = byId[row.other(track.id)]
            if (other != null) {
                ListItem(headlineContent = { Text(other.title) }, supportingContent = {
                    Text(listOf(other.artist, row.label).filter { it.isNotBlank() }.joinToString(" · "))
                })
                Row {
                    TextButton(onClick = { vm.playTrack(other) }) { Text("Играть") }
                    TextButton(onClick = { edit = other }) { Text("Подпись") }
                    TextButton(onClick = { vm.saveTrackTools { vm.trackTools.deleteLink(row) } }) { Text("Убрать") }
                }
            }
        }
        item { OutlinedTextField(query, { query = it }, label = { Text("Найти в медиатеке") }, singleLine = true) }
        items(if (query.isBlank()) emptyList() else tracks.filter {
            it.id != track.id && it.id !in links && (it.title.contains(query, true) || it.artist.contains(query, true))
        }.take(40), key = { it.id }) { candidate ->
            TextButton(onClick = { edit = candidate }) { Text("${candidate.title} · ${candidate.artist}") }
        }
    }
    edit?.let { other ->
        val existing = links[other.id]
        var label by remember(other.id) { mutableStateOf(existing?.label.orEmpty()) }
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(other.title) },
            text = { OutlinedTextField(label, { label = it.take(120) }, label = { Text("Подпись связи (необязательно)") }) },
            confirmButton = { TextButton(onClick = {
                val saved = TrackLink(minOf(track.id, other.id), maxOf(track.id, other.id), label.trim(),
                    existing?.createdAt ?: System.currentTimeMillis())
                vm.saveTrackTools { vm.trackTools.putLink(saved); edit = null }
            }) { Text("Сохранить") } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("Отмена") } })
    }
}

private data class RangeDraft(val range: SkipRange? = null, val moment: TrackMoment? = null) {
    val momentId: String = moment?.id ?: UUID.randomUUID().toString()
}

@Composable
internal fun RangeDialog(vm: AppViewModel, track: TrackEntity, initialMoment: TrackMoment? = null, close: () -> Unit) {
    val player by vm.player.state.collectAsStateWithLifecycle()
    val activeMoment by vm.activeMoment.collectAsStateWithLifecycle()
    val current = player.mediaId == track.id.toString()
    val duration = (if (current && player.durationMs > 0) player.durationMs else track.durationMs).takeIf { it > 0 }
    val canEdit = duration != null && if (current) player.canSeek else track.source == "local"
    val ranges by remember(track.id) { vm.trackTools.ranges(track.id) }.collectAsStateWithLifecycle(emptyList())
    val saved by remember(track.id) { vm.trackTools.moments(track.id) }.collectAsStateWithLifecycle(emptyList())
    val disabled by remember(track.id) { vm.trackTools.skipDisabled(track.id) }.collectAsStateWithLifecycle(null)
    var moments by remember { mutableStateOf(initialMoment != null) }
    var draft by remember { mutableStateOf(RangeDraft(moment = initialMoment)) }
    var name by remember { mutableStateOf(initialMoment?.name.orEmpty()) }
    var start by remember { mutableLongStateOf(initialMoment?.startMs ?: if (current) vm.player.position.value else 0L) }
    var end by remember { mutableLongStateOf(initialMoment?.endMs ?: (start + 10_000L)) }
    var point by remember { mutableStateOf(initialMoment != null && initialMoment.endMs == null) }
    var error by remember { mutableStateOf<String?>(null) }
    val preview by vm.player.rangePreview.collectAsStateWithLifecycle()
    val id = remember { UUID.randomUUID().toString() }
    DisposableEffect(id) { onDispose { vm.player.stopRangePreview(id) } }

    fun select(value: RangeDraft, first: Long, last: Long?) {
        vm.player.stopRangePreview(id)
        draft = value
        start = first
        end = last ?: first + 10_000L
        name = value.moment?.name.orEmpty()
        point = value.moment != null && last == null
        error = null
    }

    val listState = rememberLazyListState()
    var momentSheet by remember { mutableStateOf<TrackMoment?>(null) }
    ToolPage(close, Modifier.testTag("fragment-list")) {
        item(key = "fragment-header") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close, modifier = Modifier.size(40.dp)) {
                    Icon(painterResource(com.nexus.music.R.drawable.glass_back), "Назад",
                        Modifier.size(20.dp))
                }
                Text("Фрагменты", style = MaterialTheme.typography.headlineSmall)
            }
        }
        item(key = "fragment-track") { TrackRangeHeader(track) }
        item(key = "fragment-modes") {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(false to "Пропуск", true to "Момент").forEach { (mode, label) ->
                    val selected = moments == mode
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(50))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .26f)
                                else androidx.compose.ui.graphics.Color.Transparent
                            )
                            .clickable {
                                if (moments != mode) {
                                    vm.player.stopRangePreview(id)
                                    moments = mode
                                    draft = RangeDraft()
                                    error = null
                                }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item(key = "fragment-section") {
            Text("Выбери участок", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val value = draft
        if (duration != null) item(key = "fragment-editor") {
            val first = start.coerceIn(0L, duration - 1)
            val last = end.coerceIn(first + 1, duration)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(14.dp)
                ) {
                    TrackRangePicker(duration, first,
                        if (moments && point) null else last, onChange = { a, b ->
                            vm.player.stopRangePreview(id)
                            start = a
                            end = b
                        })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RangeValueField("Начало", formatTime(first), Modifier.weight(1f))
                    RangeValueField("Конец", formatTime(last), Modifier.weight(1f))
                }
                if (moments) {
                    OutlinedTextField(name, { name = it.take(120) },
                        label = { Text("Название момента") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Точечная закладка", Modifier.weight(1f))
                        Switch(point, { selected ->
                            vm.player.stopRangePreview(id)
                            point = selected
                            if (!selected && end <= start + 1) end = (start + 10_000).coerceAtMost(duration)
                        })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        enabled = canEdit && !(moments && point),
                        onClick = {
                            if (preview?.id == id) vm.player.stopRangePreview(id)
                            else vm.player.previewRange(track, id, first, last)
                        }
                    ) { Text(if (preview?.id == id) "Остановить" else "Прослушать") }
                    OutlinedButton(enabled = canEdit, onClick = { select(RangeDraft(), 0L, null) }) {
                        Text("Новый")
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    enabled = canEdit,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val momentEnd = if (point) null else last
                        val next = if (moments) null else SkipRange(track.id, first, last, "", value.range?.enabled ?: true)
                        val problem = runCatching {
                            validateRange(first, if (moments) momentEnd else last, duration)
                            if (next?.enabled == true) require(mergedRanges(ranges.filter { it != value.range } + next, duration).isNotEmpty()) {
                                "Оставьте часть трека для воспроизведения"
                            }
                        }.exceptionOrNull()
                        if (problem != null) error = problem.message
                        else vm.saveTrackTools {
                            if (next != null) {
                                vm.trackTools.replaceRange(value.range, next)
                            } else {
                                val savedMoment = TrackMoment(
                                    value.momentId, track.id, first, momentEnd,
                                    name.trim().ifBlank { "Момент" },
                                    value.moment?.createdAt ?: System.currentTimeMillis(),
                                    value.moment?.restrictPlayback == true && momentEnd != null
                                )
                                vm.trackTools.putMoment(savedMoment)
                                if (momentEnd != null) momentSheet = savedMoment
                            }
                            select(RangeDraft(), first, last)
                        }
                    }
                ) {
                    Icon(painterResource(com.nexus.music.R.drawable.glass_check), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (moments) "Сохранить момент" else "Сохранить пропуск")
                }
            }
        }
        item(key = "fragment-options") {
            if (!canEdit) Text("Для редактирования нужна дорожка с известной длительностью и перемоткой. Онлайн-трек сначала откройте в плеере.")
            if (!moments) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Автопропуск для трека", Modifier.weight(1f))
                Switch(disabled == null, onCheckedChange = { enabled -> vm.saveTrackTools {
                    if (enabled) vm.trackTools.enableSkip(SkipDisabled(track.id)) else vm.trackTools.disableSkip(SkipDisabled(track.id))
                } })
            }
            if (activeMoment?.trackId == track.id) TextButton(onClick = vm.player::stopMoment) { Text("Закончить повтор момента") }
        }
        if (moments) {
            item(key = "saved-moments-title") {
                Text("Сохранённые моменты", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp))
            }
            if (saved.isEmpty()) item(key = "saved-moments-empty") {
                Text("Название для момента не требуется",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(saved, key = { "saved-moment:${it.id}" }) { row ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(com.nexus.music.R.drawable.glass_history), null,
                            Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.name, style = MaterialTheme.typography.bodyLarge)
                            Text(mark(row.startMs, row.endMs), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (row.restrictPlayback) Text("момент", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(enabled = canEdit, onClick = { vm.player.playMoment(track, row, false); close() }) { Text("Играть") }
                        TextButton(enabled = canEdit, onClick = { select(RangeDraft(moment = row), row.startMs, row.endMs); listState.requestScrollToItem(0) }) { Text("Изменить") }
                        TextButton(onClick = { vm.saveTrackTools {
                            if (activeMoment?.id == row.id) vm.player.stopMoment()
                            vm.trackTools.deleteMoment(row)
                        } }) { Text("Удалить") }
                    }
                }
            }
        } else items(ranges, key = { "${it.startMs}:${it.endMs}" }) { row ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(mark(row.startMs, row.endMs), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium)
                TextButton(enabled = canEdit, onClick = { select(RangeDraft(range = row), row.startMs, row.endMs); listState.requestScrollToItem(0) }) { Text("Изменить") }
                TextButton(onClick = { vm.saveTrackTools { vm.trackTools.deleteRange(row) } }) { Text("Удалить") }
                Switch(row.enabled, enabled = canEdit, onCheckedChange = { enabled ->
                    val next = row.copy(enabled = enabled)
                    vm.saveTrackTools {
                        require(!enabled || mergedRanges(ranges - row + next, requireNotNull(duration)).isNotEmpty()) {
                            "Оставьте часть трека для воспроизведения"
                        }
                        vm.trackTools.putRange(next)
                    }
                })
            }
        }
    }
    momentSheet?.let { saved ->
        MomentActionsSheet(
            vm = vm,
            track = track,
            moment = saved,
            onDismiss = { momentSheet = null }
        )
    }
}

@Composable
private fun RangeValueField(label: String, value: String, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

/** Full-height page used by the fragment editor, matching the design's screen layout. */
@Composable
internal fun ToolPage(close: () -> Unit, modifier: Modifier = Modifier,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = close,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.fillMaxSize().safeDrawingPadding().then(modifier),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        }
    }
}

@Composable
private fun TrackRangeHeader(track: TrackEntity) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val art = Modifier.size(52.dp)
        if (track.source == "soundcloud") RemoteArtworkImage(track.artworkUri, null, art)
        else ArtworkImage(track.artworkUri, null, art)
        Text(track.title, style = MaterialTheme.typography.titleSmall)
    }
}

private fun mark(start: Long, end: Long?): String {
    return formatTime(start) + (end?.let { " – ${formatTime(it)}" } ?: "")
}

@Composable
internal fun ToolList(title: String, close: () -> Unit, state: LazyListState = rememberLazyListState(), modifier: Modifier = Modifier, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) },
        text = { LazyColumn(modifier.fillMaxWidth().heightIn(max = 390.dp), state = state, verticalArrangement = Arrangement.spacedBy(4.dp), content = content) },
        confirmButton = { TextButton(onClick = close) { Text("Готово") } })
}

@Composable
internal fun LibraryTrackTools(vm: AppViewModel, classicTiles: Boolean = false) {
    var section by remember { mutableStateOf<Tool?>(null) }
    var schedule by remember { mutableStateOf(false) }
    if (schedule) SoundScheduleDialog(vm) { schedule = false }
    val close = { section = null }
    if (classicTiles) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClassicToolTile("Моменты", "Любимые фрагменты", androidx.compose.material.icons.Icons.Default.ContentCut, Modifier.weight(1f)) { section = Tool.Moments }
                ClassicToolTile("Rediscover", "Когда-то на повторе", androidx.compose.material.icons.Icons.Default.History, Modifier.weight(1f)) { section = Tool.Rediscover }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClassicToolTile("Теги", "Твоя классификация", androidx.compose.material.icons.Icons.Default.Label, Modifier.weight(1f)) { section = Tool.Tags }
                ClassicToolTile("Сценарии", "Sound Schedule", androidx.compose.material.icons.Icons.Default.CalendarToday, Modifier.weight(1f)) { schedule = true }
            }
        }
    } else Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(onClick = { section = Tool.Tags }) { Text("Теги") }
        TextButton(onClick = { section = Tool.Moments }) { Text("Моменты") }
        TextButton(onClick = { section = Tool.Rediscover }) { Text(Tool.Rediscover.label) }
        TextButton(onClick = { schedule = true }) { Text("Sound Schedule") }
    }
    if (section == null) return
    if (section == Tool.Rediscover) {
        RediscoverDialog(vm, close)
        return
    }
    val tracks by vm.knownTracks.collectAsStateWithLifecycle()
    val byId = remember(tracks) { tracks.associateBy { it.id } }
    if (section == Tool.Tags) {
        val rows by remember { vm.trackTools.tags() }.collectAsStateWithLifecycle(emptyList())
        val catalog by remember { vm.trackTools.catalog() }.collectAsStateWithLifecycle(emptyList())
        var filter by remember { mutableStateOf("") }
        var selected by remember { mutableStateOf(emptySet<String>()) }
        var all by remember { mutableStateOf(true) }
        var rename by remember { mutableStateOf<MusicalTag?>(null) }
        var remove by remember { mutableStateOf<MusicalTag?>(null) }
        val matches = remember(rows, selected, all, tracks) {
            val ids = taggedTrackIds(rows, selected, all)
            tracks.filter { it.id in ids }
        }
        ToolList("Музыкальные теги", close) {
            item {
                OutlinedTextField(filter, { filter = it }, label = { Text("Поиск тега") })
                if (catalog.isEmpty()) Text("Добавьте теги через меню трека.")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (all) "Все выбранные теги" else "Любой выбранный тег", Modifier.weight(1f))
                    Switch(all, { all = it })
                }
            }
            items(catalog.filter { it.name.contains(filter, true) }, key = { it.id }) { tag ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(tag.id in selected, { checked -> selected = if (checked) selected + tag.id else selected - tag.id })
                    Text(tag.name, Modifier.weight(1f))
                    TextButton(onClick = { rename = tag }) { Text("Имя") }
                    TextButton(onClick = { remove = tag }) { Text("Удалить") }
                }
            }
            if (selected.isNotEmpty()) item { Text("Треки · ${matches.size}") }
            items(matches, key = { it.id }) { track ->
                TextButton(onClick = { vm.playTrack(track); close() }) { Text(track.title) }
            }
        }
        rename?.let { tag -> NameDialog("Переименовать тег", tag.name, "Сохранить", onConfirm = { name ->
            vm.saveTrackTools { vm.trackTools.renameTag(tag, name); rename = null }
        }, onDismiss = { rename = null }) }
        remove?.let { tag -> AlertDialog(onDismissRequest = { remove = null }, title = { Text("Удалить тег «${tag.name}»?") },
            text = { Text("Тег будет снят с треков: ${rows.count { it.tagId == tag.id }}.") },
            confirmButton = { TextButton(onClick = {
                vm.saveTrackTools { vm.trackTools.deleteTag(tag); selected = selected - tag.id; remove = null }
            }) { Text("Удалить") } }, dismissButton = { TextButton(onClick = { remove = null }) { Text("Отмена") } }) }

    } else {
        val rows by remember { vm.trackTools.moments() }.collectAsStateWithLifecycle(emptyList())
        val player by vm.player.state.collectAsStateWithLifecycle()
        var editing by remember { mutableStateOf<Pair<TrackEntity, TrackMoment>?>(null) }
        val date = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM) }
        if (editing == null) ToolList("Коллекция моментов", close) {
            if (rows.isEmpty()) item { Text("Сохраните момент через меню трека.") }
            items(rows.sortedByDescending { it.createdAt }, key = { it.id }) { row ->
                val track = byId[row.trackId]
                if (track == null) {
                    Text("${row.name} · Трек недоступен")
                } else {
                    val current = player.mediaId == track.id.toString()
                    val seekable = if (current) player.canSeek else track.source == "local"
                    val duration = if (current && player.durationMs > 0) player.durationMs else track.durationMs
                    val canPlay = seekable && row.startMs < duration && (row.endMs == null || row.endMs <= duration)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val modifier = Modifier.size(44.dp)
                        if (track.source == "soundcloud") RemoteArtworkImage(track.artworkUri, null, modifier)
                        else ArtworkImage(track.artworkUri, null, modifier)
                        Column {
                            Text(row.name, style = MaterialTheme.typography.titleSmall)
                            Text(track.title, style = MaterialTheme.typography.bodyMedium)
                            val timestamp = if (row.createdAt > 0) " · ${date.format(java.util.Date(row.createdAt))}" else ""
                            Text(mark(row.startMs, row.endMs) + timestamp, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (!canPlay) Text("Для запуска нужна доступная дорожка с перемоткой и подходящей длительностью.",
                        style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(enabled = canPlay, onClick = { vm.player.playMoment(track, row, false); close() }) { Text("Играть") }
                        if (row.endMs != null) TextButton(enabled = canPlay, onClick = {
                            vm.player.playMoment(track, row, true); close()
                        }) { Text("Повторять") }
                        if (row.endMs != null && track.source != "moment") TextButton(onClick = { vm.saveFavoriteMoment(track, row) }) { Text("В избранное") }
                        TextButton(onClick = { editing = track to row }) { Text("Действия") }
                    }
                }
            }
        }
        editing?.let { (track, moment) -> RangeDialog(vm, track, initialMoment = moment) { editing = null } }
    }
}


@Composable
private fun RediscoverDialog(vm: AppViewModel, close: () -> Unit) {
    val rows by remember(vm) { vm.forgottenTracks() }.collectAsStateWithLifecycle(null)
    val candidates = rows.orEmpty()
    var naming by remember { mutableStateOf(false) }
    val date = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM) }
    ToolList(Tool.Rediscover.label, close) {
        item {
            when {
                rows == null -> CircularProgressIndicator()
                candidates.isEmpty() -> Text("Здесь появятся треки, которые запускались хотя бы три раза и давно не звучали.")
                else -> {
                    Text("Треки из истории, которые не запускались минимум 30 дней.")
                    TextButton(onClick = { vm.player.playTracks(candidates.map { it.track }, 0); close() }) { Text("Играть подборку") }
                    TextButton(onClick = { naming = true }) { Text("Сохранить плейлист") }
                }
            }
        }
        items(candidates, key = { it.track.id }) { row ->
            Text(row.track.title)
            Text("Запусков: ${row.starts} · ${date.format(java.util.Date(row.lastPlayed))}",
                style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = { vm.playTrack(row.track); close() }) { Text("Играть") }
                TextButton(onClick = { vm.hideForgotten(row.track.id) }) { Text("Скрыть") }
            }
        }
        item { TextButton(onClick = vm::showHiddenForgotten) { Text("Вернуть скрытые предложения") } }
    }
    if (naming) NameDialog("Сохранить подборку", Tool.Rediscover.label, "Сохранить", onConfirm = {
        vm.savePlaylistSnapshot(it, candidates.map { row -> row.track })
        naming = false
    }, onDismiss = { naming = false })
}
