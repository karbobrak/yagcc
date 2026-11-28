package cz.kalendar.ui

import cz.kalendar.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

private enum class PickerTarget { START, END }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EventEditorScreen(vm: CalendarViewModel, snackbarHostState: SnackbarHostState) {
    val editor = vm.editor ?: return
    val draft = editor.draft
    var datePickerFor by remember { mutableStateOf<PickerTarget?>(null) }
    var timePickerFor by remember { mutableStateOf<PickerTarget?>(null) }
    var calendarMenuOpen by remember { mutableStateOf(false) }
    val selectedCalendar = editor.calendars.firstOrNull { it.id == draft.calendarId }
    // Opakovanou sérii nelze přesunout do jiného kalendáře (přesun = vložení + smazání).
    val canChangeCalendar = editor.calendars.size > 1 && (editor.isNew || !editor.isRecurring)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) {
                        Icon(Icons.Filled.Close, contentDescription = L10n.str(R.string.cancel))
                    }
                },
                title = { Text(L10n.str(if (editor.isNew) R.string.new_event else R.string.edit_event)) },
                actions = {
                    TextButton(onClick = { vm.saveEditor() }, enabled = !editor.saving) {
                        Text(L10n.str(R.string.save), fontWeight = FontWeight.Bold)
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (editor.saving) LinearProgressIndicator(Modifier.fillMaxWidth())

            OutlinedTextField(
                value = draft.title,
                onValueChange = { value -> vm.updateDraft { copy(title = value) } },
                label = { Text(L10n.str(R.string.title)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(16.dp))
                Text(L10n.str(R.string.all_day), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(
                    checked = draft.allDay,
                    onCheckedChange = { value -> vm.updateDraft { copy(allDay = value) } },
                )
            }

            DateTimeRow(
                label = L10n.str(R.string.start),
                date = draft.startDate,
                time = draft.startTime,
                allDay = draft.allDay,
                onDateClick = { datePickerFor = PickerTarget.START },
                onTimeClick = { timePickerFor = PickerTarget.START },
            )
            DateTimeRow(
                label = L10n.str(R.string.end),
                date = draft.endDate,
                time = draft.endTime,
                allDay = draft.allDay,
                onDateClick = { datePickerFor = PickerTarget.END },
                onTimeClick = { timePickerFor = PickerTarget.END },
            )

            Box {
                OutlinedCard(
                    onClick = { if (canChangeCalendar) calendarMenuOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ColorDot(
                            color = selectedCalendar?.color?.toComposeColor() ?: MaterialTheme.colorScheme.primary,
                            size = 16.dp,
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = selectedCalendar?.displayName ?: L10n.str(R.string.calendar),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            selectedCalendar?.let {
                                Text(
                                    text = it.account.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (canChangeCalendar) Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                    }
                }
                DropdownMenu(
                    expanded = calendarMenuOpen,
                    onDismissRequest = { calendarMenuOpen = false },
                ) {
                    editor.calendars.forEach { calendar ->
                        DropdownMenuItem(
                            text = { Text(calendar.displayName) },
                            leadingIcon = { ColorDot(color = calendar.color.toComposeColor(), size = 14.dp) },
                            onClick = {
                                vm.updateDraft { copy(calendarId = calendar.id) }
                                calendarMenuOpen = false
                            },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft.location,
                onValueChange = { value -> vm.updateDraft { copy(location = value) } },
                label = { Text(L10n.str(R.string.location)) },
                leadingIcon = { Icon(Icons.Filled.LocationOn, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = draft.description,
                onValueChange = { value -> vm.updateDraft { copy(description = value) } },
                label = { Text(L10n.str(R.string.description)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Notes, contentDescription = null) },
                minLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Notifications,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(16.dp))
                Text(L10n.str(R.string.reminders), style = MaterialTheme.typography.bodyLarge)
            }
            val reminderOptions = remember(draft.reminders) { (REMINDER_OPTIONS + draft.reminders).distinct().sorted() }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                reminderOptions.forEach { minutes ->
                    val selected = minutes in draft.reminders
                    FilterChip(
                        selected = selected,
                        onClick = {
                            vm.updateDraft {
                                copy(reminders = if (selected) reminders - minutes else (reminders + minutes).sorted())
                            }
                        },
                        label = { Text(reminderLabel(minutes)) },
                    )
                }
            }

            if (editor.isRecurring) {
                Text(
                    text = L10n.str(R.string.recurring_edit_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            editor.error?.let { message ->
                Text(text = message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.padding(bottom = 24.dp))
        }
    }

    datePickerFor?.let { target ->
        DatePickerDialogFor(
            initial = if (target == PickerTarget.START) draft.startDate else draft.endDate,
            onDismiss = { datePickerFor = null },
            onPick = { date ->
                if (target == PickerTarget.START) vm.setStart(date, draft.startTime) else vm.setEnd(date, draft.endTime)
                datePickerFor = null
            },
        )
    }
    timePickerFor?.let { target ->
        TimePickerDialogFor(
            initial = if (target == PickerTarget.START) draft.startTime else draft.endTime,
            onDismiss = { timePickerFor = null },
            onPick = { time ->
                if (target == PickerTarget.START) vm.setStart(draft.startDate, time) else vm.setEnd(draft.endDate, time)
                timePickerFor = null
            },
        )
    }
}

@Composable
private fun DateTimeRow(
    label: String,
    date: LocalDate,
    time: LocalTime,
    allDay: Boolean,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        TextButton(onClick = onDateClick, modifier = Modifier.weight(1f)) {
            Text(Formats.weekdayAndDate(date), style = MaterialTheme.typography.bodyLarge)
        }
        if (!allDay) {
            TextButton(onClick = onTimeClick) {
                Text(Formats.time(time), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerDialogFor(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        onPick(Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate())
                    } else {
                        onDismiss()
                    }
                },
            ) { Text(L10n.str(R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(L10n.str(R.string.cancel)) }
        },
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialogFor(
    initial: LocalTime,
    onDismiss: () -> Unit,
    onPick: (LocalTime) -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = Formats.is24Hour,
    )
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TimePicker(state = state)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text(L10n.str(R.string.cancel)) }
                    TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text(L10n.str(R.string.ok)) }
                }
            }
        }
    }
}
