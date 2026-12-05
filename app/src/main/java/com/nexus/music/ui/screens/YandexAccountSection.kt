package com.nexus.music.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nexus.music.data.yandex.YandexAuth
import com.nexus.music.data.yandex.YandexMusic
import com.nexus.music.ui.theme.frosted
import com.nexus.music.ui.theme.isGlass

/**
 * Sign-in for Yandex Music.
 *
 * Yandex only issues full-length streams to an authenticated account, so this is the one place
 * where a credential enters the app. It is encrypted with an Android Keystore key and shown
 * masked; the raw value is never written to disk or logged.
 */
@Composable
internal fun YandexAccountSection() {
    val context = LocalContext.current
    var signedIn by remember { mutableStateOf(YandexMusic.isAuthorized) }
    var value by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth().frosted(MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Яндекс Музыка", style = MaterialTheme.typography.titleMedium)
            Text(
                if (signedIn) "Вход выполнен. Доступны полные треки."
                else "Вход не выполнен. Без аккаунта Яндекс отдаёт только 30-секундные фрагменты.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = value,
                onValueChange = { value = it.trim(); status = null },
                singleLine = true,
                label = { Text("OAuth-токен") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            status?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Button(
                shapes = ButtonDefaults.shapes(),
                enabled = value.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    runCatching {
                        YandexAuth.save(context, value)
                        YandexMusic.token = YandexAuth.token(context)
                        check(YandexMusic.isAuthorized) { "Токен не сохранился" }
                    }.onSuccess {
                        signedIn = true
                        value = ""
                        status = "Токен сохранён"
                    }.onFailure {
                        status = "Не удалось сохранить токен"
                    }
                }
            ) { Text("Сохранить") }
            if (signedIn) {
                OutlinedButton(
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        YandexAuth.clear(context)
                        YandexMusic.token = null
                        signedIn = false
                        status = null
                    }
                ) { Text("Выйти") }
            }
        }
    }
}
