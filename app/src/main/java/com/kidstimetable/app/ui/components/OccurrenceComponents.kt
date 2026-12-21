package com.kidstimetable.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kidstimetable.app.data.TimetableUiState
import com.kidstimetable.app.data.TopDestination
import com.kidstimetable.app.domain.TimeFormatter
import com.kidstimetable.app.model.CalendarViewType
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.ExpandedOccurrence
import com.kidstimetable.app.model.SyncBackendMode
import com.kidstimetable.app.model.TimeDisplayFormat
import com.kidstimetable.app.ui.theme.parseHexColor
import java.time.LocalDate

@Composable
fun TimetableTopBar(
    state: TimetableUiState,
    isWideScreen: Boolean,
    onSelectChild: (String?) -> Unit,
    onSelectViewType: (CalendarViewType) -> Unit,
    onToggleTimeFormat: () -> Unit,
    onToggleShowAll24Hours: () -> Unit,
    onTogglePhoneWeekLayout: () -> Unit,
    onToggleDeviceAlerts: () -> Unit = {},
    onToggleDeviceVoiceReadout: () -> Unit = {},
    onRequestEnterKidsMode: () -> Unit,
    onRequestUnlockParentMode: () -> Unit
) {
    val perms = state.permissions
    val isCloud = state.persisted.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD
    val syncDotColor = when {
        state.isSyncing -> Color(0xFFD97706)
        isCloud && state.realtimeConnected -> Color(0xFF10B981)
        isCloud -> Color(0xFFF59E0B)
        else -> Color(0xFF3B82F6)
    }

    var childMenuOpen by remember { mutableStateOf(false) }
    var viewMenuOpen by remember { mutableStateOf(false) }
    var overflowMenuOpen by remember { mutableStateOf(false) }

    val children = state.activeSnapshot.children
    val selectedChild = children.firstOrNull { it.id == perms.effectiveChildFilterId }

    Surface(
        color = if (perms.isReadOnly) Color(0xFFECFDF5) else MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // 左侧：同步状态圆点 + 家庭名称
            Row(
                modifier = Modifier.weight(1f, fill = false),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(syncDotColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = state.activeSnapshot.family.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // 右侧：孩子下拉、视图下拉、解锁按钮、更多菜单 ⋮
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (state.currentTab == TopDestination.TIMETABLE) {
                    if (!perms.isReadOnly) {
                        Box {
                            CompactPillSelector(
                                label = selectedChild?.nickname ?: "全部孩子",
                                dotColor = selectedChild?.let { parseHexColor(it.colorHex) },
                                onClick = { childMenuOpen = true }
                            )
                            DropdownMenu(
                                expanded = childMenuOpen,
                                onDismissRequest = { childMenuOpen = false }
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (selectedChild == null) "✓ 全部孩子" else "全部孩子",
                                            fontWeight = if (selectedChild == null) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        childMenuOpen = false
                                        onSelectChild(null)
                                    }
                                )
                                children.forEach { child ->
                                    val isPicked = selectedChild?.id == child.id
                                    val cColor = parseHexColor(child.colorHex)
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(cColor)
                                            )
                                        },
                                        text = {
                                            Text(
                                                text = if (isPicked) "✓ ${child.nickname}" else child.nickname,
                                                fontWeight = if (isPicked) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            childMenuOpen = false
                                            onSelectChild(child.id)
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        val readOnlyChild = selectedChild ?: children.firstOrNull()
                        val badgeColor = readOnlyChild?.let { parseHexColor(it.colorHex) } ?: Color(0xFF047857)
                        Surface(
                            color = badgeColor.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(badgeColor)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "${readOnlyChild?.nickname ?: "儿童"} · 只读",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Box {
                        CompactPillSelector(
                            label = state.calendarViewType.label,
                            dotColor = null,
                            onClick = { viewMenuOpen = true }
                        )
                        DropdownMenu(
                            expanded = viewMenuOpen,
                            onDismissRequest = { viewMenuOpen = false }
                        ) {
                            CalendarViewType.entries.forEach { vt ->
                                val active = state.calendarViewType == vt
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (active) "✓ ${vt.label}" else vt.label,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        viewMenuOpen = false
                                        onSelectViewType(vt)
                                    }
                                )
                            }
                        }
                    }
                }

                if (perms.canUnlockParentModeWithPin) {
                    Surface(
                        modifier = Modifier.clickable(onClick = onRequestUnlockParentMode),
                        color = Color(0xFF047857),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "解锁",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                Box {
                    Surface(
                        modifier = Modifier.clickable { overflowMenuOpen = true },
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "⋮",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = overflowMenuOpen,
                        onDismissRequest = { overflowMenuOpen = false }
                    ) {
                        val nextTimeLabel = if (state.persisted.timeDisplayFormat == TimeDisplayFormat.HOUR_24) {
                            "切换为 12小时制"
                        } else {
                            "切换为 24小时制"
                        }
                        DropdownMenuItem(
                            text = { Text(nextTimeLabel) },
                            onClick = {
                                overflowMenuOpen = false
                                onToggleTimeFormat()
                            }
                        )

                        val canToggle24Hours = state.currentTab == TopDestination.TIMETABLE && (
                            state.calendarViewType == CalendarViewType.DAY ||
                                (state.calendarViewType == CalendarViewType.WEEK && (isWideScreen || state.useGridInPhoneWeekView))
                            )
                        if (canToggle24Hours) {
                            DropdownMenuItem(
                                text = {
                                    Text(if (state.showAll24Hours) "✓ 显示全部 24 小时" else "显示全部 24 小时")
                                },
                                onClick = {
                                    overflowMenuOpen = false
                                    onToggleShowAll24Hours()
                                }
                            )
                        }

                        if (state.currentTab == TopDestination.TIMETABLE &&
                            state.calendarViewType == CalendarViewType.WEEK &&
                            !isWideScreen
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(if (state.useGridInPhoneWeekView) "✓ 7日网格视图" else "7日网格视图")
                                },
                                onClick = {
                                    overflowMenuOpen = false
                                    onTogglePhoneWeekLayout()
                                }
                            )
                        }

                        HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (state.persisted.deviceAlertsEnabled) "✓ 本机提醒通知"
                                    else "本机提醒通知"
                                )
                            },
                            onClick = {
                                overflowMenuOpen = false
                                onToggleDeviceAlerts()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (state.persisted.deviceVoiceReadoutEnabled) "✓ 本机自动语音播报"
                                    else "本机自动语音播报"
                                )
                            },
                            onClick = {
                                overflowMenuOpen = false
                                onToggleDeviceVoiceReadout()
                            }
                        )

                        if (perms.canSwitchToKidsModeOnDevice) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("进入儿童只读视图") },
                                onClick = {
                                    overflowMenuOpen = false
                                    onRequestEnterKidsMode()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactPillSelector(
    label: String,
    dotColor: Color?,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(5.dp))
            }
            Text(
                text = "$label ▾",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CompactDateBar(
    dateTitle: String,
    isToday: Boolean,
    onPrevPeriod: () -> Unit,
    onToday: () -> Unit,
    onNextPeriod: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onPrevPeriod) {
                Text("◀", fontSize = 14.sp)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = dateTitle,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                if (!isToday) {
                    Surface(
                        modifier = Modifier.clickable(onClick = onToday),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "今天",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            TextButton(onClick = onNextPeriod) {
                Text("▶", fontSize = 14.sp)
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
    compact: Boolean = false,
    isDragging: Boolean = false,
    dragHandleModifier: Modifier? = null
) {
    val childColor = parseHexColor(occurrence.childColorHex)
    val taskAccent = parseHexColor(occurrence.taskColorHex, childColor)
    val hasExtraDetails = occurrence.responsiblePerson.isNotBlank() || occurrence.notes.isNotBlank()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                isDragging -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                occurrence.isOverridden -> Color(0xFFFFFBEB)
                else -> MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isDragging) 1.5.dp else 1.dp,
            color = when {
                isDragging -> MaterialTheme.colorScheme.primary
                occurrence.isOverridden -> Color(0xFFF59E0B)
                else -> childColor.copy(alpha = 0.28f)
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDragging) 3.dp else 0.5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = if (compact) 7.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(if (compact) 30.dp else 36.dp)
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = TimeFormatter.formatRange(occurrence.startTime, occurrence.endTime, timeFormat),
                            fontSize = if (compact) 11.sp else 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = taskAccent
                        )
                        if (occurrence.isOverridden) {
                            Surface(
                                color = Color(0xFFFEF3C7),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "已调",
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFB45309)
                                )
                            }
                        } else if (hasExtraDetails) {
                            Text(
                                text = "·",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (occurrence.alertMinutesBefore != null) {
                            Text(
                                text = if (occurrence.voiceReadoutEnabled) "🔊" else "🔔",
                                fontSize = 11.sp
                            )
                        }
                    }

                    Surface(
                        color = childColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = occurrence.childNickname,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = childColor
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = occurrence.title,
                    fontSize = if (compact) 13.sp else 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (dragHandleModifier != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    modifier = dragHandleModifier,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "≡",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SelectorBoxField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingDotColor: Color? = null
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (leadingDotColor != null) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(leadingDotColor)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = value,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = "▾",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}

@Composable
fun CollapsibleCardSection(
    title: String,
    summary: String = "",
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!expanded && summary.isNotBlank()) {
                        Text(
                            text = summary,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = if (expanded) "▴" else "▾",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (expanded) {
                HorizontalDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content
                )
            }
        }
    }
}

fun formatPeriodTitle(viewType: CalendarViewType, selectedDate: LocalDate): String {
    return TimeFormatter.formatShortPeriodTitle(viewType, selectedDate)
}

