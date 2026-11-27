package cz.kalendar.data

import android.accounts.Account
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Textový přehled všech kalendářů v telefonu: typ účtu, oprávnění, příznaky synchronizace
 * a počty událostí. Slouží k hledání příčiny, proč se nějaké události nezobrazují.
 */
suspend fun buildCalendarDiagnostics(context: Context): String = withContext(Dispatchers.IO) {
    val resolver = context.applicationContext.contentResolver
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    val windowStart = now - 30 * DAY_MS
    val windowEnd = now + 90 * DAY_MS
    val dateFormat = DateTimeFormatter.ofPattern("d.M.yyyy HH:mm").withZone(zone)
    val out = StringBuilder()

    out.appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
    out.appendLine("Časová zóna: ${zone.id}")
    out.appendLine("Okno výskytů: -30 až +90 dní")
    out.appendLine()

    data class Row(
        val id: Long,
        val accountName: String,
        val accountType: String,
        val name: String,
        val access: Int,
        val visible: Int,
        val syncEvents: Int,
        val owner: String?,
    )

    val rows = ArrayList<Row>()
    resolver.query(
        Calendars.CONTENT_URI,
        arrayOf(
            Calendars._ID,
            Calendars.ACCOUNT_NAME,
            Calendars.ACCOUNT_TYPE,
            Calendars.CALENDAR_DISPLAY_NAME,
            Calendars.CALENDAR_ACCESS_LEVEL,
            Calendars.VISIBLE,
            Calendars.SYNC_EVENTS,
            Calendars.OWNER_ACCOUNT,
        ),
        null,
        null,
        "${Calendars.ACCOUNT_NAME} ASC",
    )?.use { c ->
        while (c.moveToNext()) {
            rows += Row(
                id = c.getLong(0),
                accountName = c.getString(1).orEmpty(),
                accountType = c.getString(2).orEmpty(),
                name = c.getString(3).orEmpty(),
                access = if (c.isNull(4)) -1 else c.getInt(4),
                visible = if (c.isNull(5)) -1 else c.getInt(5),
                syncEvents = if (c.isNull(6)) -1 else c.getInt(6),
                owner = c.getString(7),
            )
        }
    }

    if (rows.isEmpty()) {
        out.appendLine("Tabulka Calendars je prázdná.")
        return@withContext out.toString()
    }

    rows.groupBy { it.accountName to it.accountType }.forEach { (key, calendars) ->
        val (name, type) = key
        out.appendLine("=== $name ($type)")
        if (type != CalendarContract.ACCOUNT_TYPE_LOCAL) {
            val account = Account(name, type)
            val auto = runCatching { ContentResolver.getSyncAutomatically(account, CalendarContract.AUTHORITY) }
            val syncable = runCatching { ContentResolver.getIsSyncable(account, CalendarContract.AUTHORITY) }
            val active = runCatching { ContentResolver.isSyncActive(account, CalendarContract.AUTHORITY) }
            val pending = runCatching { ContentResolver.isSyncPending(account, CalendarContract.AUTHORITY) }
            out.appendLine(
                "sync: auto=${auto.getOrElse { "?" }} syncable=${syncable.getOrElse { "?" }} " +
                    "probíhá=${active.getOrElse { "?" }} čeká=${pending.getOrElse { "?" }}",
            )
            val master = runCatching { ContentResolver.getMasterSyncAutomatically() }
            out.appendLine("globální automatická synchronizace: ${master.getOrElse { "?" }}")
        }
        calendars.forEach { cal ->
            val events = count(resolver, Events.CONTENT_URI, "${Events.CALENDAR_ID} = ? AND ${Events.DELETED} = 0", cal.id)
            val deleted = count(resolver, Events.CONTENT_URI, "${Events.CALENDAR_ID} = ? AND ${Events.DELETED} = 1", cal.id)
            val instancesUri = Instances.CONTENT_URI.buildUpon().also {
                ContentUris.appendId(it, windowStart)
                ContentUris.appendId(it, windowEnd)
            }.build()
            val instances = count(resolver, instancesUri, "${Instances.CALENDAR_ID} = ?", cal.id)
            val latest = runCatching {
                resolver.query(
                    Events.CONTENT_URI,
                    arrayOf(Events.DTSTART),
                    "${Events.CALENDAR_ID} = ? AND ${Events.DELETED} = 0",
                    arrayOf(cal.id.toString()),
                    "${Events.DTSTART} DESC",
                )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
            }.getOrNull()
            out.appendLine("  [${cal.id}] ${cal.name}")
            out.appendLine(
                "      přístup=${cal.access} visible=${cal.visible} sync_events=${cal.syncEvents} " +
                    "vlastník=${if (cal.owner == cal.accountName) "účet" else cal.owner}",
            )
            out.appendLine(
                "      událostí=$events smazaných=$deleted výskytů v okně=$instances " +
                    "poslední začátek=${latest?.let { dateFormat.format(Instant.ofEpochMilli(it)) } ?: "-"}",
            )
        }
        out.appendLine()
    }
    out.toString()
}

private fun count(resolver: ContentResolver, uri: android.net.Uri, selection: String, calendarId: Long): String =
    runCatching {
        resolver.query(uri, arrayOf("_id"), selection, arrayOf(calendarId.toString()), null)?.use { it.count }
    }.fold(onSuccess = { it?.toString() ?: "null" }, onFailure = { "chyba: ${it.javaClass.simpleName}" })
