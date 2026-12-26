package fr.descentecanyon.app.ui.debit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AirTemperature
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.ObservationType
import fr.descentecanyon.app.domain.model.WaterTemperature
import fr.descentecanyon.app.ui.components.debitLevelColor
import fr.descentecanyon.app.ui.contribute.LoginSuggestionCard
import fr.descentecanyon.app.ui.design.DcDatePickerDialog
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun DatePickerField(date: LocalDate, maxDate: LocalDate, onDateSelected: (LocalDate) -> Unit) {
    val locale = LocalLocale.current.platformLocale
    var showDatePicker by remember { mutableStateOf(false) }
    if (showDatePicker) {
        DcDatePickerDialog(initialDate = date, onDateSelected = onDateSelected, onDismiss = {
            showDatePicker = false
        }, maxDate = maxDate)
    }
    val label = stringResource(R.string.debit_observation_date)
    val text = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
    Box(modifier = Modifier.fillMaxWidth()) {
        // Drawn only: the transparent button above is the one node a screen reader reaches, with label and value.
        OutlinedTextField(
            value = text,
            onValueChange = {},
            label = { Text(label) },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
            readOnly = true,
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .testTag(TestTags.DEBIT_OBSERVATION_DATE_FIELD)
                .semantics { contentDescription = "$label, $text" }
                .clickable(role = Role.Button) { showDatePicker = true },
        )
    }
}

@Composable
internal fun DebitLevelSection(selected: NiveauDebit?, onSelected: (NiveauDebit) -> Unit) {
    DebitLevelChoiceSection(
        title = stringResource(R.string.debit_level_title),
        options = listOf(
            FormOption(
                NiveauDebit.CRUE,
                stringResource(R.string.debit_level_crue),
                stringResource(R.string.debit_level_crue_description),
                debitLevelColor(NiveauDebit.CRUE),
            ),
            FormOption(
                NiveauDebit.TRES_GROS,
                stringResource(R.string.debit_level_tres_gros),
                stringResource(R.string.debit_level_tres_gros_description),
                debitLevelColor(NiveauDebit.TRES_GROS),
            ),
            FormOption(
                NiveauDebit.GROS,
                stringResource(R.string.debit_level_gros),
                stringResource(R.string.debit_level_gros_description),
                debitLevelColor(NiveauDebit.GROS),
            ),
            FormOption(
                NiveauDebit.CORRECT,
                stringResource(R.string.debit_level_correct),
                stringResource(R.string.debit_level_correct_description),
                debitLevelColor(NiveauDebit.CORRECT),
            ),
            FormOption(
                NiveauDebit.FILET,
                stringResource(R.string.debit_level_filet),
                stringResource(R.string.debit_level_filet_description),
                debitLevelColor(NiveauDebit.FILET),
            ),
            FormOption(
                NiveauDebit.SEC,
                stringResource(R.string.debit_level_sec),
                stringResource(R.string.debit_level_sec_description),
                debitLevelColor(NiveauDebit.SEC),
            ),
        ),
        selected = selected,
        onSelected = onSelected,
    )
}

@Composable
internal fun WaterTemperatureSection(selected: WaterTemperature?, onSelected: (WaterTemperature) -> Unit) {
    CompactChoiceSection(
        title = stringResource(R.string.debit_water_temperature),
        options = listOf(
            FormOption(
                WaterTemperature.CHAUDE,
                stringResource(R.string.debit_water_chaude),
                stringResource(R.string.debit_water_chaude_description),
            ),
            FormOption(
                WaterTemperature.DOUCE,
                stringResource(R.string.debit_water_douce),
                stringResource(R.string.debit_water_douce_description),
            ),
            FormOption(
                WaterTemperature.FROIDE,
                stringResource(R.string.debit_water_froide),
                stringResource(R.string.debit_water_froide_description),
            ),
            FormOption(
                WaterTemperature.TRES_FROIDE,
                stringResource(R.string.debit_water_tres_froide),
                stringResource(R.string.debit_water_tres_froide_description),
            ),
            FormOption(
                WaterTemperature.GLACEE,
                stringResource(R.string.debit_water_glacee),
                stringResource(R.string.debit_water_glacee_description),
            ),
            FormOption(
                WaterTemperature.INCONNUE,
                stringResource(R.string.debit_water_inconnue),
                stringResource(R.string.debit_water_inconnue_description),
            ),
        ),
        selected = selected,
        onSelected = onSelected,
    )
}

