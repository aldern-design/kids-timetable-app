package com.kidstimetable.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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
// 1. 日视图（默认仅显示有安排的活跃时段，可在 ⋮ 中展开全部 24 小时）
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
    onClickOccurrence: (ExpandedOccurrence) -> Unit,
    onRequestAddAtDate: (LocalDate) -> Unit,
    onMoveOccurrenceAfter: (moved: ExpandedOccurrence, previous: ExpandedOccurrence) -> Unit = { _, _ -> }
) {
    val occurrences = remember(snapshot, selectedDate, childFilterId) {
        ScheduleEngine.expandForDate(snapshot, selectedDate, childFilterId)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = if (isWideScreen) 24.dp else 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 820.dp)
                .fillMaxSize()
        ) {
            if (occurrences.isEmpty() && !showAll24Hours) {
                EmptyDayNotice(
                    canEdit = canEdit,
                    onAdd = { onRequestAddAtDate(selectedDate) }
                )
            } else {
                if (canEdit && occurrences.size >= 2) {
                    Text(
                        text = "提示：按住卡片右侧 ≡ 上下拖动，松手可衔接在上方任务结束后开始",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                    )
                }
                HourByHourTimelineList(
                    occurrences = occurrences,
                    timeFormat = timeFormat,
                    showEmptyHours = showAll24Hours,
                    canDrag = canEdit && occurrences.size >= 2,
                    onClickOccurrence = onClickOccurrence,
                    onMoveOccurrenceAfter = onMoveOccurrenceAfter
                )
            }
        }
    }
}

private fun occurrenceRowKey(occ: ExpandedOccurrence): String =
    "${occ.taskId}|${occ.childId}|${occ.date}"

