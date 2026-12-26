package fr.descentecanyon.app.ui

import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.error.suspendRunCatching
import fr.descentecanyon.app.domain.model.AppCanyons
import fr.descentecanyon.app.domain.model.AppLinks
import fr.descentecanyon.app.domain.model.ThemeMode
import fr.descentecanyon.app.domain.repository.AppServerRepository
import fr.descentecanyon.app.domain.repository.PreferencesRepository
import fr.descentecanyon.app.domain.usecase.EndOutingUseCase
import fr.descentecanyon.app.map.LocalMapStyleUri
import fr.descentecanyon.app.map.MAP_STYLE_URI
import fr.descentecanyon.app.map.MAP_TOPO_STYLE_URI
import fr.descentecanyon.app.perf.PerformanceTrace
import fr.descentecanyon.app.startup.AppStartupCoordinator
import fr.descentecanyon.app.startup.StartupLaunchMode
import fr.descentecanyon.app.ui.common.LocalAppLinks
import fr.descentecanyon.app.ui.common.shareOutingBackMessage
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.navigation.AppLaunchTarget
import fr.descentecanyon.app.ui.navigation.AppNavHost
import fr.descentecanyon.app.ui.navigation.BottomNavItem
import fr.descentecanyon.app.ui.navigation.InstallReferrerLink
import fr.descentecanyon.app.ui.navigation.LaunchSection
import fr.descentecanyon.app.ui.navigation.Screen
import fr.descentecanyon.app.ui.navigation.consumeLaunchTarget
import fr.descentecanyon.app.ui.navigation.navigateSingleTop
import fr.descentecanyon.app.ui.navigation.parseLaunchTargetFromUrl
import fr.descentecanyon.app.ui.navigation.requestExplorerMap
import fr.descentecanyon.app.ui.onboarding.HintOverlay
import fr.descentecanyon.app.ui.onboarding.HintOverlayState
import fr.descentecanyon.app.ui.onboarding.LocalHintOverlay
import fr.descentecanyon.app.ui.onboarding.LocalOnboarding
import fr.descentecanyon.app.ui.test.TestTags
import fr.descentecanyon.app.ui.theme.DescenteCanyonTheme
import fr.descentecanyon.app.ui.welcome.OnboardingTourScreen
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var appStartupCoordinator: AppStartupCoordinator

    @Inject lateinit var preferencesRepository: PreferencesRepository

    @Inject lateinit var endOutingUseCase: EndOutingUseCase

    @Inject lateinit var appLinks: AppLinks

    @Inject lateinit var appServerRepository: AppServerRepository

    /**
     * What a notification or a link asks for while the app is open. Kept until the screens read it: an
     * activity made again at that moment (dark theme come with the evening) is not listening yet.
     */
    private val launchTargetQueue = Channel<AppLaunchTarget>(Channel.BUFFERED)
    private val incomingLaunchTargets = launchTargetQueue.receiveAsFlow()

    /** The link a shared page gave Google Play: opened once the screens are there (after the welcome). */
    private val installLinkTarget = MutableStateFlow<AppLaunchTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PerformanceTrace.logEvent(
            event = "main_activity_created",
            "isColdStart" to (savedInstanceState == null),
        )
        enableEdgeToEdge()
        if (savedInstanceState == null) AppShortcuts.publish(this)
        val initialLaunchTarget = resolveLaunchTarget(intent)
        if (savedInstanceState == null && initialLaunchTarget == AppLaunchTarget.None) {
            lifecycleScope.launch {
                InstallReferrerLink.consume(applicationContext, appLinks)?.let { link ->
                    installLinkTarget.value = parseLaunchTargetFromUrl(link, appLinks).takeIf { it != AppLaunchTarget.None }
                }
            }
        }
        setContent {
            val themeMode by preferencesRepository.observeThemeMode()
                .collectAsStateWithLifecycle(initialValue = preferencesRepository.getThemeMode())
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // System bar icons follow the app theme, which can differ from the system one.
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_NAVIGATION_SCRIM, DARK_NAVIGATION_SCRIM) { darkTheme },
                )
                onDispose {}
            }
            // The server's topo tiles once it says they are built (remembered for the next start, so a
            // map opened at once does not switch style), else the online OpenTopoMap tiles.
            val mapStylePrefs = remember { getSharedPreferences(MAP_STYLE_PREFS, MODE_PRIVATE) }
            val serverTiles by remember {
                appServerRepository.observeState()
                    .map { it.mapTilesAvailable }
                    .distinctUntilChanged()
                    .onEach { mapStylePrefs.edit().putBoolean(KEY_SERVER_TILES, it).apply() }
            }.collectAsStateWithLifecycle(initialValue = mapStylePrefs.getBoolean(KEY_SERVER_TILES, false))
            DescenteCanyonTheme(darkTheme = darkTheme) {
                CompositionLocalProvider(
                    LocalAppLinks provides appLinks,
                    LocalMapStyleUri provides if (serverTiles) MAP_TOPO_STYLE_URI else MAP_STYLE_URI,
                ) {
                    AppStartupScreen(
                        appStartupCoordinator = appStartupCoordinator,
                        initialLaunchTarget = initialLaunchTarget,
                        incomingLaunchTargets = incomingLaunchTargets,
                        installLinkTarget = installLinkTarget,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val launchTarget = resolveLaunchTarget(intent)
        if (launchTarget != AppLaunchTarget.None) {
            launchTargetQueue.trySend(launchTarget)
        }
    }

    /**
     * "I'm back" from a notification ends the outing here; the relative who received its plan is told
     * at once, then the screens show the flow report form.
     */
    private fun resolveLaunchTarget(intent: android.content.Intent?): AppLaunchTarget {
        val target = consumeLaunchTarget(intent, appLinks)
        if (target !is AppLaunchTarget.OutingBack) return target
        lifecycleScope.launch {
            val ended = endOutingUseCase(target.outingId)
            if (ended?.relativeInformed == true) shareOutingBackMessage(ended.title)
        }
        return AppLaunchTarget.DebitForm(target.canyonId, target.date)
    }
}

@Composable
private fun AppStartupScreen(
    appStartupCoordinator: AppStartupCoordinator,
    initialLaunchTarget: AppLaunchTarget,
    incomingLaunchTargets: Flow<AppLaunchTarget>,
    installLinkTarget: MutableStateFlow<AppLaunchTarget?>,
) {
    val retryVersion = remember { mutableIntStateOf(0) }
    val startupState by produceState<StartupUiState>(
        initialValue = StartupUiState.Resolving,
        key1 = appStartupCoordinator,
        key2 = retryVersion.intValue,
    ) {
        value = suspendRunCatching {
            when (appStartupCoordinator.resolveLaunchMode()) {
                StartupLaunchMode.NON_BLOCKING -> StartupUiState.AppVisible(isBackgroundInitializing = true)

                StartupLaunchMode.BLOCKING_IMPORT -> {
                    PerformanceTrace.logEvent("startup_blocking_ui_required")
                    // Several seconds on a first launch or after an update: said, rather than a bare spinner.
                    value = StartupUiState.PreparingCatalog
                    runStartupInitialization(appStartupCoordinator)
                    StartupUiState.AppVisible(isBackgroundInitializing = false)
                }
            }
        }.getOrElse { throwable ->
            Log.e(TAG, "Startup initialization failed", throwable)
            StartupUiState.Error
        }
    }

    when (val state = startupState) {
        StartupUiState.Resolving -> {
            LaunchedEffect(Unit) {
                PerformanceTrace.logEvent("startup_loading_ui_visible")
            }
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }

        StartupUiState.PreparingCatalog -> {
            Box(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        stringResource(R.string.startup_preparing_catalog),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        stringResource(R.string.startup_preparing_catalog_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        is StartupUiState.AppVisible -> {
            if (state.isBackgroundInitializing) {
                LaunchedEffect(appStartupCoordinator) {
                    suspendRunCatching {
                        runStartupInitialization(appStartupCoordinator)
                    }.onFailure { throwable ->
                        PerformanceTrace.logEvent(
                            event = "startup_background_initialize_failed",
                            "error" to (throwable.message ?: throwable::class.simpleName),
                        )
                    }
                }
            }
            MainScreen(
                initialLaunchTarget = initialLaunchTarget,
                incomingLaunchTargets = incomingLaunchTargets,
                installLinkTarget = installLinkTarget,
            )
        }

        StartupUiState.Error -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(stringResource(R.string.startup_initialization_error))
                    Text(stringResource(R.string.startup_initialization_error_body))
                    Button(onClick = { retryVersion.intValue += 1 }) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
        }
    }
}

private sealed interface StartupUiState {
    data object Resolving : StartupUiState

    /** The offline catalogue is copied from the app (first launch, update): it takes a few seconds. */
    data object PreparingCatalog : StartupUiState
    data class AppVisible(val isBackgroundInitializing: Boolean) : StartupUiState
    data object Error : StartupUiState
}

private const val TAG = "MainActivity"

// Default scrims of enableEdgeToEdge() for 3-button navigation bars (ARGB).
private const val MAP_STYLE_PREFS = "map_style"
private const val KEY_SERVER_TILES = "server_tiles"
private const val LIGHT_NAVIGATION_SCRIM = 0xE6FFFFFF.toInt()
private const val DARK_NAVIGATION_SCRIM = 0x801B1B1B.toInt()

@Composable
private fun MainScreen(
    initialLaunchTarget: AppLaunchTarget,
    incomingLaunchTargets: Flow<AppLaunchTarget>,
    installLinkTarget: MutableStateFlow<AppLaunchTarget?>,
) {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        PerformanceTrace.logEvent("main_screen_visible")
    }
    val onboarding: OnboardingViewModel = hiltViewModel()
    // A new install is welcomed first, an update told the news, in one go; opened from a link or a
    // notification it goes there, and the presentation waits for the next opening.
    val tourDeferred = rememberSaveable { initialLaunchTarget != AppLaunchTarget.None }
    val pendingTour = onboarding.state.pendingTour
    if (pendingTour != null && !tourDeferred) {
        OnboardingTourScreen(tour = pendingTour, onDone = { covered -> onboarding.completeTour(pendingTour, covered) })
        return
    }
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val selectedBottomNavItem = resolveSelectedBottomNavItem(navBackStackEntry)
    val showBottomBar = shouldShowBottomBar(navBackStackEntry)
    val dcColors = LocalDcColors.current
    val context = LocalContext.current
    // Saved with the back stack: a recreated activity (rotation, font size, restored process) gets its
    // screens back, and its intent, which still holds a canyon link, must not open the canyon over them.
    var initialTargetOpened by rememberSaveable { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(navController, initialLaunchTarget, incomingLaunchTargets) {
        fun navigateTo(target: AppLaunchTarget) {
            when (target) {
                AppLaunchTarget.None -> Unit

                is AppLaunchTarget.Notifications -> {
                    if (target.clearBackStack) {
                        navController.navigate(Screen.Notifications) {
                            applyAppRootNavigation(navController.graph.findStartDestination().id)
                        }
                    } else {
                        navController.navigateSingleTop(Screen.Notifications)
                    }
                }

                is AppLaunchTarget.Section -> {
                    AppShortcuts.reportUsed(context, target.section)
                    val screen = target.section.toScreen()
                    if (target.clearBackStack) {
                        navController.navigate(screen) {
                            applyAppRootNavigation(navController.graph.findStartDestination().id)
                        }
                    } else {
                        navController.navigateSingleTop(screen)
                    }
                    if (target.section == LaunchSection.MAP) navController.requestExplorerMap()
                }

                is AppLaunchTarget.DebitForm -> navController.openDebitForm(target.canyonId, target.date)

                // Resolved by the activity, which ends the outing first.
                is AppLaunchTarget.OutingBack -> navController.openDebitForm(target.canyonId, target.date)

                is AppLaunchTarget.OutingPlan -> navController.navigateSingleTop(
                    Screen.OutingPlan(
                        target.canyonId,
                        target.outingId,
                        // A new value each time: asked again, the sheet opens again on the same plan.
                        decisionRequest = if (target.openDecision) System.currentTimeMillis() else 0,
                    ),
                )

                is AppLaunchTarget.CanyonDetail -> {
                    val screen = Screen.CanyonDetail(
                        canyonId = target.canyonId,
                        openDebitsTab = target.openDebitsTab,
                        section = target.section?.path,
                    )
                    if (target.clearBackStack) {
                        navController.navigate(screen) {
                            applyAppRootNavigation(navController.graph.findStartDestination().id)
                        }
                    } else {
                        navController.navigateSingleTop(screen)
                    }
                }

                // The map over the canyon page: "back" shows the canyon the link is about.
                is AppLaunchTarget.CanyonMap -> {
                    navController.navigateSingleTop(Screen.CanyonDetail(target.canyonId))
                    val focus = if (target.latitude != null && target.longitude != null) "${target.latitude},${target.longitude}" else null
                    navController.navigateSingleTop(Screen.CanyonPointsMap(target.canyonId, focus = focus, trackId = target.trackId))
                }

                is AppLaunchTarget.Share -> navController.navigateSingleTop(Screen.SharedLink(code = target.code))

                is AppLaunchTarget.OutingInLink -> navController.navigateSingleTop(Screen.SharedLink(payload = target.payload))
            }
        }

        if (!initialTargetOpened) {
            navigateTo(initialLaunchTarget)
            initialTargetOpened = true
        }
        // The shared link the app was installed from, once (it may come after the screens are there).
        launch {
            installLinkTarget.filterNotNull().collect { target ->
                installLinkTarget.value = null
                navigateTo(target)
            }
        }
        incomingLaunchTargets.collect(::navigateTo)
    }

    val hintOverlay = remember { HintOverlayState() }
    CompositionLocalProvider(LocalOnboarding provides onboarding, LocalHintOverlay provides hintOverlay) {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                bottomBar = {
                    if (showBottomBar) {
                        // On the page's own background, like the title bar: no band, no rule.
                        Surface(
                            color = dcColors.backgroundBase,
                            contentColor = dcColors.textPrimary,
                            shadowElevation = 0.dp,
                        ) {
                            NavigationBar(
                                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                                tonalElevation = 0.dp,
                                windowInsets = NavigationBarDefaults.windowInsets,
                            ) {
                                BottomNavItem.entries.forEach { item ->
                                    val itemLabel = stringResource(item.labelResId)
                                    NavigationBarItem(
                                        modifier = Modifier.testTag(TestTags.bottomNavItem(item.name)),
                                        icon = { Icon(item.icon, contentDescription = itemLabel) },
                                        label = {
                                            // Five tabs on a narrow phone with large text: a long name ("Favoriten") shrinks, never splits.
                                            val labelStyle = MaterialTheme.typography.labelMedium
                                            Text(
                                                text = itemLabel,
                                                style = labelStyle,
                                                maxLines = 1,
                                                textAlign = TextAlign.Center,
                                                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = labelStyle.fontSize),
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = dcColors.primaryActionContent,
                                            selectedTextColor = dcColors.textPrimary,
                                            indicatorColor = dcColors.primaryAction.copy(alpha = 0.92f),
                                            unselectedIconColor = dcColors.textMuted,
                                            unselectedTextColor = dcColors.textMuted,
                                        ),
                                        selected = item == selectedBottomNavItem,
                                        onClick = {
                                            item.launchSection()?.let { section -> AppShortcuts.reportUsed(context, section) }
                                            val startDestinationId = navController.graph.findStartDestination().id
                                            handleBottomNavClick(
                                                item = item,
                                                popToHome = {
                                                    navController.popBackStack(startDestinationId, false)
                                                },
                                                navigate = { screen ->
                                                    navController.navigate(screen) {
                                                        applyAppRootNavigation(startDestinationId)
                                                    }
                                                },
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
            ) { innerPadding ->
                AppNavHost(
                    navController = navController,
                    topLevelContentPadding = innerPadding,
                )
            }
            // Over everything, the screens and their bars: the hint, its element lit.
            HintOverlay(state = hintOverlay, host = onboarding)
        }
    }
}

/** The flow report form over the canyon page, from a notification (only the page for a canyon added in the app). */
private fun NavHostController.openDebitForm(canyonId: Int, date: String?) {
    navigate(Screen.CanyonDetail(canyonId)) {
        applyAppRootNavigation(graph.findStartDestination().id)
    }
    if (!AppCanyons.isAppCanyon(canyonId)) navigate(Screen.DebitForm(canyonId, date = date))
}

internal fun BottomNavItem.launchSection(): LaunchSection? = when (this) {
    BottomNavItem.HOME -> null
    BottomNavItem.EXPLORE -> LaunchSection.SEARCH
    BottomNavItem.OUTINGS -> null
    BottomNavItem.FAVORITES -> LaunchSection.FAVORITES
    BottomNavItem.ACCOUNT -> null
}

internal fun LaunchSection.toScreen(): Screen = when (this) {
    LaunchSection.SEARCH -> Screen.Search

    // Explorer, opened on its map (see openExplorerMap).
    LaunchSection.MAP -> Screen.Search

    LaunchSection.FAVORITES -> Screen.Favorites

    LaunchSection.PENDING_DEBITS -> Screen.PendingDebits

    LaunchSection.MY_ACCOUNT -> Screen.MyAccount
}

internal fun resolveSelectedBottomNavItem(backStackEntry: NavBackStackEntry?): BottomNavItem? {
    val destination = backStackEntry?.destination ?: return null
    return when {
        destination.hasRoute(Screen.Home::class) -> BottomNavItem.HOME
        destination.hasRoute(Screen.Search::class) -> BottomNavItem.EXPLORE
        destination.hasRoute(Screen.Outings::class) -> BottomNavItem.OUTINGS
        destination.hasRoute(Screen.Favorites::class) -> BottomNavItem.FAVORITES
        destination.hasRoute(Screen.MyAccount::class) -> BottomNavItem.ACCOUNT
        else -> null
    }
}

internal fun selectedBottomNavItemForScreen(screen: Screen): BottomNavItem? = when (screen) {
    Screen.Home -> BottomNavItem.HOME
    Screen.Search -> BottomNavItem.EXPLORE
    Screen.Outings -> BottomNavItem.OUTINGS
    Screen.Favorites -> BottomNavItem.FAVORITES
    Screen.MyAccount -> BottomNavItem.ACCOUNT
    else -> null
}

internal fun shouldShowBottomBar(backStackEntry: NavBackStackEntry?): Boolean {
    val destination = backStackEntry?.destination ?: return false
    return destination.hasRoute(Screen.Home::class) ||
        destination.hasRoute(Screen.Search::class) ||
        destination.hasRoute(Screen.Outings::class) ||
        destination.hasRoute(Screen.Favorites::class) ||
        destination.hasRoute(Screen.MyAccount::class)
    // Not on a canyon page: its own bar has its actions (and, for a day of a stay, a tab would leave it).
}

internal fun handleBottomNavClick(item: BottomNavItem, popToHome: () -> Boolean, navigate: (Screen) -> Unit) {
    if (item == BottomNavItem.HOME && popToHome()) {
        return
    }

    navigate(item.screen)
}

internal fun NavOptionsBuilder.applyAppRootNavigation(startDestinationId: Int) {
    popUpTo(startDestinationId)
    launchSingleTop = true
}

private const val STARTUP_INITIALIZE_TRACE_KEY = "startup.initialize"

private suspend fun runStartupInitialization(appStartupCoordinator: AppStartupCoordinator) {
    PerformanceTrace.start(key = STARTUP_INITIALIZE_TRACE_KEY, event = "startup_initialize")
    try {
        appStartupCoordinator.initialize()
        PerformanceTrace.end(key = STARTUP_INITIALIZE_TRACE_KEY, outcome = "ready")
    } catch (throwable: Throwable) {
        PerformanceTrace.end(
            key = STARTUP_INITIALIZE_TRACE_KEY,
            outcome = "failed",
            "error" to (throwable.message ?: throwable::class.simpleName),
        )
        throw throwable
    }
}
