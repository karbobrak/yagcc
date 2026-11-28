package cz.kalendar.ui

import cz.kalendar.R
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewDay
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kalendar.data.EventInstance
import cz.kalendar.data.ViewMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

const val PAGER_PAGE_COUNT = 20_000
const val PAGER_CENTER = PAGER_PAGE_COUNT / 2

/** Výchozí nabídka připomenutí v minutách. */
val REMINDER_OPTIONS = listOf(0, 5, 10, 15, 30, 60, 120, 1440, 10080)

val EVENT_ORDER: Comparator<EventInstance> = compareByDescending<EventInstance> { it.spansDays }
    .thenBy { it.begin }
    .thenByDescending { it.end }
    .thenBy { it.title }

/** Barva z CalendarContract (ARGB int) jako neprůhledná Compose barva. */
fun Int.toComposeColor(): Color = Color(this or 0xFF000000.toInt())

/** Čitelná barva textu na pozadí barvy události. */
fun Color.onColor(): Color = if (luminance() > 0.5f) Color(0xFF1F1F1F) else Color.White

fun String.capitalized(): String =
    replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }

fun firstDayOfWeek(): DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek

fun LocalDate.weekStart(first: DayOfWeek = firstDayOfWeek()): LocalDate =
    with(TemporalAdjusters.previousOrSame(first))

fun utcDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()

fun localDateTime(millis: Long): LocalDateTime =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())

object Formats {
    private val locale: Locale get() = Locale.getDefault()

    fun monthYear(month: YearMonth): String =
        month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)).capitalized()

    fun monthShort(date: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern("LLL", locale)).capitalized()

    fun fullDate(date: LocalDate): String =
        date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)).capitalized()

    fun mediumDate(date: LocalDate): String =
        date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))

    fun weekdayAndDate(date: LocalDate): String =
        "${weekdayShort(date).capitalized()} ${mediumDate(date)}"

    fun weekdayShort(date: LocalDate): String = date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)

    fun weekdayShort(day: DayOfWeek): String = day.getDisplayName(TextStyle.SHORT, locale)

    /** Podle systémového nastavení 12/24 h; nastavuje se v [KalendarApp]. */
    var is24Hour: Boolean = true

    fun time(time: LocalTime): String =
        time.format(DateTimeFormatter.ofPattern(if (is24Hour) "H:mm" else "h:mm a", locale))

    fun time(dateTime: LocalDateTime): String = time(dateTime.toLocalTime())

    /** Krátký popisek hodiny na časové ose. */
    fun hourLabel(hour: Int): String =
        LocalTime.of(hour, 0).format(DateTimeFormatter.ofPattern(if (is24Hour) "H:mm" else "h a", locale))
}

fun reminderLabel(minutes: Int): String = when {
    minutes == 0 -> L10n.str(R.string.reminder_at_start)
    minutes % 10080 == 0 -> L10n.plural(R.plurals.reminder_weeks, minutes / 10080)
    minutes % 1440 == 0 -> L10n.plural(R.plurals.reminder_days, minutes / 1440)
    minutes % 60 == 0 -> L10n.plural(R.plurals.reminder_hours, minutes / 60)
    else -> L10n.plural(R.plurals.reminder_minutes, minutes)
}

/** Popis času události pro daný den (agenda, detail). */
fun timeLabelForDate(event: EventInstance, date: LocalDate): String = when {
    event.allDay -> L10n.str(R.string.all_day)
    event.startDate == event.endDate -> "${Formats.time(event.startDateTime)} – ${Formats.time(event.endDateTime)}"
    date == event.startDate -> L10n.str(R.string.time_from, Formats.time(event.startDateTime))
    date == event.endDate -> L10n.str(R.string.time_until, Formats.time(event.endDateTime))
    else -> L10n.str(R.string.all_day)
}

