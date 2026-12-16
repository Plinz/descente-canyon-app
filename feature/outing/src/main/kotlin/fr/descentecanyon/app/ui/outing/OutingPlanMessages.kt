package fr.descentecanyon.app.ui.outing

import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AppLinks
import fr.descentecanyon.app.domain.model.MessageAudience
import fr.descentecanyon.app.ui.common.startActivitySafely
import java.time.LocalDateTime
import java.util.Locale

/** "Back from the canyon at 17:10, all is well", for the relative who waits for news. */
internal fun backMessage(context: Context, state: OutingPlanUiState, locale: Locale): String {
    val strings = ResourceOutingMessageStrings(context.resources)
    // In the canyon's hours, like every time of the plan the relative received.
    val now = LocalDateTime.now(state.zone)
    return strings.back(state.title.orEmpty(), timeOfOuting(now, now.toLocalDate(), locale))
}

/** The new alert time, for the relative who waits for news. */
internal fun delayMessage(context: Context, state: OutingPlanUiState, alertAt: LocalDateTime, locale: Locale): String {
    val strings = ResourceOutingMessageStrings(context.resources)
    return strings.delay(
        state.title.orEmpty(),
        timeOfOuting(alertAt, state.choices.date, locale),
        state.emergencyNumbers.first().number,
    )
}

/** An event of the whole day in the calendar app, with the message for the team as its description. */
internal fun addToCalendar(context: Context, state: OutingPlanUiState, locale: Locale, appLinks: AppLinks) {
    val title = state.title ?: return
    val schedule = state.schedule ?: return
    val begin = schedule.leavePlace ?: schedule.arriveParking
    val end = schedule.backAtPlace?.estimate ?: schedule.readyToLeave?.estimate ?: state.expectedBack ?: return
    // The times of the plan are the canyon's: the event lands at the right moment wherever the phone is.
    val zone = state.zone
    val resources = context.resources
    val description = outingMessageData(state, resources, locale, appLinks)?.let { data ->
        buildOutingMessage(
            ResourceOutingMessageStrings(resources),
            data,
            MessageAudience.TEAM,
            MessageAudience.TEAM.defaultSections,
        )
    }
    val intent = Intent(Intent.ACTION_INSERT)
        .setData(CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin.atZone(zone).toInstant().toEpochMilli())
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end.atZone(zone).toInstant().toEpochMilli())
        .putExtra(CalendarContract.Events.TITLE, resources.getString(R.string.outing_calendar_title, title))
        .putExtra(CalendarContract.Events.DESCRIPTION, description)
    state.meetingParking?.let { point ->
        intent.putExtra(CalendarContract.Events.EVENT_LOCATION, coordinatesText(point.latitude, point.longitude))
    }
    context.startActivitySafely(intent)
}

/** "Riolan + Aiglun, samedi 4 juillet : <link>", or "Itinéraire Riolan + Aiglun : <link>". */
internal fun linkShareText(
    resources: android.content.res.Resources,
    state: OutingPlanUiState,
    link: String,
    asRoute: Boolean,
    locale: Locale,
): String {
    val title = state.title.orEmpty()
    if (asRoute) return resources.getString(R.string.outing_link_share_route, title, link)
    val day = java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", locale).format(state.choices.date)
    return resources.getString(R.string.outing_link_share_dated, title, day, link)
}

/** "Rendez-vous 08:30, samedi 4 juillet": what the new version of a shared outing says. */
internal fun linkUpdateText(resources: android.content.res.Resources, update: LinkUpdate, locale: Locale): String {
    val time = update.outing.summary.meet ?: update.outing.anchorTime
    val formattedTime = java.time.format.DateTimeFormatter.ofLocalizedTime(
        java.time.format.FormatStyle.SHORT,
    ).withLocale(locale).format(time)
    val day = update.outing.date?.let { java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", locale).format(it) }.orEmpty()
    return resources.getString(R.string.outing_link_update_body, formattedTime, day)
}
