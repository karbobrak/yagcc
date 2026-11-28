package cz.kalendar.data

import cz.kalendar.R
import cz.kalendar.ui.L10n
import android.Manifest
import android.accounts.Account
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TimeZone

/**
 * Přístup k systémové databázi kalendářů přes [CalendarContract].
 * Synchronizaci s Googlem obstarává Android sám, aplikace jen čte a zapisuje lokální data.
 */
class CalendarRepository(context: Context) {

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver

    fun hasPermissions(): Boolean = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Emituje při každé změně v kalendářové databázi (synchronizace, úpravy z jiných aplikací). */
    fun observeChanges(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    suspend fun loadCalendars(): List<CalendarInfo> = withContext(Dispatchers.IO) {
        val cursor = try {
            resolver.query(Calendars.CONTENT_URI, CALENDAR_PROJECTION + Calendars.IS_PRIMARY, null, null, null)
        } catch (e: SecurityException) {
            throw e
        } catch (e: Exception) {
            // Některé implementace poskytovatele sloupec IS_PRIMARY neznají.
            null
        } ?: resolver.query(Calendars.CONTENT_URI, CALENDAR_PROJECTION, null, null, null)

        val raw = ArrayList<CalendarInfo>()
        cursor?.use { c ->
            val primaryIndex = c.getColumnIndex(Calendars.IS_PRIMARY)
            while (c.moveToNext()) {
                val accountName = c.string(Calendars.ACCOUNT_NAME) ?: continue
                val accountType = c.string(Calendars.ACCOUNT_TYPE) ?: continue
                raw += CalendarInfo(
                    id = c.long(Calendars._ID),
                    account = CalendarAccount(accountName, accountType),
                    displayName = c.string(Calendars.CALENDAR_DISPLAY_NAME) ?: accountName,
                    color = c.int(Calendars.CALENDAR_COLOR),
                    accessLevel = c.int(Calendars.CALENDAR_ACCESS_LEVEL),
                    ownerAccount = c.string(Calendars.OWNER_ACCOUNT),
                    isPrimary = primaryIndex >= 0 && !c.isNull(primaryIndex) && c.getInt(primaryIndex) == 1,
                    syncEvents = c.int(Calendars.SYNC_EVENTS) == 1,
                    visibleInSystem = c.int(Calendars.VISIBLE) == 1,
                )
            }
        }

        // Každý účet má právě jeden primární kalendář (pro FAB "nová událost").
        raw.groupBy { it.account }.flatMap { (account, calendars) ->
            val primaryId = (
                calendars.firstOrNull { it.isPrimary && it.isWritable }
                    ?: calendars.firstOrNull { it.isWritable && it.ownerAccount.equals(account.name, ignoreCase = true) }
                    ?: calendars.firstOrNull { it.isWritable }
                )?.id
            calendars.map { it.copy(isPrimary = it.id == primaryId) }
        }.sortedWith(
            compareBy<CalendarInfo>({ it.account.name.lowercase() }, { !it.isPrimary }, { it.displayName.lowercase() }),
        )
    }

    /**
     * Načte výskyty událostí v intervalu přes Instances – opakované události (RRULE) rozbalí poskytovatel.
     * Vrací jen události z kalendářů [calendarIds].
     */
    suspend fun loadInstances(
        startMillis: Long,
        endMillis: Long,
        calendarIds: Collection<Long>,
    ): List<EventInstance> = withContext(Dispatchers.IO) {
        if (calendarIds.isEmpty()) return@withContext emptyList()
        val ids = calendarIds.distinct()
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, startMillis)
            ContentUris.appendId(it, endMillis)
        }.build()
        val selection = "${Instances.CALENDAR_ID} IN (${ids.joinToString(",") { "?" }}) AND " +
            "(${Instances.STATUS} IS NULL OR ${Instances.STATUS} != ${Events.STATUS_CANCELED})"
        val args = ids.map { it.toString() }.toTypedArray()
        val zone = ZoneId.systemDefault()
        val result = ArrayList<EventInstance>()
        // EVENT_COLOR a ORIGINAL_ID nemusí znát každá implementace poskytovatele – pak bez nich.
        val cursor = try {
            resolver.query(uri, INSTANCE_PROJECTION + INSTANCE_EXTRA_PROJECTION, selection, args, "${Instances.BEGIN} ASC")
        } catch (e: IllegalArgumentException) {
            resolver.query(uri, INSTANCE_PROJECTION, selection, args, "${Instances.BEGIN} ASC")
        }
        cursor?.use { c ->
            while (c.moveToNext()) {
                val begin = c.long(Instances.BEGIN)
                val end = maxOf(c.long(Instances.END), begin)
                val allDay = c.int(Instances.ALL_DAY) == 1
                result += buildInstance(
                    instanceId = c.long(Instances._ID),
                    eventId = c.long(Instances.EVENT_ID),
                    calendarId = c.long(Instances.CALENDAR_ID),
                    title = c.string(Instances.TITLE).orEmpty(),
                    location = c.string(Instances.EVENT_LOCATION),
                    begin = begin,
                    end = end,
                    allDay = allDay,
                    color = c.int(Instances.DISPLAY_COLOR),
                    ownColor = c.intOrNull(Instances.EVENT_COLOR)?.takeIf { it != 0 },
                    seriesId = c.longOrNull(Instances.ORIGINAL_ID)?.takeIf { it > 0 } ?: c.long(Instances.EVENT_ID),
                    zone = zone,
                )
            }
        }
        result
    }

    suspend fun loadEvent(eventId: Long): EventDetail? = withContext(Dispatchers.IO) {
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, eventId)
        val detail = resolver.query(uri, EVENT_PROJECTION, null, null, null)?.use { c ->
            if (!c.moveToFirst()) {
                null
            } else {
                EventDetail(
                    id = c.long(Events._ID),
                    calendarId = c.long(Events.CALENDAR_ID),
                    title = c.string(Events.TITLE).orEmpty(),
                    location = c.string(Events.EVENT_LOCATION).orEmpty(),
                    description = c.string(Events.DESCRIPTION).orEmpty(),
                    dtStart = c.long(Events.DTSTART),
                    dtEnd = c.longOrNull(Events.DTEND),
                    duration = c.string(Events.DURATION),
                    allDay = c.int(Events.ALL_DAY) == 1,
                    rrule = c.string(Events.RRULE),
                    exdate = c.string(Events.EXDATE),
                    timeZone = c.string(Events.EVENT_TIMEZONE),
                    syncId = c.string(Events._SYNC_ID),
                    color = c.int(Events.DISPLAY_COLOR),
                    reminders = emptyList(),
                    originalId = c.longOrNull(Events.ORIGINAL_ID)?.takeIf { it > 0 },
                )
            }
        } ?: return@withContext null
        detail.copy(reminders = loadReminders(eventId))
    }

    suspend fun insertEvent(draft: EventDraft): Long = withContext(Dispatchers.IO) {
        val (start, end) = draft.toMillis()
        val values = commonValues(draft).apply {
            put(Events.CALENDAR_ID, draft.calendarId)
            put(Events.DTSTART, start)
            put(Events.DTEND, end)
        }
        val uri = resolver.insert(Events.CONTENT_URI, values)
            ?: throw IllegalStateException(L10n.str(R.string.err_provider_rejected))
        val id = ContentUris.parseId(uri)
        writeReminders(id, draft.reminders)
        id
    }

    /** U opakované události se mění celá série: místo DTEND se ukládá DURATION a RRULE zůstává. */
    suspend fun updateEvent(draft: EventDraft, isRecurring: Boolean) = withContext(Dispatchers.IO) {
        val id = requireNotNull(draft.id) { "Missing id of the edited event" }
        val (start, end) = draft.toMillis()
        val values = commonValues(draft).apply {
            put(Events.DTSTART, start)
            if (isRecurring) {
                putNull(Events.DTEND)
                put(Events.DURATION, rfcDuration(draft.allDay, end - start))
            } else {
                put(Events.DTEND, end)
                putNull(Events.DURATION)
            }
        }
        resolver.update(ContentUris.withAppendedId(Events.CONTENT_URI, id), values, null, null)
        resolver.delete(Reminders.CONTENT_URI, "${Reminders.EVENT_ID} = ?", arrayOf(id.toString()))
        writeReminders(id, draft.reminders)
    }

    suspend fun deleteEvent(eventId: Long) = withContext(Dispatchers.IO) {
        resolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, eventId), null, null)
        Unit
    }

    /**
     * Zruší jediný výskyt opakované události.
     *
     * Synchronizované události (mají _SYNC_ID) dostanou výjimku se stavem CANCELED – standardní cesta,
     * kterou sync adaptér Googlu odešle na server. U událostí bez _SYNC_ID (lokální nebo ještě
     * nesynchronizované) by taková výjimka v poskytovateli AOSP rozbila rozbalení celé série, proto se
     * výskyt vyřadí přes EXDATE. Spolu s ním se posílá i DTSTART/DURATION/RRULE, jinak poskytovatel
     * výskyty nepřepočítá.
     */
    suspend fun deleteOccurrence(event: EventDetail, instanceBegin: Long) = withContext(Dispatchers.IO) {
        if (!event.syncId.isNullOrBlank()) {
            val values = ContentValues().apply {
                put(Events.ORIGINAL_INSTANCE_TIME, instanceBegin)
                put(Events.STATUS, Events.STATUS_CANCELED)
            }
            resolver.insert(Uri.withAppendedPath(Events.CONTENT_EXCEPTION_URI, event.id.toString()), values)
                ?: throw IllegalStateException(L10n.str(R.string.err_occurrence_cancel))
        } else {
            val stamp = EXDATE_FORMAT.format(Instant.ofEpochMilli(instanceBegin).atOffset(ZoneOffset.UTC))
            val exdate = listOfNotNull(event.exdate?.takeIf { it.isNotBlank() }, stamp).joinToString(",")
            val duration = event.duration?.takeIf { it.isNotBlank() }
                ?: rfcDuration(event.allDay, (event.dtEnd ?: event.dtStart) - event.dtStart)
            val values = ContentValues().apply {
                put(Events.EXDATE, exdate)
                put(Events.DTSTART, event.dtStart)
                put(Events.DURATION, duration)
                put(Events.RRULE, event.rrule)
                put(Events.EVENT_TIMEZONE, event.timeZone ?: if (event.allDay) "UTC" else TimeZone.getDefault().id)
            }
            val updated = resolver.update(ContentUris.withAppendedId(Events.CONTENT_URI, event.id), values, null, null)
            if (updated < 1) throw IllegalStateException(L10n.str(R.string.err_occurrence_cancel))
        }
        Unit
    }

    /** Požádá systém o okamžitou synchronizaci kalendářů účtu. Lokální účty se nesynchronizují. */
    fun requestSync(account: CalendarAccount): Boolean {
        if (account.type == CalendarContract.ACCOUNT_TYPE_LOCAL) return false
        val extras = Bundle().apply {
            putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
            putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
        }
        ContentResolver.requestSync(Account(account.name, account.type), CalendarContract.AUTHORITY, extras)
        return true
    }

    /**
     * Hlídání synchronizace: hlídaným kalendářům, kterým někdo vypnul SYNC_EVENTS nebo VISIBLE,
     * je znovu zapne a požádá o synchronizaci jejich účtů. Vrací názvy opravených kalendářů.
     *
     * Důvod: nové verze Google Kalendáře mají vlastní úložiště a přepínač „Synchronizace“
     * se do systémové databáze nemusí propsat – ostatní aplikace pak události nevidí.
     */
    suspend fun enforceCalendarSync(guardedKeys: Set<String>): List<String> = withContext(Dispatchers.IO) {
        if (guardedKeys.isEmpty()) return@withContext emptyList()
        val broken = loadCalendars().filter {
            it.canBeGuarded && it.syncKey in guardedKeys && (!it.syncEvents || !it.visibleInSystem)
        }
        broken.forEach { setCalendarSyncInternal(it.id, enabled = true) }
        broken.map { it.account }.distinct().forEach { account ->
            runCatching { requestSync(account) }
        }
        broken.map { "${it.displayName} (${it.account.name})" }
    }

    /** Zapne/vypne stahování kalendáře do telefonu (SYNC_EVENTS + VISIBLE). */
    suspend fun setCalendarSync(calendarId: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        setCalendarSyncInternal(calendarId, enabled)
    }

    private fun setCalendarSyncInternal(calendarId: Long, enabled: Boolean) {
        val values = ContentValues().apply {
            put(Calendars.SYNC_EVENTS, if (enabled) 1 else 0)
            put(Calendars.VISIBLE, if (enabled) 1 else 0)
        }
        resolver.update(ContentUris.withAppendedId(Calendars.CONTENT_URI, calendarId), values, null, null)
    }

    private fun loadReminders(eventId: Long): List<Int> {
        val result = ArrayList<Int>()
        resolver.query(
            Reminders.CONTENT_URI,
            arrayOf(Reminders.MINUTES),
            "${Reminders.EVENT_ID} = ?",
            arrayOf(eventId.toString()),
            "${Reminders.MINUTES} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val minutes = c.int(Reminders.MINUTES)
                if (minutes >= 0) result += minutes
            }
        }
        return result.distinct()
    }

    private fun writeReminders(eventId: Long, minutes: List<Int>) {
        minutes.distinct().forEach { m ->
            val values = ContentValues().apply {
                put(Reminders.EVENT_ID, eventId)
                put(Reminders.MINUTES, m)
                put(Reminders.METHOD, Reminders.METHOD_ALERT)
            }
            resolver.insert(Reminders.CONTENT_URI, values)
        }
    }

    private fun commonValues(draft: EventDraft) = ContentValues().apply {
        put(Events.TITLE, draft.title.trim())
        put(Events.EVENT_LOCATION, draft.location.trim())
        put(Events.DESCRIPTION, draft.description.trim())
        put(Events.ALL_DAY, if (draft.allDay) 1 else 0)
        // Celodenní události se dle specifikace CalendarContract ukládají v UTC.
        put(Events.EVENT_TIMEZONE, if (draft.allDay) "UTC" else TimeZone.getDefault().id)
        put(Events.HAS_ALARM, if (draft.reminders.isNotEmpty()) 1 else 0)
    }

    private fun rfcDuration(allDay: Boolean, millis: Long): String =
        if (allDay) "P${maxOf(1L, millis / DAY_MS)}D" else "P${maxOf(0L, millis / 1000L)}S"

    companion object {
        private val EXDATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")

        val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )

        /** Primární (výchozí) zapisovatelný kalendář účtu. */
        fun primaryCalendar(account: CalendarAccount, calendars: List<CalendarInfo>): CalendarInfo? {
            val writable = calendars.filter { it.account == account && it.isWritable }
            return writable.firstOrNull { it.isPrimary } ?: writable.firstOrNull()
        }

        private val CALENDAR_PROJECTION = arrayOf(
            Calendars._ID,
            Calendars.ACCOUNT_NAME,
            Calendars.ACCOUNT_TYPE,
            Calendars.CALENDAR_DISPLAY_NAME,
            Calendars.CALENDAR_COLOR,
            Calendars.CALENDAR_ACCESS_LEVEL,
            Calendars.OWNER_ACCOUNT,
            Calendars.SYNC_EVENTS,
            Calendars.VISIBLE,
        )

        private val INSTANCE_PROJECTION = arrayOf(
            Instances._ID,
            Instances.EVENT_ID,
            Instances.CALENDAR_ID,
            Instances.TITLE,
            Instances.EVENT_LOCATION,
            Instances.BEGIN,
            Instances.END,
            Instances.ALL_DAY,
            Instances.DISPLAY_COLOR,
        )

        private val INSTANCE_EXTRA_PROJECTION = arrayOf(
            Instances.EVENT_COLOR,
            Instances.ORIGINAL_ID,
        )

        private val EVENT_PROJECTION = arrayOf(
            Events._ID,
            Events.CALENDAR_ID,
            Events.TITLE,
            Events.EVENT_LOCATION,
            Events.DESCRIPTION,
            Events.DTSTART,
            Events.DTEND,
            Events.DURATION,
            Events.ALL_DAY,
            Events.RRULE,
            Events.EXDATE,
            Events.EVENT_TIMEZONE,
            Events._SYNC_ID,
            Events.DISPLAY_COLOR,
            Events.ORIGINAL_ID,
        )
    }
}

