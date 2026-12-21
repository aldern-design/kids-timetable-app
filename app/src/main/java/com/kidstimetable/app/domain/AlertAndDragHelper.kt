package com.kidstimetable.app.domain

import com.kidstimetable.app.model.AccountRole
import com.kidstimetable.app.model.DayTimeSlot
import com.kidstimetable.app.model.DeviceViewMode
import com.kidstimetable.app.model.ExpandedOccurrence
import com.kidstimetable.app.model.FamilySnapshot
import com.kidstimetable.app.model.PersistedAppState
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.model.ScheduleType
import com.kidstimetable.app.model.SyncBackendMode
import com.kidstimetable.app.model.TimeDisplayFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

sealed class SnapTimeResult {
    data class Success(val newStartTime: String, val newEndTime: String) : SnapTimeResult()
    data class Error(val message: String) : SnapTimeResult()
}

enum class DragUpdateScope {
    DIRECT_SINGLE_TASK,
    NEEDS_USER_SCOPE_CHOICE
}

data class PlannedAlarm(
    val alarmKey: String,
    val requestCode: Int,
    val triggerEpochMillis: Long,
    val triggerDateTimeIso: String,
    val occurrence: ExpandedOccurrence
)

object AlertAndDragHelper {

    /**
     * 日视图拖拽排序：将被拖动的任务排在上方目标任务之后，
     * 新开始时间 = 上方任务结束时间，并保留原任务持续时长（不超过 23:59），不级联改变后续其他任务。
     */
    fun computeSnapAfterPrevious(
        moved: ExpandedOccurrence,
        previousAbove: ExpandedOccurrence
    ): SnapTimeResult {
        if (moved.taskId == previousAbove.taskId &&
            moved.childId == previousAbove.childId &&
            moved.date == previousAbove.date
        ) {
            return SnapTimeResult.Error("请拖动到其他日程下方再松手")
        }

        val prevEndMins = previousAbove.endMinutesOfDay
        if (prevEndMins >= 23 * 60 + 55) {
            return SnapTimeResult.Error(
                "「${previousAbove.title}」结束时间（${previousAbove.endTime}）接近午夜，无法顺延排在其后"
            )
        }

        val originalDuration = (moved.endMinutesOfDay - moved.startMinutesOfDay).coerceAtLeast(5)
        val newStartMins = prevEndMins
        val newEndMins = (newStartMins + originalDuration).coerceAtMost(23 * 60 + 59)
        if (newEndMins <= newStartMins) {
            return SnapTimeResult.Error("顺延后时间超出当日 23:59 范围")
        }

        return SnapTimeResult.Success(
            newStartTime = TimeFormatter.normalizeTime24(newStartMins / 60, newStartMins % 60),
            newEndTime = TimeFormatter.normalizeTime24(newEndMins / 60, newEndMins % 60)
        )
    }

    fun resolveDragScope(task: ScheduleTask, moved: ExpandedOccurrence): DragUpdateScope {
        return if (task.scheduleType == ScheduleType.SINGLE_DATE &&
            task.childIds.distinct().size <= 1 &&
            moved.appliedException == null
        ) {
            DragUpdateScope.DIRECT_SINGLE_TASK
        } else {
            DragUpdateScope.NEEDS_USER_SCOPE_CHOICE
        }
    }

    fun applyWeeklyWeekdayTimeChange(
        task: ScheduleTask,
        dayOfWeek: Int,
        newStartTime: String,
        newEndTime: String
    ): ScheduleTask {
        if (task.scheduleType != ScheduleType.WEEKLY) {
            return task.copy(startTime = newStartTime, endTime = newEndTime)
        }
        return if (task.daysOfWeek.size <= 1 && task.dayTimeOverrides.isEmpty()) {
            task.copy(startTime = newStartTime, endTime = newEndTime)
        } else {
            val updated = task.dayTimeOverrides.toMutableMap()
            updated[dayOfWeek] = DayTimeSlot(newStartTime, newEndTime)
            task.copy(dayTimeOverrides = updated)
        }
    }

