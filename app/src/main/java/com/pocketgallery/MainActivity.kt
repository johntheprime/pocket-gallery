package com.pocketgallery

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.pocketgallery.ui.albums.AlbumDetailScreen
import com.pocketgallery.ui.albums.AlbumsScreen
import com.pocketgallery.ui.detail.DetailScreen
import com.pocketgallery.ui.gallery.GalleryScreen
import com.pocketgallery.ui.rules.RuleEditorScreen
import com.pocketgallery.ui.rules.RulesScreen
import com.pocketgallery.ui.scan.ScanScreen
import com.pocketgallery.ui.search.SearchScreen
import com.pocketgallery.ui.settings.SettingsScreen
import com.pocketgallery.ui.theme.PocketGalleryTheme

/**
 * Manual navigation (Compose when-based, mirroring earlier Android template): three
 * bottom tabs, plus pushed overlays for album detail and the viewer.
 */
class MainActivity : ComponentActivity() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PocketGalleryTheme {
                PermissionGate(app = application) {
                    MainTabs(application)
                }
            }
        }
    }
}

private enum class Tab { Gallery, Albums, Settings }

/** In-memory nav stack: tab root at bottom, pushed overlays on top. */
private sealed interface Route {
    data object Root : Route
    data class AlbumDetail(val albumId: Long) : Route
    data class Viewer(
        val photoIds: List<Long>,
        val startIndex: Int,
        /** Search query the viewer was opened from (line highlight); null elsewhere. */
        val query: String? = null,
    ) : Route
    data object Scan : Route
    data object Search : Route
    data object Rules : Route
    data class RuleEditor(val ruleId: Long?) : Route
}