@Composable
private fun HourByHourTimelineList(
    occurrences: List<ExpandedOccurrence>,
    timeFormat: TimeDisplayFormat,
    showEmptyHours: Boolean,
    canDrag: Boolean,
    onClickOccurrence: (ExpandedOccurrence) -> Unit,
    onMoveOccurrenceAfter: (moved: ExpandedOccurrence, previous: ExpandedOccurrence) -> Unit
) {
    val groupedByHour = remember(occurrences) {
        occurrences.groupBy { (it.startMinutesOfDay / 60).coerceIn(0, 23) }
    }
    val hoursToDisplay = remember(groupedByHour, showEmptyHours) {
        if (showEmptyHours) (0..23).toList() else groupedByHour.keys.sorted()
    }

    val cardBoundsInRoot = remember(occurrences) { mutableStateMapOf<String, Pair<Float, Float>>() }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var targetPreviousKey by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(hoursToDisplay, key = { it }) { hour ->
            val itemsInHour = groupedByHour[hour].orEmpty()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (itemsInHour.isEmpty()) 32.dp else 48.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = TimeFormatter.formatHourSlot(hour, timeFormat),
                    modifier = Modifier
                        .width(74.dp)
                        .padding(top = 6.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (itemsInHour.isEmpty()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(top = 14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        )
                    } else {
                        itemsInHour.forEach { occ ->
                            val rowKey = occurrenceRowKey(occ)
                            var handleTopRootY by remember(rowKey) { mutableFloatStateOf(0f) }
                            val dragMod = if (canDrag) {
                                Modifier
                                    .onGloballyPositioned { coords ->
                                        handleTopRootY = coords.positionInRoot().y
                                    }
                                    .pointerInput(rowKey, occurrences) {
                                        var fingerRootY = 0f
                                        var accumDy = 0f
                                        detectDragGestures(
                                            onDragStart = { startOffset ->
                                                fingerRootY = handleTopRootY + startOffset.y
                                                accumDy = 0f
                                                draggingKey = rowKey
                                                targetPreviousKey = null
                                            },
                                            onDragCancel = {
                                                draggingKey = null
                                                targetPreviousKey = null
                                            },
                                            onDragEnd = {
                                                val moved = occurrences.firstOrNull { occurrenceRowKey(it) == draggingKey }
                                                val prev = occurrences.firstOrNull { occurrenceRowKey(it) == targetPreviousKey }
                                                draggingKey = null
                                                targetPreviousKey = null
                                                if (moved != null && prev != null &&
                                                    occurrenceRowKey(moved) != occurrenceRowKey(prev)
                                                ) {
                                                    onMoveOccurrenceAfter(moved, prev)
                                                }
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                accumDy += dragAmount.y
                                                fingerRootY += dragAmount.y
                                                if (kotlin.math.abs(accumDy) >= 14f) {
                                                    val candidate = occurrences
                                                        .filter { occurrenceRowKey(it) != rowKey }
                                                        .mapNotNull { other ->
                                                            val b = cardBoundsInRoot[occurrenceRowKey(other)]
                                                                ?: return@mapNotNull null
                                                            other to ((b.first + b.second) * 0.5f)
                                                        }
                                                        .filter { (_, midY) -> midY <= fingerRootY }
                                                        .maxByOrNull { (_, midY) -> midY }
                                                        ?.first
                                                    targetPreviousKey = candidate?.let { occurrenceRowKey(it) }
                                                }
                                            }
                                        )
                                    }
                            } else {
                                null
                            }

                            OccurrenceCard(
                                occurrence = occ,
                                timeFormat = timeFormat,
                                onClick = { onClickOccurrence(occ) },
                                isDragging = draggingKey == rowKey,
                                dragHandleModifier = dragMod,
                                modifier = Modifier.onGloballyPositioned { coords ->
                                    val top = coords.positionInRoot().y
                                    cardBoundsInRoot[rowKey] = top to (top + coords.size.height)
                                }
                            )

                            if (draggingKey != null && targetPreviousKey == rowKey) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "↳ 松手衔接在「${occ.title}」结束（${TimeFormatter.formatTime(occ.endTime, timeFormat)}）之后开始",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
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

// ============================================================================
// 2. 周视图（手机默认：7日选择器 + 当日清单；平板或切换网格：周一至周日 7 列网格）
// ============================================================================

@Composable
fun WeekTimetableView(
    snapshot: FamilySnapshot,
    selectedDate: LocalDate,
    childFilterId: String?,
    timeFormat: TimeDisplayFormat,
    showAll24Hours: Boolean,
    canEdit: Boolean,
    isWideScreen: Boolean,
    useGridOnPhone: Boolean,
    onSelectDate: (LocalDate) -> Unit,
    onClickOccurrence: (ExpandedOccurrence) -> Unit,
    onRequestAddAtDate: (LocalDate) -> Unit
) {
    val weekDates = remember(selectedDate) { TimeFormatter.weekDates(selectedDate) }
    val weekMap = remember(snapshot, selectedDate, childFilterId) {
        ScheduleEngine.expandForWeek(snapshot, selectedDate, childFilterId)
    }
    val today = LocalDate.now()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = if (isWideScreen) 16.dp else 12.dp, vertical = 6.dp)
    ) {
        if (isWideScreen || useGridOnPhone) {
            Week24HourGrid(
                weekDates = weekDates,
                weekMap = weekMap,
                selectedDate = selectedDate,
                today = today,
                timeFormat = timeFormat,
                showAll24Hours = showAll24Hours,
                canEdit = canEdit,
                isWideScreen = isWideScreen,
                onSelectDate = onSelectDate,
                onClickOccurrence = onClickOccurrence,
                onRequestAddAtDate = onRequestAddAtDate
            )
        } else {
            // 手机紧凑模式：顶部一至日 7 天选择条 + 选中当日清单
            WeekDayStripSelector(
                weekDates = weekDates,
                weekMap = weekMap,
                selectedDate = selectedDate,
                today = today,
                onSelectDate = onSelectDate
            )
            Spacer(modifier = Modifier.height(10.dp))

            val dayList = weekMap[selectedDate.toString()].orEmpty()
            if (dayList.isEmpty()) {
                EmptyDayNotice(
                    canEdit = canEdit,
                    onAdd = { onRequestAddAtDate(selectedDate) }
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(dayList, key = { "${it.taskId}_${it.childId}_${it.date}" }) { occ ->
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

@Composable
private fun WeekDayStripSelector(
    weekDates: List<LocalDate>,
    weekMap: Map<String, List<ExpandedOccurrence>>,
    selectedDate: LocalDate,
    today: LocalDate,
    onSelectDate: (LocalDate) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            weekDates.forEach { date ->
                val isSelected = date == selectedDate
                val isToday = date == today
                val items = weekMap[date.toString()].orEmpty()

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectDate(date) },
                    shape = RoundedCornerShape(10.dp),
                    color = when {
                        isSelected -> MaterialTheme.colorScheme.primary
                        isToday -> Color(0xFFFEF3C7)
                        else -> Color.Transparent
                    }
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = TimeFormatter.shortWeekdayChinese(date.dayOfWeek.value),
                            fontSize = 11.sp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            text = date.dayOfMonth.toString(),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.height(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            items.map { it.childColorHex }.distinct().take(3).forEach { hex ->
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSelected) Color.White else parseHexColor(hex)
                                        )
                                )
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
    showAll24Hours: Boolean,
    canEdit: Boolean,
    isWideScreen: Boolean,
    onSelectDate: (LocalDate) -> Unit,
    onClickOccurrence: (ExpandedOccurrence) -> Unit,
    onRequestAddAtDate: (LocalDate) -> Unit
) {
    val allOccurrences = remember(weekMap) { weekMap.values.flatten() }
    if (allOccurrences.isEmpty() && !showAll24Hours) {
        EmptyDayNotice(
            canEdit = canEdit,
            onAdd = { onRequestAddAtDate(selectedDate) }
        )
        return
    }

    val hourColumnWidth = 68.dp
    val phoneDayColumnWidth: Dp = 124.dp
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()

    val indexedByDayAndHour = remember(weekMap) {
        weekMap.mapValues { (_, list) ->
            list.groupBy { (it.startMinutesOfDay / 60).coerceIn(0, 23) }
        }
    }

    val visibleHours = remember(allOccurrences, showAll24Hours) {
        if (showAll24Hours) {
            (0..23).toList()
        } else {
            allOccurrences
                .map { (it.startMinutesOfDay / 60).coerceIn(0, 23) }
                .distinct()
                .sorted()
        }
    }

    Card(
        modifier = Modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Box(
                    modifier = Modifier
                        .width(hourColumnWidth)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("时段", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                if (isWideScreen) {
                    Row(modifier = Modifier.weight(1f)) {
                        weekDates.forEach { date ->
                            WeekDayHeaderCell(
                                date = date,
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

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(vScroll)
                    .padding(bottom = 72.dp)
            ) {
                visibleHours.forEach { hour ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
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
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = TimeFormatter.weekdayChinese(date.dayOfWeek.value),
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = if (isToday) Color(0xFFB45309) else MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "${date.monthValue}/${date.dayOfMonth}",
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
            .heightIn(min = 48.dp)
            .border(0.5.dp, MaterialTheme.colorScheme.surfaceVariant)
            .padding(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        items.forEach { occ ->
            val cColor = parseHexColor(occ.childColorHex)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onClickOccurrence(occ) },
                shape = RoundedCornerShape(6.dp),
                color = if (occ.isOverridden) Color(0xFFFEF3C7) else cColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, if (occ.isOverridden) Color(0xFFF59E0B) else cColor.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)) {
                    Text(
                        text = "${occ.childNickname} · ${TimeFormatter.formatTime(occ.startTime, timeFormat)}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = cColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = occ.title,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// ============================================================================
// 3. 月视图（周一起始极简月历网格 + 选中日期日程清单）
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
                    .weight(0.56f)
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
                    .weight(0.44f)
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
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentPadding = PaddingValues(bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    text = "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 ${TimeFormatter.weekdayChinese(selectedDate.dayOfWeek.value)}",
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

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            (1..7).forEach { dow ->
                Text(
                    text = TimeFormatter.shortWeekdayChinese(dow),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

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
                            .height(50.dp)
                            .clickable { onSelectDate(date) },
                        shape = RoundedCornerShape(8.dp),
                        color = when {
                            isSelected -> MaterialTheme.colorScheme.primaryContainer
                            isToday -> Color(0xFFFEF3C7)
                            else -> Color.Transparent
                        },
                        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = date.dayOfMonth.toString(),
                                fontSize = 13.sp,
                                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                color = if (inMonth) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                }
                            )

                            Row(
                                modifier = Modifier.height(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                list.map { it.childColorHex }.distinct().take(3).forEach { hex ->
                                    Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(parseHexColor(hex))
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
        Text(
            text = "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 ${TimeFormatter.weekdayChinese(selectedDate.dayOfWeek.value)}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(10.dp))
        if (occurrences.isEmpty()) {
            EmptyDayNotice(canEdit = canEdit, onAdd = { onRequestAddAtDate(selectedDate) })
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 72.dp),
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
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 28.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "暂无日程",
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (canEdit) {
                TextButton(onClick = onAdd) {
                    Text("+ 添加日程")
                }
            }
        }
    }
}

