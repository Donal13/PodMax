package com.donnydon.podmax.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.donnydon.podmax.AppContainer
import com.donnydon.podmax.ui.components.MiniPlayer
import com.donnydon.podmax.ui.screens.BookmarksScreen
import com.donnydon.podmax.ui.screens.DiscoverScreen
import com.donnydon.podmax.ui.screens.DownloadsScreen
import com.donnydon.podmax.ui.screens.EpisodeScreen
import com.donnydon.podmax.ui.screens.FolderScreen
import com.donnydon.podmax.ui.screens.FoldersScreen
import com.donnydon.podmax.ui.screens.HistoryScreen
import com.donnydon.podmax.ui.screens.LatestScreen
import com.donnydon.podmax.ui.screens.LibraryScreen
import com.donnydon.podmax.ui.screens.PlayerScreen
import com.donnydon.podmax.ui.screens.PodcastScreen
import com.donnydon.podmax.ui.screens.PreviewScreen
import com.donnydon.podmax.ui.screens.QueueScreen
import com.donnydon.podmax.ui.screens.RecommendedScreen
import com.donnydon.podmax.ui.screens.SettingsScreen
import com.donnydon.podmax.ui.screens.WantedEpisode
import com.donnydon.podmax.work.Notifications
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private data class Tab(val route: String, val label: String, val icon: ImageVector, val selected: ImageVector)

private val tabs = listOf(
    Tab(Routes.LIBRARY, "Library", Icons.Outlined.GridView, Icons.Filled.GridView),
    Tab(Routes.LATEST, "New", Icons.Outlined.NewReleases, Icons.Filled.NewReleases),
    Tab(Routes.QUEUE, "Up Next", Icons.AutoMirrored.Outlined.PlaylistPlay, Icons.AutoMirrored.Filled.PlaylistPlay),
    Tab(Routes.DOWNLOADS, "Downloads", Icons.Outlined.DownloadForOffline, Icons.Filled.DownloadForOffline),
    Tab(Routes.DISCOVER, "Discover", Icons.Outlined.Explore, Icons.Filled.Explore),
)

@Composable
fun PodMaxAppUi(container: AppContainer, intents: MutableStateFlow<Intent?>) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val actions = remember(nav) { EpisodeActions(context, container, scope, snackbar, nav) }

    CompositionLocalProvider(
        LocalContainer provides container,
        LocalNav provides nav,
        LocalSnackbar provides snackbar,
        LocalActions provides actions,
    ) {
        val pending by intents.collectAsStateWithLifecycle()
        LaunchedEffect(pending) {
            val intent = pending ?: return@LaunchedEffect
            intents.value = null
            handleIntent(intent, nav)
        }
        NotificationPermission(container)

        val entry by nav.currentBackStackEntryAsState()
        val route = entry?.destination?.route
        val isTopLevel = tabs.any { it.route == route }
        val queueCount by container.db.queueDao().observeCount().collectAsStateWithLifecycle(0)

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (route != Routes.PLAYER) {
                    Column {
                        MiniPlayer(onOpen = { nav.navigate(Routes.PLAYER) { launchSingleTop = true } })
                        if (isTopLevel) {
                            NavigationBar {
                                tabs.forEach { tab ->
                                    val selected = route == tab.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { nav.navigateToTab(tab.route) },
                                        icon = {
                                            if (tab.route == Routes.QUEUE && queueCount > 0) {
                                                BadgedBox(badge = { Badge { Text("$queueCount") } }) {
                                                    Icon(if (selected) tab.selected else tab.icon, null)
                                                }
                                            } else {
                                                Icon(if (selected) tab.selected else tab.icon, null)
                                            }
                                        },
                                        label = { Text(tab.label, maxLines = 1) },
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                        }
                    }
                }
            },
        ) { padding ->
            NavHost(
                navController = nav,
                startDestination = Routes.LIBRARY,
                modifier = Modifier.padding(padding),
                enterTransition = { fadeIn(tween(200)) },
                exitTransition = { fadeOut(tween(200)) },
            ) {
                composable(Routes.LIBRARY) { LibraryScreen() }
                composable(Routes.LATEST) { LatestScreen() }
                composable(Routes.QUEUE) { QueueScreen() }
                composable(Routes.DOWNLOADS) { DownloadsScreen() }
                composable(Routes.DISCOVER) { DiscoverScreen() }
                composable(Routes.HISTORY) { HistoryScreen() }
                composable(Routes.BOOKMARKS) { BookmarksScreen() }
                composable(Routes.FOLDERS) { FoldersScreen() }
                composable(
                    Routes.FOLDER,
                    arguments = listOf(navArgument("name") { type = NavType.StringType; nullable = true; defaultValue = null }),
                ) { FolderScreen(it.arguments?.getString("name")) }
                composable(Routes.SETTINGS) { SettingsScreen() }
                composable(
                    Routes.PODCAST,
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) { PodcastScreen(it.arguments?.getLong("id") ?: -1) }
                composable(
                    Routes.PREVIEW,
                    arguments = listOf(
                        navArgument("url") { type = NavType.StringType; defaultValue = "" },
                        navArgument("guid") { type = NavType.StringType; defaultValue = "" },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                        navArgument("date") { type = NavType.LongType; defaultValue = 0L },
                    ),
                ) {
                    val args = it.arguments
                    val guid = args?.getString("guid").orEmpty()
                    PreviewScreen(
                        args?.getString("url").orEmpty(),
                        if (guid.isEmpty()) null
                        else WantedEpisode(guid, args?.getString("title").orEmpty(), args?.getLong("date") ?: 0),
                    )
                }
                composable(
                    Routes.RECOMMENDED,
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) { RecommendedScreen(it.arguments?.getLong("id") ?: -1) }
                composable(
                    Routes.EPISODE,
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) { EpisodeScreen(it.arguments?.getLong("id") ?: -1) }
                composable(
                    Routes.PLAYER,
                    enterTransition = { slideInVertically(tween(300)) { it } },
                    exitTransition = { fadeOut(tween(150)) },
                    popEnterTransition = { fadeIn(tween(150)) },
                    popExitTransition = { slideOutVertically(tween(300)) { it } },
                ) { PlayerScreen() }
            }
        }
    }
}

fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun handleIntent(intent: Intent, nav: NavHostController) {
    when (intent.getStringExtra(Notifications.EXTRA_DESTINATION)) {
        Notifications.DEST_PLAYER -> {
            nav.navigate(Routes.PLAYER) { launchSingleTop = true }
            return
        }
        Notifications.DEST_LATEST -> {
            nav.navigateToTab(Routes.LATEST)
            return
        }
        Notifications.DEST_DOWNLOADS -> {
            nav.navigateToTab(Routes.DOWNLOADS)
            return
        }
    }
    val url = when (intent.action) {
        Intent.ACTION_VIEW -> intent.dataString
        Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
            Regex("""(https?|itpc|pcast|podcast|feed)://\S+""").find(text)?.value
        }
        else -> null
    }
    if (!url.isNullOrBlank()) nav.navigate(Routes.preview(url))
}

@Composable
private fun NotificationPermission(container: AppContainer) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(settings.loaded, settings.askedNotificationPermission) {
        if (settings.loaded && !settings.askedNotificationPermission) {
            scope.launch { container.settings.setAskedNotificationPermission() }
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
