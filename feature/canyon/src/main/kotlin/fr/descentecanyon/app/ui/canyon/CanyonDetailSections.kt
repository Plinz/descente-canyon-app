package fr.descentecanyon.app.ui.canyon

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonDuration
import fr.descentecanyon.app.domain.model.CanyonEdfPracticability
import fr.descentecanyon.app.domain.model.CanyonPhoto
import fr.descentecanyon.app.domain.model.CanyonSeasonality
import fr.descentecanyon.app.domain.model.CanyonSection
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.LogbookEntry
import fr.descentecanyon.app.domain.model.NearbyCanyon
import fr.descentecanyon.app.domain.model.isAddedInApp
import fr.descentecanyon.app.ui.components.debitLevelColor
import fr.descentecanyon.app.ui.components.debitLevelLabel
import fr.descentecanyon.app.ui.components.relativeDayPhrase
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDate
import java.time.Month
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun CanyonDetailContent(
    detail: CanyonDetail,
    isRefreshingDetail: Boolean,
    isOnline: Boolean,
    isLoadingPhotos: Boolean,
    photoError: String?,
    isLoadingDebits: Boolean,
    debitError: String?,
    edfStatus: CanyonEdfPracticability?,
    isLoadingEdfStatus: Boolean,
    edfStatusError: String?,
    edfStatusSourceUrl: String?,
    weather: fr.descentecanyon.app.domain.model.CanyonWeather?,
    isLoadingWeather: Boolean,
    weatherError: String?,
    predictions: CanyonDebitPredictions?,
    isLoadingPredictions: Boolean,
    predictionError: String?,
    onOpenPredictionInfo: () -> Unit,
    onOpenRiverInfo: () -> Unit,
    downloadingPhotoIds: Set<Long>,
    onOpenPhotoGallery: (Long) -> Unit,
    memberAuthors: Set<String>,
    onUserClick: (String) -> Unit,
    onPersistedPhotoMissing: (Long) -> Unit,
    initialSection: CanyonSection?,
    modifier: Modifier = Modifier,
    /** Météo-France's vigilance, on a French canyon. */
    vigilance: CanyonVigilance? = null,
    personalNote: String? = null,
    /** The photo at the top of the page; the first of the gallery when none was picked. */
    heroPhoto: CanyonPhoto? = detail.photos.firstOrNull(),
    /** The months of the canyon computed in advance, until its own reports are read. */
    precomputedSeasonality: CanyonSeasonality? = null,
    nearbyCanyons: List<NearbyCanyon> = emptyList(),
    /** Today's flow estimate of [nearbyCanyons], by canyon id. */
    nearbyEstimates: Map<Int, DailyDebitPrediction> = emptyMap(),
    onNearbyCanyonClick: (Int) -> Unit = {},
    /** The map of the points, offered on the header photo and at the head of the topo. */
    onShowMap: (() -> Unit)? = null,
    logbook: List<LogbookEntry> = emptyList(),
    /** Opened by the "My canyon" card, shown here above the tabs, and by the ⋮ menu of the page. */
    myCanyonDialogs: MyCanyonDialogs = rememberMyCanyonDialogs(),
    onReportFlow: (LogbookEntry) -> Unit = {},
    onOpenLogbook: () -> Unit = {},
    bottomContentPadding: Dp = 0.dp,
    listState: LazyListState = rememberLazyListState(),
) {
    // A canyon added in the app has neither photos nor flow reports: they live on the site, which does not know it.
    val isAddedInApp = detail.canyon.isAddedInApp
    var selectedTab by rememberSaveable(initialSection) {
        // The topo first: what people open a canyon sheet for.
        mutableIntStateOf(initialTab(initialSection, isAddedInApp))
    }
    val scope = rememberCoroutineScope()
    val seasonality = remember(precomputedSeasonality, detail.debits) { CanyonSeasonality.best(precomputedSeasonality, detail.debits) }
    val tabs = listOf(
        stringResource(R.string.tab_topo),
        stringResource(R.string.tab_conditions),
        if (isAddedInApp) {
            stringResource(R.string.tab_photos)
        } else if (photoError != null && detail.photos.isEmpty()) {
            stringResource(R.string.tab_photos_unavailable)
        } else if (isLoadingPhotos && detail.photos.isEmpty()) {
            stringResource(R.string.tab_photos_loading)
        } else {
            stringResource(R.string.tab_photos_with_count, detail.photos.size)
        },
        if (isAddedInApp) {
            stringResource(R.string.tab_debits)
        } else if (debitError != null && detail.debits.isEmpty()) {
            stringResource(R.string.tab_debits_unavailable)
        } else if (isLoadingDebits && detail.debits.isEmpty()) {
            stringResource(R.string.tab_debits_loading)
        } else {
            stringResource(R.string.tab_debits_with_count, detail.debits.size)
        },
    )
    // A recent report only: a dot on the tab for an old one would read as the flow of today.
    val recentDebit = detail.debits.firstOrNull()?.takeIf { !isAddedInApp && it.date >= LocalDate.now().minusDays(RECENT_REPORT_DAYS) }
    val conditions = ConditionsData(
        detail = detail,
        edfStatus = edfStatus,
        isLoadingEdfStatus = isLoadingEdfStatus,
        edfStatusError = edfStatusError,
        edfStatusSourceUrl = edfStatusSourceUrl,
        weather = weather,
        isLoadingWeather = isLoadingWeather,
        weatherError = weatherError,
        predictions = predictions,
        isLoadingPredictions = isLoadingPredictions,
        predictionError = predictionError,
        seasonality = seasonality,
        vigilance = vigilance,
    )
    var regulationsExpanded by rememberSaveable { mutableStateOf(false) }
    val hero = heroDebit(detail, predictions, isLoadingPredictions, isLoadingDebits)
    var openSheet by rememberSaveable { mutableStateOf<ConditionsSheet?>(null) }
    openSheet?.let { sheet ->
        ConditionsDetailSheet(
            sheet = sheet,
            data = conditions,
            onOpenPredictionInfo = {
                openSheet = null
                onOpenPredictionInfo()
            },
            onOpenRiverInfo = {
                openSheet = null
                onOpenRiverInfo()
            },
            onDismiss = { openSheet = null },
        )
    }
    var debitsWithComment by rememberSaveable { mutableStateOf(false) }
    var debitsOfThisMonth by rememberSaveable { mutableStateOf(false) }
    val currentMonth = LocalDate.now().month
    val debitList = remember(detail.debits, debitsWithComment, debitsOfThisMonth, currentMonth) {
        debitMonths(detail.debits, debitsWithComment, debitsOfThisMonth, currentMonth)
    }
    fun selectTab(index: Int) {
        selectedTab = index
        // With the tab row pinned, the tab opens at its top, not where the previous one was scrolled to.
        val header = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == TABS_HEADER_KEY }
        if (header != null && listState.firstVisibleItemIndex >= header.index) {
            scope.launch { listState.scrollToItem(header.index) }
        }
    }

    /** From the flow at the top of the page: the tabs may be below the screen, they are brought up with their content. */
    fun openFromSummary(tab: Int) {
        selectedTab = tab
        // Every item above the tabs.
        val header = listOf(!isOnline, isRefreshingDetail && isOnline, true, hasMyCanyon(personalNote, logbook)).count { it }
        scope.launch {
            withFrameNanos {}
            listState.animateScrollToItem(header)
        }
    }

    fun showRegulations() {
        selectedTab = TAB_TOPO
        regulationsExpanded = true
        scope.launch {
            // Once the topo is laid out: the texts are its last item but one, before the room of the button.
            withFrameNanos {}
            withFrameNanos {}
            listState.scrollToItem((listState.layoutInfo.totalItemsCount - 2).coerceAtLeast(0))
            // Below the tabs, pinned at the top of the list.
            val tabsHeight = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == TABS_HEADER_KEY }?.size ?: 0
            listState.scrollBy(-tabsHeight.toFloat())
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().testTag(TestTags.DETAIL_LIST),
        contentPadding = PaddingValues(bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        // Items only when shown: an empty first item would shift the first visible index at the top.
        if (!isOnline) {
            item(key = "offline_banner") { OfflineBanner(modifier = Modifier.animateItem()) }
        }
        if (isRefreshingDetail && isOnline) {
            item(key = "refreshing_banner") { DetailRefreshingBanner(modifier = Modifier.animateItem()) }
        }
        item {
            SummaryCard(
                detail = detail,
                heroPhoto = heroPhoto,
                onPersistedPhotoMissing = onPersistedPhotoMissing,
                onShowMap = onShowMap,
                vigilanceBanner = vigilance?.let { shown ->
                    { VigilanceBanner(vigilance = shown, onClick = { openSheet = ConditionsSheet.VIGILANCE }) }
                },
                heroDebit = hero,
                onOpenDebit = { openFromSummary(if (hero?.hasEstimate == true) TAB_CONDITIONS else TAB_DEBITS) },
                onShowRegulations = ::showRegulations,
            )
        }
        // The user's own memo and descents, whatever the tab; nothing yet, the ⋮ menu offers to add them.
        if (hasMyCanyon(personalNote, logbook)) {
            item(key = "my_canyon") {
                MyCanyonCard(
                    memo = personalNote,
                    entries = logbook,
                    dialogs = myCanyonDialogs,
                    onReportFlow = onReportFlow,
                    onOpenLogbook = onOpenLogbook,
                    canReportFlow = !isAddedInApp,
                    modifier = Modifier.animateItem(),
                )
            }
        }
        stickyHeader(key = TABS_HEADER_KEY) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.background,
            ) {
                tabs.forEachIndexed { index, title ->
                    // Its own content, without the 16 dp the text tab keeps on each side: four tabs and
                    // their counts fit a narrow phone, a long one ("Débits (253)") shrinks rather than wraps.
                    Tab(
                        selected = selectedTab == index,
                        modifier = Modifier.testTag(TestTags.detailTab(index)),
                        enabled = (index != TAB_PHOTOS && index != TAB_DEBITS) || !isAddedInApp,
                        onClick = { selectTab(index) },
                    ) {
                        val style = MaterialTheme.typography.titleSmall
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = title,
                                style = style,
                                maxLines = 1,
                                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize),
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (index == TAB_DEBITS) recentDebit?.let { LatestDebitDot(it) }
                        }
                    }
                }
            }
        }

        when (selectedTab) {
            TAB_CONDITIONS -> conditionsItems(
                data = conditions,
                onOpenSheet = { openSheet = it },
                nearbyCanyons = nearbyCanyons,
                nearbyEstimates = nearbyEstimates,
                onNearbyCanyonClick = onNearbyCanyonClick,
            )

            TAB_TOPO -> {
                onShowMap?.let { showMap ->
                    item(key = "topo_map") {
                        OutlinedButton(
                            onClick = showMap,
                            modifier = Modifier.fillMaxWidth().padding(
                                horizontal = 16.dp,
                                vertical = 8.dp,
                            ).testTag(TestTags.DETAIL_TOPO_MAP),
                        ) {
                            Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.show_map_points), modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
                topoItems(
                    detail = detail,
                    onShowMap = onShowMap,
                    regulationsExpanded = regulationsExpanded,
                    onRegulationsExpandedChange = { regulationsExpanded = it },
                )
            }

            TAB_PHOTOS -> photosItems(
                photos = detail.photos,
                isOnline = isOnline,
                isLoadingPhotos = isLoadingPhotos,
                photoError = photoError,
                downloadingPhotoIds = downloadingPhotoIds,
                onOpenPhotoGallery = onOpenPhotoGallery,
                onPersistedPhotoMissing = onPersistedPhotoMissing,
            )

            // The flows of each month are in the Saison row of the Conditions tab.
            TAB_DEBITS -> debitItems(
                list = debitList,
                month = currentMonth,
                onWithComment = { debitsWithComment = !debitList.withCommentSelected },
                onThisMonth = { debitsOfThisMonth = !debitList.thisMonthSelected },
                isLoadingDebits = isLoadingDebits,
                debitError = debitError,
                memberAuthors = memberAuthors,
                onUserClick = onUserClick,
            )
        }
    }
}

