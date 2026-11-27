package cz.kalendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kalendar.data.EventInstance
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

private val MonthLineHeight = 17.dp
private val MonthHeaderHeight = 26.dp

@Composable
fun MonthView(
    selectedDate: LocalDate,
    events: List<EventInstance>,
    onMonthSettled: (YearMonth) -> Unit,
    onDayClick: (LocalDate) -> Unit,
    onEventClick: (EventInstance) -> Unit,
) {
    val baseMonth = remember { YearMonth.now() }
    val firstDay = remember { firstDayOfWeek() }
    val targetPage = PAGER_CENTER + ChronoUnit.MONTHS.between(baseMonth, YearMonth.from(selectedDate)).toInt()
    val pagerState = rememberPagerState(initialPage = targetPage) { PAGER_PAGE_COUNT }
    val currentOnSettled by rememberUpdatedState(onMonthSettled)

    // Externí změna data (tlačítko Dnes) → posun pageru.
    LaunchedEffect(targetPage) {
        if (pagerState.currentPage != targetPage) {
            if (abs(pagerState.currentPage - targetPage) > 2) {
                pagerState.scrollToPage(targetPage)
            } else {
                pagerState.animateScrollToPage(targetPage)
            }
        }
    }
    // Swipe uživatele → změna vybraného měsíce ve ViewModelu.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            currentOnSettled(baseMonth.plusMonths((page - PAGER_CENTER).toLong()))
        }
    }

    Column(Modifier.fillMaxSize()) {
        WeekdayHeader(firstDay)
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) { page ->
            val month = baseMonth.plusMonths((page - PAGER_CENTER).toLong())
            MonthGrid(
                month = month,
                events = events,
                firstDay = firstDay,
                onDayClick = onDayClick,
                onEventClick = onEventClick,
            )
        }
    }
}

@Composable
private fun WeekdayHeader(firstDay: DayOfWeek) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        for (i in 0 until 7) {
            Text(
                text = Formats.weekdayShort(firstDay.plus(i.toLong())).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    events: List<EventInstance>,
    firstDay: DayOfWeek,
    onDayClick: (LocalDate) -> Unit,
    onEventClick: (EventInstance) -> Unit,
) {
    val gridStart = month.atDay(1).weekStart(firstDay)
    val weeks = (ChronoUnit.DAYS.between(gridStart, month.atEndOfMonth()) / 7 + 1).toInt()
    val gridEnd = gridStart.plusDays(weeks * 7L - 1)
    val byDate = remember(events, gridStart, gridEnd) { groupEventsByDate(events, gridStart, gridEnd) }
    val today = LocalDate.now()

    Column(Modifier.fillMaxSize()) {
        for (week in 0 until weeks) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                for (day in 0 until 7) {
                    val date = gridStart.plusDays(week * 7L + day)
                    DayCell(
                        date = date,
                        inMonth = YearMonth.from(date) == month,
                        isToday = date == today,
                        events = byDate[date].orEmpty(),
                        onClick = { onDayClick(date) },
                        onEventClick = onEventClick,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    inMonth: Boolean,
    isToday: Boolean,
    events: List<EventInstance>,
    onClick: () -> Unit,
    onEventClick: (EventInstance) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    BoxWithConstraints(
        modifier = modifier
            .drawBehind {
                drawLine(lineColor, Offset(0f, 0f), Offset(size.width, 0f), 1f)
                drawLine(lineColor, Offset(size.width, 0f), Offset(size.width, size.height), 1f)
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 1.dp),
    ) {
        val capacity = ((maxHeight - MonthHeaderHeight) / MonthLineHeight).toInt().coerceAtLeast(0)
        val visible = if (events.size <= capacity) events else events.take((capacity - 1).coerceAtLeast(0))
        val hiddenCount = events.size - visible.size

        Column(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MonthHeaderHeight),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = date.dayOfMonth.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            isToday -> MaterialTheme.colorScheme.onPrimary
                            inMonth -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        },
                    )
                }
            }
            visible.forEach { event ->
                MonthEventChip(event = event, height = MonthLineHeight - 2.dp, onClick = { onEventClick(event) })
                Spacer(Modifier.height(2.dp))
            }
            if (hiddenCount > 0) {
                Text(
                    text = "+$hiddenCount",
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun MonthEventChip(event: EventInstance, height: Dp, onClick: () -> Unit) {
    val color = event.color.toComposeColor()
    if (event.spansDays) {
        // Celodenní / vícedenní: barevný proužek.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
                .clickable(onClick = onClick)
                .padding(horizontal = 3.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = event.displayTitle,
                color = color.onColor(),
                fontSize = 10.sp,
                lineHeight = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
    } else {
        // Časová událost: tečka + název.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(3.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ColorDot(color = color, size = 6.dp)
            Spacer(Modifier.width(2.dp))
            Text(
                text = event.displayTitle,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
    }
}
