package cz.kalendar.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.kalendar.data.EventInstance
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max

private val HourHeight = 56.dp
private val HourLabelWidth = 48.dp
private const val MIN_EVENT_MINUTES = 20
private const val MAX_ALL_DAY_ROWS = 3
private val NowLineColor = Color(0xFFEA4335)

/** Týdenní (days = 7) nebo denní (days = 1) pohled s časovou osou 0:00–24:00. */
@Composable
fun TimelinePager(
    selectedDate: LocalDate,
    events: List<EventInstance>,
    days: Int,
    onPageSettled: (LocalDate, Int) -> Unit,
    onEventClick: (EventInstance) -> Unit,
    onSlotClick: (LocalDate, Int) -> Unit,
    onDayClick: (LocalDate) -> Unit,
) {
    val firstDay = remember { firstDayOfWeek() }
    val base = remember(days) {
        val today = LocalDate.now()
        if (days == 7) today.weekStart(firstDay) else today
    }
    val pageStartOf = { date: LocalDate -> if (days == 7) date.weekStart(firstDay) else date }
    val targetPage = PAGER_CENTER + (ChronoUnit.DAYS.between(base, pageStartOf(selectedDate)) / days).toInt()
    val pagerState = rememberPagerState(initialPage = targetPage) { PAGER_PAGE_COUNT }
    val currentOnSettled by rememberUpdatedState(onPageSettled)

    LaunchedEffect(targetPage) {
        if (pagerState.currentPage != targetPage) {
            if (abs(pagerState.currentPage - targetPage) > 2) {
                pagerState.scrollToPage(targetPage)
            } else {
                pagerState.animateScrollToPage(targetPage)
            }
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            currentOnSettled(base.plusDays((page - PAGER_CENTER).toLong() * days), days)
        }
    }

    // Svislá pozice je společná pro všechny stránky – při swipu zůstává stejná hodina.
    val density = LocalDensity.current
    var sharedScroll by remember {
        mutableIntStateOf(with(density) { (HourHeight * (LocalTime.now().hour - 1).coerceAtLeast(0)).roundToPx() })
    }

    HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = 1,
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        val start = base.plusDays((page - PAGER_CENTER).toLong() * days)
        val dates = remember(start, days) { (0 until days).map { start.plusDays(it.toLong()) } }
        val scrollState = rememberScrollState(sharedScroll)

        LaunchedEffect(scrollState, page) {
            snapshotFlow { scrollState.value }.collect { value ->
                if (pagerState.currentPage == page) sharedScroll = value
            }
        }
        LaunchedEffect(scrollState, page) {
            snapshotFlow { sharedScroll }.collect { value ->
                if (pagerState.currentPage != page && scrollState.value != value) scrollState.scrollTo(value)
            }
        }

        TimelinePage(
            dates = dates,
            events = events,
            scrollState = scrollState,
            onEventClick = onEventClick,
            onSlotClick = onSlotClick,
            onDayClick = onDayClick,
        )
    }
}

