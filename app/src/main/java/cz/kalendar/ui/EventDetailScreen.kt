package cz.kalendar.ui

import cz.kalendar.R
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDetailScreen(vm: CalendarViewModel, snackbarHostState: SnackbarHostState) {
    val detail = vm.detail ?: return
    val event = detail.event
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showColorDialog by rememberSaveable { mutableStateOf(false) }
    val canEdit = event != null && detail.calendar?.isWritable == true

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) {
                        Icon(Icons.Filled.Close, contentDescription = L10n.str(R.string.close))
                    }
                },
                actions = {
                    if (event != null) {
                        IconButton(onClick = { showColorDialog = true }) {
                            Icon(Icons.Filled.Palette, contentDescription = L10n.str(R.string.color))
                        }
                    }
                    if (canEdit) {
                        IconButton(onClick = { vm.openEditEvent() }) {
                            Icon(Icons.Filled.Edit, contentDescription = L10n.str(R.string.edit))
                        }
                        IconButton(onClick = { showDeleteDialog = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = L10n.str(R.string.delete))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                detail.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                event == null -> Text(
                    text = L10n.str(R.string.event_not_found),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                )
                else -> DetailContent(detail = detail, onColorClick = { showColorDialog = true })
            }
        }
    }

    if (showColorDialog && event != null) {
        EventColorDialog(detail = detail, onPick = vm::setEventColor, onDismiss = { showColorDialog = false })
    }

    if (showDeleteDialog && event != null) {
        DeleteDialog(
            recurring = event.isRecurring,
            onDismiss = { showDeleteDialog = false },
            onConfirm = { onlyThis ->
                showDeleteDialog = false
                vm.deleteEvent(onlyThisOccurrence = onlyThis)
            },
        )
    }
}

@Composable
private fun DetailContent(detail: DetailState, onColorClick: () -> Unit) {
    val event = detail.event ?: return
    val context = LocalContext.current
    val color = detail.color.toComposeColor()
    val description = remember(event.description) {
        if (event.description.contains('<')) {
            HtmlCompat.fromHtml(event.description, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim()
        } else {
            event.description.trim()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .size(20.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(color)
                    .clickable(onClick = onColorClick),
            )
            Spacer(Modifier.width(20.dp))
            Column {
                Text(text = event.displayTitle, style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = formatEventRange(detail.begin, detail.end, event.allDay),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        event.rrule?.takeIf { it.isNotBlank() }?.let { rule ->
            DetailRow(icon = Icons.Filled.Repeat, text = recurrenceLabel(rule))
        }

        if (event.location.isNotBlank()) {
            DetailRow(
                icon = Icons.Filled.LocationOn,
                text = event.location,
                onClick = {
                    val uri = Uri.parse("geo:0,0?q=" + Uri.encode(event.location))
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (_: ActivityNotFoundException) {
                        // Bez mapové aplikace se adresa jen zobrazí.
                    }
                },
            )
        }

        if (description.isNotBlank()) {
            DetailRow(icon = Icons.AutoMirrored.Filled.Notes, text = description)
        }

        if (event.reminders.isNotEmpty()) {
            DetailRow(
                icon = Icons.Filled.Notifications,
                text = event.reminders.sorted().joinToString("\n") { reminderLabel(it) },
            )
        }

        detail.calendar?.let { calendar ->
            DetailRow(icon = Icons.Filled.Event, text = "${calendar.displayName}\n${calendar.account.name}")
        }
    }
}

@Composable
private fun DetailRow(icon: ImageVector, text: String, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(18.dp))
        Text(text = text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun DeleteDialog(
    recurring: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (onlyThisOccurrence: Boolean) -> Unit,
) {
    var onlyThis by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L10n.str(if (recurring) R.string.delete_recurring_title else R.string.delete_title)) },
        text = {
            if (recurring) {
                Column {
                    ChoiceRow(text = L10n.str(R.string.delete_only_this), selected = onlyThis, onSelect = { onlyThis = true })
                    ChoiceRow(text = L10n.str(R.string.delete_all_in_series), selected = !onlyThis, onSelect = { onlyThis = false })
                }
            } else {
                Text(L10n.str(R.string.delete_message))
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(recurring && onlyThis) }) { Text(L10n.str(R.string.delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(L10n.str(R.string.cancel)) }
        },
    )
}

@Composable
private fun ChoiceRow(text: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}

@Composable
private fun EventColorDialog(
    detail: DetailState,
    onPick: (ColorScope, Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val event = detail.event ?: return
    val inSeries = event.isPartOfSeries
    var scope by rememberSaveable {
        mutableStateOf(if (inSeries && detail.occurrenceColor == null && detail.seriesColor != null) ColorScope.SERIES else ColorScope.OCCURRENCE)
    }
    // Neopakovaná událost má jen jednu volbu; barva se ukládá jako barva „série“ (podle ID události).
    val effectiveScope = if (inSeries) scope else ColorScope.SERIES
    val current = when (effectiveScope) {
        ColorScope.OCCURRENCE -> detail.occurrenceColor
        ColorScope.SERIES -> detail.seriesColor
    }
    val default = when (effectiveScope) {
        ColorScope.OCCURRENCE -> detail.seriesColor ?: detail.ownColor ?: detail.calendar?.color ?: detail.baseColor
        ColorScope.SERIES -> detail.ownColor ?: detail.calendar?.color ?: detail.baseColor
    }
    ColorPickerDialog(
        title = L10n.str(R.string.event_color_title),
        scopes = if (inSeries) {
            listOf(
                ColorScopeOption(ColorScope.OCCURRENCE, L10n.str(R.string.color_scope_occurrence)),
                ColorScopeOption(ColorScope.SERIES, L10n.str(R.string.color_scope_series)),
            )
        } else {
            emptyList()
        },
        selectedScope = effectiveScope,
        onScopeChange = { scope = it },
        current = current,
        defaultColor = default,
        defaultLabel = L10n.str(if (effectiveScope == ColorScope.OCCURRENCE) R.string.color_same_as_series else R.string.color_default_event),
        onPick = { color ->
            onPick(effectiveScope, color)
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}
