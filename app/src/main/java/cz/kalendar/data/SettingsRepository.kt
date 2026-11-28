package cz.kalendar.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "kalendar_settings")

data class AppSettings(
    val lastAccountKey: String?,
    val hiddenCalendarIds: Set<Long>,
    val includeLocalAccounts: Boolean,
    val viewMode: ViewMode,
    /** Kalendáře s hlídanou synchronizací; null = ještě nenastaveno (první spuštění). */
    val guardedCalendarKeys: Set<String>?,
    /** Poslední oprava hlídání: čas + co se opravilo. */
    val lastGuardFixAt: Long?,
    val lastGuardFixText: String?,
    val colors: ColorOverrides,
    /** Naposledy zvolený pohled pro každý účet ([CalendarAccount.key]). */
    val accountViewModes: Map<String, ViewMode>,
)

/** Trvalé uložení stavu aplikace (poslední účet, skryté pod-kalendáře, pohled). */
class SettingsRepository(context: Context) {

    private val dataStore = context.applicationContext.settingsDataStore

    val settings: Flow<AppSettings> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            AppSettings(
                lastAccountKey = p[KEY_LAST_ACCOUNT],
                hiddenCalendarIds = p[KEY_HIDDEN_CALENDARS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
                includeLocalAccounts = p[KEY_INCLUDE_LOCAL] ?: false,
                viewMode = p[KEY_VIEW_MODE]?.let { name -> ViewMode.entries.firstOrNull { it.name == name } }
                    ?: ViewMode.MONTH,
                guardedCalendarKeys = p[KEY_GUARDED_CALENDARS],
                lastGuardFixAt = p[KEY_GUARD_FIX_AT],
                lastGuardFixText = p[KEY_GUARD_FIX_TEXT],
                colors = ColorOverrides(
                    calendars = p[KEY_CALENDAR_COLORS].decodeColors { it },
                    series = p[KEY_SERIES_COLORS].decodeColors { it.toLongOrNull() },
                    occurrences = p[KEY_OCCURRENCE_COLORS].decodeColors { it },
                ),
                accountViewModes = p[KEY_ACCOUNT_VIEW_MODES].orEmpty().mapNotNull { entry ->
                    val sep = entry.lastIndexOf('=')
                    if (sep <= 0) return@mapNotNull null
                    val mode = ViewMode.entries.firstOrNull { it.name == entry.substring(sep + 1) }
                        ?: return@mapNotNull null
                    entry.substring(0, sep) to mode
                }.toMap(),
            )
        }

    suspend fun setGuardedCalendars(keys: Set<String>) {
        dataStore.edit { it[KEY_GUARDED_CALENDARS] = keys }
    }

    suspend fun recordGuardFix(at: Long, text: String) {
        dataStore.edit {
            it[KEY_GUARD_FIX_AT] = at
            it[KEY_GUARD_FIX_TEXT] = text
        }
    }

    suspend fun setColors(colors: ColorOverrides) {
        dataStore.edit {
            it[KEY_CALENDAR_COLORS] = colors.calendars.encodeColors()
            it[KEY_SERIES_COLORS] = colors.series.encodeColors()
            it[KEY_OCCURRENCE_COLORS] = colors.occurrences.encodeColors()
        }
    }

    suspend fun setLastAccount(key: String) {
        dataStore.edit { it[KEY_LAST_ACCOUNT] = key }
    }

    suspend fun setHiddenCalendars(ids: Set<Long>) {
        dataStore.edit { it[KEY_HIDDEN_CALENDARS] = ids.map(Long::toString).toSet() }
    }

    suspend fun setIncludeLocalAccounts(include: Boolean) {
        dataStore.edit { it[KEY_INCLUDE_LOCAL] = include }
    }

    suspend fun setViewMode(mode: ViewMode, accountViewModes: Map<String, ViewMode>) {
        dataStore.edit {
            it[KEY_VIEW_MODE] = mode.name
            it[KEY_ACCOUNT_VIEW_MODES] = accountViewModes.mapTo(HashSet()) { (key, m) -> "$key=${m.name}" }
        }
    }

    private companion object {
        val KEY_LAST_ACCOUNT = stringPreferencesKey("last_account")
        val KEY_HIDDEN_CALENDARS = stringSetPreferencesKey("hidden_calendars")
        val KEY_INCLUDE_LOCAL = booleanPreferencesKey("include_local_accounts")
        val KEY_VIEW_MODE = stringPreferencesKey("view_mode")
        val KEY_ACCOUNT_VIEW_MODES = stringSetPreferencesKey("account_view_modes")
        val KEY_GUARDED_CALENDARS = stringSetPreferencesKey("guarded_calendars")
        val KEY_GUARD_FIX_AT = longPreferencesKey("guard_fix_at")
        val KEY_GUARD_FIX_TEXT = stringPreferencesKey("guard_fix_text")
        val KEY_CALENDAR_COLORS = stringSetPreferencesKey("calendar_colors")
        val KEY_SERIES_COLORS = stringSetPreferencesKey("series_colors")
        val KEY_OCCURRENCE_COLORS = stringSetPreferencesKey("occurrence_colors")
    }
}
