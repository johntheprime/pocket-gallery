package com.pocketgallery

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.pocketgallery.ui.compress.CompressScreen
import com.pocketgallery.ui.detail.DetailScreen
import com.pocketgallery.ui.gallery.GalleryScreen
import com.pocketgallery.ui.rules.RuleEditorScreen
import com.pocketgallery.ui.rules.RulesScreen
import com.pocketgallery.ui.search.SearchScreen
import com.pocketgallery.ui.settings.SettingsScreen
import com.pocketgallery.ui.theme.PocketGalleryTheme

/**
 * Manual navigation: three opaque root destinations (Photos · Compress ·
 * Search) in a standard bottom navigation bar, with Settings and the viewer
 * pushed on top. No floating dock, no hide-on-scroll.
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

private enum class Tab { Photos, Compress, Search }

/** In-memory nav stack: tab root at bottom, pushed screens on top. */
private sealed interface Route {
    data object Root : Route
    data class Viewer(
        val photoIds: List<Long>,
        val startIndex: Int,
        /** Search query the viewer was opened from (line highlight); null elsewhere. */
        val query: String? = null,
    ) : Route
    data object Settings : Route
    data object Rules : Route
    data class RuleEditor(val ruleId: Long?) : Route
}

@Composable
private fun MainTabs(app: android.app.Application) {
    var tab by remember { mutableStateOf(Tab.Photos) }
    var selectionMode by remember { mutableStateOf(false) }
    val backStack = remember { androidx.compose.runtime.mutableStateListOf<Route>(Route.Root) }
    val route = backStack.last()
    // Double-tapping the Photos tab jumps back to the newest photo, wherever
    // the user currently is in the date/position.
    var jumpToLatestTick by remember { mutableLongStateOf(0L) }
    var lastPhotosTapMs by remember { mutableLongStateOf(0L) }
    // Bumped when Compress → "Choose photos" jumps into selection mode.
    var enterSelectionTick by remember { mutableLongStateOf(0L) }
    val saveableState = rememberSaveableStateHolder()

    // The viewer is immersive — it renders alone, without the bottom bar.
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
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            // Opaque Material 3 bar on root destinations only; selection mode
            // replaces it with the gallery's selection action bar.
            if (route is Route.Root && !selectionMode) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                ) {
                    Tab.entries.forEach { t ->
                        val label = stringResource(
                            when (t) {
                                Tab.Photos -> R.string.tab_photos
                                Tab.Compress -> R.string.tab_compress
                                Tab.Search -> R.string.tab_search
                            },
                        )
                        val icon: ImageVector = when (t) {
                            Tab.Photos -> Icons.Default.Photo
                            Tab.Compress -> Icons.Default.Compress
                            Tab.Search -> Icons.Default.Search
                        }
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = {
                                val now = System.currentTimeMillis()
                                if (t == Tab.Photos) {
                                    if (tab == Tab.Photos &&
                                        route is Route.Root &&
                                        now - lastPhotosTapMs <= 400L
                                    ) {
                                        jumpToLatestTick += 1
                                        lastPhotosTapMs = 0L
                                    } else {
                                        lastPhotosTapMs = now
                                    }
                                } else {
                                    lastPhotosTapMs = 0L
                                }
                                tab = t
                                selectionMode = false
                                backStack.clear()
                                backStack.add(Route.Root)
                            },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding()),
        ) {
            when (route) {
                is Route.Root -> saveableState.SaveableStateProvider("tab-${tab.name}") {
                    when (tab) {
                        Tab.Photos -> GalleryScreen(
                            app = app,
                            onOpenViewer = { ids, index ->
                                backStack.add(Route.Viewer(ids, index))
                            },
                            onOpenSettings = { backStack.add(Route.Settings) },
                            onSelectionModeChanged = { selectionMode = it },
                            jumpToLatestTick = jumpToLatestTick,
                            enterSelectionTick = enterSelectionTick,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Tab.Compress -> CompressScreen(
                            app = app,
                            onChoosePhotos = {
                                tab = Tab.Photos
                                enterSelectionTick += 1
                            },
                            onOpenPhotos = { tab = Tab.Photos },
                            modifier = Modifier.fillMaxSize(),
                        )
                        Tab.Search -> saveableState.SaveableStateProvider("search") {
                            SearchScreen(
                                app = app,
                                onOpenViewer = { ids, index, query ->
                                    backStack.add(Route.Viewer(ids, index, query))
                                },
                                onBack = null,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                is Route.Settings -> saveableState.SaveableStateProvider("settings") {
                    SettingsScreen(
                        app = app,
                        onOpenRules = { backStack.add(Route.Rules) },
                        onBack = { backStack.removeLastOrNull() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                is Route.Rules -> saveableState.SaveableStateProvider("rules") {
                    RulesScreen(
                        app = app,
                        onEditRule = { id -> backStack.add(Route.RuleEditor(id)) },
                        onBack = { backStack.removeLastOrNull() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                is Route.RuleEditor -> saveableState.SaveableStateProvider("rule-editor-${route.ruleId}") {
                    RuleEditorScreen(
                        app = app,
                        ruleId = route.ruleId,
                        onBack = { backStack.removeLastOrNull() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                is Route.Viewer -> Unit // handled above
            }
        }
    }

    // Back: close pushed routes first; on a non-Photos root return to Photos;
    // on the Photos root let the system exit.
    BackHandler(enabled = backStack.size > 1 || tab != Tab.Photos) {
        if (backStack.size > 1) {
            backStack.removeLastOrNull()
        } else {
            tab = Tab.Photos
        }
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
    val context = LocalContext.current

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
                Text(
                    stringResource(R.string.perm_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Text(
                    stringResource(
                        if (deniedOnce) R.string.perm_denied else R.string.perm_body,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Button(
                    onClick = { launcher.launch(mediaPermissions()) },
                    modifier = Modifier.padding(top = 24.dp),
                ) {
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
