package fr.descentecanyon.app.ui.canyon

import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import java.time.ZoneId
import java.time.ZoneOffset

/** The time zone of the canyon, as the weather gives it ([fr.descentecanyon.app.domain.model.CanyonWeather.zoneId]): UTC when it is unknown. */
internal val CanyonDebitPredictions.zoneId: ZoneId
    get() = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneOffset.UTC)
