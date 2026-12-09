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
internal fun StayDayCard(
    day: StayDay,
    today: LocalDate,
    signals: Map<Long, StayOutingSignals>,
    underwayId: Long?,
    onChoose: () -> Unit,
    onOpen: (PlannedOuting) -> Unit,
    onChange: (PlannedOuting) -> Unit,
    onRemove: (PlannedOuting) -> Unit,
) {
    val colors = LocalDcColors.current
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    DcCard(modifier = Modifier.fillMaxWidth().testTag(TestTags.stayDay(day.date.toString())), contentPadding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(longDayLabel(day.date), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (day.date == today) {
                        Text(
                            stringResource(R.string.outing_day_today),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }
                }
                day.weather?.let { weather ->
                    Icon(
                        weatherIcon(weather.condition),
                        contentDescription = stringResource(weatherConditionRes(weather.condition)),
                        tint = if (weather.condition ==
                            WeatherCondition.THUNDERSTORM
                        ) {
                            MaterialTheme.colorScheme.error
                        } else {
                            colors.textSecondary
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            when {
                day.weather?.condition == WeatherCondition.THUNDERSTORM -> SignalLine(
                    icon = Icons.Default.WarningAmber,
                    text = stringResource(R.string.outing_conditions_storm),
                )

                day.weather != null -> Text(
                    forecastText(resources, day.weather, locale),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )

                day.forecastFrom != null -> Text(
                    stringResource(R.string.stay_weather_later, shortDayLabel(day.forecastFrom)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
            }
            day.done.forEach { entry ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = colors.riskLow, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.stay_day_done, entry.canyonName), style = MaterialTheme.typography.bodyMedium)
                }
            }
            day.outings.forEach { outing ->
                StayOutingRow(
                    outing = outing,
                    signals = signals[outing.id] ?: StayOutingSignals(),
                    underway = outing.id == underwayId,
                    today = today,
                    onClick = { onOpen(outing) },
                    onChange = { onChange(outing) },
                    onRemove = { onRemove(outing) },
                )
            }
            if (day.outings.isEmpty() && day.done.isEmpty()) {
                TextButton(
                    onClick = onChoose,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    modifier = Modifier.testTag(TestTags.stayChoose(day.date.toString())),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(stringResource(R.string.stay_choose_canyon), modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun SignalLine(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun StayOutingRow(
    outing: PlannedOuting,
    signals: StayOutingSignals,
    underway: Boolean,
    today: LocalDate,
    onClick: () -> Unit,
    onChange: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalDcColors.current
    val locale = LocalLocale.current.platformLocale
    val zone = signals.zone ?: ZoneId.systemDefault()
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    val departure = (outing.departure ?: outing.start).atZone(zone).toLocalTime().format(time)
    val back = outing.expectedBack.atZone(zone).toLocalTime().format(time)
    var menu by remember { mutableStateOf(false) }
    DcCard(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(TestTags.outingRow(outing.id)), contentPadding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.Hiking, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(outing.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                val times = if (outing.departure != null) R.string.outings_row_times else R.string.outings_row_times_walk
                Text(stringResource(times, departure, back), style = MaterialTheme.typography.bodySmall)
                if (signals.endsAtNight) SignalLine(icon = Icons.Default.NightsStay, text = stringResource(R.string.stay_outing_night))
                signals.lastReport?.let { report ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(8.dp).background(debitLevelColor(report.niveau), MaterialTheme.shapes.small))
                        Text(
                            stringResource(
                                R.string.outing_conditions_last_report,
                                debitLevelLabel(report.niveau),
                                relativeDayPhrase(report.date, today),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                }
            }
            // The group is out: the outing is followed from its plan until the return.
            if (!underway) {
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.testTag(TestTags.stayOutingMenu(outing.id))) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more_actions))
                    }
                    DcDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DcDropdownMenuItem(
                            text = stringResource(R.string.stay_outing_change),
                            icon = Icons.Default.SwapHoriz,
                            onClick = {
                                menu = false
                                onChange()
                            },
                        )
                        DcDropdownMenuItem(
                            text = stringResource(R.string.stay_outing_remove),
                            icon = Icons.Default.Delete,
                            onClick = {
                                menu = false
                                onRemove()
                            },
                        )
                    }
                }
            }
        }
    }
}
