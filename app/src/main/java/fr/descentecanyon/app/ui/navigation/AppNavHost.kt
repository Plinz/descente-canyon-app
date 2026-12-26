package fr.descentecanyon.app.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import fr.descentecanyon.app.domain.model.AppCanyons
import fr.descentecanyon.app.domain.model.LogbookEntry
import fr.descentecanyon.app.domain.model.Tour
import fr.descentecanyon.app.ui.account.FeedbackScreen
import fr.descentecanyon.app.ui.account.LogbookScreen
import fr.descentecanyon.app.ui.account.LogbookTab
import fr.descentecanyon.app.ui.account.MyAccountScreen
import fr.descentecanyon.app.ui.applyAppRootNavigation
import fr.descentecanyon.app.ui.canyon.CanyonDetailScreen
import fr.descentecanyon.app.ui.canyon.CanyonPointsMapScreen
import fr.descentecanyon.app.ui.canyon.DebitPredictionInfoScreen
import fr.descentecanyon.app.ui.canyon.PhotoGalleryScreen
import fr.descentecanyon.app.ui.canyon.RiverInfoScreen
import fr.descentecanyon.app.ui.debit.DebitFormScreen
import fr.descentecanyon.app.ui.design.LocalDcMotion
import fr.descentecanyon.app.ui.design.LocalScreenVisibilityScope
import fr.descentecanyon.app.ui.design.LocalSharedTransitionScope
import fr.descentecanyon.app.ui.favorites.FavoritesScreen
import fr.descentecanyon.app.ui.home.HomeScreen
import fr.descentecanyon.app.ui.interest.InterestRatingFormScreen
import fr.descentecanyon.app.ui.notifications.NotificationCenterScreen
import fr.descentecanyon.app.ui.outing.EmergencyScreen
import fr.descentecanyon.app.ui.outing.OutingPlanRequest
import fr.descentecanyon.app.ui.outing.OutingPlanScreen
import fr.descentecanyon.app.ui.outing.OutingSettingsScreen
import fr.descentecanyon.app.ui.outing.OutingsScreen
import fr.descentecanyon.app.ui.outing.PlacesScreen
import fr.descentecanyon.app.ui.outing.SharedLinkScreen
import fr.descentecanyon.app.ui.outing.SharedOutingRequest
import fr.descentecanyon.app.ui.outing.StayDayRequest
import fr.descentecanyon.app.ui.outing.StayEditScreen
import fr.descentecanyon.app.ui.outing.StayScreen
import fr.descentecanyon.app.ui.pending.PendingDebitsScreen
import fr.descentecanyon.app.ui.proposal.CanyonProposalScreen
import fr.descentecanyon.app.ui.search.SearchScreen
import fr.descentecanyon.app.ui.settings.SettingsScreen
import fr.descentecanyon.app.ui.users.UserProfileScreen
import fr.descentecanyon.app.ui.users.UserSearchScreen
import fr.descentecanyon.app.ui.welcome.OnboardingTourScreen
import java.time.LocalDate

