package com.kidstimetable.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kidstimetable.app.domain.ScheduleEngine
import com.kidstimetable.app.domain.TimeFormatter
import com.kidstimetable.app.model.ExpandedOccurrence
import com.kidstimetable.app.model.FamilySnapshot
import com.kidstimetable.app.model.TimeDisplayFormat
import com.kidstimetable.app.ui.components.OccurrenceCard
import com.kidstimetable.app.ui.theme.parseHexColor
import java.time.LocalDate
import java.time.YearMonth

// ============================================================================
// 1. 日视图 (00:00 - 23:59 全天 24 小时时间轴 + 日程卡片，支持平板双栏)
// ============================================================================

@Composable
fun DayTimetableView(
    snapshot: FamilySnapshot,
    selectedDate: LocalDate,
    childFilterId: String?,
    timeFormat: TimeDisplayFormat,
    showAll24Hours: Boolean,
    canEdit: Boolean,
    isWideScreen: Boolean,
    onToggleShowAll24Hours: () -> Unit,
    onClickOccurrence: (ExpandedOccurrence) -> Unit,
    onRequestAddAtDate: (LocalDate) -> Unit
) {
    val occurrences = remember(snapshot, selectedDate, childFilterId) {
        ScheduleEngine.expandForDate(snapshot, selectedDate, childFilterId)
    }

    if (isWideScreen) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 左侧：当日概览与按序清单
            Card(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    Text(
                        text = "${TimeFormatter.formatChineseDate(selectedDate)} · 共 ${occurrences.size} 项安排",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    if (occurrences.isEmpty()) {
                        EmptyDayNotice(
                            canEdit = canEdit,
                            onAdd = { onRequestAddAtDate(selectedDate) }
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(occurrences, key = { "${it.taskId}_${it.childId}_${it.date}" }) { occ ->
                                OccurrenceCard(
                                    occurrence = occ,
                                    timeFormat = timeFormat,
                                    onClick = { onClickOccurrence(occ) }
                                )
                            }
                        }
                    }
                }
            }

            // 右侧：完整 00:00 - 23:59 24 小时时间轴
            Card(
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxHeight(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    Text(
                        text = "全天 24 小时时间轴（00:00 - 23:59）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    HourByHourTimelineList(
                        occurrences = occurrences,
                        timeFormat = timeFormat,
                        showEmptyHours = true,
                        onClickOccurrence = onClickOccurrence
                    )
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "当日共 ${occurrences.size} 项安排",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                FilterChip(
                    selected = showAll24Hours,
                    onClick = onToggleShowAll24Hours,
                    label = {
                        Text(
                            text = if (showAll24Hours) "已展开 00:00-23:59 全时段" else "展开 24 小时完整时间轴",
                            fontSize = 12.sp
                        )
                    }
                )
            }
            Spacer(modifier = Modifier.height(6.dp))

            if (occurrences.isEmpty() && !showAll24Hours) {
                EmptyDayNotice(
                    canEdit = canEdit,
                    onAdd = { onRequestAddAtDate(selectedDate) }
                )
            } else {
                HourByHourTimelineList(
                    occurrences = occurrences,
                    timeFormat = timeFormat,
                    showEmptyHours = showAll24Hours,
                    onClickOccurrence = onClickOccurrence
                )
            }
        }
    }
}

