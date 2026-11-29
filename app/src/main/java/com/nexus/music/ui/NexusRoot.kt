package com.nexus.music.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.material.icons.filled.SkipPrevious
import dev.chrisbanes.haze.*
import com.nexus.music.R
import com.nexus.music.ui.theme.*
import com.nexus.music.ui.components.BrandIcon
import com.nexus.music.ui.components.rememberArtworkAccent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nexus.music.AppViewModel
import com.nexus.music.ui.screens.HomeScreen
import com.nexus.music.ui.screens.LibraryScreen
import com.nexus.music.ui.screens.PlayerScreen
import com.nexus.music.ui.screens.PlaylistScreen
import com.nexus.music.ui.screens.SearchScreen
import com.nexus.music.ui.screens.SettingsScreen

internal val LocalTransition = staticCompositionLocalOf<SharedTransitionScope?> { null }
internal val LocalVisibility = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

@Composable
internal fun Modifier.sharedCover(): Modifier {
    val transition = LocalTransition.current ?: return this
    val visibility = LocalVisibility.current ?: return this
    return with(transition) { this@sharedCover.sharedElement(rememberSharedContentState("playing-cover"), visibility) }
}

internal val LocalBottomBarPadding = staticCompositionLocalOf { 0.dp }

private data class NavItem(val route: String, val label: String, val icon: ImageVector, val glassIcon: Int)