/** Začátek a konec návrhu v milisekundách (celodenní v UTC, ostatní v místní zóně; konec exkluzivní). */
fun EventDraft.toMillis(): Pair<Long, Long> = if (allDay) {
    val start = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val end = endDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    start to end
} else {
    val zone = ZoneId.systemDefault()
    val start = LocalDateTime.of(startDate, startTime).atZone(zone).toInstant().toEpochMilli()
    val end = LocalDateTime.of(endDate, endTime).atZone(zone).toInstant().toEpochMilli()
    start to end
}

internal fun buildInstance(
    instanceId: Long,
    eventId: Long,
    calendarId: Long,
    title: String,
    location: String?,
    begin: Long,
    end: Long,
    allDay: Boolean,
    color: Int,
    ownColor: Int?,
    seriesId: Long,
    zone: ZoneId,
): EventInstance {
    return if (allDay) {
        val startDate = Instant.ofEpochMilli(begin).atOffset(ZoneOffset.UTC).toLocalDate()
        val endExclusive = Instant.ofEpochMilli(end).atOffset(ZoneOffset.UTC).toLocalDate()
        val endDate = if (endExclusive.isAfter(startDate)) endExclusive.minusDays(1) else startDate
        EventInstance(
            instanceId, eventId, calendarId, title, location, begin, end, true, color, ownColor, seriesId,
            startDate, endDate, startDate.atStartOfDay(), endDate.plusDays(1).atStartOfDay(),
        )
    } else {
        val startDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(begin), zone)
        val endDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(end), zone)
        val endDate = if (end > begin) {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(end - 1), zone).toLocalDate()
        } else {
            startDateTime.toLocalDate()
        }
        EventInstance(
            instanceId, eventId, calendarId, title, location, begin, end, false, color, ownColor, seriesId,
            startDateTime.toLocalDate(), endDate, startDateTime, endDateTime,
        )
    }
}

private fun Cursor.string(column: String): String? {
    val i = getColumnIndex(column)
    return if (i < 0 || isNull(i)) null else getString(i)
}

private fun Cursor.long(column: String): Long {
    val i = getColumnIndex(column)
    return if (i < 0 || isNull(i)) 0L else getLong(i)
}

private fun Cursor.longOrNull(column: String): Long? {
    val i = getColumnIndex(column)
    return if (i < 0 || isNull(i)) null else getLong(i)
}

private fun Cursor.intOrNull(column: String): Int? {
    val i = getColumnIndex(column)
    return if (i < 0 || isNull(i)) null else getInt(i)
}

private fun Cursor.int(column: String): Int {
    val i = getColumnIndex(column)
    return if (i < 0 || isNull(i)) 0 else getInt(i)
}
