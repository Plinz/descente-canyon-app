package fr.descentecanyon.app.ui.outing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.DailyWeather
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.LogbookEntry
import fr.descentecanyon.app.domain.model.OutingAnchor
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.SharedContent
import fr.descentecanyon.app.domain.model.SharedNextCanyon
import fr.descentecanyon.app.domain.model.SharedOuting
import fr.descentecanyon.app.domain.model.SharedOutingSummary
import fr.descentecanyon.app.domain.model.SharedPlace
import fr.descentecanyon.app.domain.model.SharedStay
import fr.descentecanyon.app.domain.model.SharedTiming
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.SunCalculator
import fr.descentecanyon.app.domain.model.WeatherCondition
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitRepository
import fr.descentecanyon.app.domain.repository.LogbookRepository
import fr.descentecanyon.app.domain.repository.OutingPreferencesRepository
import fr.descentecanyon.app.domain.repository.OutingRepository
import fr.descentecanyon.app.domain.repository.PlaceRepository
import fr.descentecanyon.app.domain.repository.ShareRepository
import fr.descentecanyon.app.domain.repository.StayRepository
import fr.descentecanyon.app.domain.usecase.GetPersonalPaceUseCase
import fr.descentecanyon.app.domain.usecase.GetPlaceWeatherUseCase
import fr.descentecanyon.app.domain.usecase.ObserveCanyonZonesUseCase
import fr.descentecanyon.app.ui.common.shareText
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.components.debitLevelColor
import fr.descentecanyon.app.ui.components.debitLevelLabel
import fr.descentecanyon.app.ui.components.longDayLabel
import fr.descentecanyon.app.ui.components.relativeDayPhrase
import fr.descentecanyon.app.ui.components.shortDayLabel
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.DcEmptyState
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Composable
fun StayScreen(
    onBackClick: () -> Unit,
    onEdit: (stayId: Long) -> Unit,
    onChooseCanyon: (StayDayRequest) -> Unit,
    onOpenOuting: (OutingPlanRequest) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StayViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val shareState by viewModel.shareState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val contentWidth = rememberDcContentWidth(maxWidth = 720.dp)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.isGone) { if (state.isGone) onBackClick() }
    LaunchedEffect(shareState.url, shareState.failed) {
        shareState.url?.let { url ->
            viewModel.shareHandled()
            context.shareText(
                resources.getString(
                    R.string.stay_share_text,
                    state.place?.name.orEmpty(),
                    state.stay?.let {
                        stayRangeLabelOf(it, resources)
                    }.orEmpty(),
                    url,
                ),
            )
        }
        if (shareState.failed) {
            viewModel.shareHandled()
            snackbarHostState.showSnackbar(resources.getString(R.string.stay_share_failed))
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.stay_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete()
                }) { Text(stringResource(R.string.stay_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            CompactAppBar(
                title = state.place?.name ?: stringResource(R.string.stay_title),
                navigation = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (state.isLoadingWeather) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more_actions))
                        }
                        DcDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (shareState.available) {
                                DcDropdownMenuItem(
                                    text = stringResource(R.string.stay_share),
                                    icon = Icons.Default.Share,
                                    onClick = {
                                        menu = false
                                        viewModel.shareStay()
                                    },
                                    modifier = Modifier.testTag(TestTags.STAY_SHARE),
                                )
                            }
                            DcDropdownMenuItem(
                                text = stringResource(R.string.stay_edit),
                                icon = Icons.Default.Edit,
                                onClick = {
                                    menu = false
                                    state.stay?.let { onEdit(it.id) }
                                },
                            )
                            DcDropdownMenuItem(
                                text = stringResource(R.string.stay_delete),
                                icon = Icons.Default.Delete,
                                onClick = {
                                    menu = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        val stay = state.stay ?: return@Scaffold
        Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.fillMaxHeight().width(contentWidth).testTag(TestTags.STAY_LIST),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header") { StayHeader(stay = stay, weatherProblem = state.weatherProblem) }
                if (state.days.isEmpty()) {
                    item(key = "over") {
                        DcEmptyState(
                            title = stringResource(R.string.stay_over),
                            body = state.done.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.stay_done_count, it, it) },
                            icon = Icons.Default.EventAvailable,
                        )
                    }
                }
                if (state.done.isNotEmpty()) {
                    item(key = "done") { StayDoneCard(done = state.done) }
                }
                items(state.days, key = { it.date.toString() }) { day ->
                    StayDayCard(
                        day = day,
                        today = state.today,
                        signals = state.signals,
                        underwayId = state.underwayId,
                        onChoose = { onChooseCanyon(StayDayRequest(stay.id, day.date)) },
                        onOpen = { outing -> onOpenOuting(OutingPlanRequest(outing.canyonId, outing.id)) },
                        // The outing stays as it is until another canyon is picked.
                        onChange = { outing -> onChooseCanyon(StayDayRequest(stay.id, day.date, outing.id)) },
                        onRemove = { outing ->
                            viewModel.removeOuting(outing)
                            scope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = resources.getString(R.string.stay_outing_removed, outing.title),
                                    actionLabel = resources.getString(R.string.undo),
                                    duration = SnackbarDuration.Short,
                                )
                                if (result == SnackbarResult.ActionPerformed) viewModel.restoreOuting(outing)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun StayHeader(stay: Stay, weatherProblem: StayWeatherProblem?) {
    val colors = LocalDcColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stayRangeLabel(stay), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.stay_intro), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        weatherProblem?.let { problem ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.testTag(TestTags.STAY_WEATHER_PROBLEM),
            ) {
                Icon(Icons.Default.CloudOff, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
                Text(
                    stringResource(
                        when (problem) {
                            StayWeatherProblem.OFFLINE -> R.string.stay_weather_offline
                            StayWeatherProblem.FAILED -> R.string.stay_weather_failed
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

/** "Séjour du 12 juil. 2026 au 18 juil. 2026". */
@Composable
internal fun stayRangeLabel(stay: Stay): String {
    val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalLocale.current.platformLocale)
    return stringResource(R.string.places_stay_range, stay.start.format(formatter), stay.end.format(formatter))
}

/** The same as [stayRangeLabel], outside composition (the text of a shared link). */
private fun stayRangeLabelOf(stay: Stay, resources: android.content.res.Resources): String {
    val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(resources.configuration.locales[0])
    return resources.getString(R.string.places_stay_range, stay.start.format(formatter), stay.end.format(formatter))
}

/** The canyons done on the days of the stay already past. */
@Composable
private fun StayDoneCard(done: List<LogbookEntry>) {
    val colors = LocalDcColors.current
    DcCard(modifier = Modifier.fillMaxWidth().testTag(TestTags.STAY_DONE), contentPadding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.stay_done_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            done.forEach { entry ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = colors.riskLow, modifier = Modifier.size(16.dp))
                    Text(entry.canyonName, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(shortDayLabel(entry.date), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                }
            }
        }
    }
}
