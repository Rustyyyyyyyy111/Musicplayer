package com.laughing.musicplayer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.laughing.musicplayer.core.model.TelegramChatType
import com.laughing.musicplayer.core.model.UnifiedSearchTab
import com.laughing.musicplayer.data.youtube.YouTubeCollectionResult
import com.laughing.musicplayer.data.youtube.YouTubeSearchTab
import com.laughing.musicplayer.ui.components.AppleMusicSurfaceBackground
import com.laughing.musicplayer.ui.components.FirstLaunchPermissionsDialog
import com.laughing.musicplayer.ui.components.FloatingMiniPlayer
import com.laughing.musicplayer.ui.screens.ActivityLogsScreen
import com.laughing.musicplayer.ui.screens.CarModeScreen
import com.laughing.musicplayer.ui.screens.DownloadsManagerScreen
import com.laughing.musicplayer.ui.screens.EqualizerScreen
import com.laughing.musicplayer.ui.screens.LibraryScreen
import com.laughing.musicplayer.ui.screens.ListenNowScreen
import com.laughing.musicplayer.ui.screens.NowPlayingSheet
import com.laughing.musicplayer.ui.screens.SearchScreen
import com.laughing.musicplayer.ui.screens.SettingsScreen
import com.laughing.musicplayer.ui.screens.TelegramAuthScreen
import com.laughing.musicplayer.ui.screens.TelegramSourcePickerScreen
import com.laughing.musicplayer.ui.screens.TopicTracksScreen
import com.laughing.musicplayer.ui.screens.YouTubeAuthScreen
import com.laughing.musicplayer.ui.screens.YouTubePlaylistDetailScreen
import com.laughing.musicplayer.ui.theme.AppleMotion
import com.laughing.musicplayer.ui.theme.LocalMusicPlayerColors
import com.laughing.musicplayer.ui.theme.MusicPlayerTheme
import com.laughing.musicplayer.ui.theme.rememberReducedMotionEnabled
import com.laughing.musicplayer.ui.viewmodel.MusicPlayerViewModel
import kotlinx.serialization.Serializable

@Serializable object ListenNowRoute
@Serializable object LibraryRoute
@Serializable object SearchRoute
@Serializable object SettingsRoute
@Serializable object TelegramAuthRoute
@Serializable object YouTubeAuthRoute
@Serializable data class TelegramSourcePickerRoute(val filterTypeName: String? = null)
@Serializable data class TopicTracksRoute(val chatId: Long, val threadId: Long, val topicTitle: String)
@Serializable data class YouTubePlaylistDetailRoute(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val url: String,
    val kindName: String
)
@Serializable object EqualizerRoute
@Serializable object DownloadsRoute
@Serializable object CarModeRoute
@Serializable object ActivityLogsRoute

private data class BottomNavTab(
    val label: String,
    val icon: ImageVector,
    val route: Any,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    private var widgetTrackTrigger by mutableStateOf<Pair<Long, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        System.err.println("DBG_LIFE Act.onCreate act=${this.hashCode()} app=${application.hashCode()} db=${(application as MusicPlayerApplication).container.database.hashCode()} open=${(application as MusicPlayerApplication).container.database.isOpen}")
        enableEdgeToEdge()
        intent?.getStringExtra("widget_play_track_id")?.takeIf { it.isNotBlank() }?.let { id ->
            widgetTrackTrigger = System.nanoTime() to id
        }
        setContent {
            val vm: MusicPlayerViewModel = viewModel(
                factory = remember(application) {
                    ViewModelProvider.AndroidViewModelFactory(application)
                }
            )
            LaunchedEffect(Unit) {
                withFrameNanos { }
                vm.onFirstFrameRendered()
            }
            LaunchedEffect(widgetTrackTrigger) {
                val trackId = widgetTrackTrigger?.second
                if (!trackId.isNullOrBlank()) {
                    vm.playTrackByIdFromWidget(trackId)
                    widgetTrackTrigger = null
                }
            }
            MusicPlayerRoot(viewModel = vm)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("widget_play_track_id")?.takeIf { it.isNotBlank() }?.let { id ->
            widgetTrackTrigger = System.nanoTime() to id
        }
    }
}