    /**
     * 生成简体中文 TTS 朗读文本（覆盖孩子昵称、时间、任务标题、负责人及备注）。
     */
    fun buildSpeechText(
        occurrence: ExpandedOccurrence,
        timeFormat: TimeDisplayFormat = TimeDisplayFormat.HOUR_24,
        isAlarmTrigger: Boolean = false
    ): String {
        val startStr = TimeFormatter.formatTime(occurrence.startTime, timeFormat)
        val endStr = TimeFormatter.formatTime(occurrence.endTime, timeFormat)
        return buildList {
            if (isAlarmTrigger) {
                val lead = occurrence.alertMinutesBefore ?: 0
                if (lead > 0) {
                    add("日程提醒，距离开始还有${lead}分钟。")
                } else {
                    add("日程时间到了。")
                }
                add("${occurrence.childNickname}，$startStr，${occurrence.title}。")
            } else {
                add("${occurrence.childNickname}，${startStr}至${endStr}，${occurrence.title}。")
            }
            if (occurrence.responsiblePerson.isNotBlank()) {
                add("负责人：${occurrence.responsiblePerson}。")
            }
            if (occurrence.notes.isNotBlank()) {
                add("备注：${occurrence.notes}。")
            }
        }.joinToString("")
    }

    /**
     * 计算未来 N 天内待触发的本地提醒闹钟列表（自动跳过已请假 SKIP 日程、遵循单次调课与分星期时段）。
     */
    fun computeUpcomingAlarms(
        persisted: PersistedAppState,
        snapshot: FamilySnapshot,
        now: LocalDateTime,
        zoneId: ZoneId = ZoneId.systemDefault(),
        horizonDays: Long = 7L,
        maxCount: Int = 48
    ): List<PlannedAlarm> {
        if (!persisted.deviceAlertsEnabled) return emptyList()

        val deviceChildFilter = when {
            persisted.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD &&
                persisted.cloudSession.accountRole == AccountRole.CHILD ->
                persisted.cloudSession.boundChildId
            persisted.deviceViewMode == DeviceViewMode.KIDS_MODE_ON_PARENT_DEVICE &&
                !persisted.lockedChildIdOnParentDevice.isNullOrBlank() ->
                persisted.lockedChildIdOnParentDevice
            else -> null
        }

        val startDay = now.toLocalDate()
        val endDay = startDay.plusDays(horizonDays.coerceAtLeast(1L))
        val expanded = ScheduleEngine.expandRange(
            snapshot = snapshot,
            startDate = startDay,
            endDate = endDay,
            childFilterId = deviceChildFilter,
            includeSkipped = false
        )

        val candidates = mutableListOf<PlannedAlarm>()
        for ((_, list) in expanded) {
            for (occ in list) {
                val leadMinutes = occ.alertMinutesBefore ?: continue
                val date = runCatching { LocalDate.parse(occ.date) }.getOrNull() ?: continue
                val startTime = runCatching { LocalTime.parse(occ.startTime) }.getOrNull() ?: continue
                val triggerDt = date.atTime(startTime).minusMinutes(leadMinutes.toLong())
                if (!triggerDt.isAfter(now)) continue

                val key = "${occ.taskId}|${occ.childId}|${occ.date}"
                val reqCode = ((key.hashCode() and 0x7FFFFFFF) % 1_000_000_000) + 10_000
                val epochMillis = triggerDt.atZone(zoneId).toInstant().toEpochMilli()
                candidates.add(
                    PlannedAlarm(
                        alarmKey = key,
                        requestCode = reqCode,
                        triggerEpochMillis = epochMillis,
                        triggerDateTimeIso = triggerDt.toString(),
                        occurrence = occ
                    )
                )
            }
        }

        return candidates
            .sortedWith(compareBy<PlannedAlarm> { it.triggerEpochMillis }.thenBy { it.alarmKey })
            .take(maxCount)
    }
}
