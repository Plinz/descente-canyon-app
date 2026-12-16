package fr.descentecanyon.app.ui.outing

import android.Manifest
import android.app.KeyguardManager
import android.telephony.TelephonyManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.EmergencyNumber
import fr.descentecanyon.app.domain.model.EmergencyNumbers
import fr.descentecanyon.app.domain.model.EmergencyService
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.location.hasLocationPermission
import fr.descentecanyon.app.ui.location.hasPreciseLocationPermission
import fr.descentecanyon.app.ui.location.observeDeviceFixes
import fr.descentecanyon.app.ui.location.requestLocationSettings
import fr.descentecanyon.app.ui.test.TestTags
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/**
 * What to do in an emergency, offline and in the order of a call to the rescuers: which canyon,
 * the numbers, the position to give or to send, the points of the canyon around and what to say.
 */
@Composable
fun EmergencyScreen(onBackClick: () -> Unit, modifier: Modifier = Modifier, viewModel: EmergencyViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    val contentWidth = rememberDcContentWidth(maxWidth = 720.dp)
    var hasPermission by remember { mutableStateOf(context.hasLocationPermission()) }
    var hasPrecisePermission by remember { mutableStateOf(context.hasPreciseLocationPermission()) }
    var isPositionUnavailable by remember { mutableStateOf(false) }
    var isDeviceLocked by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        hasPermission = context.hasLocationPermission()
        hasPrecisePermission = context.hasPreciseLocationPermission()
        if (!hasPermission) viewModel.onPositionUnavailable()
    }

    val locationSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {}

    LaunchedEffect(Unit) {
        viewModel.setNetworkCountry(context.getSystemService(TelephonyManager::class.java)?.networkCountryIso)
        if (!hasPermission) viewModel.onPositionUnavailable()
    }
    // With the location turned off, no position would ever come: offer to turn it on right away.
    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            requestLocationSettings(context, onEnabled = {}, onResolutionRequired = locationSettingsLauncher::launch, onUnavailable = {})
        }
    }
    LifecycleResumeEffect(Unit) {
        isDeviceLocked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        // The permission may have changed in the system settings meanwhile.
        hasPermission = context.hasLocationPermission()
        hasPrecisePermission = context.hasPreciseLocationPermission()
        onPauseOrDispose {}
    }
    // The coordinates are read aloud on the phone: the screen must not go dark meanwhile.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    // Restarted when the precise location is granted: the fixes of the running request stay approximate.
    DisposableEffect(hasPermission, hasPrecisePermission) {
        if (!hasPermission) {
            onDispose {}
        } else {
            val stop = observeDeviceFixes(
                context,
                onFix = {
                    isPositionUnavailable = false
                    viewModel.onPosition(it)
                },
                onUnavailable = {
                    isPositionUnavailable = true
                    viewModel.onPositionUnavailable()
                },
            )
            onDispose(stop)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            CompactAppBar(
                title = stringResource(R.string.emergency_title),
                navigation = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.fillMaxHeight().width(contentWidth).testTag(TestTags.EMERGENCY_LIST),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { CanyonCard(state, onSelectCanyon = viewModel::selectCanyon) }
                item { CallCard(state, isDeviceLocked = isDeviceLocked) }
                item {
                    PositionCard(
                        state = state,
                        hasPermission = hasPermission,
                        hasPrecisePermission = hasPrecisePermission,
                        isUnavailable = isPositionUnavailable,
                        // With the approximate location granted, Android offers to switch to the precise one.
                        onRequestPermission = {
                            permissionLauncher.launch(
                                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                            )
                        },
                    )
                }
                item {
                    AccidentReportCard(
                        state = state,
                        onChange = viewModel::updateReport,
                        onTimeNow = viewModel::setAccidentTimeNow,
                        onTimeSelected = viewModel::setAccidentTime,
                    )
                }
                item { WaitingAdviceCard() }
                item {
                    VictimFollowUpCard(
                        checks = state.report.checks,
                        onAdd = viewModel::addCheck,
                        onRemove = viewModel::removeCheck,
                        onShare = {
                            share(context, followUpMessage(resources, state.report.checks, state.canyon?.name, locale))
                        },
                    )
                }
                if (state.points.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(
                                if (state.position != null) R.string.emergency_points_by_distance else R.string.emergency_escape_points,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    items(state.points, key = {
                        "${it.point.type}-${it.point.latitude}-${it.point.longitude}"
                    }) { point -> PointRow(point) }
                }
                state.canyon?.engagement?.let { engagement -> item { EngagementCard(engagement) } }
                if (!state.report.isEmpty) item { ClearReportButton(onClear = viewModel::clearReport) }
            }
        }
    }
}