private val navItems = listOf(
    NavItem("home", "Главная", Icons.Default.Home, R.drawable.glass_home),
    NavItem("search", "Поиск", Icons.Default.Search, R.drawable.glass_search),
    NavItem("library", "Медиатека", Icons.Default.LibraryMusic, R.drawable.glass_library),
    NavItem("settings", "Настройки", Icons.Default.Settings, R.drawable.glass_settings)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NexusRoot(vm: AppViewModel) {
    val relink by vm.relinkTarget.collectAsStateWithLifecycle()
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        relink?.let { if (uri != null) vm.relink(it, uri) }
        vm.relinkTarget.value = null
    }
    LaunchedEffect(relink) { if (relink != null) picker.launch(arrayOf("audio/*", "application/ogg")) }
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val snackbar = remember { SnackbarHostState() }
    val player by vm.player.state.collectAsStateWithLifecycle()

    val openPlayer: () -> Unit = {
        vm.albumTarget.value = null
        vm.artistTarget.value = null
        nav.navigate("player") { launchSingleTop = true }
    }

    val title = when {
        route == "home" -> "auvyx"
        route == "search" -> if (isGlass) "search" else "Поиск"
        route == "library" -> "Медиатека"
        route == "settings" -> "Настройки"
        route?.startsWith("playlist") == true -> "Плейлист"
        route == "player" -> "Сейчас играет"
        else -> "auvyx"
    }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(vm.player) { vm.player.errors.collect { snackbar.showSnackbar(it) } }

    val glass = isGlass
    val quality by vm.glassQuality.collectAsStateWithLifecycle()
    val keyboardVisible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val live = glass && quality.liveBackdrop && android.os.Build.VERSION.SDK_INT >= 31
    val backdrop = if (live) rememberHazeState() else null
    val lamp = remember { mutableStateOf(Offset.Unspecified) }
    val playingArt = if (glass) artworkBitmap(player.artworkUri) else null
    LaunchedEffect(player.mediaId, route) { if (player.mediaId == null) lamp.value = Offset.Unspecified }
    val primary = MaterialTheme.colorScheme.primary
    val readyColor = if (glass) rememberArtworkAccent(playingArt) else null
    var lastColor by remember { mutableStateOf(Color.Transparent) }
    LaunchedEffect(readyColor, player.artworkUri) {
        if (readyColor != null || player.artworkUri.isNullOrBlank()) lastColor = readyColor ?: Color.Transparent
    }
    val artLight = animateColorAsState(lastColor, tween(420), label = "Cover light")
    SharedTransitionLayout {
        CompositionLocalProvider(LocalPhotos provides if (glass) loadPhotoCatalog() else emptyMap(), LocalBackdrop provides backdrop, LocalLamp provides lamp,
            LocalArtLight provides artLight, LocalGlassQuality provides quality, LocalTransition provides if (glass) this else null) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                if (glass) Box(Modifier.fillMaxSize().then(if (backdrop != null) Modifier.hazeSource(backdrop, zIndex = 0f) else Modifier).background(MaterialTheme.colorScheme.background)) {
                    GlassWallpaper(vm)
                    val shade = MaterialTheme.colorScheme.background
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        0f to shade.copy(alpha = .76f),
                        .40f to shade.copy(alpha = .52f),
                        .73f to shade.copy(alpha = .54f),
                        1f to shade.copy(alpha = .86f)
                    )))
                    AtmosphericLight(route == "player")
                }
                Scaffold(
                    modifier = Modifier.imePadding(),
                    containerColor = Color.Transparent,
                    snackbarHost = { SnackbarHost(snackbar) },
                    topBar = {
                        if (route != "player" && !(route == "search" && !glass) && !(route == "library" && glass) && route?.startsWith("playlist") != true) {
                            if (glass) {
                                Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                    .padding(horizontal = 19.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (route == "home") {
                                        androidx.compose.foundation.Image(painterResource(R.drawable.auvyx_default_icon), null,
                                            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)))
                                        Spacer(Modifier.width(10.dp))
                                    }
                                    Text(title, style = if (route == "home") MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium)
                                }
                            } else CenterAlignedTopAppBar(
                                title = {
                                    Text(
                                        title,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                                    containerColor = if (glass) Color.Transparent else MaterialTheme.colorScheme.background,
                                    titleContentColor = MaterialTheme.colorScheme.onBackground
                                )
                            )
                        }
                    },
                    bottomBar = {
                        AnimatedVisibility(visible = route != "player" && !(route == "search" && keyboardVisible), exit = fadeOut(tween(210)), enter = fadeIn(tween(240))) {
                            val miniVisibility = this
                            Column(
                                modifier = Modifier.fillMaxWidth()
                                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (player.mediaId != null) CompositionLocalProvider(LocalVisibility provides miniVisibility) { MiniPlayer(vm, onOpen = openPlayer) }
                                if (glass) {
                                    Row(Modifier.fillMaxWidth().height(56.dp).frosted(CircleShape, GlassRole.Dock).testTag("bottom-dock"),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        navItems.forEach { item ->
                                            val active = route == item.route || (item.route == "library" && route?.startsWith("playlist") == true)
                                            val color by animateColorAsState(if (active) primary else MaterialTheme.colorScheme.onSurfaceVariant, tween(180))
                                            Box(Modifier.weight(1f).fillMaxHeight().testTag("nav-${item.route}")
                                                .selectable(active, role = androidx.compose.ui.semantics.Role.Tab) {
                                                    vm.albumTarget.value = null
                                                    vm.artistTarget.value = null
                                                    navigateTo(nav, item.route)
                                                }, contentAlignment = Alignment.Center) {
                                                Icon(painterResource(item.glassIcon), item.label, tint = color)
                                                if (active) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                                                    .size(20.dp, 3.dp).clip(CircleShape).background(primary))
                                            }
                                        }
                                    }
                                } else NavigationBar(
                                    modifier = Modifier.clip(MaterialTheme.shapes.extraLarge)
                                        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 1f))
                                        .testTag("bottom-dock"),
                                    windowInsets = WindowInsets(0, 0, 0, 0),
                                    containerColor = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    tonalElevation = 0.dp
                                ) {
                                    navItems.forEach { item ->
                                        val selected = route == item.route || (item.route == "library" && route?.startsWith("playlist") == true)
                                        NavigationBarItem(
                                            modifier = Modifier.testTag("nav-${item.route}"),
                                            selected = selected,
                                            colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                                                indicatorColor = primary,
                                                selectedIconColor = MaterialTheme.colorScheme.onPrimary
                                            ),
                                            onClick = { vm.albumTarget.value = null; vm.artistTarget.value = null; navigateTo(nav, item.route) },
                                            icon = { Icon(item.icon, contentDescription = item.label) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { padding ->
                    val artist by vm.artistTarget.collectAsStateWithLifecycle()
                    val album by vm.albumTarget.collectAsStateWithLifecycle()
                    val direction = LocalLayoutDirection.current
                    val bottomPadding = padding.calculateBottomPadding()
                    // Keep the viewport behind the transparent controls and reserve room at the end of scrolling.
                    CompositionLocalProvider(LocalBottomBarPadding provides if (route == "player") 0.dp else bottomPadding) {
                        Box(Modifier.padding(
                            start = padding.calculateStartPadding(direction),
                            top = padding.calculateTopPadding(),
                            end = padding.calculateEndPadding(direction),
                            bottom = if (route == "player") bottomPadding else 0.dp
                        ).fillMaxSize().then(if (backdrop != null) Modifier.hazeSource(backdrop, zIndex = 1f) else Modifier)) {
                            val motion = MaterialTheme.motionScheme
                            NavHost(
                                navController = nav,
                                startDestination = "home",
                                enterTransition = { fadeIn(motion.defaultEffectsSpec()) },
                                exitTransition = { fadeOut(motion.fastEffectsSpec()) }
                            ) {
                                composable("home") { HomeScreen(vm) }
                                composable("search") { SearchScreen(vm) }
                                composable("library") { LibraryScreen(vm, onOpenPlaylist = { id -> nav.navigate("playlist/$id") },
                                    onOpenSmartPlaylist = { id -> nav.navigate("playlist-smart/${android.net.Uri.encode(id)}") }) }
                                composable("settings") { SettingsScreen(vm) }
                                composable(route = "playlist/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                                    PlaylistScreen(vm, entry.arguments?.getLong("id") ?: 0L, onBack = { nav.popBackStack() })
                                }
                                composable("playlist-smart/{id}") { entry ->
                                    val id = entry.arguments?.getString("id").orEmpty()
                                    com.nexus.music.ui.screens.SmartPlaylistScreen(vm, id) { nav.popBackStack() }
                                }
                                composable("player") { CompositionLocalProvider(LocalVisibility provides this) { PlayerScreen(vm, onClose = { nav.popBackStack() }) } }
                            }
                            AnimatedContent(album, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                                label = "Album page") { target -> if (target != null) {
                                androidx.activity.compose.BackHandler(enabled = artist == null && album == target) { vm.albumTarget.value = null }
                                Surface(Modifier.fillMaxSize(), color = if (glass) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surface) {
                                    androidx.compose.runtime.key(target) { com.nexus.music.ui.screens.AlbumScreen(vm, target) }
                                }
                            }
                            }
                            AnimatedContent(artist, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                                label = "Artist page") { target -> if (target != null) {
                                androidx.activity.compose.BackHandler(enabled = artist == target) { vm.artistTarget.value = null }
                                Surface(Modifier.fillMaxSize(), color = if (glass) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surface) {
                                    Box(Modifier.fillMaxSize()) {
                                        if (glass) {
                                            GlassWallpaper(vm)
                                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = .60f)))
                                        }
                                        androidx.compose.runtime.key(target) {
                                            com.nexus.music.ui.screens.ArtistScreen(vm, target, onOpenPlayer = openPlayer)
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }
            }
        }
    }
    val replacementRequest by vm.player.replacementRequest.collectAsStateWithLifecycle()
    LaunchedEffect(replacementRequest) {
        replacementRequest?.let { vm.offerReplacement(it); vm.player.replacementRequest.value = null }
    }
    val replacement by vm.smartReplaceTarget.collectAsStateWithLifecycle()
    replacement?.let { track -> com.nexus.music.ui.components.SmartReplaceDialog(vm, track) { vm.smartReplaceTarget.value = null } }
    com.nexus.music.ui.components.TrackToolsHost(vm)
    FirstRunNicknameDialog(vm)
}

@Composable
private fun FirstRunNicknameDialog(vm: AppViewModel) {
    val nickname by vm.nickname.collectAsStateWithLifecycle()
    val ready by vm.nicknameReady.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf("") }
    if (ready && nickname == null) {
        AlertDialog(
            modifier = Modifier.frosted(MaterialTheme.shapes.extraLarge, GlassRole.Panel),
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
            onDismissRequest = {},
            title = { Text("Как к вам обращаться?") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(32) },
                    singleLine = true,
                    label = { Text("Имя или никнейм") },
                    placeholder = { Text("Например, Alex") }
                )
            },
            dismissButton = { TextButton(onClick = { vm.setNickname("") }) { Text("Пропустить") } },
            confirmButton = {
                Button(onClick = { vm.setNickname(draft) }, enabled = draft.isNotBlank()) {
                    Text("Продолжить")
                }
            }
        )
    }
}

