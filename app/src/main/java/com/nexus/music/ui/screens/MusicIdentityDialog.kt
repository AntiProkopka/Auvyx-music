package com.nexus.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.music.AppViewModel
import com.nexus.music.data.db.IdentityStats
import com.nexus.music.data.db.TrackEntity
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun MusicIdentityDialog(
    vm: AppViewModel,
    track: TrackEntity? = null,
    artist: AppViewModel.ArtistTarget? = null,
    onClose: () -> Unit
) {
    var period by remember { mutableIntStateOf(0) }
    val sinceDay = remember(period) {
        val today = LocalDate.now()
        when (period) {
            1 -> today.minusDays(29).toEpochDay()
            2 -> today.minusDays(364).toEpochDay()
            else -> Long.MIN_VALUE
        }
    }
    val sinceMs = remember(sinceDay) {
        if (sinceDay == Long.MIN_VALUE) Long.MIN_VALUE
        else LocalDate.ofEpochDay(sinceDay).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
    val stats by remember(vm, track?.id, artist, sinceDay) {
        vm.identityStatistics(sinceMs, sinceDay, track?.id, artist)
    }.collectAsStateWithLifecycle(initialValue = null)
    val title = when {
        track != null -> "Статистика трека"
        artist != null -> "Статистика автора"
        else -> "Music Identity"
    }
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowLeft, "Назад") }
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        Text(
                            track?.title ?: artist?.name ?: "Твоя музыка в цифрах",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
                            .background(colors.surfaceContainerLow).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("Всё время", "Месяц", "Год").forEachIndexed { index, label ->
                            val selected = period == index
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(50))
                                    .background(if (selected) colors.primary else androidx.compose.ui.graphics.Color.Transparent)
                                    .clickable { period = index }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) colors.onPrimary else colors.onSurfaceVariant)
                            }
                        }
                    }
                    val current = stats
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IdentityMetric("Время", current?.listenedMs?.let(::listeningTimeText) ?: "—", Modifier.weight(1f))
                        IdentityMetric("Прослушивания", current?.starts?.toString() ?: "—", Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IdentityMetric("Достижения", current?.achievements?.let { "$it / 3" } ?: "—", Modifier.weight(1f))
                        IdentityMetric(if (track != null) "В повторе" else "Треки",
                            current?.let { if (track != null) it.maxStartsForTrack.toString() else it.distinctTracks.toString() } ?: "—",
                            Modifier.weight(1f))
                    }
                    Text("Время учитывается с этой версии. Старые запуски не превращаются в выдуманные минуты.",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (current == null) CircularProgressIndicator()
                    else IdentityActivity(current)
                    Text("Достижения", style = MaterialTheme.typography.titleLarge)
                    IdentityAchievement("Музыкальный путь", "Первое прослушивание",
                        current?.let { it.starts > 0 }, com.nexus.music.R.drawable.glass_history)
                    IdentityAchievement("На повторе", "Три запуска одного трека",
                        current?.let { it.maxStartsForTrack >= 3 }, com.nexus.music.R.drawable.glass_heartfill)
                    IdentityAchievement("Свой звук", "Активный Sound DNA",
                        current?.hasSoundProfile, com.nexus.music.R.drawable.glass_equalizer)
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

private fun listeningTimeText(millis: Long): String {
    val minutes = millis / 60_000
    return when {
        minutes == 0L -> "${millis / 1_000} с"
        minutes < 60 -> "$minutes мин"
        else -> "${minutes / 60} ч ${minutes % 60} мин"
    }
}

@Composable
private fun IdentityMetric(label: String, value: String, modifier: Modifier) {
    Card(modifier, shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
private fun IdentityActivity(stats: IdentityStats) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Активность", style = MaterialTheme.typography.titleMedium)
            if (stats.days.isEmpty()) Text("Статистика появится после прослушиваний",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            else {
                val rows = stats.days.take(7).reversed()
                val useTime = rows.any { it.listenedMs > 0 }
                val largest = rows.maxOf { if (useTime) it.listenedMs else it.starts }.coerceAtLeast(1)
                val format = DateTimeFormatter.ofPattern("d MMM", Locale("ru"))
                rows.forEach { row ->
                    val value = if (useTime) row.listenedMs else row.starts
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(LocalDate.ofEpochDay(row.day).format(format),
                            modifier = Modifier.width(58.dp), style = MaterialTheme.typography.labelSmall)
                        Box(Modifier.weight(1f).height(7.dp).background(
                            MaterialTheme.colorScheme.onSurface.copy(alpha = .10f), RoundedCornerShape(50))) {
                            if (value > 0) Box(Modifier.fillMaxWidth((value.toFloat() / largest).coerceIn(0f, 1f))
                                .fillMaxHeight().background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)))
                        }
                        Text(if (useTime) listeningTimeText(value) else value.toString(),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun IdentityAchievement(title: String, description: String, unlocked: Boolean?, icon: Int) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(icon), null, Modifier.size(22.dp),
                tint = if (unlocked == true) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(description, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(when (unlocked) { true -> "Открыто"; false -> "Не открыто"; null -> "—" },
                style = MaterialTheme.typography.labelSmall,
                color = if (unlocked == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