@Composable
internal fun AirTemperatureSection(selected: AirTemperature?, onSelected: (AirTemperature) -> Unit) {
    CompactChoiceSection(
        title = stringResource(R.string.debit_air_temperature),
        options = listOf(
            FormOption(
                AirTemperature.SUPER_CHAUD,
                stringResource(R.string.debit_air_super_chaud),
                stringResource(R.string.debit_air_super_chaud_description),
            ),
            FormOption(
                AirTemperature.CHAUD,
                stringResource(R.string.debit_air_chaud),
                stringResource(R.string.debit_air_chaud_description),
            ),
            FormOption(
                AirTemperature.BON,
                stringResource(R.string.debit_air_bon),
                stringResource(R.string.debit_air_bon_description),
            ),
            FormOption(
                AirTemperature.FRISQUET,
                stringResource(R.string.debit_air_frisquet),
                stringResource(R.string.debit_air_frisquet_description),
            ),
            FormOption(
                AirTemperature.FROID,
                stringResource(R.string.debit_air_froid),
                stringResource(R.string.debit_air_froid_description),
            ),
            FormOption(
                AirTemperature.INCONNUE,
                stringResource(R.string.debit_air_inconnue),
            ),
        ),
        selected = selected,
        onSelected = onSelected,
    )
}

/**
 * Who the report is published under: the account, else a name and an e-mail. A name and e-mail
 * already used fold into one line, with a way to change them or to log in.
 */
@Composable
internal fun ObserverIdentitySection(
    state: DebitFormUiState,
    onLoginClick: () -> Unit,
    onNameChanged: (String) -> Unit,
    onEmailChanged: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.debit_identity_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        when {
            state.isConnected -> Text(
                text = stringResource(R.string.debit_connected_as, state.observerName),
                style = MaterialTheme.typography.bodyMedium,
            )

            state.hasRememberedIdentity && !editing -> Column {
                Text(
                    text = stringResource(R.string.debit_identity_remembered, state.observerName.trim(), state.observerEmail.trim()),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { editing = true }) { Text(stringResource(R.string.debit_identity_edit)) }
                    TextButton(onClick = onLoginClick) { Text(stringResource(R.string.debit_login_prompt_button)) }
                }
            }

            else -> {
                LoginSuggestionCard(
                    title = stringResource(R.string.debit_login_prompt_title),
                    body = stringResource(R.string.debit_login_prompt_body),
                    onLoginClick = onLoginClick,
                )
                OutlinedTextField(
                    value = state.observerName,
                    onValueChange = onNameChanged,
                    label = { Text(stringResource(R.string.debit_observer_name)) },
                    supportingText = { Text(stringResource(R.string.debit_observer_name_help)) },
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.DEBIT_OBSERVER_NAME_FIELD),
                )
                OutlinedTextField(
                    value = state.observerEmail,
                    onValueChange = onEmailChanged,
                    label = { Text(stringResource(R.string.debit_observer_email)) },
                    supportingText = { Text(stringResource(R.string.debit_observer_email_help)) },
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.DEBIT_OBSERVER_EMAIL_FIELD),
                )
            }
        }
    }
}

/** Descended or only seen: two choices on one line, none made beforehand. */
@Composable
internal fun ObservationTypeSection(selected: ObservationType?, onSelected: (ObservationType) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.debit_type_question),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactChoiceChip(
                title = stringResource(R.string.debit_type_descended_short),
                selected = selected == ObservationType.PARCOURU,
                onClick = { onSelected(ObservationType.PARCOURU) },
                modifier = Modifier.weight(1f),
            )
            CompactChoiceChip(
                title = stringResource(R.string.debit_type_seen_short),
                selected = selected == ObservationType.NON_PARCOURU,
                onClick = { onSelected(ObservationType.NON_PARCOURU) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}
