package cz.kalendar.data

import cz.kalendar.R
import cz.kalendar.ui.L10n
import android.provider.CalendarContract
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

const val MINUTE_MS = 60_000L
const val HOUR_MS = 60 * MINUTE_MS
const val DAY_MS = 24 * HOUR_MS

/** Účet v zařízení (např. Google účet), identifikovaný jménem a typem. */
data class CalendarAccount(val name: String, val type: String) {
    val key: String get() = "$type|$name"
    val isGoogle: Boolean get() = type == GOOGLE_ACCOUNT_TYPE
    val shortLabel: String get() = name.substringBefore('@')

    companion object {
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }
}

/** Pod-kalendář účtu (řádek tabulky CalendarContract.Calendars). */
data class CalendarInfo(
    val id: Long,
    val account: CalendarAccount,
    val displayName: String,
    val color: Int,
    val accessLevel: Int,
    val ownerAccount: String?,
    val isPrimary: Boolean,
    /** SYNC_EVENTS: stahuje se kalendář do telefonu. */
    val syncEvents: Boolean = true,
    /** VISIBLE v systémové databázi. */
    val visibleInSystem: Boolean = true,
) {
    val isWritable: Boolean
        get() = accessLevel >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR

    /** Stálý klíč kalendáře (přežije znovupřidání účtu, kdy se mění _ID). */
    val syncKey: String get() = calendarSyncKey(account, ownerAccount, id)

    /** Hlídat synchronizaci má smysl jen u účtů, které se synchronizují se serverem. */
    val canBeGuarded: Boolean get() = account.type != CalendarContract.ACCOUNT_TYPE_LOCAL
}

fun calendarSyncKey(account: CalendarAccount, ownerAccount: String?, id: Long): String =
    "${account.type}|${account.name}|${ownerAccount ?: "#$id"}"

/** Jeden výskyt události v čase (řádek CalendarContract.Instances). */
data class EventInstance(
    val instanceId: Long,
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val location: String?,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    /** Barva k zobrazení (po uplatnění vlastních barev aplikace). */
    val color: Int,
    /** Vlastní barva události z poskytovatele (EVENT_COLOR); null = barva kalendáře. */
    val ownColor: Int?,
    /** ID série: u výjimky z opakované události ORIGINAL_ID, jinak ID události. */
    val seriesId: Long,
    /** První den výskytu v místním kalendáři. */
    val startDate: LocalDate,
    /** Poslední den výskytu (včetně). */
    val endDate: LocalDate,
    val startDateTime: LocalDateTime,
    val endDateTime: LocalDateTime,
) {
    val displayTitle: String get() = title.ifBlank { L10n.str(R.string.untitled) }

    /** Celodenní nebo alespoň 24 h dlouhá událost – zobrazuje se v pruhu celodenních událostí. */
    val spansDays: Boolean get() = allDay || end - begin >= DAY_MS
}

/** Kompletní data události z tabulky Events včetně připomenutí. */
data class EventDetail(
    val id: Long,
    val calendarId: Long,
    val title: String,
    val location: String,
    val description: String,
    val dtStart: Long,
    val dtEnd: Long?,
    val duration: String?,
    val allDay: Boolean,
    val rrule: String?,
    val exdate: String?,
    val timeZone: String?,
    /** ID na serveru; u Google událostí se vyplní po první synchronizaci. */
    val syncId: String?,
    val color: Int,
    val reminders: List<Int>,
    /** U výjimky z opakované události ID původní série. */
    val originalId: Long? = null,
) {
    val isRecurring: Boolean get() = !rrule.isNullOrBlank()

    /** Patří událost do série (je opakovaná, nebo je upraveným výskytem série). */
    val isPartOfSeries: Boolean get() = isRecurring || originalId != null
    val seriesId: Long get() = originalId ?: id
    val displayTitle: String get() = title.ifBlank { L10n.str(R.string.untitled) }
}

/** Rozpracovaná událost ve formuláři. */
data class EventDraft(
    val id: Long? = null,
    val calendarId: Long,
    val title: String = "",
    val allDay: Boolean = false,
    val startDate: LocalDate,
    val startTime: LocalTime,
    val endDate: LocalDate,
    val endTime: LocalTime,
    val location: String = "",
    val description: String = "",
    val reminders: List<Int> = listOf(30),
)

enum class ViewMode { MONTH, WEEK, DAY, AGENDA }

/**
 * Převod délky ve formátu RFC 5545 (např. "P3600S", "PT1H30M", "P1D", "P2W") na milisekundy.
 */
fun parseRfcDurationMillis(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    var text = value.trim().uppercase()
    var sign = 1L
    if (text.startsWith("-")) {
        sign = -1L
        text = text.substring(1)
    } else if (text.startsWith("+")) {
        text = text.substring(1)
    }
    if (!text.startsWith("P")) return null
    var total = 0L
    val number = StringBuilder()
    for (c in text.substring(1)) {
        when {
            c.isDigit() -> number.append(c)
            c == 'T' -> Unit
            else -> {
                val n = number.toString().toLongOrNull() ?: return null
                number.clear()
                total += when (c) {
                    'W' -> n * 7 * DAY_MS
                    'D' -> n * DAY_MS
                    'H' -> n * HOUR_MS
                    'M' -> n * MINUTE_MS
                    'S' -> n * 1000L
                    else -> return null
                }
            }
        }
    }
    return sign * total
}
