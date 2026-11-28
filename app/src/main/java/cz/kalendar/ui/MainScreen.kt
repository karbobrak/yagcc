package cz.kalendar.ui

import cz.kalendar.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncDisabled
import cz.kalendar.data.CalendarInfo
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kalendar.data.CalendarAccount
import cz.kalendar.data.ViewMode
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun MainScreen(
    state: CalendarUiState,
    vm: CalendarViewModel,
    snackbarHostState: SnackbarHostState,
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            AppDrawer(
                state = state,
                onViewMode = { mode ->
                    vm.setViewMode(mode)
                    scope.launch { drawerState.close() }
                },
                onToggleCalendar = vm::toggleCalendarVisibility,
                onIncludeLocalChange = vm::setIncludeLocalAccounts,
                onToggleGuard = vm::toggleSyncGuard,
                onCalendarColor = vm::setCalendarColor,
            )
        },
    ) {
        Scaffold(
            topBar = {
                MainTopBar(
                    state = state,
                    onMenu = { scope.launch { drawerState.open() } },
                    onToday = vm::goToToday,
                    onSync = vm::requestSync,
                    onAccountSelected = vm::selectAccount,
                )
            },
            floatingActionButton = {
                if (state.activeAccount != null) {
                    FloatingActionButton(onClick = { vm.openNewEvent() }) {
                        Icon(Icons.Filled.Add, contentDescription = L10n.str(R.string.new_event))
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                when {
                    !state.dataLoaded -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    state.accounts.isEmpty() -> NoAccounts(
                        includeLocal = state.includeLocalAccounts,
                        onIncludeLocal = { vm.setIncludeLocalAccounts(true) },
                        modifier = Modifier.align(Alignment.Center),
                    )
                    else -> when (state.viewMode) {
                        ViewMode.MONTH -> MonthView(
                            selectedDate = state.selectedDate,
                            events = state.events,
                            onMonthSettled = vm::onMonthSettled,
                            onDayClick = vm::openDayView,
                            onEventClick = vm::openDetail,
                        )
                        ViewMode.WEEK, ViewMode.DAY -> {
                            val days = if (state.viewMode == ViewMode.WEEK) 7 else 1
                            key(days) {
                                TimelinePager(
                                    selectedDate = state.selectedDate,
                                    events = state.events,
                                    days = days,
                                    onPageSettled = vm::onPageSettled,
                                    onEventClick = vm::openDetail,
                                    onSlotClick = { date, hour -> vm.openNewEvent(date, hour) },
                                    onDayClick = vm::openDayView,
                                )
                            }
                        }
                        ViewMode.AGENDA -> AgendaView(
                            startDate = state.selectedDate,
                            events = state.events,
                            loadedUntil = state.loadedUntil,
                            onEventClick = vm::openDetail,
                        )
                    }
                }
                if (state.isLoading && state.dataLoaded) {
                    LinearProgressIndicator(
                        Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainTopBar(
    state: CalendarUiState,
    onMenu: () -> Unit,
    onToday: () -> Unit,
    onSync: () -> Unit,
    onAccountSelected: (CalendarAccount) -> Unit,
) {
    Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onMenu) {
                    Icon(Icons.Filled.Menu, contentDescription = L10n.str(R.string.menu))
                }
            },
            title = {
                Text(
                    text = titleFor(state.viewMode, state.selectedDate),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            actions = {
                IconButton(onClick = onToday) { TodayIcon() }
                IconButton(onClick = onSync) {
                    Icon(Icons.Filled.Sync, contentDescription = L10n.str(R.string.sync))
                }
            },
        )
        if (state.accounts.isNotEmpty()) {
            AccountSwitcher(state = state, onAccountSelected = onAccountSelected)
        }
        HorizontalDivider()
    }
}

/** Přepínač účtů – jedno klepnutí přepne celý pohled výhradně na vybraný účet. */
@Composable
private fun AccountSwitcher(
    state: CalendarUiState,
    onAccountSelected: (CalendarAccount) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.accounts.forEach { account ->
            val selected = account == state.activeAccount
            val color = state.accountColors[account.key]?.toComposeColor() ?: MaterialTheme.colorScheme.primary
            val label = state.accountLabels[account.key] ?: account.shortLabel
            FilterChip(
                selected = selected,
                onClick = { onAccountSelected(account) },
                label = {
                    Text(
                        text = label,
                        maxLines = 1,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    )
                },
                leadingIcon = { AccountAvatar(label = label, color = color, size = 22.dp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = color.copy(alpha = 0.22f),
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    selectedBorderColor = color,
                    selectedBorderWidth = 2.dp,
                ),
            )
        }
    }
}

@Composable
private fun TodayIcon() {
    val color = LocalContentColor.current
    Box(
        modifier = Modifier
            .size(22.dp)
            .border(1.5.dp, color, RoundedCornerShape(4.dp))
            .semantics { contentDescription = L10n.str(R.string.today) },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = LocalDate.now().dayOfMonth.toString(),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}

private fun titleFor(mode: ViewMode, date: LocalDate): String = when (mode) {
    ViewMode.MONTH -> Formats.monthYear(YearMonth.from(date))
    ViewMode.WEEK -> {
        val start = date.weekStart()
        val end = start.plusDays(6)
        if (YearMonth.from(start) == YearMonth.from(end)) {
            Formats.monthYear(YearMonth.from(start))
        } else {
            "${Formats.monthShort(start)} – ${Formats.monthShort(end)} ${end.year}"
        }
    }
    ViewMode.DAY -> Formats.fullDate(date)
    ViewMode.AGENDA -> L10n.str(R.string.view_agenda)
}

@Composable
private fun AppDrawer(
    state: CalendarUiState,
    onViewMode: (ViewMode) -> Unit,
    onToggleCalendar: (Long) -> Unit,
    onIncludeLocalChange: (Boolean) -> Unit,
    onToggleGuard: (CalendarInfo) -> Unit,
    onCalendarColor: (CalendarInfo, Int?) -> Unit,
) {
    var colorCalendarId by rememberSaveable { mutableStateOf<Long?>(null) }
    val colorCalendar = state.calendarsOfAccount.firstOrNull { it.id == colorCalendarId }
    if (colorCalendar != null) {
        ColorPickerDialog(
            title = colorCalendar.displayName,
            scopes = emptyList<ColorScopeOption<Unit>>(),
            selectedScope = Unit,
            onScopeChange = {},
            current = state.calendarColorOverrides[colorCalendar.syncKey],
            defaultColor = state.calendarSystemColors[colorCalendar.id] ?: colorCalendar.color,
            defaultLabel = L10n.str(R.string.color_default_calendar),
            onPick = { color ->
                onCalendarColor(colorCalendar, color)
                colorCalendarId = null
            },
            onDismiss = { colorCalendarId = null },
        )
    }
    ModalDrawerSheet {
        Column(
            Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
        ) {
            Text(
                text = L10n.str(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 12.dp),
            )
            Text(
                text = L10n.str(R.string.app_full_name),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 28.dp, end = 28.dp, bottom = 12.dp),
            )
            ViewMode.entries.forEach { mode ->
                NavigationDrawerItem(
                    label = { Text(mode.label) },
                    icon = { Icon(mode.icon, contentDescription = null) },
                    selected = state.viewMode == mode,
                    onClick = { onViewMode(mode) },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                )
            }

            HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 12.dp))

            state.activeAccount?.let { account ->
                Text(
                    text = account.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
                )
                state.calendarsOfAccount.forEach { calendar ->
                    val color = calendar.color.toComposeColor()
                    val visible = calendar.id !in state.hiddenCalendarIds
                    val guarded = calendar.syncKey in state.guardedCalendarKeys
                    val notSyncing = !calendar.syncEvents || !calendar.visibleInSystem
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleCalendar(calendar.id) }
                            .padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = visible,
                            onCheckedChange = { onToggleCalendar(calendar.id) },
                            colors = CheckboxDefaults.colors(checkedColor = color, uncheckedColor = color),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = calendar.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (notSyncing && calendar.canBeGuarded) {
                                Text(
                                    text = L10n.str(R.string.not_syncing),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        IconButton(onClick = { colorCalendarId = calendar.id }) {
                            Icon(
                                imageVector = Icons.Filled.Palette,
                                contentDescription = L10n.str(R.string.calendar_color),
                                tint = color,
                            )
                        }
                        if (calendar.canBeGuarded) {
                            IconButton(onClick = { onToggleGuard(calendar) }) {
                                Icon(
                                    imageVector = if (notSyncing && !guarded) Icons.Filled.SyncDisabled else Icons.Filled.Sync,
                                    contentDescription = L10n.str(if (guarded) R.string.guard_on else R.string.guard_off),
                                    tint = when {
                                        guarded -> MaterialTheme.colorScheme.primary
                                        notSyncing -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    },
                                )
                            }
                        }
                    }
                }
                Text(
                    text = L10n.str(R.string.guard_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 6.dp),
                )
                state.lastGuardFix?.let { fix ->
                    Text(
                        text = L10n.str(R.string.guard_last_fix, fix),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 2.dp),
                    )
                }
            }

            HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onIncludeLocalChange(!state.includeLocalAccounts) }
                    .padding(horizontal = 28.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(L10n.str(R.string.show_other_accounts), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        L10n.str(R.string.show_other_accounts_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = state.includeLocalAccounts, onCheckedChange = onIncludeLocalChange)
            }
            HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 12.dp))
            Text(
                text = L10n.str(R.string.version, appVersion()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun NoAccounts(
    includeLocal: Boolean,
    onIncludeLocal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (includeLocal) {
                L10n.str(R.string.no_calendar)
            } else {
                L10n.str(R.string.no_google_calendar)
            },
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        if (!includeLocal) {
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onIncludeLocal) { Text(L10n.str(R.string.show_local_accounts)) }
        }
    }
}
