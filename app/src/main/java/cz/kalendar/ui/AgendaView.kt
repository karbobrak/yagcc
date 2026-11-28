package cz.kalendar.ui

import cz.kalendar.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.kalendar.data.EventInstance
import java.time.LocalDate
import java.time.YearMonth

private sealed interface AgendaRow {
    val key: String

    data class MonthHeader(val month: YearMonth) : AgendaRow {
        override val key: String get() = "m-$month"
    }

    data class Day(val date: LocalDate, val events: List<EventInstance>) : AgendaRow {
        override val key: String get() = "d-$date"
    }
}

/** Chronologický seznam událostí od vybraného dne. */
@Composable
fun AgendaView(
    startDate: LocalDate,
    events: List<EventInstance>,
    loadedUntil: LocalDate?,
    onEventClick: (EventInstance) -> Unit,
) {
    val end = loadedUntil?.takeIf { !it.isBefore(startDate) } ?: startDate.plusMonths(3)
    val rows = remember(events, startDate, end) {
        val result = ArrayList<AgendaRow>()
        var lastMonth: YearMonth? = null
        groupEventsByDate(events, startDate, end).toSortedMap().forEach { (date, list) ->
            val month = YearMonth.from(date)
            if (month != lastMonth) {
                result += AgendaRow.MonthHeader(month)
                lastMonth = month
            }
            result += AgendaRow.Day(date, list)
        }
        result
    }
    val listState = rememberLazyListState()
    LaunchedEffect(startDate) { listState.scrollToItem(0) }

    if (rows.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = L10n.str(R.string.agenda_empty, Formats.mediumDate(startDate), Formats.mediumDate(end)),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val today = LocalDate.now()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
    ) {
        rows.forEach { row ->
            item(key = row.key) {
                when (row) {
                    is AgendaRow.MonthHeader -> Text(
                        text = Formats.monthYear(row.month),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp),
                    )
                    is AgendaRow.Day -> AgendaDay(
                        date = row.date,
                        isToday = row.date == today,
                        events = row.events,
                        onEventClick = onEventClick,
                    )
                }
            }
        }
        item(key = "footer") {
            Text(
                text = L10n.str(R.string.agenda_shown_until, Formats.mediumDate(end)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            )
        }
    }
}

@Composable
private fun AgendaDay(
    date: LocalDate,
    isToday: Boolean,
    events: List<EventInstance>,
    onEventClick: (EventInstance) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Column(
            modifier = Modifier.width(56.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = Formats.weekdayShort(date).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            events.forEach { event ->
                AgendaEventCard(event = event, date = date, onClick = { onEventClick(event) })
            }
        }
    }
}

@Composable
private fun AgendaEventCard(event: EventInstance, date: LocalDate, onClick: () -> Unit) {
    val color = event.color.toComposeColor()
    val textColor = color.onColor()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(color)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = event.displayTitle,
            color = textColor,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = timeLabelForDate(event, date),
            color = textColor.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodySmall,
        )
        if (!event.location.isNullOrBlank()) {
            Text(
                text = event.location,
                color = textColor.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
