package com.pocketgallery

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.settings.DockItemStyle
import com.pocketgallery.data.settings.DockSettings
import com.pocketgallery.notifications.AppNotifications
import com.pocketgallery.ui.common.DockMetrics
import com.pocketgallery.ui.common.dockVisibleAfterScroll
import com.pocketgallery.ui.compress.CompressScreen
import com.pocketgallery.ui.detail.DetailScreen
import com.pocketgallery.ui.gallery.GalleryScreen
import com.pocketgallery.ui.originals.OriginalsScreen
import com.pocketgallery.ui.search.SearchScreen
import com.pocketgallery.ui.settings.SettingsScreen
import com.pocketgallery.ocr.OcrScreenDimController
import com.pocketgallery.ocr.OcrScreenKeeper
import com.pocketgallery.ui.theme.PocketGalleryTheme
import com.pocketgallery.ui.theme.ThemeStyle
import kotlinx.coroutines.launch

/**
 * Manual navigation: three root destinations (Photos · Compress · Search)
 * with a compact floating dock overlaid on root screens, and Settings / the
 * viewer pushed on top.
 */
class MainActivity : ComponentActivity() {

    private val dimHandler = Handler(Looper.getMainLooper())
    private val dimController = OcrScreenDimController()
    private var savedBrightness: Float? = null
    private var windowDimmed = false
    private var lastInteractionHandledMs = 0L
    private val dimRunnable = Runnable {
        if (!dimController.keepScreenOn) return@Runnable
        if (dimController.onDimTimer()) {
            applyWindowBrightness(dim = true)
        } else {
            scheduleDimTimer(dimController.remainingBeforeDimMs())
        }
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Apply the Settings → Appearance orientation lock before the first
        // frame (synchronous read; the flow below keeps it live afterwards).
        requestedOrientation = Container.orientation.current.requestedOrientationValue
        lifecycleScope.launch {
            Container.orientation.flow.collect {
                requestedOrientation = it.requestedOrientationValue
            }
        }
        enableEdgeToEdge()
        LocaleManager.init(this)
        // While OCR runs, keep the display awake and foregrounded for the
        // whole pass. After 5 minutes of user inactivity, dim the window to
        // minimum brightness without dropping FLAG_KEEP_SCREEN_ON; any touch
        // or key press restores brightness and restarts the 5-minute timer.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                OcrScreenKeeper.active.collect { applyOcrScreenState(it) }
            }
        }
        setContent {
            val styleKey by Container.settings.themeStyle.collectAsState(initial = "meadow")
            val dockSettings by Container.settings.dock.collectAsState(initial = DockSettings())
            val language = LocaleManager.language
            val baseContext = LocalContext.current
            val localized = remember(language) { LocaleManager.contextFor(baseContext, language) }
            val config = remember(localized) { localized.resources.configuration }
            CompositionLocalProvider(
                LocalContext provides localized,
                LocalConfiguration provides config,
            ) {
                PocketGalleryTheme(style = ThemeStyle.fromKey(styleKey)) {
                    PermissionGate(app = application) {
                        MainTabs(application, dockSettings)
                    }
                }
            }
        }
    }

    private fun applyOcrScreenState(active: Boolean) {
        if (!active) {
            clearOcrScreenState()
            return
        }
        // Keep the display on for the entire OCR pass, including the dimmed
        // phase: OCR should finish in the foreground, not let the screen sleep.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // (Re)activating (OCR started, or user returned to the app) brightens
        // the window and starts a fresh 5-minute inactivity countdown.
        applyWindowBrightness(dim = false)
        scheduleDimTimer(dimController.setActive(true))
    }

    override fun onPause() {
        // Leaving the foreground: cancel timers, restore brightness, and drop
        // keep-screen-on. Returning to RESUMED re-applies state from OcrScreenKeeper.
        clearOcrScreenState()
        super.onPause()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (dimController.keepScreenOn) onOcrUserInteraction()
        return super.dispatchTouchEvent(ev)
    }

    // ComponentActivity.dispatchKeyEvent is restricted to the AndroidX library
    // group; observing key interaction in this subclass is intentional.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (dimController.keepScreenOn) onOcrUserInteraction()
        return super.dispatchKeyEvent(event)
    }

    private fun onOcrUserInteraction() {
        val now = SystemClock.elapsedRealtime()
        // Always respond immediately when dimmed; throttle timer resets while
        // bright so continuous scrolling does not spam Handler callbacks.
        if (!dimController.isDimmed && now - lastInteractionHandledMs < 500L) return
        lastInteractionHandledMs = now
        val delay = dimController.onUserInteraction()
        applyWindowBrightness(dim = false)
        scheduleDimTimer(delay)
    }

    private fun scheduleDimTimer(delayMs: Long?) {
        dimHandler.removeCallbacks(dimRunnable)
        if (delayMs != null && delayMs > 0L) {
            dimHandler.postDelayed(dimRunnable, delayMs)
        }
    }

    private fun applyWindowBrightness(dim: Boolean) {
        if (windowDimmed == dim) return
        val attrs = window.attributes
        if (dim) {
            if (savedBrightness == null) savedBrightness = attrs.screenBrightness
            window.attributes = attrs.apply { screenBrightness = OcrScreenKeeper.DIM_BRIGHTNESS }
            windowDimmed = true
        } else {
            val restore = savedBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = attrs.apply { screenBrightness = restore }
            savedBrightness = null
            windowDimmed = false
        }
    }

    private fun clearOcrScreenState() {
        scheduleDimTimer(null)
        dimController.setActive(false)
        applyWindowBrightness(dim = false)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onDestroy() {
        clearOcrScreenState()
        super.onDestroy()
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
        /** True when opened from the Search tab (vs gallery), for Link/filename chrome. */
        val fromSearch: Boolean = false,
        /** Photos the caller already had on screen; lets the viewer paint immediately. */
        val initialPhotos: List<PhotoEntity> = emptyList(),
        /** Unique per open: a fresh ViewModelStore is cleared when the viewer closes. */
        val sessionId: Long = 0L,
    ) : Route
    data object Settings : Route
    /** Compress hub pushed from Settings; back returns to Settings. */
    data object Compress : Route
    data object Originals : Route
}

