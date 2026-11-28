package cz.kalendar.ui

import cz.kalendar.R
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.kalendar.data.CalendarAccount
import cz.kalendar.data.CalendarInfo
import cz.kalendar.data.CalendarRepository
import cz.kalendar.data.ColorOverrides
import cz.kalendar.data.occurrenceKey
import cz.kalendar.data.DAY_MS
import cz.kalendar.data.EventDetail
import cz.kalendar.data.EventDraft
import cz.kalendar.data.EventInstance
import cz.kalendar.data.HOUR_MS
import cz.kalendar.data.SettingsRepository
import cz.kalendar.data.SyncGuard
import cz.kalendar.data.ViewMode
import cz.kalendar.data.parseRfcDurationMillis
import cz.kalendar.data.toMillis
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.coroutines.cancellation.CancellationException

sealed interface Screen {
    data object Main : Screen
    data class Detail(val eventId: Long, val begin: Long) : Screen
    data object Editor : Screen
}

data class CalendarUiState(
    val permissionGranted: Boolean,
    val dataLoaded: Boolean,
    val isLoading: Boolean,
    val accounts: List<CalendarAccount>,
    val activeAccount: CalendarAccount?,
    val accountColors: Map<String, Int>,
    val accountLabels: Map<String, String>,
    val calendarsOfAccount: List<CalendarInfo>,
    val hiddenCalendarIds: Set<Long>,
    /** Výhradně události aktivního účtu z jeho viditelných pod-kalendářů. */
    val events: List<EventInstance>,
    val viewMode: ViewMode,
    val selectedDate: LocalDate,
    val includeLocalAccounts: Boolean,
    val loadedUntil: LocalDate?,
    /** Klíče kalendářů s hlídanou synchronizací ([CalendarInfo.syncKey]). */
    val guardedCalendarKeys: Set<String>,
    val lastGuardFix: String?,
    /** Vlastní barvy kalendářů podle [CalendarInfo.syncKey]. */
    val calendarColorOverrides: Map<String, Int>,
    /** Barvy kalendářů z Googlu (bez vlastních barev) podle ID. */
    val calendarSystemColors: Map<Long, Int>,
)

data class DetailState(
    val eventId: Long,
    val begin: Long,
    val end: Long,
    val loading: Boolean,
    val event: EventDetail?,
    val calendar: CalendarInfo?,
    /** ID série (u výjimky ID původní opakované události). */
    val seriesId: Long,
    /** Vlastní barva události z poskytovatele, null = barva kalendáře. */
    val ownColor: Int?,
    /** Systémová barva (DISPLAY_COLOR). */
    val baseColor: Int,
    /** Výsledná zobrazovaná barva. */
    val color: Int,
    /** Vlastní barvy nastavené v aplikaci (null = žádná). */
    val occurrenceColor: Int? = null,
    val seriesColor: Int? = null,
)

/** Na co se nastavuje barva události. */
enum class ColorScope { OCCURRENCE, SERIES }

data class EditorState(
    val draft: EventDraft,
    val calendars: List<CalendarInfo>,
    val isNew: Boolean,
    val isRecurring: Boolean,
    val originalCalendarId: Long?,
    val saving: Boolean = false,
    val error: String? = null,
)

private data class InternalState(
    val permissionGranted: Boolean,
    val settingsLoaded: Boolean = false,
    val calendarsLoaded: Boolean = false,
    val loading: Boolean = false,
    val calendars: List<CalendarInfo> = emptyList(),
    val instances: List<EventInstance> = emptyList(),
    val loadedRange: ClosedRange<LocalDate>? = null,
    val activeAccountKey: String? = null,
    val hiddenCalendarIds: Set<Long> = emptySet(),
    val includeLocal: Boolean = false,
    val viewMode: ViewMode = ViewMode.MONTH,
    /** Zapamatovaný pohled pro každý účet. */
    val accountViewModes: Map<String, ViewMode> = emptyMap(),
    val selectedDate: LocalDate = LocalDate.now(),
    val guardedKeys: Set<String> = emptySet(),
    val lastGuardFix: String? = null,
    val colors: ColorOverrides = ColorOverrides(),
)