@Composable
fun MusicPlayerRoot(viewModel: MusicPlayerViewModel) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    val liquidPalette by viewModel.liquidGlassPalette.collectAsStateWithLifecycle()
    val liquidArtwork by viewModel.liquidGlassArtwork.collectAsStateWithLifecycle()
    val permissionsOnboardingCompleted by viewModel.permissionsOnboardingCompleted.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    MusicPlayerTheme(
        themeMode = prefs.themeMode,
        liquidGlassPalette = liquidPalette
    ) {
        val colors = LocalMusicPlayerColors.current
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination
        val isCarMode = currentDestination?.hasRoute<CarModeRoute>() == true

        val primaryTabs = remember {
            listOf(
                BottomNavTab("Nghe nhạc", Icons.Filled.PlayCircle, ListenNowRoute, "nav_listen_now"),
                BottomNavTab("Thư viện", Icons.Filled.LibraryMusic, LibraryRoute, "nav_library"),
                BottomNavTab("Tìm kiếm", Icons.Filled.Search, SearchRoute, "nav_search"),
                BottomNavTab("Cài đặt", Icons.Filled.Settings, SettingsRoute, "nav_settings")
            )
        }

        fun navigateTopTab(route: Any) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        val reducedMotion = rememberReducedMotionEnabled()

        AppleMusicSurfaceBackground(
            artworkUri = playback.currentTrack?.artworkUri,
            blurredArtwork = liquidArtwork
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useNavRail = maxWidth >= 600.dp && !isCarMode

                    Row(modifier = Modifier.fillMaxSize()) {
                        if (useNavRail) {
                            NavigationRail(
                                containerColor = colors.navBarSurface,
                                modifier = Modifier.statusBarsPadding()
                            ) {
                                primaryTabs.forEach { tab ->
                                    val selected = when (tab.route) {
                                        is ListenNowRoute -> currentDestination?.hasRoute<ListenNowRoute>() == true
                                        is LibraryRoute -> currentDestination?.hasRoute<LibraryRoute>() == true
                                        is SearchRoute -> currentDestination?.hasRoute<SearchRoute>() == true
                                        is SettingsRoute -> currentDestination?.hasRoute<SettingsRoute>() == true
                                        else -> false
                                    }
                                    val iconScale by animateFloatAsState(
                                        targetValue = if (selected && !reducedMotion) 1.08f else 1.0f,
                                        animationSpec = tween(
                                            durationMillis = if (reducedMotion) 0 else AppleMotion.ICON_DURATION_MS,
                                            easing = AppleMotion.EaseOut
                                        ),
                                        label = "rail_icon_scale"
                                    )
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateTopTab(tab.route) },
                                        icon = {
                                            Icon(
                                                tab.icon,
                                                contentDescription = tab.label,
                                                modifier = Modifier.scale(iconScale)
                                            )
                                        },
                                        label = { Text(tab.label) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = colors.accent,
                                            selectedTextColor = colors.accent,
                                            unselectedIconColor = colors.textSecondary,
                                            unselectedTextColor = colors.textSecondary,
                                            indicatorColor = colors.accent.copy(alpha = 0.14f)
                                        ),
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }

                        Scaffold(
                            modifier = Modifier.weight(1f).fillMaxSize(),
                            containerColor = Color.Transparent,
                            contentWindowInsets = WindowInsets(0, 0, 0, 0),
                            bottomBar = {
                                if (!isCarMode) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .navigationBarsPadding(),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        AnimatedVisibility(
                                            visible = playback.currentTrack != null && !showNowPlaying,
                                            enter = if (reducedMotion) {
                                                EnterTransition.None
                                            } else {
                                                fadeIn(AppleMotion.navSpec(false)) +
                                                    slideInVertically(AppleMotion.navSpec(false)) { it / 2 }
                                            },
                                            exit = if (reducedMotion) {
                                                ExitTransition.None
                                            } else {
                                                fadeOut(AppleMotion.navSpec(false)) +
                                                    slideOutVertically(AppleMotion.navSpec(false)) { it / 2 }
                                            }
                                        ) {
                                            val currentTrack = playback.currentTrack
                                            MiniPlayerProgressHost(
                                                viewModel = viewModel,
                                                track = currentTrack,
                                                isPlaying = playback.isPlaying,
                                                isBuffering = playback.isBuffering,
                                                fallbackDurationMs = playback.durationMs,
                                                onTap = { showNowPlaying = true },
                                                artworkModifier = Modifier,
                                                modifier = Modifier
                                                    .widthIn(max = 680.dp)
                                                    .padding(bottom = if (useNavRail) 12.dp else 8.dp)
                                            )
                                        }

                                        if (!useNavRail) {
                                            NavigationBar(
                                                containerColor = colors.navBarSurface,
                                                tonalElevation = 0.dp
                                            ) {
                                                primaryTabs.forEach { tab ->
                                                    val selected = when (tab.route) {
                                                        is ListenNowRoute -> currentDestination?.hasRoute<ListenNowRoute>() == true
                                                        is LibraryRoute -> currentDestination?.hasRoute<LibraryRoute>() == true
                                                        is SearchRoute -> currentDestination?.hasRoute<SearchRoute>() == true
                                                        is SettingsRoute -> currentDestination?.hasRoute<SettingsRoute>() == true
                                                        else -> false
                                                    }
                                                    val iconScale by animateFloatAsState(
                                                        targetValue = if (selected && !reducedMotion) 1.08f else 1.0f,
                                                        animationSpec = tween(
                                                            durationMillis = if (reducedMotion) 0 else AppleMotion.ICON_DURATION_MS,
                                                            easing = AppleMotion.EaseOut
                                                        ),
                                                        label = "nav_icon_scale"
                                                    )
                                                    NavigationBarItem(
                                                        selected = selected,
                                                        onClick = { navigateTopTab(tab.route) },
                                                        icon = {
                                                            Icon(
                                                                tab.icon,
                                                                contentDescription = tab.label,
                                                                modifier = Modifier.scale(iconScale)
                                                            )
                                                        },
                                                        label = { Text(tab.label, maxLines = 1) },
                                                        colors = NavigationBarItemDefaults.colors(
                                                            selectedIconColor = colors.accent,
                                                            selectedTextColor = colors.accent,
                                                            unselectedIconColor = colors.textSecondary,
                                                            unselectedTextColor = colors.textSecondary,
                                                            indicatorColor = colors.accent.copy(alpha = 0.14f)
                                                        ),
                                                        modifier = Modifier.testTag(tab.testTag)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(if (!isCarMode) Modifier.statusBarsPadding() else Modifier)
                                    .padding(innerPadding)
                            ) {
                                NavHost(
                                    navController = navController,
                                    startDestination = ListenNowRoute,
                                    enterTransition = {
                                        if (reducedMotion) {
                                            EnterTransition.None
                                        } else if (isTopLevelTab(initialState.destination) && isTopLevelTab(targetState.destination)) {
                                            fadeIn(tween(durationMillis = AppleMotion.ICON_DURATION_MS, easing = AppleMotion.EaseOut))
                                        } else {
                                            fadeIn(AppleMotion.navSpec(false)) +
                                                slideInHorizontally(AppleMotion.navSpec(false)) { it / 16 }
                                        }
                                    },
                                    exitTransition = {
                                        if (reducedMotion) {
                                            ExitTransition.None
                                        } else if (isTopLevelTab(initialState.destination) && isTopLevelTab(targetState.destination)) {
                                            fadeOut(tween(durationMillis = 150, easing = AppleMotion.StandardEase))
                                        } else {
                                            fadeOut(AppleMotion.navSpec(false)) +
                                                slideOutHorizontally(AppleMotion.navSpec(false)) { -it / 20 }
                                        }
                                    },
                                    popEnterTransition = {
                                        if (reducedMotion) {
                                            EnterTransition.None
                                        } else if (isTopLevelTab(initialState.destination) && isTopLevelTab(targetState.destination)) {
                                            fadeIn(tween(durationMillis = AppleMotion.ICON_DURATION_MS, easing = AppleMotion.EaseOut))
                                        } else {
                                            fadeIn(AppleMotion.navSpec(false)) +
                                                slideInHorizontally(AppleMotion.navSpec(false)) { -it / 16 }
                                        }
                                    },
                                    popExitTransition = {
                                        if (reducedMotion) {
                                            ExitTransition.None
                                        } else if (isTopLevelTab(initialState.destination) && isTopLevelTab(targetState.destination)) {
                                            fadeOut(tween(durationMillis = 150, easing = AppleMotion.StandardEase))
                                        } else {
                                            fadeOut(AppleMotion.navSpec(false)) +
                                                slideOutHorizontally(AppleMotion.navSpec(false)) { it / 12 }
                                        }
                                    }
                                ) {
                                composable<ListenNowRoute> {
                                    ListenNowScreen(viewModel = viewModel)
                                }

                                composable<LibraryRoute> {
                                    LibraryScreen(
                                        viewModel = viewModel,
                                        onOpenSearch = { navigateTopTab(SearchRoute) }
                                    )
                                }

                                composable<SearchRoute> {
                                    SearchScreen(
                                        viewModel = viewModel,
                                        onOpenPlaylist = { collection ->
                                            viewModel.openYouTubePlaylist(collection)
                                            navController.navigate(
                                                YouTubePlaylistDetailRoute(
                                                    id = collection.id,
                                                    title = collection.title,
                                                    subtitle = collection.subtitle,
                                                    artworkUrl = collection.artworkUrl,
                                                    url = collection.url,
                                                    kindName = collection.kind.name
                                                )
                                            )
                                        }
                                    )
                                }

                                composable<SettingsRoute> {
                                    SettingsScreen(
                                        viewModel = viewModel,
                                        onOpenTelegramAuth = { navController.navigate(TelegramAuthRoute) },
                                        onOpenYouTubeAuth = { navController.navigate(YouTubeAuthRoute) },
                                        onOpenSourcePicker = { chatType ->
                                            navController.navigate(TelegramSourcePickerRoute(chatType?.name))
                                        },
                                        onOpenYouTubeSearch = {
                                            viewModel.selectSearchTab(UnifiedSearchTab.YOUTUBE_MUSIC)
                                            navigateTopTab(SearchRoute)
                                        },
                                        onOpenEqualizer = { navController.navigate(EqualizerRoute) },
                                        onOpenCarMode = { navController.navigate(CarModeRoute) },
                                        onOpenDownloads = { navController.navigate(DownloadsRoute) },
                                        onOpenActivityLogs = { navController.navigate(ActivityLogsRoute) },
                                        onOpenNowPlaying = {
                                            if (playback.currentTrack != null) {
                                                showNowPlaying = true
                                            } else {
                                                navigateTopTab(LibraryRoute)
                                            }
                                        }
                                    )
                                }

                                composable<TelegramAuthRoute> {
                                    TelegramAuthScreen(
                                        viewModel = viewModel,
                                        onBack = { navController.popBackStack() },
                                        onOpenSourcePicker = { navController.navigate(TelegramSourcePickerRoute()) }
                                    )
                                }

                                composable<YouTubeAuthRoute> {
                                    YouTubeAuthScreen(
                                        viewModel = viewModel,
                                        onBack = { navController.popBackStack() }
                                    )
                                }

                                composable<TelegramSourcePickerRoute> { entry ->
                                    val args = entry.toRoute<TelegramSourcePickerRoute>()
                                    val filter = args.filterTypeName?.let {
                                        runCatching { TelegramChatType.valueOf(it) }.getOrNull()
                                    }
                                    TelegramSourcePickerScreen(
                                        viewModel = viewModel,
                                        initialFilterType = filter,
                                        onBack = { navController.popBackStack() },
                                        onOpenTopicTracks = { chatId, threadId, title ->
                                            navController.navigate(TopicTracksRoute(chatId, threadId, title))
                                        }
                                    )
                                }

                                composable<TopicTracksRoute> { entry ->
                                    val args = entry.toRoute<TopicTracksRoute>()
                                    TopicTracksScreen(
                                        viewModel = viewModel,
                                        chatId = args.chatId,
                                        threadId = args.threadId,
                                        topicTitle = args.topicTitle,
                                        onBack = { navController.popBackStack() }
                                    )
                                }

                                composable<YouTubePlaylistDetailRoute> { entry ->
                                    val args = entry.toRoute<YouTubePlaylistDetailRoute>()
                                    val collection = YouTubeCollectionResult(
                                        id = args.id,
                                        title = args.title,
                                        subtitle = args.subtitle,
                                        artworkUrl = args.artworkUrl,
                                        url = args.url,
                                        kind = runCatching { YouTubeSearchTab.valueOf(args.kindName) }
                                            .getOrDefault(YouTubeSearchTab.PLAYLISTS)
                                    )
                                    YouTubePlaylistDetailScreen(
                                        viewModel = viewModel,
                                        collection = collection,
                                        onBack = { navController.popBackStack() }
                                    )
                                }

                                composable<EqualizerRoute> {
                                    EqualizerScreen(
                                        viewModel = viewModel,
                                        onBack = { navController.popBackStack() }
                                    )
                                }

                                composable<DownloadsRoute> {
                                    DownloadsManagerScreen(
                                        viewModel = viewModel,
                                        onBack = { navController.popBackStack() }
                                    )
                                }

                                composable<CarModeRoute> {
                                    CarModeScreen(
                                        viewModel = viewModel,
                                        onBack = { navController.popBackStack() }
                                    )
                                }

                                composable<ActivityLogsRoute> {
                                    ActivityLogsScreen(
                                        viewModel = viewModel,
                                        onBack = { navController.popBackStack() }
                                    )
                                }
                            }
                        }
                    }
                }

                    // Full-screen Now Playing Overlay with lightweight vertical slide + subtle scale transition
                    AnimatedVisibility(
                        visible = showNowPlaying && playback.currentTrack != null,
                        enter = if (reducedMotion) {
                            EnterTransition.None
                        } else {
                            slideInVertically(AppleMotion.mediaSpec(false)) { (it / 5).coerceAtMost(240) } +
                                scaleIn(initialScale = 0.96f, animationSpec = AppleMotion.mediaSpec(false)) +
                                fadeIn(AppleMotion.mediaSpec(false))
                        },
                        exit = if (reducedMotion) {
                            ExitTransition.None
                        } else {
                            slideOutVertically(AppleMotion.mediaSpec(false)) { (it / 5).coerceAtMost(240) } +
                                scaleOut(targetScale = 0.96f, animationSpec = AppleMotion.mediaSpec(false)) +
                                fadeOut(AppleMotion.mediaSpec(false))
                        }
                    ) {
                        val currentTrack = playback.currentTrack
                        NowPlayingSheet(
                            viewModel = viewModel,
                            onDismiss = { showNowPlaying = false },
                            onOpenEqualizer = {
                                showNowPlaying = false
                                navController.navigate(EqualizerRoute)
                            },
                            artworkSharedModifier = Modifier
                        )
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(
                                bottom = when {
                                    showNowPlaying -> 16.dp
                                    playback.currentTrack != null -> 148.dp
                                    else -> 76.dp
                                }
                            )
                    )
                    if (!permissionsOnboardingCompleted) {
                        FirstLaunchPermissionsDialog(
                            onDismissLater = { viewModel.markPermissionsOnboardingCompleted() },
                            onCompleted = { viewModel.markPermissionsOnboardingCompleted() },
                            onPermissionsRefreshed = { viewModel.refreshPermissionStates() }
                        )
                    }
                }
            }
        }
    }

@Composable
private fun MiniPlayerProgressHost(
    viewModel: MusicPlayerViewModel,
    track: com.laughing.musicplayer.core.model.Track?,
    isPlaying: Boolean,
    isBuffering: Boolean,
    fallbackDurationMs: Long,
    onTap: () -> Unit,
    artworkModifier: Modifier,
    modifier: Modifier = Modifier
) {
    val progressState by viewModel.playbackProgress.collectAsStateWithLifecycle()
    val durationMs = progressState.durationMs.takeIf { it > 0L } ?: fallbackDurationMs
    val progress = if (durationMs > 0L) {
        (progressState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    FloatingMiniPlayer(
        track = track,
        isPlaying = isPlaying,
        isBuffering = isBuffering,
        progress = progress,
        onTap = onTap,
        onTogglePlayPause = { viewModel.togglePlayPause() },
        onSkipNext = { viewModel.skipNext() },
        artworkModifier = artworkModifier,
        modifier = modifier
    )
}

private fun isTopLevelTab(destination: androidx.navigation.NavDestination?): Boolean {
    if (destination == null) return false
    return destination.hasRoute<ListenNowRoute>() ||
        destination.hasRoute<LibraryRoute>() ||
        destination.hasRoute<SearchRoute>() ||
        destination.hasRoute<SettingsRoute>()
}
