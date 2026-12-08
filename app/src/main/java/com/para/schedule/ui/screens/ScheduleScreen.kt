package com.para.schedule.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ViewDay
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.para.schedule.data.preferences.UserPreferences
import com.para.schedule.domain.logic.DateTimeParser
import com.para.schedule.domain.logic.ScheduleStatusCalculator
import com.para.schedule.domain.model.DayBannerSummary
import com.para.schedule.domain.model.LessonItem
import com.para.schedule.domain.model.LessonStatus
import com.para.schedule.domain.model.ScheduleWeekModel
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun ScheduleScreen(
    prefs: UserPreferences,
    activeWeek: ScheduleWeekModel?,
    nowDate: LocalDate,
    nowTime: LocalTime,
    initialWeekMode: Boolean = false,
    onOpenSettings: () -> Unit,
    onQuickImport: () -> Unit,
    onOpenExport: (Long) -> Unit,
    onResetToCurrentWeek: () -> Unit
) {
    var isWeekView by remember(initialWeekMode) { mutableStateOf(initialWeekMode) }
    val weekStartMonday = remember(activeWeek, nowDate) {
        val anchor = activeWeek?.startDate ?: nowDate
        anchor.minusDays((anchor.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong())
    }
    val sevenDays = remember(weekStartMonday) {
        (0L..6L).map { weekStartMonday.plusDays(it) }
    }

    val initialPage = remember(sevenDays, nowDate) {
        sevenDays.indexOfFirst { it == nowDate }.takeIf { it >= 0 } ?: 0
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { 7 })
    val scope = rememberCoroutineScope()

    LaunchedEffect(activeWeek?.id) {
        val targetIdx = sevenDays.indexOfFirst { it == nowDate }.takeIf { it >= 0 } ?: 0
        pagerState.scrollToPage(targetIdx)
    }

    val selectedDate = sevenDays.getOrElse(pagerState.currentPage) { nowDate }
    val summary = remember(activeWeek, selectedDate, nowDate, nowTime) {
        ScheduleStatusCalculator.computeDaySummary(activeWeek, selectedDate, nowDate, nowTime)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Para",
                                    style = MaterialTheme.typography.headlineSmall
                                )
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = prefs.selectedGroup,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            if (activeWeek != null) {
                                Text(
                                    text = "${activeWeek.weekNumber}-я неделя • ${DateTimeParser.formatDateRange(activeWeek.startDate, activeWeek.endDate)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.clickable { onResetToCurrentWeek() }
                                )
                            } else {
                                Text(
                                    text = "Расписание не загружено",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (activeWeek != null) {
                            FilledTonalIconButton(onClick = { onOpenExport(activeWeek.id) }) {
                                Icon(Icons.Rounded.FileDownload, contentDescription = "Экспорт PNG")
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Настройки")
                        }
                    }

                    // Mode toggle: Day vs Week
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = !isWeekView,
                            onClick = { isWeekView = false },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            icon = { Icon(Icons.Rounded.ViewDay, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        ) {
                            Text("На день")
                        }
                        SegmentedButton(
                            selected = isWeekView,
                            onClick = { isWeekView = true },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            icon = { Icon(Icons.Rounded.ViewWeek, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        ) {
                            Text("На неделю")
                        }
                    }

                    // 7-day strip (Пн..Вс) when in Day mode
                    if (!isWeekView) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            sevenDays.forEachIndexed { idx, day ->
                                val isSelected = pagerState.currentPage == idx
                                val isToday = day == nowDate
                                val hasLessons = activeWeek?.lessons?.any { it.date == day } == true

                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            scope.launch { pagerState.animateScrollToPage(idx) }
                                        },
                                    shape = RoundedCornerShape(14.dp),
                                    color = when {
                                        isSelected -> MaterialTheme.colorScheme.primary
                                        isToday -> MaterialTheme.colorScheme.primaryContainer
                                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = DateTimeParser.shortDayName(day.dayOfWeek),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = day.dayOfMonth.toString(),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                            else if (isToday) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        !hasLessons -> Color.Transparent
                                                        isSelected -> MaterialTheme.colorScheme.onPrimary
                                                        else -> MaterialTheme.colorScheme.primary
                                                    }
                                                )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnimatedContent(targetState = isWeekView, label = "mode_switch") { weekMode ->
                if (weekMode) {
                    WeekOverviewList(
                        activeWeek = activeWeek,
                        sevenDays = sevenDays,
                        nowDate = nowDate,
                        nowTime = nowTime,
                        showCompleted = prefs.showCompletedLessons,
                        onSelectDay = { idx ->
                            isWeekView = false
                            scope.launch { pagerState.scrollToPage(idx) }
                        },
                        onQuickImport = onQuickImport
                    )
                } else {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize()
                    ) { pageIdx ->
                        val pageDate = sevenDays[pageIdx]
                        val dayLessons = remember(activeWeek, pageDate, nowDate, nowTime, prefs.showCompletedLessons) {
                            val raw = activeWeek?.lessons?.filter { it.date == pageDate }.orEmpty()
                            val enriched = ScheduleStatusCalculator.enrichLessonsWithStatus(raw, nowDate, nowTime)
                            if (prefs.showCompletedLessons) enriched
                            else enriched.filter { it.status != LessonStatus.COMPLETED }
                        }

                        DayLessonsPage(
                            date = pageDate,
                            nowDate = nowDate,
                            summary = summary,
                            hasWeekLoaded = activeWeek != null,
                            lessons = dayLessons,
                            onQuickImport = onQuickImport
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onQuickImport,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Импорт расписания")
        }
    }
}

@Composable
private fun DayLessonsPage(
    date: LocalDate,
    nowDate: LocalDate,
    summary: DayBannerSummary,
    hasWeekLoaded: Boolean,
    lessons: List<LessonItem>,
    onQuickImport: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            LiveStatusBanner(
                selectedDate = date,
                nowDate = nowDate,
                summary = summary
            )
        }

        if (!hasWeekLoaded) {
            item {
                EmptyStateCard(
                    title = "Расписание на неделю не загружено",
                    subtitle = "Нажмите «Импортировать фото», чтобы загрузить таблицу расписания из галереи.",
                    actionLabel = "Загрузить расписание",
                    onAction = onQuickImport
                )
            }
        } else if (lessons.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "${DateTimeParser.formatDayWithDateRussian(date)} — занятий нет",
                    subtitle = "В подтверждённом расписании на этот день пары отсутствуют (выходной или свободный день).",
                    actionLabel = null,
                    onAction = {}
                )
            }
        } else {
            items(lessons, key = { "${it.date}_${it.pairNumber}_${it.startTime}" }) { lesson ->
                LessonCard(lesson = lesson)
            }
        }
    }
}

@Composable
private fun LiveStatusBanner(
    selectedDate: LocalDate,
    nowDate: LocalDate,
    summary: DayBannerSummary
) {
    val isViewingToday = selectedDate == nowDate
    if (!summary.hasScheduleForWeek) return

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = DateTimeParser.formatDayWithDateRussian(selectedDate),
                style = MaterialTheme.typography.titleMedium
            )
            if (isViewingToday) {
                when {
                    summary.currentLesson != null -> {
                        Text(
                            text = "Сейчас идёт: ${summary.currentLesson.displaySubject} (осталось ${summary.minutesRemaining ?: 0} мин)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        summary.nextLesson?.let { nxt ->
                            Text(
                                text = "Следующая: ${nxt.displaySubject} в ${DateTimeParser.formatTime(nxt.startTime)} (через ${summary.minutesUntilNext ?: 0} мин)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    summary.nextLesson != null -> {
                        Text(
                            text = "Следующая пара: ${summary.nextLesson.displaySubject} в ${DateTimeParser.formatTime(summary.nextLesson.startTime)} (через ${summary.minutesUntilNext ?: 0} мин)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    summary.allFinishedForToday -> {
                        Text(
                            text = "На сегодня пары закончились",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        Text(
                            text = "На сегодня занятий нет",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LessonCard(lesson: LessonItem) {
    val isOngoing = lesson.status == LessonStatus.ONGOING
    val isCompleted = lesson.status == LessonStatus.COMPLETED

    val dotColor = remember(lesson.cellColorHex) {
        lesson.cellColorHex?.let {
            runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull()
        }
    } ?: MaterialTheme.colorScheme.primary

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isCompleted) 0.56f else 1f),
        shape = RoundedCornerShape(18.dp),
        border = if (isOngoing) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (isOngoing) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isCompleted) 0.dp else 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = dotColor.copy(alpha = 0.16f),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = lesson.pairNumber.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            color = dotColor
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = lesson.displaySubject,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = DateTimeParser.formatTimeRange(lesson.startTime, lesson.endTime),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!lesson.room.isNullOrBlank()) {
                            Text(
                                text = "• ${lesson.room}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                StatusLabel(status = lesson.status)
            }

            if (isOngoing) {
                LinearProgressIndicator(
                    progress = { lesson.progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }
        }
    }
}

@Composable
private fun StatusLabel(status: LessonStatus) {
    val (text, color) = when (status) {
        LessonStatus.ONGOING -> "Сейчас идёт" to MaterialTheme.colorScheme.primary
        LessonStatus.UPCOMING -> "Предстоит" to MaterialTheme.colorScheme.onSurfaceVariant
        LessonStatus.COMPLETED -> "Завершена" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (status == LessonStatus.COMPLETED) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = color
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = if (status == LessonStatus.ONGOING) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun WeekOverviewList(
    activeWeek: ScheduleWeekModel?,
    sevenDays: List<LocalDate>,
    nowDate: LocalDate,
    nowTime: LocalTime,
    showCompleted: Boolean,
    onSelectDay: (Int) -> Unit,
    onQuickImport: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (activeWeek == null) {
            item {
                EmptyStateCard(
                    title = "Расписание на неделю не загружено",
                    subtitle = "Загрузите фотографию таблицы, чтобы увидеть все учебные дни недели.",
                    actionLabel = "Загрузить расписание",
                    onAction = onQuickImport
                )
            }
        } else {
            items(sevenDays.size) { idx ->
                val date = sevenDays[idx]
                val dayLessons = ScheduleStatusCalculator.enrichLessonsWithStatus(
                    activeWeek.lessons.filter { it.date == date },
                    nowDate,
                    nowTime
                ).let { if (showCompleted) it else it.filter { l -> l.status != LessonStatus.COMPLETED } }
                val isToday = date == nowDate

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onSelectDay(idx) },
                    shape = RoundedCornerShape(18.dp),
                    border = if (isToday) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = DateTimeParser.formatDayWithDateRussian(date),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        if (dayLessons.isEmpty()) {
                            Text(
                                text = "Занятий нет",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            dayLessons.forEach { lesson ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (lesson.status == LessonStatus.COMPLETED) 0.55f else 1f),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = DateTimeParser.formatTimeRange(lesson.startTime, lesson.endTime),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.width(86.dp)
                                    )
                                    Text(
                                        text = lesson.displaySubject,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (lesson.status == LessonStatus.ONGOING) FontWeight.Bold else FontWeight.Medium,
                                        color = if (lesson.status == LessonStatus.ONGOING) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStateCard(
    title: String,
    subtitle: String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CalendarToday,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (actionLabel != null) {
                Button(onClick = onAction, shape = RoundedCornerShape(14.dp)) {
                    Text(actionLabel)
                }
            }
        }
    }
}
