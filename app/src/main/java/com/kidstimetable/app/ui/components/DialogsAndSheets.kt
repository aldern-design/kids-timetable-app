package com.kidstimetable.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kidstimetable.app.alerts.TtsUiState
import com.kidstimetable.app.domain.TimeFormatter
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.DayTimeSlot
import com.kidstimetable.app.model.ExpandedOccurrence
import com.kidstimetable.app.model.PresetPalette
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.model.ScheduleType
import com.kidstimetable.app.model.TimeDisplayFormat
import com.kidstimetable.app.ui.theme.parseHexColor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private enum class DatePickerTarget {
    SINGLE_DATE,
    START_BOUND,
    END_BOUND
}

@Composable
fun TaskEditorDialog(
    initialTask: ScheduleTask?,
    children: List<ChildProfile>,
    defaultDate: LocalDate,
    timeFormat: TimeDisplayFormat,
    editingOccurrence: ExpandedOccurrence? = null,
    onDismiss: () -> Unit,
    onSave: (ScheduleTask) -> String?
) {
    val editorKey = remember(initialTask, editingOccurrence, defaultDate) {
        "${initialTask?.hashCode() ?: "new"}_${editingOccurrence?.hashCode() ?: "none"}_$defaultDate"
    }

    val initialResolvedStart = remember(editorKey) {
        when {
            initialTask == null -> "16:00"
            initialTask.scheduleType == ScheduleType.SINGLE_DATE &&
                editingOccurrence != null &&
                editingOccurrence.isOverridden ->
                TimeFormatter.normalizeHhMm(
                    editingOccurrence.startTime,
                    TimeFormatter.normalizeHhMm(initialTask.startTime, "16:00")
                )
            initialTask.scheduleType == ScheduleType.WEEKLY && initialTask.daysOfWeek.size == 1 -> {
                val onlyDow = initialTask.daysOfWeek.first()
                val slot = initialTask.dayTimeOverrides[onlyDow]
                TimeFormatter.normalizeHhMm(slot?.startTime ?: initialTask.startTime, "16:00")
            }
            else -> TimeFormatter.normalizeHhMm(initialTask.startTime, "16:00")
        }
    }

    val initialResolvedEnd = remember(editorKey) {
        when {
            initialTask == null -> "17:00"
            initialTask.scheduleType == ScheduleType.SINGLE_DATE &&
                editingOccurrence != null &&
                editingOccurrence.isOverridden ->
                TimeFormatter.normalizeHhMm(
                    editingOccurrence.endTime,
                    TimeFormatter.normalizeHhMm(initialTask.endTime, "17:00")
                )
            initialTask.scheduleType == ScheduleType.WEEKLY && initialTask.daysOfWeek.size == 1 -> {
                val onlyDow = initialTask.daysOfWeek.first()
                val slot = initialTask.dayTimeOverrides[onlyDow]
                TimeFormatter.normalizeHhMm(slot?.endTime ?: initialTask.endTime, "17:00")
            }
            else -> TimeFormatter.normalizeHhMm(initialTask.endTime, "17:00")
        }
    }

    var title by remember(editorKey) { mutableStateOf(initialTask?.title.orEmpty()) }
    var selectedChildIds by remember(editorKey) {
        mutableStateOf(
            initialTask?.childIds?.toSet()
                ?: children.firstOrNull()?.let { setOf(it.id) }.orEmpty()
        )
    }
    var startTime by remember(editorKey) { mutableStateOf(initialResolvedStart) }
    var endTime by remember(editorKey) { mutableStateOf(initialResolvedEnd) }
    var scheduleType by remember(editorKey) { mutableStateOf(initialTask?.scheduleType ?: ScheduleType.WEEKLY) }
    var selectedDays by remember(editorKey) {
        mutableStateOf(
            initialTask?.daysOfWeek?.takeIf { it.isNotEmpty() }
                ?: setOf(defaultDate.dayOfWeek.value)
        )
    }
    var usePerDayTimes by remember(editorKey) {
        mutableStateOf(initialTask?.dayTimeOverrides?.isNotEmpty() == true)
    }
    var dayTimeOverrides by remember(editorKey) {
        mutableStateOf(
            initialTask?.dayTimeOverrides?.mapValues { (_, slot) ->
                DayTimeSlot(
                    TimeFormatter.normalizeHhMm(slot.startTime, initialResolvedStart),
                    TimeFormatter.normalizeHhMm(slot.endTime, initialResolvedEnd)
                )
            }.orEmpty()
        )
    }
    var singleDate by remember(editorKey) { mutableStateOf(initialTask?.singleDate ?: defaultDate.toString()) }
    var startDateBound by remember(editorKey) { mutableStateOf(initialTask?.startDate.orEmpty()) }
    var endDateBound by remember(editorKey) { mutableStateOf(initialTask?.endDate.orEmpty()) }
    var category by remember(editorKey) { mutableStateOf(initialTask?.category ?: "学习") }
    var colorHex by remember(editorKey) { mutableStateOf(initialTask?.colorHex ?: "#2563EB") }
    var responsiblePerson by remember(editorKey) { mutableStateOf(initialTask?.responsiblePerson.orEmpty()) }
    var notes by remember(editorKey) { mutableStateOf(initialTask?.notes.orEmpty()) }
    // 新建日程默认开启“准点提醒 + 中文语音朗读”；编辑已有日程时严格保留原任务的保存设置
    var alertMinutesBefore by remember(editorKey) {
        mutableStateOf(if (initialTask == null) 0 else initialTask.alertMinutesBefore)
    }
    var voiceReadoutEnabled by remember(editorKey) {
        mutableStateOf(if (initialTask == null) true else initialTask.voiceReadoutEnabled)
    }
    var localError by remember(editorKey) { mutableStateOf<String?>(null) }

    val hasInitialOptional = remember(editorKey) {
        initialTask != null && (
            initialTask.category != "学习" ||
                initialTask.responsiblePerson.isNotBlank() ||
                initialTask.notes.isNotBlank() ||
                !initialTask.startDate.isNullOrBlank() ||
                !initialTask.endDate.isNullOrBlank()
            )
    }
    var showOptionalFields by remember(editorKey) { mutableStateOf(hasInitialOptional) }

    var showChildrenPicker by remember(editorKey) { mutableStateOf(false) }
    var showWeekdaysPicker by remember(editorKey) { mutableStateOf(false) }
    var repeatTypeMenuOpen by remember(editorKey) { mutableStateOf(false) }
    var alertMenuOpen by remember(editorKey) { mutableStateOf(false) }
    var categoryMenuOpen by remember(editorKey) { mutableStateOf(false) }
    var activeDateTarget by remember(editorKey) { mutableStateOf<DatePickerTarget?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialTask == null) "新增日程" else "编辑日程",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (localError != null) {
                    Surface(
                        color = Color(0xFFFEE2E2),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = localError!!,
                            color = Color(0xFFB91C1C),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // 1. 日程名称
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; localError = null },
                    label = { Text("日程名称") },
                    placeholder = { Text("如：游泳课、钢琴练习") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // 2. 分配孩子（多选下拉框）
                SelectorBoxField(
                    label = "分配孩子",
                    value = TimeFormatter.summarizeChildrenSelection(children, selectedChildIds),
                    onClick = { showChildrenPicker = true },
                    modifier = Modifier.fillMaxWidth()
                )

                // 3. 时间段（若未启用按星期分别设置，则显示统一开始/结束下拉框）
                if (!(scheduleType == ScheduleType.WEEKLY && selectedDays.size >= 2 && usePerDayTimes)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TimeSlotDropdownField(
                            label = "开始时间",
                            hhMm = startTime,
                            timeFormat = timeFormat,
                            onSelectTime = { nextStart ->
                                startTime = nextStart
                                localError = null
                                if (TimeFormatter.parseMinutes(nextStart) >= TimeFormatter.parseMinutes(endTime)) {
                                    endTime = TimeFormatter.plusMinutesClamped(nextStart, 60)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        TimeSlotDropdownField(
                            label = "结束时间",
                            hhMm = endTime,
                            timeFormat = timeFormat,
                            onSelectTime = { nextEnd ->
                                endTime = nextEnd
                                localError = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // 4. 重复方式下拉 + 多选星期 / 单次日期
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.weight(0.42f)) {
                        SelectorBoxField(
                            label = "重复方式",
                            value = scheduleType.label,
                            onClick = { repeatTypeMenuOpen = true },
                            modifier = Modifier.fillMaxWidth()
                        )
                        DropdownMenu(
                            expanded = repeatTypeMenuOpen,
                            onDismissRequest = { repeatTypeMenuOpen = false }
                        ) {
                            ScheduleType.entries.forEach { st ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (scheduleType == st) "✓ ${st.label}" else st.label,
                                            fontWeight = if (scheduleType == st) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        repeatTypeMenuOpen = false
                                        scheduleType = st
                                    }
                                )
                            }
                        }
                    }

                    if (scheduleType == ScheduleType.WEEKLY) {
                        SelectorBoxField(
                            label = "重复星期",
                            value = TimeFormatter.summarizeWeekdaysSelection(selectedDays),
                            onClick = { showWeekdaysPicker = true },
                            modifier = Modifier.weight(0.58f)
                        )
                    } else {
                        SelectorBoxField(
                            label = "指定日期",
                            value = singleDate.ifBlank { defaultDate.toString() },
                            onClick = { activeDateTarget = DatePickerTarget.SINGLE_DATE },
                            modifier = Modifier.weight(0.58f)
                        )
                    }
                }

                // 4b. 多天重复时支持“每天不同起止时间”
                if (scheduleType == ScheduleType.WEEKLY && selectedDays.size >= 2) {
                    val onTogglePerDay: (Boolean) -> Unit = { next ->
                        usePerDayTimes = next
                        if (next) {
                            val seeded = dayTimeOverrides.toMutableMap()
                            selectedDays.forEach { dow ->
                                seeded.putIfAbsent(dow, DayTimeSlot(startTime, endTime))
                            }
                            dayTimeOverrides = seeded
                        } else {
                            val firstSelectedSlot = selectedDays.sorted()
                                .firstNotNullOfOrNull { dayTimeOverrides[it] }
                            if (firstSelectedSlot != null) {
                                startTime = firstSelectedSlot.startTime
                                endTime = firstSelectedSlot.endTime
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onTogglePerDay(!usePerDayTimes) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = usePerDayTimes,
                            onCheckedChange = onTogglePerDay
                        )
                        Text("按星期分别设置时间（不同天不同时段）", fontSize = 13.sp)
                    }

                    if (usePerDayTimes) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            selectedDays.sorted().forEach { dow ->
                                val slot = dayTimeOverrides[dow] ?: DayTimeSlot(startTime, endTime)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = TimeFormatter.weekdayChinese(dow),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        modifier = Modifier.width(38.dp)
                                    )
                                    TimeSlotDropdownField(
                                        label = "开始",
                                        hhMm = slot.startTime,
                                        timeFormat = timeFormat,
                                        onSelectTime = { nextStart ->
                                            val nextEnd = if (TimeFormatter.parseMinutes(nextStart) >= TimeFormatter.parseMinutes(slot.endTime)) {
                                                TimeFormatter.plusMinutesClamped(nextStart, 60)
                                            } else {
                                                slot.endTime
                                            }
                                            dayTimeOverrides = dayTimeOverrides + (dow to DayTimeSlot(nextStart, nextEnd))
                                            localError = null
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    TimeSlotDropdownField(
                                        label = "结束",
                                        hhMm = slot.endTime,
                                        timeFormat = timeFormat,
                                        onSelectTime = { nextEnd ->
                                            dayTimeOverrides = dayTimeOverrides + (dow to slot.copy(endTime = nextEnd))
                                            localError = null
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                // 4c. 提醒与中文语音朗读（紧凑下拉 + 按需勾选）
                Box(modifier = Modifier.fillMaxWidth()) {
                    SelectorBoxField(
                        label = "提醒与朗读",
                        value = TimeFormatter.formatAlertLabel(alertMinutesBefore, voiceReadoutEnabled),
                        onClick = { alertMenuOpen = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(
                        expanded = alertMenuOpen,
                        onDismissRequest = { alertMenuOpen = false }
                    ) {
                        PresetPalette.alertLeadOptions.forEach { (mins, label) ->
                            val selected = alertMinutesBefore == mins
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (selected) "✓ $label" else label,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    alertMenuOpen = false
                                    val wasDisabled = alertMinutesBefore == null
                                    alertMinutesBefore = mins
                                    if (mins == null) {
                                        voiceReadoutEnabled = false
                                    } else if (wasDisabled) {
                                        voiceReadoutEnabled = true
                                    }
                                }
                            )
                        }
                    }
                }

                if (alertMinutesBefore != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { voiceReadoutEnabled = !voiceReadoutEnabled },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = voiceReadoutEnabled,
                            onCheckedChange = { voiceReadoutEnabled = it }
                        )
                        Text("到点自动语音朗读（播报标题与备注）", fontSize = 13.sp)
                    }
                }

                // 5. 更多选填项（分类、负责人、备注、生效起止日期）
                val optionalSummary = buildList {
                    if (category != "学习") add(category)
                    if (responsiblePerson.isNotBlank()) add(responsiblePerson)
                    if (notes.isNotBlank()) add("有备注")
                }.joinToString(" · ")

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showOptionalFields = !showOptionalFields },
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "更多选填项",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (showOptionalFields) {
                                "收起 ▴"
                            } else if (optionalSummary.isNotBlank()) {
                                "$optionalSummary ▾"
                            } else {
                                "分类、接送、备注 ▾"
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (showOptionalFields) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(modifier = Modifier.weight(0.45f)) {
                            SelectorBoxField(
                                label = "分类",
                                value = category,
                                leadingDotColor = parseHexColor(colorHex),
                                onClick = { categoryMenuOpen = true },
                                modifier = Modifier.fillMaxWidth()
                            )
                            DropdownMenu(
                                expanded = categoryMenuOpen,
                                onDismissRequest = { categoryMenuOpen = false }
                            ) {
                                PresetPalette.categories.forEach { (cat, hex) ->
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(parseHexColor(hex))
                                            )
                                        },
                                        text = {
                                            Text(if (category == cat) "✓ $cat" else cat)
                                        },
                                        onClick = {
                                            categoryMenuOpen = false
                                            category = cat
                                            colorHex = hex
                                        }
                                    )
                                }
                            }
                        }

                        ResponsiblePersonDropdownField(
                            value = responsiblePerson,
                            onValueChange = { responsiblePerson = it },
                            modifier = Modifier.weight(0.55f)
                        )
                    }

                    if (scheduleType == ScheduleType.WEEKLY) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SelectorBoxField(
                                label = "起始日期",
                                value = startDateBound.ifBlank { "不限" },
                                onClick = { activeDateTarget = DatePickerTarget.START_BOUND },
                                modifier = Modifier.weight(1f)
                            )
                            SelectorBoxField(
                                label = "结束日期",
                                value = endDateBound.ifBlank { "不限" },
                                onClick = { activeDateTarget = DatePickerTarget.END_BOUND },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("备注") },
                        placeholder = { Text("如：携带泳镜、水杯") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val activeOverrides = if (
                        scheduleType == ScheduleType.WEEKLY &&
                        selectedDays.size >= 2 &&
                        usePerDayTimes
                    ) {
                        selectedDays.associateWith { dow ->
                            dayTimeOverrides[dow] ?: DayTimeSlot(startTime.trim(), endTime.trim())
                        }
                    } else {
                        emptyMap()
                    }
                    val fallbackSlot = activeOverrides.entries
                        .minByOrNull { it.key }
                        ?.value
                    val effectiveDefaultStart = fallbackSlot?.startTime ?: startTime.trim()
                    val effectiveDefaultEnd = fallbackSlot?.endTime ?: endTime.trim()

                    val draft = ScheduleTask(
                        id = initialTask?.id.orEmpty(),
                        familyId = initialTask?.familyId.orEmpty(),
                        title = title,
                        childIds = selectedChildIds.toList(),
                        startTime = effectiveDefaultStart,
                        endTime = effectiveDefaultEnd,
                        scheduleType = scheduleType,
                        daysOfWeek = selectedDays,
                        dayTimeOverrides = activeOverrides,
                        singleDate = singleDate.trim(),
                        startDate = startDateBound.trim(),
                        endDate = endDateBound.trim(),
                        responsiblePerson = responsiblePerson,
                        category = category,
                        colorHex = colorHex,
                        notes = notes,
                        alertMinutesBefore = alertMinutesBefore,
                        voiceReadoutEnabled = alertMinutesBefore != null && voiceReadoutEnabled
                    )
                    val err = onSave(draft)
                    if (err != null) {
                        localError = err
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )

    if (showChildrenPicker) {
        MultiSelectChildrenDialog(
            children = children,
            initialSelectedIds = selectedChildIds,
            onConfirm = {
                selectedChildIds = it
                localError = null
                showChildrenPicker = false
            },
            onDismiss = { showChildrenPicker = false }
        )
    }

    if (showWeekdaysPicker) {
        MultiSelectWeekdaysDialog(
            initialSelectedDays = selectedDays,
            onConfirm = { pickedDays ->
                selectedDays = pickedDays
                if (usePerDayTimes) {
                    if (pickedDays.size == 1) {
                        val onlySlot = dayTimeOverrides[pickedDays.first()]
                        if (onlySlot != null) {
                            startTime = onlySlot.startTime
                            endTime = onlySlot.endTime
                        }
                    } else {
                        val synced = dayTimeOverrides.toMutableMap()
                        pickedDays.forEach { dow ->
                            synced.putIfAbsent(dow, DayTimeSlot(startTime, endTime))
                        }
                        dayTimeOverrides = synced.filterKeys { it in pickedDays }
                    }
                }
                localError = null
                showWeekdaysPicker = false
            },
            onDismiss = { showWeekdaysPicker = false }
        )
    }

    when (activeDateTarget) {
        DatePickerTarget.SINGLE_DATE -> {
            SimpleIsoDatePickerDialog(
                title = "选择日期",
                initialIsoDate = singleDate.ifBlank { defaultDate.toString() },
                allowClear = false,
                onConfirm = { picked ->
                    if (picked.isNotBlank()) singleDate = picked
                    activeDateTarget = null
                },
                onDismiss = { activeDateTarget = null }
            )
        }
        DatePickerTarget.START_BOUND -> {
            SimpleIsoDatePickerDialog(
                title = "选择生效起始日期",
                initialIsoDate = startDateBound.ifBlank { defaultDate.toString() },
                allowClear = true,
                onConfirm = { picked ->
                    startDateBound = picked
                    activeDateTarget = null
                },
                onDismiss = { activeDateTarget = null }
            )
        }
        DatePickerTarget.END_BOUND -> {
            SimpleIsoDatePickerDialog(
                title = "选择生效结束日期",
                initialIsoDate = endDateBound.ifBlank { defaultDate.toString() },
                allowClear = true,
                onConfirm = { picked ->
                    endDateBound = picked
                    activeDateTarget = null
                },
                onDismiss = { activeDateTarget = null }
            )
        }
        null -> Unit
    }
}

@Composable
private fun MultiSelectChildrenDialog(
    children: List<ChildProfile>,
    initialSelectedIds: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var current by remember { mutableStateOf(initialSelectedIds) }
    val allSelected = children.isNotEmpty() && current.size == children.size

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择分配孩子", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (children.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                current = if (allSelected) emptySet() else children.map { it.id }.toSet()
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = allSelected,
                            onCheckedChange = { checked ->
                                current = if (checked) children.map { it.id }.toSet() else emptySet()
                            }
                        )
                        Text("全选所有孩子", fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider()
                }

                children.forEach { child ->
                    val checked = child.id in current
                    val cColor = parseHexColor(child.colorHex)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                current = if (checked) current - child.id else current + child.id
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { next ->
                                current = if (next) current + child.id else current - child.id
                            }
                        )
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(cColor)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(child.nickname, fontSize = 15.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(current) }) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun MultiSelectWeekdaysDialog(
    initialSelectedDays: Set<Int>,
    onConfirm: (Set<Int>) -> Unit,
    onDismiss: () -> Unit
) {
    var current by remember { mutableStateOf(initialSelectedDays) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择重复星期", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { current = setOf(1, 2, 3, 4, 5) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("工作日", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { current = setOf(6, 7) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("周末", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { current = setOf(1, 2, 3, 4, 5, 6, 7) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("每天", fontSize = 12.sp)
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                (1..7).forEach { dow ->
                    val checked = dow in current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                current = if (checked) current - dow else current + dow
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { next ->
                                current = if (next) current + dow else current - dow
                            }
                        )
                        Text(TimeFormatter.weekdayChinese(dow), fontSize = 15.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(current) }) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
fun TimeSlotDropdownField(
    label: String,
    hhMm: String,
    timeFormat: TimeDisplayFormat,
    onSelectTime: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeHhMm = TimeFormatter.normalizeHhMm(hhMm, "08:00")
    var pickerOpen by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        SelectorBoxField(
            label = label,
            value = TimeFormatter.formatTime(safeHhMm, timeFormat),
            onClick = { pickerOpen = true },
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (pickerOpen) {
        TimePickerSelectorDialog(
            title = label,
            initialHhMm = safeHhMm,
            timeFormat = timeFormat,
            onConfirm = { chosen ->
                pickerOpen = false
                onSelectTime(chosen)
            },
            onDismiss = { pickerOpen = false }
        )
    }
}

@Composable
private fun TimePickerSelectorDialog(
    title: String,
    initialHhMm: String,
    timeFormat: TimeDisplayFormat,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val normalizedInitial = TimeFormatter.normalizeHhMm(initialHhMm, "08:00")
    val initialTotalMinutes = TimeFormatter.parseMinutes(normalizedInitial).coerceIn(0, 23 * 60 + 59)
    val initialHour = initialTotalMinutes / 60
    val initialMinute = initialTotalMinutes % 60

    var selectedHour by remember(normalizedInitial) { mutableIntStateOf(initialHour) }
    var selectedMinute by remember(normalizedInitial) { mutableIntStateOf(initialMinute) }
    var manualMode by remember(normalizedInitial) { mutableStateOf(false) }
    var manualInput by remember(normalizedInitial) { mutableStateOf(normalizedInitial) }
    var err by remember(normalizedInitial) { mutableStateOf<String?>(null) }

    val hours = remember { (0..23).toList() }
    val minuteOptions = remember(initialMinute) {
        ((0..55 step 5).toList() + listOf(59, initialMinute)).distinct().sorted()
    }
    val initialMinIndex = remember(minuteOptions, initialMinute) {
        minuteOptions.indexOf(initialMinute).coerceAtLeast(0)
    }
    // 打开时自动滚动定位到任务本身的当前小时与分钟，不再停留在顶部 00:00
    val hourListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (initialHour - 2).coerceAtLeast(0)
    )
    val minuteListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (initialMinIndex - 2).coerceAtLeast(0)
    )

    val previewHhMm = "%02d:%02d".format(selectedHour, selectedMinute)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontWeight = FontWeight.Bold)
                TextButton(
                    onClick = {
                        err = null
                        if (!manualMode) {
                            manualInput = "%02d:%02d".format(selectedHour, selectedMinute)
                        }
                        manualMode = !manualMode
                    }
                ) {
                    Text(if (manualMode) "返回滚轮选择" else "手动输入", fontSize = 12.sp)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "当前时间",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = TimeFormatter.formatTime(
                                if (manualMode && TimeFormatter.isValidTime24(manualInput.trim())) {
                                    TimeFormatter.normalizeHhMm(manualInput.trim(), previewHhMm)
                                } else {
                                    previewHhMm
                                },
                                timeFormat
                            ),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (err != null) {
                    Text(err!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }

                if (manualMode) {
                    OutlinedTextField(
                        value = manualInput,
                        onValueChange = { manualInput = it; err = null },
                        label = { Text("24小时格式（如 16:30）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "小时",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                LazyColumn(
                                    state = hourListState,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp)
                                ) {
                                    items(hours) { h ->
                                        val isSelected = h == selectedHour
                                        val hourText = if (timeFormat == TimeDisplayFormat.HOUR_24) {
                                            "%02d 时".format(h)
                                        } else {
                                            val period = if (h < 12) "上午" else "下午"
                                            val h12 = when {
                                                h == 0 -> 12
                                                h > 12 -> h - 12
                                                else -> h
                                            }
                                            "$period $h12 时"
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                    else Color.Transparent
                                                )
                                                .clickable { selectedHour = h }
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isSelected) "✓ $hourText" else hourText,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurface,
                                                fontSize = 14.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "分钟",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                LazyColumn(
                                    state = minuteListState,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp)
                                ) {
                                    items(minuteOptions) { m ->
                                        val isSelected = m == selectedMinute
                                        val minText = "%02d 分".format(m)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                    else Color.Transparent
                                                )
                                                .clickable { selectedMinute = m }
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isSelected) "✓ $minText" else minText,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurface,
                                                fontSize = 14.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (manualMode) {
                        val trimmed = manualInput.trim()
                        if (!TimeFormatter.isValidTime24(trimmed)) {
                            err = "请输入有效 24 小时时间，如 08:30 或 16:05"
                        } else {
                            onConfirm(TimeFormatter.normalizeHhMm(trimmed, previewHhMm))
                        }
                    } else {
                        onConfirm(previewHhMm)
                    }
                }
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
fun ResponsiblePersonDropdownField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "负责人"
) {
    val presets = listOf("", "爸爸", "妈妈", "长辈")
    var menuOpen by remember { mutableStateOf(false) }
    var customMode by remember {
        mutableStateOf(value.isNotBlank() && value !in presets)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box {
            SelectorBoxField(
                label = label,
                value = when {
                    value.isBlank() -> "不指定"
                    else -> value
                },
                onClick = { menuOpen = true },
                modifier = Modifier.fillMaxWidth()
            )
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false }
            ) {
                listOf(
                    "" to "不指定",
                    "爸爸" to "爸爸",
                    "妈妈" to "妈妈",
                    "长辈" to "长辈"
                ).forEach { (raw, text) ->
                    DropdownMenuItem(
                        text = { Text(if (value == raw && !customMode) "✓ $text" else text) },
                        onClick = {
                            menuOpen = false
                            customMode = false
                            onValueChange(raw)
                        }
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("自定义...") },
                    onClick = {
                        menuOpen = false
                        customMode = true
                    }
                )
            }
        }

        if (customMode) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text("自定义负责人") },
                placeholder = { Text("如：外婆接送") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimpleIsoDatePickerDialog(
    title: String,
    initialIsoDate: String,
    allowClear: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val initialMillis = remember(initialIsoDate) {
        runCatching {
            LocalDate.parse(initialIsoDate.trim())
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = {
                    val millis = pickerState.selectedDateMillis
                    if (millis != null) {
                        val iso = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                            .toString()
                        onConfirm(iso)
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            Row {
                if (allowClear) {
                    TextButton(onClick = { onConfirm("") }) {
                        Text("清除")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
            }
        }
    ) {
        Column {
            Text(
                text = title,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 24.dp, top = 16.dp)
            )
            DatePicker(state = pickerState, showModeToggle = false)
        }
    }
}

@Composable
fun OccurrenceDetailAndExceptionDialog(
    occurrence: ExpandedOccurrence,
    underlyingTask: ScheduleTask?,
    canEdit: Boolean,
    timeFormat: TimeDisplayFormat,
    ttsUiState: TtsUiState = TtsUiState.Idle,
    onDismiss: () -> Unit,
    onSpeakOccurrence: () -> Unit = {},
    onStopSpeaking: () -> Unit = {},
    onRaiseVolumeAndSpeak: () -> Unit = {},
    onInstallTtsData: () -> Unit = {},
    onOpenTtsSettings: () -> Unit = {},
    onSkipSingleOccurrence: (notes: String) -> String?,
    onOverrideSingleOccurrence: (start: String, end: String, responsible: String, notes: String) -> String?,
    onRestoreDefaultOccurrence: () -> String?,
    onRequestEditWholeSeries: () -> Unit,
    onRequestDeleteWholeSeries: () -> Unit
) {
    val occKey = "${occurrence.taskId}|${occurrence.childId}|${occurrence.date}|${occurrence.startTime}|${occurrence.endTime}"
    var editingSingleOverride by remember(occKey) { mutableStateOf(false) }
    var actionMenuOpen by remember(occKey) { mutableStateOf(false) }
    var overrideStart by remember(occKey) {
        mutableStateOf(TimeFormatter.normalizeHhMm(occurrence.startTime, "08:00"))
    }
    var overrideEnd by remember(occKey) {
        mutableStateOf(TimeFormatter.normalizeHhMm(occurrence.endTime, "09:00"))
    }
    var overrideResponsible by remember(occKey) { mutableStateOf(occurrence.responsiblePerson) }
    var overrideNotes by remember(occKey) { mutableStateOf(occurrence.notes) }
    var errorMsg by remember(occKey) { mutableStateOf<String?>(null) }

    val childColor = parseHexColor(occurrence.childColorHex)
    val isTtsActive = ttsUiState is TtsUiState.Initializing || ttsUiState is TtsUiState.Speaking

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(occurrence.title, fontWeight = FontWeight.Bold)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(childColor)
                    )
                    Text(
                        text = "${occurrence.childNickname} · ${occurrence.date}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (errorMsg != null) {
                    Surface(color = Color(0xFFFEE2E2), shape = RoundedCornerShape(8.dp)) {
                        Text(
                            text = errorMsg!!,
                            color = Color(0xFFB91C1C),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                if (!editingSingleOverride) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = TimeFormatter.formatRange(occurrence.startTime, occurrence.endTime, timeFormat),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            if (underlyingTask != null) {
                                Text(
                                    text = TimeFormatter.describeScheduleRule(underlyingTask, timeFormat),
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "分类：${occurrence.category}",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (occurrence.alertMinutesBefore != null) {
                                Text(
                                    text = "提醒：${TimeFormatter.formatAlertLabel(occurrence.alertMinutesBefore, occurrence.voiceReadoutEnabled)}",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (occurrence.responsiblePerson.isNotBlank()) {
                                Text("负责人：${occurrence.responsiblePerson}", fontSize = 13.sp)
                            }
                            if (occurrence.notes.isNotBlank()) {
                                Text("备注：${occurrence.notes}", fontSize = 13.sp)
                            }
                            if (occurrence.isOverridden) {
                                Text(
                                    text = "单次已调（原定 ${TimeFormatter.formatRange(occurrence.baseStartTime, occurrence.baseEndTime, timeFormat)}）",
                                    fontSize = 12.sp,
                                    color = Color(0xFFB45309),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (!canEdit) {
                        OutlinedButton(
                            onClick = { if (isTtsActive) onStopSpeaking() else onSpeakOccurrence() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                when (ttsUiState) {
                                    is TtsUiState.Initializing -> "⏳ 正在准备语音（点此停止）"
                                    is TtsUiState.Speaking -> "⏹ 停止朗读"
                                    else -> "🔊 朗读日程与备注"
                                }
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = {
                                    onDismiss()
                                    onRequestEditWholeSeries()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("编辑")
                            }

                            OutlinedButton(
                                onClick = { if (isTtsActive) onStopSpeaking() else onSpeakOccurrence() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isTtsActive) "⏹ 停止" else "🔊 朗读")
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedButton(
                                    onClick = { actionMenuOpen = true },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("更多 ▾")
                                }
                                DropdownMenu(
                                    expanded = actionMenuOpen,
                                    onDismissRequest = { actionMenuOpen = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("仅跳过本次") },
                                        onClick = {
                                            actionMenuOpen = false
                                            val err = onSkipSingleOccurrence("单次请假跳过")
                                            if (err != null) errorMsg = err else onDismiss()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("仅修改本次时间/接送") },
                                        onClick = {
                                            actionMenuOpen = false
                                            editingSingleOverride = true
                                        }
                                    )
                                    if (occurrence.appliedException != null) {
                                        DropdownMenuItem(
                                            text = { Text("恢复默认安排") },
                                            onClick = {
                                                actionMenuOpen = false
                                                val err = onRestoreDefaultOccurrence()
                                                if (err != null) errorMsg = err else onDismiss()
                                            }
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("删除整个任务", color = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            actionMenuOpen = false
                                            onDismiss()
                                            onRequestDeleteWholeSeries()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    TtsInlineFeedbackBanner(
                        ttsUiState = ttsUiState,
                        onRaiseVolumeAndSpeak = onRaiseVolumeAndSpeak,
                        onInstallTtsData = onInstallTtsData,
                        onOpenTtsSettings = onOpenTtsSettings
                    )
                } else {
                    Text(
                        text = "仅修改本次（不影响其他孩子与后续重复）",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TimeSlotDropdownField(
                            label = "本次开始",
                            hhMm = overrideStart,
                            timeFormat = timeFormat,
                            onSelectTime = { nextStart ->
                                overrideStart = nextStart
                                errorMsg = null
                                if (TimeFormatter.parseMinutes(nextStart) >= TimeFormatter.parseMinutes(overrideEnd)) {
                                    overrideEnd = TimeFormatter.plusMinutesClamped(nextStart, 60)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        TimeSlotDropdownField(
                            label = "本次结束",
                            hhMm = overrideEnd,
                            timeFormat = timeFormat,
                            onSelectTime = { nextEnd ->
                                overrideEnd = nextEnd
                                errorMsg = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    ResponsiblePersonDropdownField(
                        value = overrideResponsible,
                        onValueChange = { overrideResponsible = it },
                        label = "本次负责人",
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = overrideNotes,
                        onValueChange = { overrideNotes = it },
                        label = { Text("本次备注") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val err = onOverrideSingleOccurrence(
                                    overrideStart,
                                    overrideEnd,
                                    overrideResponsible,
                                    overrideNotes
                                )
                                if (err != null) errorMsg = err else onDismiss()
                            }
                        ) {
                            Text("保存本次调整")
                        }
                        TextButton(onClick = { editingSingleOverride = false }) {
                            Text("返回")
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!editingSingleOverride) {
                TextButton(onClick = onDismiss) {
                    Text("关闭")
                }
            }
        }
    )
}

@Composable
private fun TtsInlineFeedbackBanner(
    ttsUiState: TtsUiState,
    onRaiseVolumeAndSpeak: () -> Unit,
    onInstallTtsData: () -> Unit,
    onOpenTtsSettings: () -> Unit
) {
    when (ttsUiState) {
        TtsUiState.Idle -> Unit
        is TtsUiState.Initializing -> {
            val engineNote = if (ttsUiState.engineLabel.isNotBlank()) "（${ttsUiState.engineLabel}）" else ""
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = "⏳ 正在准备中文语音$engineNote…",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
        is TtsUiState.Speaking -> {
            val engineNote = if (ttsUiState.engineLabel.isNotBlank()) "（${ttsUiState.engineLabel}）" else ""
            Surface(
                color = Color(0xFFDCFCE7),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = "🔊 正在朗读日程与备注$engineNote…",
                    fontSize = 12.sp,
                    color = Color(0xFF166534),
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
        is TtsUiState.MutedVolume -> {
            Surface(
                color = Color(0xFFFEF3C7),
                shape = RoundedCornerShape(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "当前手机媒体音量为 0，听不到朗读声音",
                        fontSize = 13.sp,
                        color = Color(0xFF92400E),
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(
                        onClick = onRaiseVolumeAndSpeak,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("调高音量并朗读")
                    }
                }
            }
        }
        is TtsUiState.Unavailable -> {
            val triedSummary = if (ttsUiState.triedEngines.isEmpty()) {
                "未发现可用引擎"
            } else {
                ttsUiState.triedEngines.joinToString("、")
            }
            Surface(
                color = Color(0xFFFFF7ED),
                shape = RoundedCornerShape(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "本机尚未启用中文语音包（已检测：$triedSummary）",
                        fontSize = 13.sp,
                        color = Color(0xFF9A3412),
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${ttsUiState.reason}。请安装中文语音包，或在系统语音设置中启用 Google / 讯飞 / 品牌自带语音引擎后再试。",
                        fontSize = 12.sp,
                        color = Color(0xFF7C2D12)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onInstallTtsData,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("安装中文语音包", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onOpenTtsSettings,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("系统语音设置", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DragTimeScopeChoiceDialog(
    movedOccurrence: ExpandedOccurrence,
    previousTitle: String,
    newStartTime: String,
    newEndTime: String,
    timeFormat: TimeDisplayFormat,
    onApplySingleDateOnly: () -> Unit,
    onApplyWeeklyWeekday: () -> Unit,
    onDismiss: () -> Unit
) {
    val dow = runCatching { LocalDate.parse(movedOccurrence.date).dayOfWeek.value }.getOrDefault(1)
    val weekdayName = TimeFormatter.weekdayChinese(dow)
    val formattedRange = TimeFormatter.formatRange(newStartTime, newEndTime, timeFormat)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认拖拽调整范围", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "将「${movedOccurrence.title}」排在「$previousTitle」结束后：\n新时间：$formattedRange",
                    fontSize = 14.sp
                )
                Button(
                    onClick = onApplySingleDateOnly,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("仅调整当天（${movedOccurrence.date} · ${movedOccurrence.childNickname}）")
                }
                OutlinedButton(
                    onClick = onApplyWeeklyWeekday,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("修改每${weekdayName}固定时间")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
fun EnterKidsModeDialog(
    children: List<ChildProfile>,
    isPinAlreadySet: Boolean,
    onSetPinAndEnter: (newPin: String, childId: String) -> String?,
    onEnterWithExistingPin: (childId: String) -> String?,
    onDismiss: () -> Unit
) {
    var selectedChildId by remember { mutableStateOf(children.firstOrNull()?.id.orEmpty()) }
    var childMenuOpen by remember { mutableStateOf(false) }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val pickedChild = children.firstOrNull { it.id == selectedChildId } ?: children.firstOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("进入儿童只读视图", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (errorMsg != null) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }

                Box {
                    SelectorBoxField(
                        label = "查看孩子",
                        value = pickedChild?.nickname ?: "未添加孩子",
                        leadingDotColor = pickedChild?.let { parseHexColor(it.colorHex) },
                        onClick = { childMenuOpen = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(
                        expanded = childMenuOpen,
                        onDismissRequest = { childMenuOpen = false }
                    ) {
                        children.forEach { child ->
                            DropdownMenuItem(
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(parseHexColor(child.colorHex))
                                    )
                                },
                                text = { Text(child.nickname) },
                                onClick = {
                                    selectedChildId = child.id
                                    childMenuOpen = false
                                }
                            )
                        }
                    }
                }

                if (!isPinAlreadySet) {
                    HorizontalDivider()
                    Text(
                        text = "首次使用请设置 4-6 位家长密码（退出儿童视图时需验证）：",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPin = it },
                        label = { Text("家长密码（4-6位数字）") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) confirmPin = it },
                        label = { Text("确认家长密码") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val err = if (!isPinAlreadySet) {
                        if (newPin != confirmPin) {
                            "两次输入的密码不一致"
                        } else {
                            onSetPinAndEnter(newPin, selectedChildId)
                        }
                    } else {
                        onEnterWithExistingPin(selectedChildId)
                    }
                    if (err != null) errorMsg = err else onDismiss()
                }
            ) {
                Text("进入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun UnlockParentPinDialog(
    onVerifyPin: (String) -> String?,
    onDismiss: () -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("输入家长密码", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (errorMsg != null) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = {
                        if (it.length <= 6 && it.all(Char::isDigit)) {
                            pinInput = it
                            errorMsg = null
                        }
                    },
                    label = { Text("4-6 位数字密码") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val err = onVerifyPin(pinInput)
                    if (err != null) {
                        errorMsg = err
                        pinInput = ""
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text("解锁")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