private fun navigateTo(nav: NavHostController, route: String) {
    nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun MiniPlayer(vm: AppViewModel, onOpen: () -> Unit) {
    val s by vm.player.state.collectAsStateWithLifecycle()
    val pos by vm.player.position.collectAsStateWithLifecycle()
    val duration = s.durationMs.coerceAtLeast(1L)

    Column(
        Modifier.fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .then(if (isGlass) Modifier.frosted(MaterialTheme.shapes.large, GlassRole.Mini) else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh))
            .clickable(interactionSource = null, indication = ripple(), onClick = onOpen)
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isGlass) {
                val lamp = LocalLamp.current
                ArtTile(s.artworkUri, "Обложка", Modifier.size(46.dp).sharedCover().onGloballyPositioned {
                    lamp.value = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f)
                })
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(s.title.ifBlank { "Ничего не играет" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (isGlass) IconButton(onClick = vm.player::previous) {
                BrandIcon(R.drawable.glass_previous, Icons.Default.SkipPrevious, "Предыдущий")
            }
            IconButton(onClick = { vm.player.togglePlayPause() }) {
                BrandIcon(if (s.showPause) R.drawable.glass_pause else R.drawable.glass_play, if (s.showPause) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = if (s.showPause) "Пауза" else "Играть")
            }
            IconButton(onClick = { vm.player.next() }) { BrandIcon(R.drawable.glass_next, Icons.Default.SkipNext, contentDescription = "Следующий") }
        }
        com.nexus.music.ui.components.ClassicMiniProgress(
            progress = (pos.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)
        )
    }
}
