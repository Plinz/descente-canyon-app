package fr.descentecanyon.app.ui.welcome

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AuthState
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.OnboardingState
import fr.descentecanyon.app.domain.model.Tour
import fr.descentecanyon.app.domain.model.TourPage
import fr.descentecanyon.app.domain.model.tourPages
import fr.descentecanyon.app.ui.auth.AuthViewModel
import fr.descentecanyon.app.ui.auth.LoginDialog
import fr.descentecanyon.app.ui.design.DcZonePickerSheet
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding
import fr.descentecanyon.app.ui.test.TestTags
import kotlinx.coroutines.launch

/**
 * A presentation in pages, seen in one go: the welcome of a new install (what the app does, then the
 * area, the position and the account), or the news of an update. Swiped or stepped with "Suivant",
 * skipped at any time; [onDone] gets the hints the pages seen make needless.
 *
 * [replay]: opened again from the settings, it shows the news of this version whatever was seen.
 */
@Composable
fun OnboardingTourScreen(
    tour: Tour,
    onDone: (coveredHints: Set<Hint>) -> Unit,
    modifier: Modifier = Modifier,
    replay: Boolean = false,
    viewModel: OnboardingTourViewModel = hiltViewModel(),
    authViewModel: AuthViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val auth by authViewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalDcColors.current
    val scope = rememberCoroutineScope()
    val contentWidth = rememberDcContentWidth(maxWidth = 560.dp)
    val horizontalPadding = rememberDcScreenHorizontalPadding()
    var showZones by rememberSaveable { mutableStateOf(false) }
    var showLogin by rememberSaveable { mutableStateOf(false) }
    // Once on the account page, it stays, logged in or not: the pages never move under the finger.
    var accountReached by rememberSaveable { mutableStateOf(false) }
    var seenPages by rememberSaveable { mutableStateOf(emptyList<String>()) }

    val connected = auth.authState is AuthState.Connected
    val whatsNewSeen = if (replay) OnboardingState.WHATS_NEW_VERSION - 1 else viewModel.whatsNewSeen
    val pages = remember(tour, whatsNewSeen, connected, accountReached) {
        tourPages(tour, whatsNewSeen, connected = connected && !accountReached)
    }
    val pagerState = rememberPagerState { pages.size }
    val isLastPage = pagerState.currentPage >= pages.lastIndex
    val finish = {
        val seen = pages.filter { it.name in seenPages }
        onDone(seen.mapNotNull { it.coveredHint }.toSet())
    }

    if (pages.isEmpty()) {
        LaunchedEffect(Unit) { onDone(emptySet()) }
        return
    }
    LaunchedEffect(pagerState, pages) {
        snapshotFlow { pagerState.settledPage }.collect { index ->
            val page = pages.getOrNull(index) ?: return@collect
            if (page.name !in seenPages) seenPages = seenPages + page.name
            if (page == TourPage.ACCOUNT) accountReached = true
        }
    }
    LaunchedEffect(connected) {
        if (connected) showLogin = false
    }
    BackHandler(enabled = pagerState.currentPage > 0) {
        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
    }

    Surface(modifier = modifier.fillMaxSize(), color = colors.backgroundBase, contentColor = colors.textPrimary) {
        Box(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(modifier = Modifier.width(contentWidth).fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = horizontalPadding - 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isLastPage) {
                        TextButton(onClick = finish, modifier = Modifier.testTag(TestTags.TOUR_SKIP)) {
                            Text(stringResource(R.string.tour_skip))
                        }
                    }
                }
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag(TestTags.TOUR_PAGER),
                    key = { index -> pages[index].name },
                    verticalAlignment = Alignment.Top,
                ) { index ->
                    TourPageContent(
                        page = pages[index],
                        tour = tour,
                        zoneState = state,
                        authState = auth.authState,
                        onChooseZone = { showZones = true },
                        onLogin = { showLogin = true },
                        horizontalPadding = horizontalPadding,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PageDots(count = pages.size, current = pagerState.currentPage)
                    Button(
                        onClick = {
                            if (isLastPage) {
                                finish()
                            } else {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            }
                        },
                        modifier = Modifier.testTag(TestTags.TOUR_NEXT),
                    ) {
                        Text(stringResource(if (isLastPage) R.string.tour_done else R.string.tour_next))
                    }
                }
            }
        }
    }

    if (showZones) {
        DcZonePickerSheet(
            zones = state.zones,
            selectedCountry = state.selectedCountry,
            selectedSubdivision = state.selectedSubdivision,
            subtitle = stringResource(R.string.welcome_zone_hint),
            onZoneSelected = { country, subdivision ->
                viewModel.selectZone(country, subdivision)
                showZones = false
            },
            onDismiss = { showZones = false },
        )
    }
    if (showLogin) {
        LoginDialog(
            uiState = auth,
            onUsernameChanged = authViewModel::onUsernameChanged,
            onPasswordChanged = authViewModel::onPasswordChanged,
            onLogin = authViewModel::login,
            onLogout = authViewModel::logout,
            onDismiss = { showLogin = false },
        )
    }
}

/** Where the tour is: the current page is a longer pill. */
@Composable
private fun PageDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    val description = stringResource(R.string.tour_progress, current + 1, count)
    Row(
        modifier = modifier.semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            val selected = index == current
            val width by animateDpAsState(if (selected) 20.dp else 8.dp, label = "dot_width")
            val color by animateColorAsState(
                if (selected) colors.primaryAction else colors.textMuted.copy(alpha = 0.45f),
                label = "dot_color",
            )
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(width)
                    .background(color, LocalDcShapes.current.pill),
            )
        }
    }
}