@Composable
private fun MainTabs(app: android.app.Application, dockSettings: DockSettings) {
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
    // Tracks Compress hand-pick sessions so cancelling returns to Compress.
    // Kept outside selectMode=false resets that fire on initial gallery compose.
    val handPickReturn = remember { com.pocketgallery.ui.gallery.HandPickReturnTracker() }
    var viewerSession by remember { mutableLongStateOf(0L) }
    // Bumped by "Exit search" so the next Search visit starts blank even
    // though SearchScreen disposed itself when the viewer opened.
    var searchResetTick by remember { mutableLongStateOf(0L) }
    val saveableState = rememberSaveableStateHolder()

    // The viewer is immersive — it renders alone, without the bottom bar, with
    // a fresh ViewModelStore so reopening never reuses stale/empty state.
    if (route is Route.Viewer) {
        val store = remember(route.sessionId) { ViewModelStore() }
        DisposableEffect(store) {
            onDispose { store.clear() }
        }
        val owner = remember(store) {
            object : ViewModelStoreOwner {
                override val viewModelStore: ViewModelStore = store
            }
        }
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            DetailScreen(
                app = app,
                photoIds = route.photoIds,
                startIndex = route.startIndex,
                initialPhotos = route.initialPhotos,
                highlightQuery = route.query,
                fromSearch = route.fromSearch,
                onBack = { backStack.removeLastOrNull() },
                onExitToGallery = { clearSearch ->
                    if (clearSearch) searchResetTick += 1
                    tab = Tab.Photos
                    selectionMode = false
                    handPickReturn.reset()
                    backStack.clear()
                    backStack.add(Route.Root)
                },
            )
        }
        return
    }

    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    var dockHiddenByScroll by remember { mutableStateOf(false) }
    // Switching tabs or entering a pushed screen always restores the dock.
    LaunchedEffect(tab, route) { dockHiddenByScroll = false }
    val onScrollDirection: (Int) -> Unit = { direction ->
        dockHiddenByScroll = !dockVisibleAfterScroll(!dockHiddenByScroll, direction)
    }
    val showDock = route is Route.Root && !selectionMode && !imeVisible && !dockHiddenByScroll

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            when (route) {
                is Route.Root -> saveableState.SaveableStateProvider("tab-${tab.name}") {
                    when (tab) {
                        Tab.Photos -> GalleryScreen(
                            app = app,
                            onOpenViewer = { photos, index ->
                                viewerSession += 1
                                backStack.add(
                                    Route.Viewer(
                                        photoIds = photos.map { it.id },
                                        startIndex = index,
                                        initialPhotos = photos,
                                        sessionId = viewerSession,
                                    ),
                                )
                            },
                            onOpenSettings = { backStack.add(Route.Settings) },
                            onSelectionModeChanged = {
                                selectionMode = it
                                handPickReturn.onSelectionModeChanged(it)
                            },
                            onSelectionCancelled = {
                                if (handPickReturn.onCancelled()) {
                                    tab = Tab.Compress
                                }
                            },
                            jumpToLatestTick = jumpToLatestTick,
                            enterSelectionTick = enterSelectionTick,
                            onScrollDirection = onScrollDirection,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Tab.Compress -> CompressScreen(
                            app = app,
                            onScrollDirection = onScrollDirection,
                            onChoosePhotos = {
                                handPickReturn.startHandPick()
                                tab = Tab.Photos
                                enterSelectionTick += 1
                            },
                            onOpenPhotos = { tab = Tab.Photos },
                            onOpenOriginals = { backStack.add(Route.Originals) },
                            modifier = Modifier.fillMaxSize(),
                        )
                        Tab.Search -> saveableState.SaveableStateProvider("search") {
                            SearchScreen(
                                app = app,
                                onOpenViewer = { photos, index, query ->
                                    viewerSession += 1
                                    backStack.add(
                                        Route.Viewer(
                                            photoIds = photos.map { it.id },
                                            startIndex = index,
                                            query = query,
                                            fromSearch = true,
                                            initialPhotos = photos,
                                            sessionId = viewerSession,
                                        ),
                                    )
                                },
                                onBack = null,
                                searchResetTick = searchResetTick,
                                dockVisible = !imeVisible,
                                onScrollDirection = onScrollDirection,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                is Route.Settings -> saveableState.SaveableStateProvider("settings") {
                    SettingsScreen(
                        app = app,
                        onBack = { backStack.removeLastOrNull() },
                        onOpenCompress = { backStack.add(Route.Compress) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                is Route.Compress -> saveableState.SaveableStateProvider("compress-pushed") {
                    CompressScreen(
                        app = app,
                        onChoosePhotos = {
                            handPickReturn.startHandPick()
                            tab = Tab.Photos
                            backStack.clear()
                            backStack.add(Route.Root)
                            enterSelectionTick += 1
                        },
                        onOpenPhotos = {
                            tab = Tab.Photos
                            backStack.clear()
                            backStack.add(Route.Root)
                        },
                        onOpenOriginals = { backStack.add(Route.Originals) },
                        onBack = { backStack.removeLastOrNull() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                is Route.Originals -> saveableState.SaveableStateProvider("originals") {
                    OriginalsScreen(
                        app = app,
                        onBack = { backStack.removeLastOrNull() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                is Route.Viewer -> Unit // handled above
            }
        // The dock floats over screen content (no opaque bottom layer): the
        // translucent capsule shows the list scrolling behind it, and each
        // root tab reserves its own bottom content clearance for the dock.
        AnimatedVisibility(
            visible = showDock,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            LiquidDock(
                tab = tab,
                settings = dockSettings,
                onSelect = { t ->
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
                    handPickReturn.reset()
                    backStack.clear()
                    backStack.add(Route.Root)
                },
            )
        }
    }

    // Back: close pushed routes first; on a non-Photos root return to Photos;
    // on the Photos root let the system exit. Disabled while a photo selection
    // owns Back (the selection BackHandler cancels it and can return to Compress).
    BackHandler(enabled = !selectionMode && (backStack.size > 1 || tab != Tab.Photos)) {
        if (backStack.size > 1) {
            backStack.removeLastOrNull()
        } else {
            tab = Tab.Photos
        }
    }
}

/**
 * macOS-like floating dock: a compact translucent glass capsule sized to its
 * three tabs, centred near the bottom edge and overlaid on content (no
 * full-width bar and no opaque layer behind it, so lists scroll behind the
 * glass). Its translucency and item presentation (symbol + text, symbol only,
 * text only) follow Settings → Advanced, and the glass tint follows the active
 * theme color scheme. Hidden while selecting (the selection bar takes over),
 * while the keyboard is up, and on pushed screens.
 */
@Composable
private fun LiquidDock(
    tab: Tab,
    settings: DockSettings,
    onSelect: (Tab) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(30.dp)
    val topAlpha = DockSettings.glassTopAlpha(settings.transparencyPercent)
    val bottomAlpha = DockSettings.glassBottomAlpha(settings.transparencyPercent)
    val glassTop = lerp(scheme.surfaceVariant, scheme.primary, 0.10f)
    val glassBottom = lerp(scheme.surface, scheme.surfaceVariant, 0.55f)
    val glass = Brush.verticalGradient(
        listOf(
            glassTop.copy(alpha = topAlpha),
            glassBottom.copy(alpha = bottomAlpha),
        ),
    )
    val rim = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.24f else 0.78f),
            scheme.outlineVariant.copy(alpha = if (dark) 0.30f else 0.45f),
        ),
    )
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(bottom = DockMetrics.BottomMargin)
            .shadow(
                elevation = 18.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.22f),
                spotColor = Color.Black.copy(alpha = 0.26f),
            )
            .clip(shape)
            .background(glass, shape)
            .border(1.dp, rim, shape)
            .height(DockMetrics.Height)
            .padding(horizontal = 5.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Tab.entries.forEach { t ->
            val selected = tab == t
            val contentColor by animateColorAsState(
                if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                label = "dockContent",
            )
            val pillColor by animateColorAsState(
                if (selected) scheme.primaryContainer.copy(alpha = 0.88f) else Color.Transparent,
                label = "dockPill",
            )
            val label = stringResource(
                when (t) {
                    Tab.Photos -> R.string.tab_photos
                    Tab.Compress -> R.string.tab_compress
                    Tab.Search -> R.string.tab_search
                },
            )
            val icon: ImageVector = when (t) {
                Tab.Photos -> Icons.Default.PhotoLibrary
                Tab.Compress -> Icons.Default.Compress
                Tab.Search -> Icons.Default.Search
            }
            when (settings.itemStyle) {
                DockItemStyle.ICON_AND_LABEL -> Column(
                    Modifier
                        .width(72.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(25.dp))
                        .clickable { onSelect(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier
                            .width(44.dp)
                            .height(26.dp)
                            .background(pillColor, RoundedCornerShape(50)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            icon,
                            contentDescription = label,
                            tint = contentColor,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            letterSpacing = 0.1.sp,
                        ),
                        color = contentColor,
                        maxLines = 1,
                    )
                }
                DockItemStyle.ICON_ONLY -> Box(
                    Modifier
                        .width(56.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(25.dp))
                        .clickable { onSelect(t) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(44.dp)
                            .height(32.dp)
                            .background(pillColor, RoundedCornerShape(50)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            icon,
                            contentDescription = label,
                            tint = contentColor,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
                DockItemStyle.LABEL_ONLY -> Box(
                    Modifier
                        .width(68.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(25.dp))
                        .clickable { onSelect(t) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(62.dp)
                            .height(34.dp)
                            .background(pillColor, RoundedCornerShape(50)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                letterSpacing = 0.1.sp,
                            ),
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                }
            }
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
        // Images are the hard requirement; videos are not synced at all.
        granted = hasMediaPermission(app)
        deniedOnce = !granted
    }
    // Android 13+: background OCR / embedding / object-index workers cannot
    // show progress notifications until POST_NOTIFICATIONS is granted.
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        AppNotifications.markPermissionAsked(context)
    }

    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(mediaPermissions())
    }
    LaunchedEffect(granted) {
        if (granted &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !AppNotifications.hasPermission(context) &&
            !AppNotifications.permissionAsked(context)
        ) {
            AppNotifications.markPermissionAsked(context)
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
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
    // A grant of READ_EXTERNAL_STORAGE on 12- or READ_MEDIA_IMAGES on 13+.
    // Videos are not synced, so READ_MEDIA_IMAGES alone is sufficient.
    val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return ContextCompat.checkSelfPermission(app, required) == PackageManager.PERMISSION_GRANTED
}