@Composable
private fun MainTabs(app: android.app.Application) {
    var tab by remember { mutableStateOf(Tab.Gallery) }
    var bottomBarVisible by remember { mutableStateOf(true) }
    val backStack = remember { androidx.compose.runtime.mutableStateListOf<Route>(Route.Root) }
    val route = backStack.last()
    // Double-tapping the Gallery tab jumps back to the newest photos, wherever
    // the user currently is in the date/position. The tick makes the intent
    // unambiguous even if two jumps happen in quick succession.
    var jumpToLatestTick by remember { mutableLongStateOf(0L) }
    var lastGalleryTapMs by remember { mutableLongStateOf(0L) }
    // The viewer replaces the whole screen below. Keep each route's saveable
    // state (grid scroll position, pager) so returning does not reset it.
    val saveableState = rememberSaveableStateHolder()

    // The viewer is immersive — it renders alone, without the tab bar.
    if (route is Route.Viewer) {
        DetailScreen(
            app = app,
            photoIds = route.photoIds,
            startIndex = route.startIndex,
            highlightQuery = route.query,
            onBack = { backStack.removeLastOrNull() },
        )
        return
    }

    Scaffold(
        bottomBar = {
            androidx.compose.animation.AnimatedVisibility(visible = bottomBarVisible) {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = {
                                val now = System.currentTimeMillis()
                                if (t == Tab.Gallery) {
                                    // Already on the Gallery root + a quick
                                    // second tap → jump to the latest photo.
                                    if (tab == Tab.Gallery &&
                                        route is Route.Root &&
                                        now - lastGalleryTapMs <= 400L
                                    ) {
                                        jumpToLatestTick += 1
                                        lastGalleryTapMs = 0L
                                    } else {
                                        lastGalleryTapMs = now
                                    }
                                }
                                tab = t
                                bottomBarVisible = true
                                backStack.clear()
                                backStack.add(Route.Root)
                            },
                            icon = {
                                Icon(
                                    when (t) {
                                        Tab.Gallery -> Icons.Default.Photo
                                        Tab.Albums -> Icons.Default.PhotoAlbum
                                        Tab.Settings -> Icons.Default.Settings
                                    },
                                    contentDescription = null,
                                )
                            },
                            label = {
                                Text(
                                    stringResource(
                                        when (t) {
                                            Tab.Gallery -> R.string.tab_gallery
                                            Tab.Albums -> R.string.tab_albums
                                            Tab.Settings -> R.string.tab_settings
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        val contentModifier = Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())
        when (route) {
            is Route.Root -> saveableState.SaveableStateProvider("root-$tab") {
                when (tab) {
                    Tab.Gallery -> GalleryScreen(
                        app = app,
                        onOpenViewer = { ids, index ->
                            backStack.add(Route.Viewer(ids, index))
                        },
                        onOpenScan = { backStack.add(Route.Scan) },
                        onOpenSearch = { backStack.add(Route.Search) },
                        onBottomBarVisible = { bottomBarVisible = it },
                        jumpToLatestTick = jumpToLatestTick,
                        modifier = contentModifier,
                    )
                    Tab.Albums -> AlbumsScreen(
                        app = app,
                        onOpenAlbum = { id -> backStack.add(Route.AlbumDetail(id)) },
                        modifier = contentModifier,
                    )
                    Tab.Settings -> SettingsScreen(
                        app = app,
                        onOpenRules = { backStack.add(Route.Rules) },
                        modifier = contentModifier,
                    )
                }
            }
            is Route.AlbumDetail -> saveableState.SaveableStateProvider("album-${route.albumId}") {
                AlbumDetailScreen(
                    app = app,
                    albumId = route.albumId,
                    onBack = { backStack.removeLastOrNull() },
                    onOpenViewer = { ids, index -> backStack.add(Route.Viewer(ids, index)) },
                    onBottomBarVisible = { bottomBarVisible = it },
                    modifier = contentModifier,
                )
            }
            is Route.Scan -> saveableState.SaveableStateProvider("scan") {
                ScanScreen(
                    app = app,
                    onBack = { backStack.removeLastOrNull() },
                    modifier = contentModifier,
                )
            }
            is Route.Search -> saveableState.SaveableStateProvider("search") {
                SearchScreen(
                    app = app,
                    onOpenViewer = { ids, index, query ->
                        backStack.add(Route.Viewer(ids, index, query))
                    },
                    onBack = { backStack.removeLastOrNull() },
                    modifier = contentModifier,
                )
            }
            is Route.Rules -> saveableState.SaveableStateProvider("rules") {
                RulesScreen(
                    app = app,
                    onEditRule = { id -> backStack.add(Route.RuleEditor(id)) },
                    onBack = { backStack.removeLastOrNull() },
                    modifier = contentModifier,
                )
            }
            is Route.RuleEditor -> saveableState.SaveableStateProvider("rule-editor-${route.ruleId}") {
                RuleEditorScreen(
                    app = app,
                    ruleId = route.ruleId,
                    onBack = { backStack.removeLastOrNull() },
                    modifier = contentModifier,
                )
            }
            is Route.Viewer -> Unit // handled above
        }
    }

    BackHandler(enabled = backStack.size > 1) {
        backStack.removeLastOrNull()
    }
}
/**
 * Media-permission gate (Android 13 granular, Android 12 legacy). The app
 * is useless offline-cold without it; read access is the only hard need —
 * MANAGE_MEDIA (silent delete) is optional and granted via system settings.
 */
@Composable
private fun PermissionGate(
    app: android.app.Application,
    content: @Composable () -> Unit,
) {
    var granted by remember { mutableStateOf(hasMediaPermission(app)) }
    var deniedOnce by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        // Images are the hard requirement; a video-only grant is not enough
        // to use the gallery.
        granted = hasMediaPermission(app)
        deniedOnce = !granted
    }

    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(mediaPermissions())
    }

    if (granted) {
        content()
    } else {
        Scaffold { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Icon(
                    Icons.Default.Photo,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.perm_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(
                        if (deniedOnce) R.string.perm_denied else R.string.perm_body,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
                Button(onClick = { launcher.launch(mediaPermissions()) }) {
                    Text(stringResource(R.string.perm_grant))
                }
            }
        }
    }
}

private fun mediaPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

private fun hasMediaPermission(app: android.app.Application): Boolean {
    // A grant of READ_EXTERNAL_STORAGE on 12- or READ_MEDIA_IMAGES on 13+
    // (READ_MEDIA_VIDEO alone is not sufficient).
    val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return ContextCompat.checkSelfPermission(app, required) == PackageManager.PERMISSION_GRANTED
}
