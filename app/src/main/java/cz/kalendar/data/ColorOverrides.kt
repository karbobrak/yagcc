package cz.kalendar.data

/**
 * Vlastní barvy nastavené v aplikaci. Ukládají se jen v telefonu (DataStore), na Google se neposílají.
 *
 * Priorita při zobrazení: výskyt > série/událost > vlastní barva události z Googlu > kalendář > systémová barva.
 */
data class ColorOverrides(
    /** Klíč [CalendarInfo.syncKey] → barva kalendáře. */
    val calendars: Map<String, Int> = emptyMap(),
    /** ID události (u opakované události ID série) → barva. */
    val series: Map<Long, Int> = emptyMap(),
    /** Klíč [occurrenceKey] → barva jednoho výskytu. */
    val occurrences: Map<String, Int> = emptyMap(),
) {
    fun calendarColor(calendar: CalendarInfo): Int = calendars[calendar.syncKey] ?: calendar.color

    fun eventColor(instance: EventInstance, calendarColorOverride: Int?): Int =
        occurrences[occurrenceKey(instance.seriesId, instance.begin)]
            ?: series[instance.seriesId]
            ?: instance.ownColor
            ?: calendarColorOverride
            ?: instance.color
}

fun occurrenceKey(seriesId: Long, begin: Long): String = "$seriesId@$begin"

/** Uložení mapy jako množiny řetězců "klíč=barva" (barva hex ARGB). */
internal fun <K> Map<K, Int>.encodeColors(): Set<String> =
    mapTo(HashSet()) { (key, color) -> "$key=${Integer.toHexString(color)}" }

internal fun <K> Set<String>?.decodeColors(parseKey: (String) -> K?): Map<K, Int> {
    if (this == null) return emptyMap()
    val result = HashMap<K, Int>()
    for (entry in this) {
        val sep = entry.lastIndexOf('=')
        if (sep <= 0) continue
        val key = parseKey(entry.substring(0, sep)) ?: continue
        val color = entry.substring(sep + 1).toLongOrNull(16)?.toInt() ?: continue
        result[key] = color
    }
    return result
}
