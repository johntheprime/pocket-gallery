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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.pocketgallery.ui.albums.AlbumDetailScreen
import com.pocketgallery.ui.albums.AlbumsScreen
import com.pocketgallery.ui.detail.DetailScreen
import com.pocketgallery.ui.gallery.GalleryScreen
import com.pocketgallery.ui.rules.RuleEditorScreen
import com.pocketgallery.ui.rules.RulesScreen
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
        /** Which filter the viewer was opened under; archive toggles obey it. */
        val filterArchived: Boolean = false,
        val archiveToggleDisabled: Boolean = false,
    ) : Route
    data object Search : Route
    data object Rules : Route
    data class RuleEditor(val ruleId: Long?) : Route
}

@Composable
private fun MainTabs(app: android.app.Application) {
    var tab by remember { mutableStateOf(Tab.Gallery) }
    var bottomBarVisible by remember { mutableStateOf(true) }
    // Selection mode owns the bottom area: the gallery's selection bar replaces
    // the floating dock while photos are selected.
    var selectionMode by remember { mutableStateOf(false) }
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
            filterArchived = route.filterArchived,
            archiveToggleDisabled = route.archiveToggleDisabled,
            onBack = { backStack.removeLastOrNull() },
        )
        return
    }

    Scaffold { padding ->
        Box(Modifier.fillMaxSize()) {
        // The floating dock is overlaid on the content (photos scroll under it),
        // so the translucent pill shows the list behind it - no opaque strip.
        // Each screen's own Scaffold/TopAppBar applies the status-bar and nav-bar
        // insets, so pass a plain full-size modifier (no extra insets here).
        val contentModifier = Modifier.fillMaxSize()
        when (route) {
            is Route.Root -> saveableState.SaveableStateProvider("root-$tab") {
                when (tab) {
                    Tab.Gallery -> GalleryScreen(
                        app = app,
                        onOpenViewer = { ids, index, archived ->
                            backStack.add(
                                Route.Viewer(
                                    ids, index,
                                    filterArchived = archived,
                                    archiveToggleDisabled = false,
                                ),
                            )
                        },
                        onOpenSearch = { backStack.add(Route.Search) },
                        onBottomBarVisible = { bottomBarVisible = it },
                        onSelectionModeChanged = { selectionMode = it },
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
                    onOpenViewer = { ids, index ->
                        backStack.add(
                            Route.Viewer(ids, index, archiveToggleDisabled = true),
                        )
                    },
                    onBottomBarVisible = { bottomBarVisible = it },
                    modifier = contentModifier,
                )
            }
            is Route.Search -> saveableState.SaveableStateProvider("search") {
                SearchScreen(
                    app = app,
                    onOpenViewer = { ids, index, query ->
                        backStack.add(
                            Route.Viewer(ids, index, query, archiveToggleDisabled = true),
                        )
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

        AnimatedVisibility(
            visible = bottomBarVisible && !selectionMode,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            Surface(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 28.dp, vertical = 10.dp),
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                tonalElevation = 10.dp,
                shadowElevation = 12.dp,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.15f),
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tab.entries.forEach { t ->
                        DockItem(
                            selected = tab == t,
                            icon = when (t) {
                                Tab.Gallery -> Icons.Default.Photo
                                Tab.Albums -> Icons.Default.PhotoAlbum
                                Tab.Settings -> Icons.Default.Settings
                            },
                            label = stringResource(
                                when (t) {
                                    Tab.Gallery -> R.string.tab_gallery
                                    Tab.Albums -> R.string.tab_albums
                                    Tab.Settings -> R.string.tab_settings
                                },
                            ),
                            onClick = {
                                val now = System.currentTimeMillis()
                                if (t == Tab.Gallery) {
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
                        )
                    }
                }
            }
        }
        }
    }

    BackHandler(enabled = backStack.size > 1) {
        backStack.removeLastOrNull()
    }
}

/**
 * One tab in the floating dock. The selected item gets a soft rounded
 * highlight, like the iOS 26 Liquid Glass tab pill.
 */
@Composable
private fun DockItem(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val background by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color.Transparent
        },
        label = "dockItemBackground",
    )
    val foreground = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .background(background)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = foreground,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = foreground,
        )
    }
}
/**
 * Media-permission gate (Android 13 granular, Android 12 legacy). The app
 * is useless offline-cold without it; read access is the only hard need —
 * MANAGE_MEDIA (silent writes) is optional and granted via system settings.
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
            // Needed with MANAGE_MEDIA for silent write consent (compression).
            Manifest.permission.ACCESS_MEDIA_LOCATION,
        )
    } else {
        arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
        )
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
