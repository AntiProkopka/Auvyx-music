package com.nexus.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nexus.music.AppViewModel
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.data.db.TrackMoment

/**
 * Actions offered right after a moment is saved: keep it as a separate favourite record, limit
 * the original track to it, or just keep the moment.
 */
@Composable
internal fun MomentActionsSheet(
    vm: AppViewModel,
    track: TrackEntity,
    moment: TrackMoment,
    onDismiss: () -> Unit
) {
    val end = moment.endMs
    val length = if (end != null) end - moment.startMs else 0L
    AuvyxSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Использовать момент", style = MaterialTheme.typography.headlineSmall)
            Text(
                buildString {
                    append(track.title)
                    append(" · ")
                    append(formatTime(moment.startMs))
                    if (end != null) { append(" – "); append(formatTime(end)) }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Выбранный фрагмент", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium)
            if (length > 0) Text(formatTime(length), style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
        }
        SheetAction(
            com.nexus.music.R.drawable.glass_heartfill,
            "В избранное отдельным треком",
            hint = "Фрагмент появится в медиатеке"
        ) {
            vm.saveFavoriteMoment(track, moment)
            onDismiss()
        }
        SheetAction(
            com.nexus.music.R.drawable.glass_lyrics,
            "Играть только этот момент",
            hint = "Остальные участки трека пропускаются"
        ) {
            vm.saveTrackTools { vm.trackTools.restrictToMoment(moment) }
            vm.player.playMoment(track, moment, false)
            onDismiss()
        }
        Button(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
        ) { Text("Только сохранить момент") }
        Text(
            "Изменения можно отменить в редакторе",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
