package com.kidstimetable.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kidstimetable.app.data.TimetableUiState
import com.kidstimetable.app.domain.TimeFormatter
import com.kidstimetable.app.model.CalendarViewType
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.ExpandedOccurrence
import com.kidstimetable.app.model.SyncBackendMode
import com.kidstimetable.app.model.TimeDisplayFormat
import com.kidstimetable.app.ui.theme.parseHexColor
import java.time.YearMonth

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimetableTopBar(
    state: TimetableUiState,
    onToggleTimeFormat: () -> Unit,
    onRequestEnterKidsMode: () -> Unit,
    onRequestUnlockParentMode: () -> Unit,
    onRequestAddTask: () -> Unit
) {
    val perms = state.permissions
    val isCloud = state.persisted.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD
    val syncBadgeText = when {
        state.isSyncing -> "同步中..."
        isCloud && state.realtimeConnected -> "云端实时在线"
        isCloud -> "云端离线缓存"
        else -> "本地体验模式"
    }
    val syncDotColor = when {
        state.isSyncing -> Color(0xFFD97706)
        isCloud && state.realtimeConnected -> Color(0xFF10B981)
        isCloud -> Color(0xFFF59E0B)
        else -> Color(0xFF3B82F6)
    }

    Surface(
        color = if (perms.isReadOnly) Color(0xFFECFDF5) else MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = state.activeSnapshot.family.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = if (perms.isReadOnly) Color(0xFFD1FAE5) else MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = perms.modeBannerTitle,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (perms.isReadOnly) Color(0xFF065F46) else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(syncDotColor)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "$syncBadgeText · ${state.activeSnapshot.lastSyncedLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(
                        onClick = onToggleTimeFormat,
                        label = {
                            Text(
                                text = state.persisted.timeDisplayFormat.label,
                                fontSize = 12.sp
                            )
                        }
                    )

                    if (perms.canSwitchToKidsModeOnDevice) {
                        OutlinedButton(onClick = onRequestEnterKidsMode) {
                            Text("切换儿童视图", fontSize = 13.sp)
                        }
                    }

                    if (perms.canUnlockParentModeWithPin) {
                        Button(
                            onClick = onRequestUnlockParentMode,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857))
                        ) {
                            Text("家长密码解锁", fontSize = 13.sp)
                        }
                    }

                    if (perms.canEditSchedule) {
                        Button(onClick = onRequestAddTask) {
                            Text("+ 新增日程", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChildFilterAndViewBar(
    children: List<ChildProfile>,
    selectedChildId: String?,
    isReadOnly: Boolean,
    calendarViewType: CalendarViewType,
    dateTitle: String,
    onSelectChild: (String?) -> Unit,
    onSelectViewType: (CalendarViewType) -> Unit,
    onPrevPeriod: () -> Unit,
    onToday: () -> Unit,
    onNextPeriod: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. 多孩子筛选栏（家长模式可切换“全部孩子”或任一孩子；儿童视图展示当前绑定孩子）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!isReadOnly) {
                FilterChip(
                    selected = selectedChildId == null,
                    onClick = { onSelectChild(null) },
                    label = { Text("全部孩子 (${children.size})") }
                )
                children.forEach { child ->
                    val childColor = parseHexColor(child.colorHex)
                    FilterChip(
                        selected = selectedChildId == child.id,
                        onClick = { onSelectChild(child.id) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(childColor)
                            )
                        },
                        label = { Text(child.nickname) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = childColor.copy(alpha = 0.16f)
                        )
                    )
                }
            } else {
                val targetChild = children.firstOrNull { it.id == selectedChildId } ?: children.firstOrNull()
                if (targetChild != null) {
                    val cColor = parseHexColor(targetChild.colorHex)
                    Surface(
                        color = cColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, cColor.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(cColor)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${targetChild.nickname} 的专属时间表（仅查看，不可修改）",
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        // 2. 日视图 / 周视图 / 月视图 切换 + 日期前后翻页
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CalendarViewType.entries.forEach { vt ->
                    FilterChip(
                        selected = calendarViewType == vt,
                        onClick = { onSelectViewType(vt) },
                        label = { Text(vt.label, fontWeight = FontWeight.Medium) }
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(onClick = onPrevPeriod) { Text("◀ 上一页") }
                OutlinedButton(onClick = onToday) { Text("今天", fontSize = 12.sp) }
                Text(
                    text = dateTitle,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
                TextButton(onClick = onNextPeriod) { Text("下一页 ▶") }
            }
        }
    }
}

@Composable
fun OccurrenceCard(
    occurrence: ExpandedOccurrence,
    timeFormat: TimeDisplayFormat,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val childColor = parseHexColor(occurrence.childColorHex)
    val taskAccent = parseHexColor(occurrence.taskColorHex, childColor)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (occurrence.isOverridden) Color(0xFFFFFBEB) else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (occurrence.isOverridden) Color(0xFFF59E0B) else childColor.copy(alpha = 0.35f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) 8.dp else 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(if (compact) 38.dp else 54.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(childColor)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = TimeFormatter.formatRange(occurrence.startTime, occurrence.endTime, timeFormat),
                        fontSize = if (compact) 11.sp else 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = taskAccent
                    )
                    Surface(
                        color = childColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = occurrence.childNickname,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = childColor
                        )
                    }
                }

                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = occurrence.title,
                    fontSize = if (compact) 13.sp else 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = if (compact) 2 else 3,
                    overflow = TextOverflow.Ellipsis
                )

                if (!compact) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = occurrence.category,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (occurrence.responsiblePerson.isNotBlank()) {
                            Text(
                                text = "负责人：${occurrence.responsiblePerson}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (occurrence.isOverridden) {
                            Surface(
                                color = Color(0xFFFEF3C7),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "今日单次调整",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFB45309)
                                )
                            }
                        }
                    }

                    if (occurrence.notes.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = occurrence.notes,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else if (occurrence.isOverridden) {
                    Text(
                        text = "单次调整",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFB45309)
                    )
                }
            }
        }
    }
}

fun formatPeriodTitle(viewType: CalendarViewType, selectedDate: java.time.LocalDate): String {
    return when (viewType) {
        CalendarViewType.DAY -> TimeFormatter.formatChineseDate(selectedDate)
        CalendarViewType.WEEK -> "本周 ${TimeFormatter.formatChineseWeekRange(selectedDate)}"
        CalendarViewType.MONTH -> TimeFormatter.formatChineseMonth(YearMonth.from(selectedDate))
    }
}