/** Which canyon: the first question of the rescuers, answered without typing. */
@Composable
private fun CanyonCard(state: EmergencyUiState, onSelectCanyon: (Int) -> Unit) {
    val canyon = state.canyon
    DcCard(modifier = Modifier.fillMaxWidth().testTag(TestTags.EMERGENCY_CANYON), variant = DcCardVariant.Condition) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Hiking, contentDescription = null, tint = LocalDcColors.current.water)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                when {
                    canyon != null -> {
                        Text(
                            canyon.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics { heading() },
                        )
                        val details = listOf(canyon.cotation, canyon.place).filter { it.isNotBlank() }.joinToString(" · ")
                        if (details.isNotEmpty()) {
                            Text(details, style = MaterialTheme.typography.bodyMedium, color = LocalDcColors.current.textSecondary)
                        }
                        canyonContextLines(state).forEach { line ->
                            Text(line, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    state.isLocatingCanyon -> Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.emergency_locating_canyon), style = MaterialTheme.typography.bodyMedium)
                    }

                    state.position == null -> Text(
                        stringResource(R.string.emergency_canyon_no_position),
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    state.isPositionImprecise -> {
                        val uncertainty =
                            formatDistance(state.position.accuracyMeters?.roundToInt() ?: 0, LocalLocale.current.platformLocale)
                        val text = if (state.otherCanyons.isEmpty()) {
                            stringResource(R.string.emergency_canyon_imprecise_none, uncertainty)
                        } else {
                            stringResource(R.string.emergency_canyon_imprecise, uncertainty)
                        }
                        Text(text, style = MaterialTheme.typography.bodyMedium)
                    }

                    else -> Text(stringResource(R.string.emergency_no_canyon_around), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        when {
            canyon != null && state.otherCanyons.isNotEmpty() -> OtherCanyonsChooser(state, onSelectCanyon)

            // The position does not tell which one: each canyon around is one tap away.
            canyon == null && state.isPositionImprecise -> state.otherCanyons.forEach { candidate ->
                OutlinedButton(
                    onClick = { onSelectCanyon(candidate.summary.id) },
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.EMERGENCY_OTHER_CANYON),
                ) {
                    Text(
                        "${candidate.summary.nom} · ${formatDistance(
                            (candidate.distanceKm * 1000).roundToInt(),
                            LocalLocale.current.platformLocale,
                        )}",
                    )
                }
            }
        }
    }
}

/** The outing under way (its return and how many people, which the rescue asks), and how far the canyon is from the position. */
@Composable
private fun canyonContextLines(state: EmergencyUiState): List<String> {
    val locale = LocalLocale.current.platformLocale
    val outingLine = state.outing?.let { outing ->
        val back = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
            .format(outing.expectedBack.atZone(ZoneId.systemDefault()))
        stringResource(R.string.emergency_canyon_outing, back)
    }
    val groupLine = state.outing?.groupSize?.let { size -> pluralStringResource(R.plurals.emergency_group, size, size) }
    val distanceLine = state.canyonDistanceMeters?.let { distance ->
        if (distance <= ON_ROUTE_METERS) {
            stringResource(R.string.emergency_canyon_here)
        } else {
            stringResource(R.string.emergency_canyon_around, formatDistance(distance, locale))
        }
    }
    return listOfNotNull(outingLine, groupLine, distanceLine)
}

@Composable
private fun OtherCanyonsChooser(state: EmergencyUiState, onSelectCanyon: (Int) -> Unit) {
    val locale = LocalLocale.current.platformLocale
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, modifier = Modifier.testTag(TestTags.EMERGENCY_OTHER_CANYON)) {
            Text(stringResource(R.string.emergency_other_canyon))
        }
        DcDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.otherCanyons.forEach { other ->
                DcDropdownMenuItem(
                    text = other.summary.nom,
                    supportingText = formatDistance((other.distanceKm * 1000).roundToInt(), locale),
                    onClick = {
                        expanded = false
                        onSelectCanyon(other.summary.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun CallCard(state: EmergencyUiState, isDeviceLocked: Boolean) {
    val context = LocalContext.current
    val dialUnavailable = stringResource(R.string.emergency_dial_unavailable)
    DcCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.emergency_call_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            state.numbers.forEachIndexed { index, number ->
                val service = serviceLabel(number)
                val description = stringResource(R.string.emergency_call_description, number.number, service)
                val onClick = { dial(context, number.number, isDeviceLocked, dialUnavailable) }
                val buttonModifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = description }
                    .testTag(TestTags.emergencyNumber(number.number))
                if (index == 0) {
                    Button(
                        onClick = onClick,
                        modifier = buttonModifier,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) { CallButtonContent(number.number, service) }
                } else {
                    OutlinedButton(onClick = onClick, modifier = buttonModifier) { CallButtonContent(number.number, service) }
                }
            }
            Text(stringResource(R.string.emergency_call_stay_on_line), style = MaterialTheme.typography.bodySmall)
            if (isDeviceLocked) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(stringResource(R.string.emergency_locked_hint), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (state.numbers.any { it.number == EmergencyNumbers.EUROPEAN.number }) {
                Text(
                    stringResource(R.string.emergency_112_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalDcColors.current.textSecondary,
                )
            }
            if (!state.isCountryKnown) {
                Text(
                    stringResource(R.string.emergency_unknown_country),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun CallButtonContent(number: String, service: String) {
    Icon(Icons.Default.Call, contentDescription = null)
    Text(
        text = number,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 8.dp),
    )
    Text(text = " · $service", style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun serviceLabel(number: EmergencyNumber): String = stringResource(
    when (number.service) {
        EmergencyService.GENERAL -> R.string.emergency_service_general
        EmergencyService.MEDICAL -> R.string.emergency_service_medical
        EmergencyService.FIRE -> R.string.emergency_service_fire
        EmergencyService.POLICE -> R.string.emergency_service_police
        EmergencyService.GENDARMERIE -> R.string.emergency_service_gendarmerie
        EmergencyService.TOURIST_POLICE -> R.string.emergency_service_tourist_police
        EmergencyService.MOUNTAIN_RESCUE -> R.string.emergency_service_mountain
    },
)

/** Closer than this to the route of the canyon, the user is in it or on its paths. */
private const val ON_ROUTE_METERS = 150