/**
 * Every navigation started from a click goes through [dropUnlessResumed]: while a screen enters or
 * leaves it is not resumed, so a second tap on "back" cannot pop the start destination (blank
 * screen) and a second tap on a link cannot push the same screen twice.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppNavHost(navController: NavHostController, topLevelContentPadding: PaddingValues = PaddingValues()) {
    // A canyon card and the page of its canyon share their bounds: the scope is read by both.
    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            AppNavGraph(navController, topLevelContentPadding)
        }
    }
}

@Composable
private fun AppNavGraph(navController: NavHostController, topLevelContentPadding: PaddingValues) {
    val motion = LocalDcMotion.current
    val screenTransition = tween<Float>(durationMillis = motion.screenTransitionMillis, easing = motion.easing)
    val canyonTransition = tween<Float>(durationMillis = CANYON_TRANSITION_MILLIS)
    NavHost(
        navController = navController,
        startDestination = Screen.Home,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        // The default fade lasts 700 ms: short transitions keep the app responsive.
        enterTransition = { fadeIn(screenTransition) },
        exitTransition = { fadeOut(screenTransition) },
        popEnterTransition = { fadeIn(screenTransition) },
        popExitTransition = { fadeOut(screenTransition) },
    ) {
        composable<Screen.Home>(
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            HomeScreen(
                onCanyonClick = dropUnlessResumedWith { canyonId: Int ->
                    navController.navigateSingleTop(Screen.CanyonDetail(canyonId))
                },
                // A search bar: Explorer opens ready to type, without a second tap on its field.
                onQuickSearchClick = dropUnlessResumed {
                    navController.navigateSingleTop(Screen.Search)
                    navController.requestExplorerQueryFocus()
                },
                onMapClick = dropUnlessResumed {
                    navController.navigateSingleTop(Screen.Search)
                    navController.requestExplorerMap()
                },
                onUsersClick = dropUnlessResumed {
                    navController.navigateSingleTop(Screen.UserSearch)
                },
                onPendingDebitsClick = dropUnlessResumed {
                    navController.navigateSingleTop(Screen.PendingDebits)
                },
                onOutingClick = dropUnlessResumedWith { canyonId: Int, outingId: Long ->
                    navController.navigateSingleTop(Screen.OutingPlan(canyonId, outingId))
                },
                onOutingsClick = dropUnlessResumed { navController.navigateSingleTop(Screen.Outings) },
                onStayClick = dropUnlessResumedWith { stayId: Long -> navController.navigateSingleTop(Screen.Stay(stayId)) },
                // Back from the outing: the flow seen is the most useful report (the site knows no canyon added in the app).
                onOutingEnded = dropUnlessResumedWith { canyonId: Int ->
                    if (!AppCanyons.isAppCanyon(canyonId)) navController.navigateSingleTop(Screen.DebitForm(canyonId))
                },
                onEmergencyClick = dropUnlessResumedWith { canyonId: Int -> navController.navigateSingleTop(Screen.Emergency(canyonId)) },
                contentPadding = topLevelContentPadding,
            )
        }

        composable<Screen.Search>(
            enterTransition = { EnterTransition.None },
            // The list stays under the canyon card that grows into its page, and shows again as it shrinks back.
            exitTransition = { fadeOut(canyonTransition) },
            popEnterTransition = { fadeIn(canyonTransition) },
            popExitTransition = { ExitTransition.None },
        ) { backStackEntry ->
            val openMapRequested by backStackEntry.savedStateHandle
                .getStateFlow(EXPLORER_OPEN_MAP_KEY, false)
                .collectAsStateWithLifecycle()
            val focusQueryRequested by backStackEntry.savedStateHandle
                .getStateFlow(EXPLORER_FOCUS_QUERY_KEY, false)
                .collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalScreenVisibilityScope provides this) {
                SearchScreen(
                    onCanyonClick = dropUnlessResumedWith { canyonId: Int ->
                        navController.navigateSingleTop(Screen.CanyonDetail(canyonId))
                    },
                    onProposeCanyon = dropUnlessResumedWith { name: String ->
                        navController.navigateSingleTop(Screen.CanyonProposal(name = name))
                    },
                    openMapRequested = openMapRequested,
                    onOpenMapHandled = { backStackEntry.savedStateHandle[EXPLORER_OPEN_MAP_KEY] = false },
                    focusQueryRequested = focusQueryRequested,
                    onFocusQueryHandled = { backStackEntry.savedStateHandle[EXPLORER_FOCUS_QUERY_KEY] = false },
                    contentPadding = topLevelContentPadding,
                )
            }
        }

        composable<Screen.Favorites>(
            enterTransition = { EnterTransition.None },
            // The list stays under the canyon card that grows into its page, and shows again as it shrinks back.
            exitTransition = { fadeOut(canyonTransition) },
            popEnterTransition = { fadeIn(canyonTransition) },
            popExitTransition = { ExitTransition.None },
        ) {
            CompositionLocalProvider(LocalScreenVisibilityScope provides this) {
                FavoritesScreen(
                    onCanyonClick = dropUnlessResumedWith { canyonId: Int ->
                        navController.navigateSingleTop(Screen.CanyonDetail(canyonId))
                    },
                    // Another tab: navigated to like from the bottom bar, so "back" returns home.
                    onSearchClick = dropUnlessResumed {
                        navController.navigate(Screen.Search) { applyAppRootNavigation(navController.graph.findStartDestination().id) }
                    },
                    contentPadding = topLevelContentPadding,
                )
            }
        }

        composable<Screen.CanyonDetail> { backStackEntry ->
            val detail = backStackEntry.toRoute<Screen.CanyonDetail>()
            // From the search of a day of a stay: the page plans the canyon for that day.
            val planDay = detail.stayDate?.takeIf { detail.stayId > 0 }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val refreshDebitsAfterSubmission by backStackEntry.savedStateHandle
                .getStateFlow(DEBIT_SUBMISSION_REFRESH_KEY, false)
                .collectAsStateWithLifecycle()
            val refreshDetailAfterInterestRating by backStackEntry.savedStateHandle
                .getStateFlow(INTEREST_RATING_REFRESH_KEY, false)
                .collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalScreenVisibilityScope provides this) {
                CanyonDetailScreen(
                    canyonId = detail.canyonId,
                    onBackClick = dropUnlessResumed { navController.popBackStack() },
                    onReportDebitClick = dropUnlessResumed { navController.navigateSingleTop(Screen.DebitForm(detail.canyonId)) },
                    onRateInterestClick = dropUnlessResumed { navController.navigateSingleTop(Screen.InterestRatingForm(detail.canyonId)) },
                    onShowMapClick = dropUnlessResumed { navController.navigateSingleTop(Screen.CanyonPointsMap(detail.canyonId)) },
                    onOpenPredictionInfo = dropUnlessResumed {
                        navController.navigateSingleTop(Screen.DebitPredictionInfo(detail.canyonId))
                    },
                    onOpenRiverInfo = dropUnlessResumed {
                        navController.navigateSingleTop(Screen.RiverInfo(detail.canyonId))
                    },
                    onOpenPhotoGallery = dropUnlessResumedWith { photoId: Long ->
                        navController.navigateSingleTop(Screen.PhotoGallery(detail.canyonId, photoId))
                    },
                    onUserClick = dropUnlessResumedWith { username: String ->
                        navController.navigateSingleTop(Screen.UserProfile(username))
                    },
                    // Not single top: another canyon is pushed so "back" returns to this one; still for the day of the stay.
                    onOpenCanyon = dropUnlessResumedWith { canyonId: Int ->
                        navController.navigate(detail.copy(canyonId = canyonId, openDebitsTab = false, section = null))
                    },
                    planForDay = planDay,
                    onPlanOuting = dropUnlessResumed {
                        if (planDay == null) {
                            navController.navigateSingleTop(Screen.OutingPlan(detail.canyonId))
                        } else {
                            // The plan takes the place of the search: back from it is the stay, which shows the day filled.
                            navController.popBackStack<Screen.StayCanyonPicker>(inclusive = true)
                            navController.openOutingPlan(
                                if (detail.stayOutingId > 0) {
                                    OutingPlanRequest(detail.canyonId, detail.stayOutingId)
                                } else {
                                    OutingPlanRequest(detail.canyonId, date = planDay, stayId = detail.stayId)
                                },
                            )
                        }
                    },
                    onOpenOuting = dropUnlessResumedWith { canyonId: Int, outingId: Long ->
                        navController.navigateSingleTop(Screen.OutingPlan(canyonId, outingId))
                    },
                    onOpenEmergency = dropUnlessResumed { navController.navigateSingleTop(Screen.Emergency(detail.canyonId)) },
                    onReportOuting = dropUnlessResumedWith { entry: LogbookEntry ->
                        navController.navigateSingleTop(Screen.DebitForm(entry.canyonId, date = entry.date.toString()))
                    },
                    onOpenLogbook = dropUnlessResumed { navController.navigateSingleTop(Screen.Logbook()) },
                    onProposeEdit = dropUnlessResumed { navController.navigateSingleTop(Screen.CanyonProposal(detail.canyonId)) },
                    initialSection = detail.initialSection,
                    refreshDebitsAfterSubmission = refreshDebitsAfterSubmission,
                    onRefreshDebitsAfterSubmissionHandled = {
                        backStackEntry.savedStateHandle[DEBIT_SUBMISSION_REFRESH_KEY] = false
                    },
                    refreshDetailAfterInterestRating = refreshDetailAfterInterestRating,
                    onRefreshDetailAfterInterestRatingHandled = {
                        backStackEntry.savedStateHandle[INTEREST_RATING_REFRESH_KEY] = false
                    },
                )
            }
        }

        composable<Screen.Notifications>(
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            NotificationCenterScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onCanyonClick = dropUnlessResumedWith { canyonId: Int ->
                    navController.navigateSingleTop(Screen.CanyonDetail(canyonId, openDebitsTab = true))
                },
                contentPadding = topLevelContentPadding,
            )
        }

        composable<Screen.UserSearch> {
            UserSearchScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onUserClick = dropUnlessResumedWith { username: String -> navController.navigateSingleTop(Screen.UserProfile(username)) },
                contentPadding = topLevelContentPadding,
            )
        }

        composable<Screen.UserProfile> {
            UserProfileScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onOpenCanyon = dropUnlessResumedWith { canyonId: Int ->
                    navController.navigateSingleTop(Screen.CanyonDetail(canyonId, openDebitsTab = true))
                },
                contentPadding = topLevelContentPadding,
            )
        }

        composable<Screen.PhotoGallery> {
            PhotoGalleryScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onClose = { navController.closeIfCurrent<Screen.PhotoGallery>() },
            )
        }

        composable<Screen.CanyonPointsMap>(
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) { backStackEntry ->
            val route = backStackEntry.toRoute<Screen.CanyonPointsMap>()
            CanyonPointsMapScreen(
                canyonId = route.canyonId,
                focus = route.focus,
                trackId = route.trackId,
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onOpenEmergency = dropUnlessResumed { navController.navigateSingleTop(Screen.Emergency(route.canyonId)) },
                contentPadding = topLevelContentPadding,
            )
        }

        composable<Screen.DebitForm> {
            DebitFormScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onSubmissionSuccess = {
                    navController.closeIfCurrent<Screen.DebitForm> { canyon ->
                        canyon?.savedStateHandle?.set(DEBIT_SUBMISSION_REFRESH_KEY, true)
                    }
                },
                onClose = { navController.closeIfCurrent<Screen.DebitForm>() },
                onOpenPendingDebits = dropUnlessResumed { navController.navigateSingleTop(Screen.PendingDebits) },
            )
        }

        composable<Screen.Settings> {
            SettingsScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onOpenFeedback = dropUnlessResumed { navController.navigateSingleTop(Screen.Feedback) },
                onOpenTour = dropUnlessResumed { navController.navigateSingleTop(Screen.OnboardingTour(Tour.WELCOME.name)) },
                onOpenWhatsNew = dropUnlessResumed { navController.navigateSingleTop(Screen.OnboardingTour(Tour.WHATS_NEW.name)) },
                contentPadding = topLevelContentPadding,
            )
        }

        composable<Screen.OnboardingTour> { backStackEntry ->
            val route = backStackEntry.toRoute<Screen.OnboardingTour>()
            OnboardingTourScreen(
                tour = Tour.entries.firstOrNull { it.name == route.tour } ?: Tour.WELCOME,
                replay = true,
                onDone = { navController.popBackStack() },
            )
        }

        composable<Screen.Feedback> {
            FeedbackScreen(onBackClick = dropUnlessResumed { navController.popBackStack() })
        }

        composable<Screen.OutingPlan> { entry ->
            OutingPlanScreen(
                decisionRequest = entry.toRoute<Screen.OutingPlan>().decisionRequest,
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onOpenEmergency = dropUnlessResumedWith { canyonId: Int -> navController.navigateSingleTop(Screen.Emergency(canyonId)) },
                onReportFlow = { canyonId, date ->
                    if (!AppCanyons.isAppCanyon(
                            canyonId,
                        )
                    ) {
                        navController.navigateSingleTop(Screen.DebitForm(canyonId, date = date.toString()))
                    }
                },
                // Over the plan, even when it was opened from that page: back is the plan as it was left.
                onOpenCanyon = dropUnlessResumedWith { canyonId: Int -> navController.navigateSingleTop(Screen.CanyonDetail(canyonId)) },
                onManagePlaces = dropUnlessResumed { navController.navigateSingleTop(Screen.Places) },
                onOpenOutingSettings = dropUnlessResumed { navController.navigateSingleTop(Screen.OutingSettings) },
                // Wherever the plan was opened from (canyon page, stay, notification): the Sorties tab, as its tab opens it.
                onOutingDeleted = {
                    navController.navigate(Screen.Outings) { applyAppRootNavigation(navController.graph.findStartDestination().id) }
                },
            )
        }

        composable<Screen.SharedLink> {
            SharedLinkScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onOpenCanyon = dropUnlessResumedWith { canyonId: Int -> navController.navigateSingleTop(Screen.CanyonDetail(canyonId)) },
                // The plan takes the place of the link: back from it is where the link was opened from.
                onAddOuting = dropUnlessResumedWith { request: SharedOutingRequest ->
                    navController.popBackStack<Screen.SharedLink>(inclusive = true)
                    navController.navigateSingleTop(
                        Screen.OutingPlan(
                            canyonId = request.canyonId,
                            stayId = request.stayId,
                            sharedPayload = request.payload,
                            sharedCode = request.code,
                            sharedVersion = request.version,
                            sharedPlan = request.plan,
                        ),
                    )
                },
                onOpenOuting = dropUnlessResumedWith { canyonId: Int, outingId: Long ->
                    navController.popBackStack<Screen.SharedLink>(inclusive = true)
                    navController.navigateSingleTop(Screen.OutingPlan(canyonId, outingId))
                },
                onOpenStay = dropUnlessResumedWith { stayId: Long -> navController.navigateSingleTop(Screen.Stay(stayId)) },
            )
        }

        composable<Screen.Outings>(
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            OutingsScreen(
                onNewOuting = dropUnlessResumed { navController.navigateSingleTop(Screen.OutingCanyonPicker()) },
                onOpenOuting = dropUnlessResumedWith { request: OutingPlanRequest -> navController.openOutingPlan(request) },
                onOpenStay = dropUnlessResumedWith { stayId: Long -> navController.navigateSingleTop(Screen.Stay(stayId)) },
                onNewStay = dropUnlessResumed { navController.navigateSingleTop(Screen.StayEdit()) },
                onManagePlaces = dropUnlessResumed { navController.navigateSingleTop(Screen.Places) },
                onOpenOutingSettings = dropUnlessResumed { navController.navigateSingleTop(Screen.OutingSettings) },
                onOpenLogbook = dropUnlessResumed { navController.navigateSingleTop(Screen.Logbook()) },
                onOpenLogbookFigures = dropUnlessResumed { navController.navigateSingleTop(Screen.Logbook(LogbookTab.BILAN.ordinal)) },
                onReportFlow = { canyonId, date -> navController.navigateSingleTop(Screen.DebitForm(canyonId, date = date.toString())) },
                contentPadding = topLevelContentPadding,
            )
        }

        composable<Screen.OutingCanyonPicker> {
            // The search the user knows, the favorites first: a canyon opens the plan of the outing, in place of the search.
            SearchScreen(
                onCanyonClick = dropUnlessResumedWith { canyonId: Int ->
                    navController.navigate(Screen.OutingPlan(canyonId)) {
                        popUpTo<Screen.OutingCanyonPicker> { inclusive = true }
                    }
                },
                onBackClick = dropUnlessResumed { navController.popBackStack() },
            )
        }

        composable<Screen.Places> {
            PlacesScreen(onBackClick = dropUnlessResumed { navController.popBackStack() })
        }

        composable<Screen.OutingSettings> {
            OutingSettingsScreen(onBackClick = dropUnlessResumed { navController.popBackStack() })
        }

        composable<Screen.Stay> {
            StayScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onEdit = dropUnlessResumedWith { stayId: Long -> navController.navigateSingleTop(Screen.StayEdit(stayId)) },
                onChooseCanyon = dropUnlessResumedWith { request: StayDayRequest ->
                    navController.navigateSingleTop(Screen.StayCanyonPicker(request.stayId, request.date.toString(), request.outingId))
                },
                onOpenOuting = dropUnlessResumedWith { request: OutingPlanRequest -> navController.openOutingPlan(request) },
            )
        }

        composable<Screen.StayEdit> {
            StayEditScreen(
                onClose = dropUnlessResumed { navController.popBackStack() },
                // A new stay opens in place of its form; a stay changed goes back to it.
                onSaved = { stayId, isNew ->
                    navController.closeIfCurrent<Screen.StayEdit>()
                    if (isNew) navController.navigateSingleTop(Screen.Stay(stayId))
                },
            )
        }

        composable<Screen.StayCanyonPicker> { backStackEntry ->
            val day = backStackEntry.toRoute<Screen.StayCanyonPicker>()
            // The search the user knows, around the place of the stay: a canyon opens its page, which plans it for the day.
            SearchScreen(
                onCanyonClick = dropUnlessResumedWith { canyonId: Int ->
                    navController.navigateSingleTop(
                        Screen.CanyonDetail(canyonId, stayId = day.stayId, stayDate = day.date, stayOutingId = day.outingId),
                    )
                },
                onBackClick = dropUnlessResumed { navController.popBackStack() },
            )
        }

        composable<Screen.Logbook> {
            LogbookScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onCanyonClick = dropUnlessResumedWith { canyonId: Int -> navController.navigateSingleTop(Screen.CanyonDetail(canyonId)) },
                onReportFlow = dropUnlessResumedWith { entry: LogbookEntry ->
                    navController.navigateSingleTop(Screen.DebitForm(entry.canyonId, date = entry.date.toString()))
                },
            )
        }

        composable<Screen.MyAccount>(
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            MyAccountScreen(
                onOpenLogbook = dropUnlessResumedWith { tab: LogbookTab -> navController.navigateSingleTop(Screen.Logbook(tab.ordinal)) },
                onOpenMemberProfile = dropUnlessResumedWith { username: String ->
                    navController.navigateSingleTop(Screen.UserProfile(username))
                },
                onOpenNotifications = dropUnlessResumed { navController.navigateSingleTop(Screen.Notifications) },
                onOpenSettings = dropUnlessResumed { navController.navigateSingleTop(Screen.Settings) },
                onOpenPendingDebits = dropUnlessResumed { navController.navigateSingleTop(Screen.PendingDebits) },
                onOpenFeedback = dropUnlessResumed { navController.navigateSingleTop(Screen.Feedback) },
                onProposeCanyon = dropUnlessResumed { navController.navigateSingleTop(Screen.CanyonProposal()) },
                onOpenCanyon = dropUnlessResumedWith { canyonId: Int -> navController.navigateSingleTop(Screen.CanyonDetail(canyonId)) },
                contentPadding = topLevelContentPadding,
            )
        }

        composable<Screen.CanyonProposal> {
            CanyonProposalScreen(
                onClose = { navController.closeIfCurrent<Screen.CanyonProposal>() },
                onOpenCanyon = dropUnlessResumedWith { canyonId: Int -> navController.navigateSingleTop(Screen.CanyonDetail(canyonId)) },
            )
        }

        composable<Screen.Emergency> {
            EmergencyScreen(onBackClick = dropUnlessResumed { navController.popBackStack() })
        }

        composable<Screen.PendingDebits> {
            PendingDebitsScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onCanyonClick = dropUnlessResumedWith { canyonId: Int -> navController.navigateSingleTop(Screen.CanyonDetail(canyonId)) },
                contentPadding = topLevelContentPadding,
            )
        }

        composable<Screen.InterestRatingForm> {
            InterestRatingFormScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                onSubmissionSuccess = {
                    navController.closeIfCurrent<Screen.InterestRatingForm> { canyon ->
                        canyon?.savedStateHandle?.set(INTEREST_RATING_REFRESH_KEY, true)
                    }
                },
            )
        }

        composable<Screen.DebitPredictionInfo> {
            DebitPredictionInfoScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                contentPadding = topLevelContentPadding,
            )
        }

        composable<Screen.RiverInfo> {
            RiverInfoScreen(
                onBackClick = dropUnlessResumed { navController.popBackStack() },
                contentPadding = topLevelContentPadding,
            )
        }
    }
}

/**
 * Closes the screen [T] once its work is done (report sent, nothing to show). Not a click: it must
 * run even while the screen is not resumed, but never when the user already left it, where popping
 * would close another screen. [beforeClose] receives the screen below.
 */
