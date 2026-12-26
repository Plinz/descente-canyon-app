package fr.descentecanyon.app.ui.outing

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.ui.graphics.vector.ImageVector
import fr.descentecanyon.app.core.ui.R

/**
 * What a group may doubt at each moment of its day, taken from the tools the federations recommend
 * and said in our own words: only what the app cannot know and what changes the decision. A doubt is
 * touched, never its absence: nothing here adds up to a score nor says that the canyon is safe.
 *
 * [sources] are the texts each one comes from, as published. [suggestsEasier]: a less difficult canyon
 * answers it; not so for a storm, which reaches the canyons around too.
 */
internal enum class DecisionDoubt(
    val moment: OutingMoment,
    val icon: ImageVector,
    @param:StringRes val title: Int,
    @param:StringRes val advice: Int,
    val sources: String,
    val suggestsEasier: Boolean = false,
) {
    LEVEL(
        OutingMoment.PREPARATION,
        Icons.Default.Groups,
        R.string.decision_level,
        R.string.decision_level_advice,
        "$RULES, §6.1 ; $THREE_BY_THREE",
        suggestsEasier = true,
    ),
    ESCAPES(
        OutingMoment.PREPARATION,
        Icons.Default.MeetingRoom,
        R.string.decision_exits,
        R.string.decision_exits_advice,
        "$CANYON_TEST ; $LEAFLET",
    ),
    HARD_TO_GIVE_UP(
        OutingMoment.PREPARATION,
        Icons.AutoMirrored.Filled.AltRoute,
        R.string.decision_give_up_hard,
        R.string.decision_give_up_hard_advice,
        "$CANYON_TEST ; $RULES, §6.1",
        suggestsEasier = true,
    ),
    HIGH_WATER(
        OutingMoment.ARRIVAL,
        Icons.Default.WaterDrop,
        R.string.decision_water,
        R.string.decision_water_advice,
        "$CANYON_TEST ; $LEAFLET",
        suggestsEasier = true,
    ),
    OTHER_WEATHER(
        OutingMoment.ARRIVAL,
        Icons.Default.Cloud,
        R.string.decision_weather,
        R.string.decision_weather_advice,
        "$THREE_BY_THREE ; $CANYON_TEST",
    ),
    PEOPLE(
        OutingMoment.ARRIVAL,
        Icons.Default.Groups,
        R.string.decision_people,
        R.string.decision_people_advice,
        THREE_BY_THREE,
        suggestsEasier = true,
    ),
    RISING_WATER(
        OutingMoment.DESCENT,
        Icons.Default.WaterDrop,
        R.string.decision_flood,
        R.string.decision_flood_advice,
        "$LEAFLET ; $RULES, §6.3",
    ),
    WORSE_WEATHER(
        OutingMoment.DESCENT,
        Icons.Default.Cloud,
        R.string.decision_worse_weather,
        R.string.decision_worse_weather_advice,
        "$LEAFLET ; $RULES, §6.3",
    ),
    COLD_OR_TIRED(
        OutingMoment.DESCENT,
        Icons.Default.AcUnit,
        R.string.decision_cold,
        R.string.decision_cold_advice,
        "$THREE_BY_THREE ; $RULES, §6.3",
    ),
    LATE(
        OutingMoment.DESCENT,
        Icons.Default.Schedule,
        R.string.decision_late,
        R.string.decision_late_advice,
        "$THREE_BY_THREE ; $RULES, §6.3",
    ),
}

/** What there is to decide, before the canyon and in it. */
@get:StringRes
internal val OutingMoment.decisionTitle: Int
    get() = if (this == OutingMoment.DESCENT) R.string.decision_continue_title else R.string.decision_go_title

// Titles of the French federations' texts: kept as published, whatever the language.
private const val THREE_BY_THREE = "3×3 (FFS)"
private const val CANYON_TEST = "Canyon Test (CCI, 2012)"
private const val LEAFLET = "Canyonisme et sécurité (CCI, 2012)"
private const val RULES = "Règles techniques et de sécurité (CCI, 2024)"
