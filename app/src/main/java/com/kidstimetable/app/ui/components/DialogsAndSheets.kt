package com.kidstimetable.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.kidstimetable.app.domain.TimeFormatter
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.ExceptionType
import com.kidstimetable.app.model.ExpandedOccurrence
import com.kidstimetable.app.model.PresetPalette
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.model.ScheduleType
import com.kidstimetable.app.model.TimeDisplayFormat
import com.kidstimetable.app.ui.theme.parseHexColor
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskEditorDialog(
    initialTask: ScheduleTask?,
    children: List<ChildProfile>,
    defaultDate: LocalDate,
    timeFormat: TimeDisplayFormat,
    onDismiss: () -> Unit,
    onSave: (ScheduleTask) -> String?
) {
    var title by remember { mutableStateOf(initialTask?.title.orEmpty()) }
    var selectedChildIds by remember {
        mutableStateOf(
            initialTask?.childIds?.toSet()
                ?: children.firstOrNull()?.let { setOf(it.id) }.orEmpty()
        )
    }
    var startTime by remember { mutableStateOf(initialTask?.startTime ?: "16:00") }
    var endTime by remember { mutableStateOf(initialTask?.endTime ?: "17:00") }
    var scheduleType by remember { mutableStateOf(initialTask?.scheduleType ?: ScheduleType.WEEKLY) }
    var selectedDays by remember {
        mutableStateOf(
            initialTask?.daysOfWeek?.takeIf { it.isNotEmpty() }
                ?: setOf(defaultDate.dayOfWeek.value)
        )
    }
    var singleDate by remember { mutableStateOf(initialTask?.singleDate ?: defaultDate.toString()) }
    var startDateBound by remember { mutableStateOf(initialTask?.startDate.orEmpty()) }
    var endDateBound by remember { mutableStateOf(initialTask?.endDate.orEmpty()) }
    var category by remember { mutableStateOf(initialTask?.category ?: "学习") }
    var colorHex by remember { mutableStateOf(initialTask?.colorHex ?: "#2563EB") }
    var responsiblePerson by remember { mutableStateOf(initialTask?.responsiblePerson.orEmpty()) }
    var notes by remember { mutableStateOf(initialTask?.notes.orEmpty()) }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialTask == null) "新增儿童日程" else "编辑日程系列",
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

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; localError = null },
                    label = { Text("日程名称（如：游泳课、钢琴练习、午休）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("分配给孩子（支持同时勾选多个孩子）", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedChildIds.size == children.size && children.isNotEmpty(),
                        onClick = {
                            selectedChildIds = if (selectedChildIds.size == children.size) {
                                emptySet()
                            } else {
                                children.map { it.id }.toSet()
                            }
                        },
                        label = { Text("全选所有孩子") }
                    )
                    children.forEach { child ->
                        val checked = child.id in selectedChildIds
                        val cColor = parseHexColor(child.colorHex)
                        FilterChip(
                            selected = checked,
                            onClick = {
                                selectedChildIds = if (checked) {
                                    selectedChildIds - child.id
                                } else {
                                    selectedChildIds + child.id
                                }
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(cColor)
                                )
                            },
                            label = { Text(child.nickname) }
                        )
                    }
                }

                Text("时间段（24 小时格式 HH:mm，范围 00:00 - 23:59）", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = startTime,
                        onValueChange = { startTime = it; localError = null },
                        label = { Text("开始时间 (HH:mm)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endTime,
                        onValueChange = { endTime = it; localError = null },
                        label = { Text("结束时间 (HH:mm)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (TimeFormatter.isValidTime24(startTime) && TimeFormatter.isValidTime24(endTime)) {
                    Text(
                        text = "当前显示预览：${TimeFormatter.formatRange(startTime, endTime, timeFormat)}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "07:30" to "08:15",
                        "09:00" to "10:30",
                        "14:00" to "15:30",
                        "16:30" to "17:30",
                        "19:00" to "20:00",
                        "20:30" to "21:15"
                    ).forEach { (st, et) ->
                        FilterChip(
                            selected = startTime == st && endTime == et,
                            onClick = { startTime = st; endTime = et },
                            label = { Text("$st-$et", fontSize = 11.sp) }
                        )
                    }
                }

                HorizontalDivider()

                Text("日期与多日重复方式", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScheduleType.entries.forEach { st ->
                        FilterChip(
                            selected = scheduleType == st,
                            onClick = { scheduleType = st },
                            label = { Text(st.label) }
                        )
                    }
                }

                if (scheduleType == ScheduleType.WEEKLY) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = selectedDays == setOf(1, 2, 3, 4, 5),
                            onClick = { selectedDays = setOf(1, 2, 3, 4, 5) },
                            label = { Text("工作日", fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = selectedDays == setOf(6, 7),
                            onClick = { selectedDays = setOf(6, 7) },
                            label = { Text("周末", fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = selectedDays == setOf(1, 2, 3, 4, 5, 6, 7),
                            onClick = { selectedDays = setOf(1, 2, 3, 4, 5, 6, 7) },
                            label = { Text("每天", fontSize = 12.sp) }
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        (1..7).forEach { dow ->
                            val active = dow in selectedDays
                            FilterChip(
                                selected = active,
                                onClick = {
                                    selectedDays = if (active) selectedDays - dow else selectedDays + dow
                                },
                                label = { Text(TimeFormatter.weekdayChinese(dow)) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = startDateBound,
                            onValueChange = { startDateBound = it },
                            label = { Text("起始日期(选填 YYYY-MM-DD)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endDateBound,
                            onValueChange = { endDateBound = it },
                            label = { Text("结束日期(选填 YYYY-MM-DD)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = singleDate,
                        onValueChange = { singleDate = it },
                        label = { Text("指定日期 (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text("分类与颜色", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PresetPalette.categories.forEach { (cat, defaultHex) ->
                        FilterChip(
                            selected = category == cat,
                            onClick = {
                                category = cat
                                colorHex = defaultHex
                            },
                            label = { Text(cat) }
                        )
                    }
                }

                OutlinedTextField(
                    value = responsiblePerson,
                    onValueChange = { responsiblePerson = it },
                    label = { Text("负责人/接送人（选填，如：爸爸接送 / 妈妈陪练）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("备注说明（选填，如携带物品、地点）") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val draft = ScheduleTask(
                        id = initialTask?.id.orEmpty(),
                        familyId = initialTask?.familyId.orEmpty(),
                        title = title,
                        childIds = selectedChildIds.toList(),
                        startTime = startTime.trim(),
                        endTime = endTime.trim(),
                        scheduleType = scheduleType,
                        daysOfWeek = selectedDays,
                        singleDate = singleDate.trim(),
                        startDate = startDateBound.trim(),
                        endDate = endDateBound.trim(),
                        responsiblePerson = responsiblePerson,
                        category = category,
                        colorHex = colorHex,
                        notes = notes
                    )
                    val err = onSave(draft)
                    if (err != null) {
                        localError = err
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text("保存日程")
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
fun OccurrenceDetailAndExceptionDialog(
    occurrence: ExpandedOccurrence,
    underlyingTask: ScheduleTask?,
    canEdit: Boolean,
    timeFormat: TimeDisplayFormat,
    onDismiss: () -> Unit,
    onSkipSingleOccurrence: (notes: String) -> String?,
    onOverrideSingleOccurrence: (start: String, end: String, responsible: String, notes: String) -> String?,
    onRestoreDefaultOccurrence: () -> String?,
    onRequestEditWholeSeries: () -> Unit,
    onRequestDeleteWholeSeries: () -> Unit
) {
    var editingSingleOverride by remember { mutableStateOf(false) }
    var overrideStart by remember { mutableStateOf(occurrence.startTime) }
    var overrideEnd by remember { mutableStateOf(occurrence.endTime) }
    var overrideResponsible by remember { mutableStateOf(occurrence.responsiblePerson) }
    var overrideNotes by remember { mutableStateOf(occurrence.notes) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(occurrence.title, fontWeight = FontWeight.Bold)
                Text(
                    text = "${occurrence.childNickname} · ${occurrence.date}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "时间：${TimeFormatter.formatRange(occurrence.startTime, occurrence.endTime, timeFormat)}",
                            fontWeight = FontWeight.Bold
                        )
                        Text("类别：${occurrence.category}", fontSize = 13.sp)
                        if (underlyingTask != null) {
                            Text("重复规则：${TimeFormatter.describeScheduleRule(underlyingTask)}", fontSize = 13.sp)
                        }
                        if (occurrence.responsiblePerson.isNotBlank()) {
                            Text("负责人：${occurrence.responsiblePerson}", fontSize = 13.sp)
                        }
                        if (occurrence.notes.isNotBlank()) {
                            Text("备注：${occurrence.notes}", fontSize = 13.sp)
                        }
                        if (occurrence.isOverridden) {
                            Text(
                                text = "状态：已设置当日单次调整（原定 ${TimeFormatter.formatRange(occurrence.baseStartTime, occurrence.baseEndTime, timeFormat)}）",
                                fontSize = 12.sp,
                                color = Color(0xFFB45309),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                if (canEdit) {
                    HorizontalDivider()
                    Text(
                        text = "仅调整「${occurrence.childNickname}」在 ${occurrence.date} 当天这一次",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "不会影响兄弟姐妹当天的安排，也不会改变后续每周重复计划。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (!editingSingleOverride) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { editingSingleOverride = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("单次改时间/接送")
                            }
                            OutlinedButton(
                                onClick = {
                                    val err = onSkipSingleOccurrence("单次请假跳过")
                                    if (err != null) errorMsg = err else onDismiss()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("仅跳过本次")
                            }
                        }

                        if (occurrence.appliedException != null) {
                            OutlinedButton(
                                onClick = {
                                    val err = onRestoreDefaultOccurrence()
                                    if (err != null) errorMsg = err else onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("恢复本次默认安排")
                            }
                        }

                        HorizontalDivider()
                        Text(
                            text = "整个日程系列操作（影响所有关联孩子与重复日期）",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    onDismiss()
                                    onRequestEditWholeSeries()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("编辑整个任务")
                            }
                            Button(
                                onClick = {
                                    onDismiss()
                                    onRequestDeleteWholeSeries()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("删除整个任务")
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = overrideStart,
                                onValueChange = { overrideStart = it; errorMsg = null },
                                label = { Text("本次开始 (HH:mm)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = overrideEnd,
                                onValueChange = { overrideEnd = it; errorMsg = null },
                                label = { Text("本次结束 (HH:mm)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = overrideResponsible,
                            onValueChange = { overrideResponsible = it },
                            label = { Text("本次负责人/接送人") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = overrideNotes,
                            onValueChange = { overrideNotes = it },
                            label = { Text("本次调课备注") },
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
                                Text("保存单次调整")
                            }
                            TextButton(onClick = { editingSingleOverride = false }) {
                                Text("返回")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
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
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("进入儿童只读模式", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (errorMsg != null) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
                Text("请选择要展示给哪位孩子查看时间表：", fontSize = 14.sp)
                children.forEach { child ->
                    val cColor = parseHexColor(child.colorHex)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedChildId = child.id },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selectedChildId == child.id) cColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(cColor)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(child.nickname, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (!isPinAlreadySet) {
                    HorizontalDivider()
                    Text(
                        text = "首次开启儿童模式，请先设置 4-6 位家长数字密码（退出儿童模式时需验证）：",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPin = it },
                        label = { Text("设置家长密码（4-6位数字）") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) confirmPin = it },
                        label = { Text("再次确认家长密码") },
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
                            "两次输入的家长密码不一致"
                        } else {
                            onSetPinAndEnter(newPin, selectedChildId)
                        }
                    } else {
                        onEnterWithExistingPin(selectedChildId)
                    }
                    if (err != null) errorMsg = err else onDismiss()
                }
            ) {
                Text("进入儿童模式")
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
        title = { Text("验证家长密码", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("请输入 4-6 位家长密码以切回家长管理模式：", fontSize = 14.sp)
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
                    label = { Text("家长数字密码 (PIN)") },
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
                Text("验证解锁")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("继续留在儿童视图") }
        }
    )
}