private inline fun <reified T : Screen> NavHostController.closeIfCurrent(beforeClose: (NavBackStackEntry?) -> Unit = {}) {
    if (currentBackStackEntry?.destination?.hasRoute(T::class) != true) return
    beforeClose(previousBackStackEntry)
    popBackStack()
}

/** [dropUnlessResumed] for a click that carries a value (the canyon or the photo clicked). */
@Composable
private fun <T> dropUnlessResumedWith(block: (T) -> Unit): (T) -> Unit {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return { value -> if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) block(value) }
}

/** [dropUnlessResumed] for a click that carries two values (the canyon and the outing clicked). */
@Composable
private fun <A, B> dropUnlessResumedWith(block: (A, B) -> Unit): (A, B) -> Unit {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return { first, second -> if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) block(first, second) }
}

private fun NavHostController.openOutingPlan(request: OutingPlanRequest) = navigateSingleTop(
    Screen.OutingPlan(request.canyonId, request.outingId, request.date?.toString(), request.placeId, request.stayId),
)

private const val DEBIT_SUBMISSION_REFRESH_KEY = "debit_submission_refresh"
private const val EXPLORER_OPEN_MAP_KEY = "explorer_open_map"
private const val EXPLORER_FOCUS_QUERY_KEY = "explorer_focus_query"

/** Explorer, just opened (the current screen), shows its map rather than its list. */
internal fun NavHostController.requestExplorerMap() {
    currentBackStackEntry?.takeIf { it.destination.hasRoute(Screen.Search::class) }?.savedStateHandle?.set(EXPLORER_OPEN_MAP_KEY, true)
}

/** Explorer, just opened (the current screen), shows its list with the search field focused and the keyboard up. */
internal fun NavHostController.requestExplorerQueryFocus() {
    currentBackStackEntry?.takeIf { it.destination.hasRoute(Screen.Search::class) }?.savedStateHandle?.set(EXPLORER_FOCUS_QUERY_KEY, true)
}

/** Same duration as the shared bounds of the card and the page. */
private const val CANYON_TRANSITION_MILLIS = 350
private const val INTEREST_RATING_REFRESH_KEY = "interest_rating_refresh"

internal fun NavHostController.navigateSingleTop(screen: Screen) {
    navigate(screen) {
        applySingleTopNavigation()
    }
}

internal fun NavOptionsBuilder.applySingleTopNavigation() {
    launchSingleTop = true
}