/** The level of the last report on the Débits tab, said in words to a screen reader. */
@Composable
private fun LatestDebitDot(debit: Debit) {
    val description = stringResource(R.string.canyon_latest_debit, debitLevelLabel(debit.niveau), relativeDayPhrase(debit.date))
    Box(
        modifier = Modifier
            .size(9.dp)
            .background(debitLevelColor(debit.niveau), CircleShape)
            .border(0.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), CircleShape)
            .testTag(TestTags.DETAIL_LATEST_DEBIT)
            .semantics { contentDescription = description },
    )
}

/** Offline, everything shown comes from the phone: said once here rather than as errors in each section. */
@Composable
private fun OfflineBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.canyon_offline_banner),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DetailRefreshingBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
            )
            Text(
                text = stringResource(R.string.refreshing_canyon_details),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

private fun LazyListScope.debitItems(
    list: DebitMonths,
    month: Month,
    onWithComment: () -> Unit,
    onThisMonth: () -> Unit,
    isLoadingDebits: Boolean,
    debitError: String?,
    memberAuthors: Set<String>,
    onUserClick: (String) -> Unit,
) {
    // Filters are offered only when some report passes them: with none shown, unfiltered, there is no report.
    val noReport = list.size == 0 && !list.isFiltered
    if (isLoadingDebits && noReport) {
        item {
            LoadingSectionItem(text = stringResource(R.string.loading_debits))
        }
    } else if (noReport) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 32.dp, top = 32.dp, end = 32.dp, bottom = 96.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = debitError ?: stringResource(R.string.no_debits),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        if (isLoadingDebits) {
            item {
                InlineLoadingBanner(
                    text = stringResource(R.string.loading_debits),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        if (list.offersWithComment || list.offersThisMonth) {
            item(key = "debit_filters") {
                DebitFilterChips(list = list, month = month, onWithComment = onWithComment, onThisMonth = onThisMonth)
            }
        }
        // Both filters together can leave nothing, each of them having reports of its own.
        if (list.size == 0) {
            item(key = "debit_no_match") {
                Text(
                    text = stringResource(R.string.debit_filter_no_match),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
        }
        list.months.forEach { (yearMonth, reports) ->
            item(key = "debits_$yearMonth") { DebitMonthHeader(yearMonth) }
            items(
                items = reports,
                key = { it.id },
            ) { debit ->
                DebitListItem(
                    debit = debit,
                    // A name typed without an account has no profile.
                    onAuthorClick = onUserClick.takeIf { debit.auteur in memberAuthors },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
        item {
            // A few filtered reports keep room below them: without it the page jumps back to its header
            // and the filter that was just touched moves away.
            if (list.isFiltered && list.size < FEW_REPORTS) {
                Spacer(modifier = Modifier.fillParentMaxHeight())
            } else {
                Spacer(modifier = Modifier.height(96.dp))
            }
        }
    }
}

@Composable
internal fun LoadingSectionItem(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 32.dp, top = 32.dp, end = 32.dp, bottom = 96.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator()
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun InlineLoadingBanner(text: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val TABS_HEADER_KEY = "canyon_tabs"
private const val RECENT_REPORT_DAYS = 14L

/** Under this many reports a filtered list may not fill the screen. */
private const val FEW_REPORTS = 6

/** The tab of [section]; photos and flow reports live on the site, so a canyon added in the app opens on its topo. */
private fun initialTab(section: CanyonSection?, isAddedInApp: Boolean): Int = when (section) {
    CanyonSection.CONDITIONS -> TAB_CONDITIONS
    CanyonSection.PHOTOS -> if (isAddedInApp) TAB_TOPO else TAB_PHOTOS
    CanyonSection.DEBITS -> if (isAddedInApp) TAB_TOPO else TAB_DEBITS
    CanyonSection.TOPO, CanyonSection.MAP, null -> TAB_TOPO
}

private const val TAB_TOPO = 0
private const val TAB_CONDITIONS = 1
private const val TAB_PHOTOS = 2
private const val TAB_DEBITS = 3
