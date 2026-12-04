package com.nexus.music.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.nexus.music.AppViewModel

@Composable
internal fun CatalogPage(vm: AppViewModel, url: String, initialTitle: String, onClose: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    val uri = android.net.Uri.parse(url)
    val handler = LocalUriHandler.current
    val supported = uri.scheme == "https" && uri.host in
        setOf("open.spotify.com", "www.youtube.com", "music.youtube.com")
    val destination = if (uri.host == "open.spotify.com") "Spotify" else "YouTube Music"
    val externalUrl = when {
        uri.host == "open.spotify.com" -> url.replace("/embed/", "/")
        uri.host == "www.youtube.com" && uri.path?.startsWith("/embed/") == true ->
            "https://music.youtube.com/watch?v=${android.net.Uri.encode(uri.lastPathSegment.orEmpty())}"
        else -> url
    }
    Column(Modifier.padding(16.dp)) {
        Text(initialTitle, style = MaterialTheme.typography.titleLarge)
        if (supported) TextButton(onClick = { handler.openUri(externalUrl) }) { Text("Открыть в $destination") }
        TextButton(onClick = onClose) { Text("Назад") }
        TextButton(onClick = { vm.toggleCatalogPage(url, initialTitle); onClose() }) { Text("Удалить закладку") }
    }
}