@Composable
private fun TimelinePage(
    dates: List<LocalDate>,
    events: List<EventInstance>,
    scrollState: ScrollState,
    onEventClick: (EventInstance) -> Unit,
    onSlotClick: (LocalDate, Int) -> Unit,
    onDayClick: (LocalDate) -> Unit,
) {
    val byDate = remember(events, dates) { groupEventsByDate(events, dates.first(), dates.last()) }
    val allDayByDate = dates.map { date -> byDate[date].orEmpty().filter { it.spansDays } }
    val today = LocalDate.now()
    val single = dates.size == 1

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        ) {
            Spacer(Modifier.width(HourLabelWidth))
            dates.forEach { date ->
                DayHeader(
                    date = date,
                    isToday = date == today,
                    large = single,
                    onClick = { onDayClick(date) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (allDayByDate.any { it.isNotEmpty() }) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
            ) {
                Spacer(Modifier.width(HourLabelWidth))
                allDayByDate.forEach { list ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 1.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val shown = if (list.size <= MAX_ALL_DAY_ROWS) list else list.take(MAX_ALL_DAY_ROWS - 1)
                        shown.forEach { event -> AllDayChip(event = event, onClick = { onEventClick(event) }) }
                        if (list.size > shown.size) {
                            Text(
                                text = "+${list.size - shown.size}",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 2.dp),
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider()

        Row(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState),
        ) {
            HourLabels()
            dates.forEach { date ->
                DayColumn(
                    date = date,
                    events = byDate[date].orEmpty().filterNot { it.spansDays },
                    isToday = date == today,
                    onEventClick = onEventClick,
                    onSlotClick = onSlotClick,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DayHeader(
    date: LocalDate,
    isToday: Boolean,
    large: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = Formats.weekdayShort(date).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
            modifier = Modifier
                .size(if (large) 40.dp else 30.dp)
                .clip(CircleShape)
                .background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun AllDayChip(event: EventInstance, onClick: () -> Unit) {
    val color = event.color.toComposeColor()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(color)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = event.displayTitle,
            color = color.onColor(),
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HourLabels() {
    Box(
        Modifier
            .width(HourLabelWidth)
            .height(HourHeight * 24),
    ) {
        for (hour in 1 until 24) {
            Text(
                text = Formats.hourLabel(hour),
                maxLines = 1,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .offset(y = HourHeight * hour - 7.dp)
                    .fillMaxWidth()
                    .padding(end = 6.dp),
            )
        }
    }
}

@Composable
private fun DayColumn(
    date: LocalDate,
    events: List<EventInstance>,
    isToday: Boolean,
    onEventClick: (EventInstance) -> Unit,
    onSlotClick: (LocalDate, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    val hourPx = with(LocalDensity.current) { HourHeight.toPx() }
    val positioned = remember(events, date) { layoutDayEvents(date, events) }
    val currentOnSlotClick by rememberUpdatedState(onSlotClick)

    BoxWithConstraints(
        modifier = modifier
            .height(HourHeight * 24)
            .drawBehind {
                for (h in 0..24) {
                    drawLine(lineColor, Offset(0f, h * hourPx), Offset(size.width, h * hourPx), 1f)
                }
                drawLine(lineColor, Offset(0f, 0f), Offset(0f, size.height), 1f)
            }
            .pointerInput(date, hourPx) {
                detectTapGestures { offset ->
                    currentOnSlotClick(date, (offset.y / hourPx).toInt().coerceIn(0, 23))
                }
            },
    ) {
        val usableWidth = maxWidth - 2.dp
        positioned.forEach { item ->
            val columnWidth = usableWidth / item.columns
            val top = HourHeight * (item.startMin / 60f)
            val height = HourHeight * ((item.endMin - item.startMin) / 60f)
            TimedEventBlock(
                event = item.event,
                onClick = { onEventClick(item.event) },
                modifier = Modifier
                    .offset(x = 1.dp + columnWidth * item.column, y = top)
                    .width(columnWidth - 1.dp)
                    .height(height - 1.dp),
            )
        }
        if (isToday) CurrentTimeLine()
    }
}

@Composable
private fun TimedEventBlock(event: EventInstance, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val color = event.color.toComposeColor()
    val textColor = color.onColor()
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Text(
            text = event.displayTitle,
            color = textColor,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${Formats.time(event.startDateTime)} – ${Formats.time(event.endDateTime)}",
            color = textColor.copy(alpha = 0.85f),
            fontSize = 10.sp,
            lineHeight = 12.sp,
            maxLines = 1,
        )
        if (!event.location.isNullOrBlank()) {
            Text(
                text = event.location,
                color = textColor.copy(alpha = 0.85f),
                fontSize = 10.sp,
                lineHeight = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Červená linka aktuálního času, aktualizovaná každých 30 s. */
@Composable
private fun CurrentTimeLine() {
    val now by produceState(LocalTime.now()) {
        while (true) {
            delay(30_000)
            value = LocalTime.now()
        }
    }
    val y = HourHeight * ((now.hour * 60 + now.minute) / 60f)
    Box(
        Modifier
            .offset(y = y - 1.dp)
            .fillMaxWidth()
            .height(2.dp)
            .background(NowLineColor),
    )
    Box(
        Modifier
            .offset(x = (-4).dp, y = y - 5.dp)
            .size(10.dp)
            .clip(CircleShape)
            .background(NowLineColor),
    )
}

internal data class PositionedEvent(
    val event: EventInstance,
    val startMin: Int,
    val endMin: Int,
    val column: Int,
    val columns: Int,
)

/** Rozmístění překrývajících se událostí dne do sloupců (jako v Google Kalendáři). */
internal fun layoutDayEvents(date: LocalDate, events: List<EventInstance>): List<PositionedEvent> {
    data class Item(val event: EventInstance, val start: Int, val end: Int)

    val dayStart = date.atStartOfDay()
    val items = events.map { event ->
        val start = Duration.between(dayStart, event.startDateTime).toMinutes().coerceIn(0, 1440).toInt()
        var end = Duration.between(dayStart, event.endDateTime).toMinutes().coerceIn(0, 1440).toInt()
        var adjustedStart = start
        if (end - start < MIN_EVENT_MINUTES) {
            end = (start + MIN_EVENT_MINUTES).coerceAtMost(1440)
            adjustedStart = end - MIN_EVENT_MINUTES
        }
        Item(event, adjustedStart, end)
    }.sortedWith(compareBy<Item>({ it.start }, { -it.end }))

    val result = ArrayList<PositionedEvent>(items.size)
    val cluster = ArrayList<Pair<Item, Int>>()
    val columnEnds = ArrayList<Int>()
    var clusterEnd = -1

    fun flush() {
        val count = columnEnds.size
        cluster.forEach { (item, column) ->
            result += PositionedEvent(item.event, item.start, item.end, column, count)
        }
        cluster.clear()
        columnEnds.clear()
    }

    for (item in items) {
        if (cluster.isNotEmpty() && item.start >= clusterEnd) {
            flush()
            clusterEnd = -1
        }
        var column = columnEnds.indexOfFirst { it <= item.start }
        if (column == -1) {
            columnEnds += item.end
            column = columnEnds.lastIndex
        } else {
            columnEnds[column] = item.end
        }
        cluster += item to column
        clusterEnd = max(clusterEnd, item.end)
    }
    flush()
    return result
}