@OptIn(FlowPreview::class)
class CalendarViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = CalendarRepository(application)
    private val settingsRepo = SettingsRepository(application)

    private val state = MutableStateFlow(InternalState(permissionGranted = repo.hasPermissions()))

    val uiState: StateFlow<CalendarUiState> = state
        .map(::toUiState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, toUiState(state.value))

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _backStack = MutableStateFlow<List<Screen>>(listOf(Screen.Main))
    val backStack: StateFlow<List<Screen>> = _backStack.asStateFlow()

    var detail by mutableStateOf<DetailState?>(null)
        private set

    var editor by mutableStateOf<EditorState?>(null)
        private set

    private var loadJob: Job? = null
    private var observeJob: Job? = null

    init {
        viewModelScope.launch {
            val saved = settingsRepo.settings.first()
            state.update {
                it.copy(
                    settingsLoaded = true,
                    activeAccountKey = saved.lastAccountKey,
                    hiddenCalendarIds = saved.hiddenCalendarIds,
                    includeLocal = saved.includeLocalAccounts,
                    viewMode = saved.lastAccountKey?.let { saved.accountViewModes[it] } ?: saved.viewMode,
                    accountViewModes = saved.accountViewModes,
                    colors = saved.colors,
                )
            }
            if (state.value.permissionGranted) onPermissionAvailable()
        }
    }

    // region Oprávnění a načítání

    fun recheckPermission() {
        val granted = repo.hasPermissions()
        val wasGranted = state.value.permissionGranted
        state.update { it.copy(permissionGranted = granted) }
        if (!state.value.settingsLoaded) return
        if (granted && !wasGranted) onPermissionAvailable()
        if (!granted && wasGranted) {
            observeJob?.cancel()
            observeJob = null
            state.update { it.copy(calendars = emptyList(), instances = emptyList(), calendarsLoaded = false) }
        }
    }

    private fun onPermissionAvailable() {
        if (observeJob == null) {
            observeJob = viewModelScope.launch {
                repo.observeChanges().debounce(400).collect {
                    reload(reloadCalendars = true)
                    reloadDetail()
                }
            }
        }
        reload(reloadCalendars = true)
        runSyncGuard()
    }

    /** Kontrola hlídaných kalendářů při startu; opravu oznámí a stav převezme z DataStore. */
    private fun runSyncGuard() {
        viewModelScope.launch {
            val fixed = try {
                SyncGuard.run(getApplication())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            refreshGuardState()
            if (fixed.isNotEmpty()) {
                _messages.tryEmit(L10n.str(R.string.msg_sync_reenabled, fixed.joinToString(", ")))
                reload(reloadCalendars = true)
            }
        }
    }

    private suspend fun refreshGuardState() {
        val saved = settingsRepo.settings.first()
        val fix = saved.lastGuardFixAt?.let { at ->
            "${Formats.mediumDate(localDateTime(at).toLocalDate())} ${Formats.time(localDateTime(at))}: ${saved.lastGuardFixText.orEmpty()}"
        }
        state.update { it.copy(guardedKeys = saved.guardedCalendarKeys.orEmpty(), lastGuardFix = fix) }
    }

    /** Zapne/vypne hlídání synchronizace kalendáře; při zapnutí rovnou zapne i stahování. */
    fun toggleSyncGuard(calendar: CalendarInfo) {
        if (!calendar.canBeGuarded) return
        val guarded = state.value.guardedKeys
        val enable = calendar.syncKey !in guarded
        val newKeys = if (enable) guarded + calendar.syncKey else guarded - calendar.syncKey
        state.update { it.copy(guardedKeys = newKeys) }
        viewModelScope.launch {
            settingsRepo.setGuardedCalendars(newKeys)
            if (enable && (!calendar.syncEvents || !calendar.visibleInSystem)) {
                try {
                    repo.setCalendarSync(calendar.id, enabled = true)
                    repo.requestSync(calendar.account)
                    _messages.tryEmit(L10n.str(R.string.msg_sync_enabled, calendar.displayName))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _messages.tryEmit(L10n.str(R.string.msg_sync_enable_failed, e.message.orEmpty()))
                }
                reload(reloadCalendars = true)
            }
        }
    }

    private fun reload(reloadCalendars: Boolean, center: LocalDate = state.value.selectedDate) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            state.update { it.copy(loading = true) }
            try {
                val calendars = if (reloadCalendars || !state.value.calendarsLoaded) {
                    repo.loadCalendars()
                } else {
                    state.value.calendars
                }
                val range = rangeAround(center)
                val zone = ZoneId.systemDefault()
                val instances = repo.loadInstances(
                    startMillis = range.start.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                    endMillis = range.endInclusive.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli(),
                    // Načítají se všechny účty najednou, přepnutí účtu je pak jen filtr v paměti.
                    calendarIds = calendars.map { it.id },
                )
                state.update {
                    it.copy(
                        calendars = calendars,
                        instances = instances,
                        loadedRange = range,
                        calendarsLoaded = true,
                        loading = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                state.update { it.copy(permissionGranted = false, loading = false) }
            } catch (e: Exception) {
                state.update { it.copy(loading = false, calendarsLoaded = true) }
                _messages.tryEmit(L10n.str(R.string.msg_load_failed, e.message.orEmpty()))
            }
        }
    }

    private fun rangeAround(center: LocalDate): ClosedRange<LocalDate> {
        val firstOfMonth = center.withDayOfMonth(1)
        return firstOfMonth.minusMonths(2).minusDays(7)..firstOfMonth.plusMonths(4).plusDays(7)
    }

    private fun ensureRange(date: LocalDate) {
        val range = state.value.loadedRange ?: return
        val safeStart = range.start.plusMonths(1)
        val safeEnd = range.endInclusive.minusMonths(2)
        if (date < safeStart || date > safeEnd) reload(reloadCalendars = false, center = date)
    }

    private fun toUiState(s: InternalState): CalendarUiState {
        val accounts = s.calendars.map { it.account }
            .distinct()
            .filter { s.includeLocal || it.isGoogle }
            .sortedWith(compareBy({ !it.isGoogle }, { it.name.lowercase() }))
        val active = accounts.firstOrNull { it.key == s.activeAccountKey } ?: accounts.firstOrNull()
        val calendars = coloredCalendars(s)
        val calendarsOfAccount = if (active == null) emptyList() else calendars.filter { it.account == active }
        val visibleIds = calendarsOfAccount.filter { it.id !in s.hiddenCalendarIds }.mapTo(HashSet()) { it.id }
        val calendarOverrides = calendarsOfAccount.mapNotNull { c ->
            s.colors.calendars[c.syncKey]?.let { c.id to it }
        }.toMap()
        val events = s.instances.filter { it.calendarId in visibleIds }.map { instance ->
            val color = s.colors.eventColor(instance, calendarOverrides[instance.calendarId])
            if (color == instance.color) instance else instance.copy(color = color)
        }
        val accountColors = accounts.associate { account ->
            val color = CalendarRepository.primaryCalendar(account, calendars)?.color
                ?: calendars.first { it.account == account }.color
            account.key to color
        }
        val shortLabelCounts = accounts.groupingBy { it.shortLabel }.eachCount()
        val accountLabels = accounts.associate { account ->
            account.key to if ((shortLabelCounts[account.shortLabel] ?: 0) > 1) account.name else account.shortLabel
        }
        return CalendarUiState(
            permissionGranted = s.permissionGranted,
            dataLoaded = s.settingsLoaded && s.calendarsLoaded,
            isLoading = s.loading,
            accounts = accounts,
            activeAccount = active,
            accountColors = accountColors,
            accountLabels = accountLabels,
            calendarsOfAccount = calendarsOfAccount,
            hiddenCalendarIds = s.hiddenCalendarIds,
            events = events,
            viewMode = s.viewMode,
            selectedDate = s.selectedDate,
            includeLocalAccounts = s.includeLocal,
            loadedUntil = s.loadedRange?.endInclusive?.minusDays(7),
            guardedCalendarKeys = s.guardedKeys,
            lastGuardFix = s.lastGuardFix,
            calendarColorOverrides = s.colors.calendars,
            calendarSystemColors = s.calendars.associate { it.id to it.color },
        )
    }

    /** Kalendáře s uplatněnými vlastními barvami. */
    private fun coloredCalendars(s: InternalState = state.value): List<CalendarInfo> =
        if (s.colors.calendars.isEmpty()) {
            s.calendars
        } else {
            s.calendars.map { c ->
                val color = s.colors.calendarColor(c)
                if (color == c.color) c else c.copy(color = color)
            }
        }

    // endregion

    // region Barvy

    /** Nastaví vlastní barvu kalendáře; null = vrátit barvu z Googlu. */
    fun setCalendarColor(calendar: CalendarInfo, color: Int?) {
        updateColors { colors ->
            val map = colors.calendars.toMutableMap()
            if (color == null) map.remove(calendar.syncKey) else map[calendar.syncKey] = color
            colors.copy(calendars = map)
        }
    }

    /** Nastaví barvu otevřené události – jen tohoto výskytu, nebo celé série; null = výchozí. */
    fun setEventColor(scope: ColorScope, color: Int?) {
        val current = detail ?: return
        updateColors { colors ->
            when (scope) {
                ColorScope.OCCURRENCE -> {
                    val map = colors.occurrences.toMutableMap()
                    val key = occurrenceKey(current.seriesId, current.begin)
                    if (color == null) map.remove(key) else map[key] = color
                    colors.copy(occurrences = map)
                }
                ColorScope.SERIES -> {
                    val map = colors.series.toMutableMap()
                    if (color == null) map.remove(current.seriesId) else map[current.seriesId] = color
                    // Barva celé série přebije dříve nastavené barvy jednotlivých výskytů.
                    val prefix = "${current.seriesId}@"
                    val occurrences = colors.occurrences.filterKeys { !it.startsWith(prefix) }
                    colors.copy(series = map, occurrences = occurrences)
                }
            }
        }
    }

    private fun updateColors(transform: (ColorOverrides) -> ColorOverrides) {
        state.update { it.copy(colors = transform(it.colors)) }
        val colors = state.value.colors
        detail = detail?.let(::withResolvedColor)
        viewModelScope.launch { settingsRepo.setColors(colors) }
    }

    private fun withResolvedColor(d: DetailState): DetailState {
        val s = state.value
        val rawCalendar = d.calendar?.let { cal -> s.calendars.firstOrNull { it.id == cal.id } }
        val occurrence = s.colors.occurrences[occurrenceKey(d.seriesId, d.begin)]
        val series = s.colors.series[d.seriesId]
        val color = occurrence ?: series ?: d.ownColor
            ?: rawCalendar?.let { s.colors.calendars[it.syncKey] }
            ?: d.baseColor
        return d.copy(
            color = color,
            occurrenceColor = occurrence,
            seriesColor = series,
            calendar = rawCalendar?.let { it.copy(color = s.colors.calendarColor(it)) } ?: d.calendar,
        )
    }

    // endregion

    // region Akce hlavní obrazovky

    fun selectAccount(account: CalendarAccount) {
        // Každý účet má svůj zapamatovaný pohled; účet bez něj převezme ten aktuální.
        state.update { it.copy(activeAccountKey = account.key, viewMode = it.accountViewModes[account.key] ?: it.viewMode) }
        viewModelScope.launch { settingsRepo.setLastAccount(account.key) }
    }

    /** Změní pohled; s [remember] = true si ho zapamatuje pro aktivní účet. */
    fun setViewMode(mode: ViewMode, remember: Boolean = true) {
        if (!remember) {
            state.update { it.copy(viewMode = mode) }
            return
        }
        val accountKey = uiState.value.activeAccount?.key
        state.update { s ->
            s.copy(
                viewMode = mode,
                accountViewModes = if (accountKey == null) s.accountViewModes else s.accountViewModes + (accountKey to mode),
            )
        }
        val modes = state.value.accountViewModes
        viewModelScope.launch { settingsRepo.setViewMode(mode, modes) }
    }

    fun selectDate(date: LocalDate) {
        if (date == state.value.selectedDate) return
        state.update { it.copy(selectedDate = date) }
        ensureRange(date)
    }

    fun goToToday() = selectDate(LocalDate.now())

    fun openDayView(date: LocalDate) {
        selectDate(date)
        // Rozkliknutí dne je jen dočasný pohled, zapamatovaný pohled účtu nemění.
        setViewMode(ViewMode.DAY, remember = false)
    }

    /** Měsíční pager se ustálil na měsíci [month]. */
    fun onMonthSettled(month: YearMonth) {
        if (YearMonth.from(state.value.selectedDate) == month) return
        selectDate(if (YearMonth.now() == month) LocalDate.now() else month.atDay(1))
    }

    /** Týdenní/denní pager se ustálil na stránce začínající dnem [start] o délce [days] dní. */
    fun onPageSettled(start: LocalDate, days: Int) {
        val end = start.plusDays(days - 1L)
        val selected = state.value.selectedDate
        if (selected in start..end) return
        val today = LocalDate.now()
        selectDate(if (today in start..end) today else start)
    }

    fun toggleCalendarVisibility(calendarId: Long) {
        val hidden = state.value.hiddenCalendarIds.let {
            if (calendarId in it) it - calendarId else it + calendarId
        }
        state.update { it.copy(hiddenCalendarIds = hidden) }
        viewModelScope.launch { settingsRepo.setHiddenCalendars(hidden) }
    }

    fun setIncludeLocalAccounts(include: Boolean) {
        state.update { it.copy(includeLocal = include) }
        viewModelScope.launch { settingsRepo.setIncludeLocalAccounts(include) }
    }

    fun requestSync() {
        val account = uiState.value.activeAccount ?: return
        try {
            if (repo.requestSync(account)) {
                _messages.tryEmit(L10n.str(R.string.msg_sync_started, account.name))
            } else {
                _messages.tryEmit(L10n.str(R.string.msg_local_no_sync))
            }
        } catch (e: Exception) {
            _messages.tryEmit(L10n.str(R.string.msg_sync_start_failed, e.message.orEmpty()))
        }
        reload(reloadCalendars = true)
    }

    // endregion

    // region Navigace

    fun back() {
        val stack = _backStack.value
        if (stack.size <= 1) return
        val top = stack.last()
        _backStack.value = stack.dropLast(1)
        when (top) {
            Screen.Editor -> editor = null
            is Screen.Detail -> detail = null
            Screen.Main -> Unit
        }
    }

    private fun push(screen: Screen) {
        _backStack.value = _backStack.value + screen
    }

    fun openDetail(instance: EventInstance) {
        // Instance z uiState už má vlastní barvu uplatněnou; systémová barva je v surových datech.
        val raw = state.value.instances.firstOrNull { it.instanceId == instance.instanceId && it.begin == instance.begin }
        detail = withResolvedColor(
            DetailState(
                eventId = instance.eventId,
                begin = instance.begin,
                end = instance.end,
                loading = true,
                event = null,
                calendar = state.value.calendars.firstOrNull { it.id == instance.calendarId },
                seriesId = instance.seriesId,
                ownColor = instance.ownColor,
                baseColor = raw?.color ?: instance.color,
                color = instance.color,
            ),
        )
        push(Screen.Detail(instance.eventId, instance.begin))
        reloadDetail()
    }

    private fun reloadDetail() {
        val current = detail ?: return
        viewModelScope.launch {
            val event = try {
                repo.loadEvent(current.eventId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val calendar = event?.let { ev -> state.value.calendars.firstOrNull { it.id == ev.calendarId } }
            val latest = detail
            if (latest != null && latest.eventId == current.eventId) {
                detail = withResolvedColor(
                    latest.copy(
                        loading = false,
                        event = event,
                        calendar = calendar ?: latest.calendar,
                        seriesId = event?.seriesId ?: latest.seriesId,
                        baseColor = event?.color ?: latest.baseColor,
                    ),
                )
            }
        }
    }

    // endregion

    // region Editor

    fun openNewEvent(date: LocalDate? = null, hour: Int? = null) {
        val account = uiState.value.activeAccount ?: return
        val calendars = coloredCalendars()
        val writable = calendars.filter { it.account == account && it.isWritable }
        val primary = CalendarRepository.primaryCalendar(account, calendars)
        if (writable.isEmpty() || primary == null) {
            _messages.tryEmit(L10n.str(R.string.msg_no_writable, account.name))
            return
        }
        val day = date ?: state.value.selectedDate
        val now = LocalDateTime.now()
        val start = when {
            hour != null -> day.atTime(hour, 0)
            day == now.toLocalDate() -> now.truncatedTo(ChronoUnit.HOURS).plusHours(1)
            else -> day.atTime(9, 0)
        }
        val end = start.plusHours(1)
        editor = EditorState(
            draft = EventDraft(
                calendarId = primary.id,
                startDate = start.toLocalDate(),
                startTime = start.toLocalTime(),
                endDate = end.toLocalDate(),
                endTime = end.toLocalTime(),
            ),
            calendars = writable,
            isNew = true,
            isRecurring = false,
            originalCalendarId = null,
        )
        push(Screen.Editor)
    }

    fun openEditEvent() {
        val current = detail ?: return
        val event = current.event ?: return
        val calendars = coloredCalendars()
        val calendar = calendars.firstOrNull { it.id == event.calendarId } ?: return
        val writable = calendars.filter { it.account == calendar.account && it.isWritable }
        val durationMs = event.dtEnd?.let { it - event.dtStart }
            ?: parseRfcDurationMillis(event.duration)
            ?: if (event.allDay) DAY_MS else HOUR_MS
        val base = if (event.allDay) {
            val startDate = Instant.ofEpochMilli(event.dtStart).atOffset(ZoneOffset.UTC).toLocalDate()
            val endExclusive = Instant.ofEpochMilli(event.dtStart + durationMs).atOffset(ZoneOffset.UTC).toLocalDate()
            EventDraft(
                calendarId = event.calendarId,
                allDay = true,
                startDate = startDate,
                startTime = LocalTime.of(9, 0),
                endDate = if (endExclusive.isAfter(startDate)) endExclusive.minusDays(1) else startDate,
                endTime = LocalTime.of(10, 0),
            )
        } else {
            val zone = ZoneId.systemDefault()
            val start = LocalDateTime.ofInstant(Instant.ofEpochMilli(event.dtStart), zone)
            val end = LocalDateTime.ofInstant(Instant.ofEpochMilli(event.dtStart + durationMs), zone)
            EventDraft(
                calendarId = event.calendarId,
                allDay = false,
                startDate = start.toLocalDate(),
                startTime = start.toLocalTime().truncatedTo(ChronoUnit.MINUTES),
                endDate = end.toLocalDate(),
                endTime = end.toLocalTime().truncatedTo(ChronoUnit.MINUTES),
            )
        }
        editor = EditorState(
            draft = base.copy(
                id = event.id,
                title = event.title,
                location = event.location,
                description = event.description,
                reminders = event.reminders,
            ),
            calendars = writable.ifEmpty { listOf(calendar) },
            isNew = false,
            isRecurring = event.isRecurring,
            originalCalendarId = event.calendarId,
        )
        push(Screen.Editor)
    }

    fun updateDraft(transform: EventDraft.() -> EventDraft) {
        val current = editor ?: return
        editor = current.copy(draft = current.draft.transform(), error = null)
    }

    /** Změna začátku posune konec tak, aby zůstala zachována délka události. */
    fun setStart(date: LocalDate, time: LocalTime) = updateDraft {
        val oldStart = LocalDateTime.of(startDate, startTime)
        val oldEnd = LocalDateTime.of(endDate, endTime)
        val length = Duration.between(oldStart, oldEnd).let { if (it.isNegative) Duration.ofHours(1) else it }
        val newStart = LocalDateTime.of(date, time)
        val newEnd = newStart.plus(length)
        copy(startDate = date, startTime = time, endDate = newEnd.toLocalDate(), endTime = newEnd.toLocalTime())
    }

    fun setEnd(date: LocalDate, time: LocalTime) = updateDraft { copy(endDate = date, endTime = time) }

    fun saveEditor() {
        val current = editor ?: return
        if (current.saving) return
        val draft = current.draft
        val start = LocalDateTime.of(draft.startDate, draft.startTime)
        val end = LocalDateTime.of(draft.endDate, draft.endTime)
        val invalid = if (draft.allDay) draft.endDate.isBefore(draft.startDate) else !end.isAfter(start)
        if (invalid) {
            editor = current.copy(error = L10n.str(R.string.err_end_before_start))
            return
        }
        editor = current.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                val movedToOtherCalendar = !current.isNew &&
                    current.originalCalendarId != null &&
                    current.originalCalendarId != draft.calendarId
                when {
                    current.isNew -> {
                        repo.insertEvent(draft)
                        back()
                    }
                    movedToOtherCalendar -> {
                        // Přesun mezi kalendáři: poskytovatel neumí změnit CALENDAR_ID, proto vložit + smazat.
                        val oldId = requireNotNull(draft.id)
                        val newId = repo.insertEvent(draft.copy(id = null))
                        repo.deleteEvent(oldId)
                        // Vlastní barva jde s událostí do nového kalendáře.
                        state.value.colors.series[oldId]?.let { color ->
                            updateColors { it.copy(series = it.series - oldId + (newId to color)) }
                        }
                        back()
                        back()
                    }
                    else -> {
                        repo.updateEvent(draft, current.isRecurring)
                        back()
                        if (!current.isRecurring) {
                            val (s, e) = draft.toMillis()
                            detail = detail?.copy(begin = s, end = e)
                        }
                        reloadDetail()
                    }
                }
                _messages.tryEmit(L10n.str(R.string.msg_saved))
                reload(reloadCalendars = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                editor = editor?.copy(saving = false, error = L10n.str(R.string.err_save_failed, e.message.orEmpty()))
            }
        }
    }

    // endregion

    fun deleteEvent(onlyThisOccurrence: Boolean) {
        val current = detail ?: return
        viewModelScope.launch {
            try {
                val event = current.event
                if (onlyThisOccurrence && event != null) {
                    repo.deleteOccurrence(event, current.begin)
                } else {
                    repo.deleteEvent(current.eventId)
                }
                back()
                _messages.tryEmit(L10n.str(R.string.msg_deleted))
                reload(reloadCalendars = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(L10n.str(R.string.msg_delete_failed, e.message.orEmpty()))
            }
        }
    }
}