@Composable
private fun HourByHourTimelineList(
    occurrences: List<ExpandedOccurrence>,
    timeFormat: TimeDisplayFormat,
    showEmptyHours: Boolean,
    onClickOccurrence: (ExpandedOccurrence) -> Unit
) {
    val groupedByHour = remember(occurrences) {
        occurrences.groupBy { (it.startMinutesOfDay / 60).coerceIn(0, 23) }
    }
    val hoursToDisplay = remember(groupedByHour, showEmptyHours) {
        if (showEmptyHours) (0..23).toList() else groupedByHour.keys.sorted()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(hoursToDisplay, key = { it }) { hour ->
            val itemsInHour = groupedByHour[hour].orEmpty()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (itemsInHour.isEmpty()) 36.dp else 56.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = TimeFormatter.formatHourSlot(hour, timeFormat),
                    modifier = Modifier
                        .width(82.dp)
                        .padding(top = 6.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (itemsInHour.isEmpty()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(top = 14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        )
                    } else {
                        itemsInHour.forEach { occ ->
                            OccurrenceCard(
                                occurrence = occ,
                                timeFormat = timeFormat,
                                onClick = { onClickOccurrence(occ) }
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 2. 周视图 (周一至周日 7 天 × 24 小时网格，支持平板全宽 7 列与手机网格/清单切换)
// ============================================================================

@Composable
fun WeekTimetableView(
    snapshot: FamilySnapshot,
    selectedDate: LocalDate,
    childFilterId: String?,
    timeFormat: TimeDisplayFormat,
    isWideScreen: Boolean,
    useGridOnPhone: Boolean,
    onTogglePhoneLayout: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onClickOccurrence: (ExpandedOccurrence) -> Unit
) {
    val weekDates = remember(selectedDate) { TimeFormatter.weekDates(selectedDate) }
    val weekMap = remember(snapshot, selectedDate, childFilterId) {
        ScheduleEngine.expandForWeek(snapshot, selectedDate, childFilterId)
    }
    val today = LocalDate.now()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = if (isWideScreen) 16.dp else 10.dp, vertical = 8.dp)
    ) {
        if (!isWideScreen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "周一至周日 · 24 小时周程表",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                FilterChip(
                    selected = !useGridOnPhone,
                    onClick = onTogglePhoneLayout,
                    label = {
                        Text(
                            text = if (useGridOnPhone) "切换为按日清单" else "切换为7日24h网格",
                            fontSize = 12.sp
                        )
                    }
                )
            }
        }

        if (isWideScreen || useGridOnPhone) {
            Week24HourGrid(
                weekDates = weekDates,
                weekMap = weekMap,
                selectedDate = selectedDate,
                today = today,
                timeFormat = timeFormat,
                isWideScreen = isWideScreen,
                onSelectDate = onSelectDate,
                onClickOccurrence = onClickOccurrence
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(weekDates, key = { it.toString() }) { date ->
                    val iso = date.toString()
                    val dayList = weekMap[iso].orEmpty()
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectDate(date) },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${TimeFormatter.weekdayChinese(date.dayOfWeek.value)}（${date.monthValue}月${date.dayOfMonth}日）",
                                    fontWeight = FontWeight.Bold,
                                    color = if (date == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (dayList.isEmpty()) "暂无安排" else "${dayList.size} 项安排",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (dayList.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    dayList.forEach { occ ->
                                        OccurrenceCard(
                                            occurrence = occ,
                                            timeFormat = timeFormat,
                                            compact = true,
                                            onClick = { onClickOccurrence(occ) }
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
}

@Composable
private fun Week24HourGrid(
    weekDates: List<LocalDate>,
    weekMap: Map<String, List<ExpandedOccurrence>>,
    selectedDate: LocalDate,
    today: LocalDate,
    timeFormat: TimeDisplayFormat,
    isWideScreen: Boolean,
    onSelectDate: (LocalDate) -> Unit,
    onClickOccurrence: (ExpandedOccurrence) -> Unit
) {
    val hourColumnWidth = 74.dp
    val phoneDayColumnWidth: Dp = 132.dp
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()

    val indexedByDayAndHour = remember(weekMap) {
        weekMap.mapValues { (_, list) ->
            list.groupBy { (it.startMinutesOfDay / 60).coerceIn(0, 23) }
        }
    }

    Card(
        modifier = Modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部星期表头（周一 .. 周日）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            ) {
                Box(
                    modifier = Modifier
                        .width(hourColumnWidth)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("时段", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                if (isWideScreen) {
                    Row(modifier = Modifier.weight(1f)) {
                        weekDates.forEach { date ->
                            WeekDayHeaderCell(
                                date = date,
                                count = weekMap[date.toString()]?.size ?: 0,
                                isToday = date == today,
                                isSelected = date == selectedDate,
                                onClick = { onSelectDate(date) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                } else {
                    Row(modifier = Modifier.horizontalScroll(hScroll)) {
                        weekDates.forEach { date ->
                            WeekDayHeaderCell(
                                date = date,
                                count = weekMap[date.toString()]?.size ?: 0,
                                isToday = date == today,
                                isSelected = date == selectedDate,
                                onClick = { onSelectDate(date) },
                                modifier = Modifier.width(phoneDayColumnWidth)
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            // 00:00 - 23:00 共 24 个小时行
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(vScroll)
            ) {
                (0..23).forEach { hour ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .border(width = 0.5.dp, color = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(hourColumnWidth)
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Text(
                                text = TimeFormatter.formatHourSlot(hour, timeFormat),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }

                        if (isWideScreen) {
                            Row(modifier = Modifier.weight(1f)) {
                                weekDates.forEach { date ->
                                    val cellItems = indexedByDayAndHour[date.toString()]?.get(hour).orEmpty()
                                    WeekGridCell(
                                        items = cellItems,
                                        timeFormat = timeFormat,
                                        onClickOccurrence = onClickOccurrence,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        } else {
                            Row(modifier = Modifier.horizontalScroll(hScroll)) {
                                weekDates.forEach { date ->
                                    val cellItems = indexedByDayAndHour[date.toString()]?.get(hour).orEmpty()
                                    WeekGridCell(
                                        items = cellItems,
                                        timeFormat = timeFormat,
                                        onClickOccurrence = onClickOccurrence,
                                        modifier = Modifier.width(phoneDayColumnWidth)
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
private fun WeekDayHeaderCell(
    date: LocalDate,
    count: Int,
    isToday: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer
        isToday -> Color(0xFFFEF3C7)
        else -> Color.Transparent
    }
    Column(
        modifier = modifier
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = TimeFormatter.weekdayChinese(date.dayOfWeek.value),
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = if (isToday) Color(0xFFB45309) else MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "${date.monthValue}/${date.dayOfMonth} (${count})",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun WeekGridCell(
    items: List<ExpandedOccurrence>,
    timeFormat: TimeDisplayFormat,
    onClickOccurrence: (ExpandedOccurrence) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .heightIn(min = 52.dp)
            .border(0.5.dp, MaterialTheme.colorScheme.surfaceVariant)
            .padding(3.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEach { occ ->
            val cColor = parseHexColor(occ.childColorHex)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onClickOccurrence(occ) },
                shape = RoundedCornerShape(6.dp),
                color = if (occ.isOverridden) Color(0xFFFEF3C7) else cColor.copy(alpha = 0.15f),
                border = BorderStroke(1.dp, if (occ.isOverridden) Color(0xFFF59E0B) else cColor.copy(alpha = 0.6f))
            ) {
                Column(modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp)) {
                    Text(
                        text = "${occ.childNickname} · ${TimeFormatter.formatTime(occ.startTime, timeFormat)}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = cColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = occ.title,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (occ.isOverridden) {
                        Text(
                            text = "单次调课",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFB45309)
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
// 3. 月视图 (周一起始月历网格 + 选中日期日程详情，支持平板双栏与手机上下联动)
// ============================================================================

@Composable
fun MonthTimetableView(
    snapshot: FamilySnapshot,
    selectedDate: LocalDate,
    childFilterId: String?,
    timeFormat: TimeDisplayFormat,
    canEdit: Boolean,
    isWideScreen: Boolean,
    onSelectDate: (LocalDate) -> Unit,
    onClickOccurrence: (ExpandedOccurrence) -> Unit,
    onRequestAddAtDate: (LocalDate) -> Unit
) {
    val yearMonth = remember(selectedDate) { YearMonth.from(selectedDate) }
    val gridDates = remember(yearMonth) { TimeFormatter.monthGridDates(yearMonth) }
    val monthOccurrences = remember(snapshot, yearMonth, childFilterId) {
        ScheduleEngine.expandForMonth(snapshot, yearMonth, childFilterId)
    }
    val selectedDayList = monthOccurrences[selectedDate.toString()].orEmpty()

    if (isWideScreen) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxHeight(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                MonthCalendarGridContent(
                    yearMonth = yearMonth,
                    gridDates = gridDates,
                    monthOccurrences = monthOccurrences,
                    selectedDate = selectedDate,
                    onSelectDate = onSelectDate,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp)
                )
            }

            Card(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                SelectedDayAgendaPane(
                    selectedDate = selectedDate,
                    occurrences = selectedDayList,
                    timeFormat = timeFormat,
                    canEdit = canEdit,
                    onClickOccurrence = onClickOccurrence,
                    onRequestAddAtDate = onRequestAddAtDate,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                )
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    MonthCalendarGridContent(
                        yearMonth = yearMonth,
                        gridDates = gridDates,
                        monthOccurrences = monthOccurrences,
                        selectedDate = selectedDate,
                        onSelectDate = onSelectDate,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp)
                    )
                }
            }
            item {
                Text(
                    text = "${TimeFormatter.formatChineseDate(selectedDate)} · 当日安排 (${selectedDayList.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            if (selectedDayList.isEmpty()) {
                item {
                    EmptyDayNotice(
                        canEdit = canEdit,
                        onAdd = { onRequestAddAtDate(selectedDate) }
                    )
                }
            } else {
                items(selectedDayList, key = { "${it.taskId}_${it.childId}_${it.date}" }) { occ ->
                    OccurrenceCard(
                        occurrence = occ,
                        timeFormat = timeFormat,
                        onClick = { onClickOccurrence(occ) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthCalendarGridContent(
    yearMonth: YearMonth,
    gridDates: List<LocalDate>,
    monthOccurrences: Map<String, List<ExpandedOccurrence>>,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val today = LocalDate.now()
    val weeks = remember(gridDates) { gridDates.chunked(7) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            (1..7).forEach { dow ->
                Text(
                    text = TimeFormatter.weekdayChinese(dow),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        HorizontalDivider()

        weeks.forEach { week ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                week.forEach { date ->
                    val inMonth = date.month == yearMonth.month && date.year == yearMonth.year
                    val isSelected = date == selectedDate
                    val isToday = date == today
                    val list = monthOccurrences[date.toString()].orEmpty()

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(64.dp)
                            .clickable { onSelectDate(date) },
                        shape = RoundedCornerShape(8.dp),
                        color = when {
                            isSelected -> MaterialTheme.colorScheme.primaryContainer
                            isToday -> Color(0xFFFEF3C7)
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (inMonth) 0.35f else 0.12f)
                        },
                        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = date.dayOfMonth.toString(),
                                fontSize = 13.sp,
                                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                color = if (inMonth) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            )

                            if (list.isNotEmpty()) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    list.map { it.childColorHex }.distinct().take(3).forEach { hex ->
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(parseHexColor(hex))
                                        )
                                    }
                                }
                                Text(
                                    text = "${list.size}项",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium
                                )
                            } else {
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedDayAgendaPane(
    selectedDate: LocalDate,
    occurrences: List<ExpandedOccurrence>,
    timeFormat: TimeDisplayFormat,
    canEdit: Boolean,
    onClickOccurrence: (ExpandedOccurrence) -> Unit,
    onRequestAddAtDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = TimeFormatter.formatChineseDate(selectedDate),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (canEdit) {
                OutlinedButton(onClick = { onRequestAddAtDate(selectedDate) }) {
                    Text("+ 添加", fontSize = 12.sp)
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        if (occurrences.isEmpty()) {
            EmptyDayNotice(canEdit = canEdit, onAdd = { onRequestAddAtDate(selectedDate) })
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(occurrences, key = { "${it.taskId}_${it.childId}_${it.date}" }) { occ ->
                    OccurrenceCard(
                        occurrence = occ,
                        timeFormat = timeFormat,
                        onClick = { onClickOccurrence(occ) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyDayNotice(canEdit: Boolean, onAdd: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("当天暂无课程或活动安排", fontWeight = FontWeight.SemiBold)
            Text(
                text = if (canEdit) "家长可点击下方按钮添加单日或每周重复安排" else "好好休息，享受轻松时光！",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (canEdit) {
                Button(onClick = onAdd) {
                    Text("+ 新增当日日程")
                }
            }
        }
    }
}