/** Text s datem a časem výskytu události (begin/end z Instances). */
fun formatEventRange(begin: Long, end: Long, allDay: Boolean): String {
    if (allDay) {
        val start = utcDate(begin)
        val endExclusive = utcDate(end)
        val last = if (endExclusive.isAfter(start)) endExclusive.minusDays(1) else start
        return if (start == last) Formats.fullDate(start) else "${Formats.mediumDate(start)} – ${Formats.mediumDate(last)}"
    }
    val start = localDateTime(begin)
    val finish = localDateTime(maxOf(begin, end))
    return if (start.toLocalDate() == finish.toLocalDate()) {
        "${Formats.fullDate(start.toLocalDate())}\n${Formats.time(start)} – ${Formats.time(finish)}"
    } else {
        "${Formats.mediumDate(start.toLocalDate())} ${Formats.time(start)} – " +
            "${Formats.mediumDate(finish.toLocalDate())} ${Formats.time(finish)}"
    }
}

/** Lidsky čitelný popis pravidla opakování RRULE. */
fun recurrenceLabel(rrule: String): String {
    val parts = rrule.split(';').mapNotNull { part ->
        val kv = part.split('=', limit = 2)
        if (kv.size == 2) kv[0].trim().uppercase() to kv[1].trim() else null
    }.toMap()
    val interval = parts["INTERVAL"]?.toIntOrNull()?.takeIf { it > 1 }
    val base = when (parts["FREQ"]?.uppercase()) {
        "DAILY" -> if (interval == null) L10n.str(R.string.rec_daily) else L10n.str(R.string.rec_daily_n, interval)
        "WEEKLY" -> if (interval == null) L10n.str(R.string.rec_weekly) else L10n.str(R.string.rec_weekly_n, interval)
        "MONTHLY" -> if (interval == null) L10n.str(R.string.rec_monthly) else L10n.str(R.string.rec_monthly_n, interval)
        "YEARLY" -> if (interval == null) L10n.str(R.string.rec_yearly) else L10n.str(R.string.rec_yearly_n, interval)
        else -> L10n.str(R.string.rec_other)
    }
    val until = parts["UNTIL"]?.let { value ->
        runCatching { LocalDate.parse(value.take(8), DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()
    }?.let { L10n.str(R.string.rec_until, Formats.mediumDate(it)) }.orEmpty()
    val count = parts["COUNT"]?.toIntOrNull()?.let { L10n.str(R.string.rec_count, it) }.orEmpty()
    return base + until + count
}

/** Rozdělí výskyty do dnů v intervalu [from]..[to]; vícedenní události se objeví v každém dni. */
fun groupEventsByDate(
    events: List<EventInstance>,
    from: LocalDate,
    to: LocalDate,
): Map<LocalDate, List<EventInstance>> {
    val map = HashMap<LocalDate, MutableList<EventInstance>>()
    for (event in events) {
        if (event.endDate.isBefore(from) || event.startDate.isAfter(to)) continue
        var day = if (event.startDate.isBefore(from)) from else event.startDate
        val last = if (event.endDate.isAfter(to)) to else event.endDate
        while (!day.isAfter(last)) {
            map.getOrPut(day) { mutableListOf() }.add(event)
            day = day.plusDays(1)
        }
    }
    map.values.forEach { it.sortWith(EVENT_ORDER) }
    return map
}

val ViewMode.label: String
    get() = when (this) {
        ViewMode.MONTH -> L10n.str(R.string.view_month)
        ViewMode.WEEK -> L10n.str(R.string.view_week)
        ViewMode.DAY -> L10n.str(R.string.view_day)
        ViewMode.AGENDA -> L10n.str(R.string.view_agenda)
    }

val ViewMode.icon: ImageVector
    get() = when (this) {
        ViewMode.MONTH -> Icons.Filled.CalendarMonth
        ViewMode.WEEK -> Icons.Filled.ViewWeek
        ViewMode.DAY -> Icons.Filled.ViewDay
        ViewMode.AGENDA -> Icons.Filled.ViewAgenda
    }

@Composable
fun ColorDot(color: Color, size: Dp = 12.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

@Composable
fun AccountAvatar(label: String, color: Color, size: Dp = 22.dp) {
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.firstOrNull()?.uppercase() ?: "?",
            color = color.onColor(),
            fontSize = (size.value * 0.5f).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Verze aplikace ve tvaru "1.1 (2)". */
@Composable
fun appVersion(): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    return androidx.compose.runtime.remember(context) {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)})"
    }
}
