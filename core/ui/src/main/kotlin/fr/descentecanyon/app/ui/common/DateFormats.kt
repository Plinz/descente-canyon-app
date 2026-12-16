package fr.descentecanyon.app.ui.common

import android.text.format.DateFormat
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A date formatter for the user's [locale] from a skeleton of fields ("dMMM" gives "26 oct." in
 * French and "Oct 26" in English): the order and the separators are the language's, not ours.
 */
fun localizedDateFormatter(locale: Locale, skeleton: String): DateTimeFormatter =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
