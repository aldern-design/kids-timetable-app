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
    val dedupKey: String,
    val requestCode: Int,
    val triggerEpochMillis: Long,
    val triggerDateTimeIso: String,
    val effectiveLeadMinutes: Int,
    val occurrence: ExpandedOccurrence
)

object AlertAndDragHelper {

    fun buildAlertDedupKey(
        taskId: String,
        childId: String,
        date: String,
        startTime: String,
        leadMinutes: Int
    ): String = "$taskId|$childId|$date|${TimeFormatter.normalizeHhMm(startTime, startTime)}|$leadMinutes"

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

    private val chineseCapableEnginePrefixes = listOf(
        "com.google.android.tts",
        "com.iflytek.",
        "com.xiaomi.",
        "com.miui.",
        "com.huawei.",
        "com.hihonor.",
        "com.oppo.",
        "com.coloros.",
        "com.heytap.",
        "com.vivo.",
        "com.samsung.SMT",
        "com.baidu.",
        "org.nobody.multitts"
    )

    fun isKnownChineseCapableEngine(packageName: String): Boolean {
        val clean = packageName.trim()
        if (clean.isEmpty()) return false
        return chineseCapableEnginePrefixes.any { prefix ->
            if (prefix.endsWith(".")) clean.startsWith(prefix, ignoreCase = true)
            else clean.equals(prefix, ignoreCase = true) || clean.startsWith("$prefix.", ignoreCase = true)
        }
    }

    /**
     * 按中文播报成功率排序本机候选 TTS 引擎：
     * 1) 系统默认引擎（已知包名时直接使用该包名，未知时先以 `null` 绑定系统默认）
     * 2) 已安装的常见中文语音引擎（Google、讯飞、小米、华为/荣耀、OPPO/ColorOS、vivo、三星、百度、MultiTTS 等）
     * 3) 本机其余已安装的 TTS 引擎（去重）
     */
    fun orderTtsEngineCandidates(
        defaultEnginePackage: String?,
        installedPackages: Collection<String>
    ): List<String?> {
        val normalizedInstalled = installedPackages
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val defaultPkg = defaultEnginePackage?.trim()?.takeIf { it.isNotEmpty() }

        val result = mutableListOf<String?>()
        val seenPackages = mutableSetOf<String>()

        if (defaultPkg != null) {
            result.add(defaultPkg)
            seenPackages.add(defaultPkg)
        } else {
            result.add(null)
        }

        for (prefix in chineseCapableEnginePrefixes) {
            for (pkg in normalizedInstalled) {
                val matches = if (prefix.endsWith(".")) {
                    pkg.startsWith(prefix, ignoreCase = true)
                } else {
                    pkg.equals(prefix, ignoreCase = true) || pkg.startsWith("$prefix.", ignoreCase = true)
                }
                if (matches && seenPackages.add(pkg)) {
                    result.add(pkg)
                }
            }
        }

        for (pkg in normalizedInstalled) {
            if (seenPackages.add(pkg)) {
                result.add(pkg)
            }
        }

        return result
    }

    /**
     * 生成简体中文 TTS 朗读文本（覆盖孩子昵称、自然口语时间、任务标题、负责人及备注）。
     */
    fun buildSpeechText(
        occurrence: ExpandedOccurrence,
        timeFormat: TimeDisplayFormat = TimeDisplayFormat.HOUR_24,
        isAlarmTrigger: Boolean = false
    ): String {
        val startStr = TimeFormatter.formatSpokenTime(occurrence.startTime, timeFormat)
        val endStr = TimeFormatter.formatSpokenTime(occurrence.endTime, timeFormat)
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

    private fun resolveDeviceChildFilter(persisted: PersistedAppState): String? {
        return when {
            persisted.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD &&
                persisted.cloudSession.accountRole == AccountRole.CHILD ->
                persisted.cloudSession.boundChildId
            persisted.deviceViewMode == DeviceViewMode.KIDS_MODE_ON_PARENT_DEVICE &&
                !persisted.lockedChildIdOnParentDevice.isNullOrBlank() ->
                persisted.lockedChildIdOnParentDevice
            else -> null
        }
    }

    /**
     * 计算未来 N 天内待触发的本地提醒闹钟列表（自动跳过已请假 SKIP 日程、遵循单次调课与分星期时段）。
     * - 支持“同分钟保存宽限窗口”（如 10:45:15 新建/编辑 10:45 日程，若未触发则立即安排在 2 秒后触发）
     * - 支持“提前量已过自动回退准点提醒”（如 10:42 新建 10:45 且设提前 5 分钟，自动回退为 10:45 准点提醒）
     */
    fun computeUpcomingAlarms(
        persisted: PersistedAppState,
        snapshot: FamilySnapshot,
        now: LocalDateTime,
        zoneId: ZoneId = ZoneId.systemDefault(),
        horizonDays: Long = 7L,
        maxCount: Int = 48,
        alreadyFiredKeys: Set<String> = emptySet()
    ): List<PlannedAlarm> {
        if (!persisted.deviceAlertsEnabled) return emptyList()

        val deviceChildFilter = resolveDeviceChildFilter(persisted)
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
                val configuredLead = occ.alertMinutesBefore ?: continue
                val date = runCatching { LocalDate.parse(occ.date) }.getOrNull() ?: continue
                val normalizedStart = TimeFormatter.normalizeHhMm(occ.startTime, "")
                val startTime = runCatching { LocalTime.parse(normalizedStart) }.getOrNull() ?: continue
                val startDt = date.atTime(startTime)
                val nominalTriggerDt = startDt.minusMinutes(configuredLead.toLong())
                val primaryDedupKey = buildAlertDedupKey(
                    taskId = occ.taskId,
                    childId = occ.childId,
                    date = occ.date,
                    startTime = normalizedStart,
                    leadMinutes = configuredLead
                )

                var chosenTriggerDt: LocalDateTime? = null
                var chosenDedupKey = primaryDedupKey
                var chosenLeadMinutes = configuredLead

                if (nominalTriggerDt.isAfter(now)) {
                    if (primaryDedupKey !in alreadyFiredKeys) {
                        chosenTriggerDt = nominalTriggerDt
                    }
                } else if (!now.isAfter(nominalTriggerDt.plusSeconds(59))) {
                    if (primaryDedupKey !in alreadyFiredKeys) {
                        chosenTriggerDt = now.plusSeconds(2)
                    }
                } else if (configuredLead > 0 && !now.isAfter(startDt.plusSeconds(59))) {
                    val startDedupKey = buildAlertDedupKey(
                        taskId = occ.taskId,
                        childId = occ.childId,
                        date = occ.date,
                        startTime = normalizedStart,
                        leadMinutes = 0
                    )
                    if (primaryDedupKey !in alreadyFiredKeys && startDedupKey !in alreadyFiredKeys) {
                        chosenDedupKey = startDedupKey
                        chosenLeadMinutes = 0
                        chosenTriggerDt = if (startDt.isAfter(now)) startDt else now.plusSeconds(2)
                    }
                }

                val finalTriggerDt = chosenTriggerDt ?: continue
                val reqCode = ((chosenDedupKey.hashCode() and 0x7FFFFFFF) % 1_000_000_000) + 10_000
                val epochMillis = finalTriggerDt.atZone(zoneId).toInstant().toEpochMilli()
                val effectiveOcc = if (chosenLeadMinutes == configuredLead && occ.startTime == normalizedStart) {
                    occ
                } else {
                    occ.copy(startTime = normalizedStart, alertMinutesBefore = chosenLeadMinutes)
                }
                candidates.add(
                    PlannedAlarm(
                        alarmKey = chosenDedupKey,
                        dedupKey = chosenDedupKey,
                        requestCode = reqCode,
                        triggerEpochMillis = epochMillis,
                        triggerDateTimeIso = finalTriggerDt.toString(),
                        effectiveLeadMinutes = chosenLeadMinutes,
                        occurrence = effectiveOcc
                    )
                )
            }
        }

        return candidates
            .sortedWith(compareBy<PlannedAlarm> { it.triggerEpochMillis }.thenBy { it.dedupKey })
            .take(maxCount)
    }

    /**
     * 前台打开应用时的秒级准点巡检：查找触发时间落在 [now - 85s, now] 且尚未在 FiredAlertLedger 标记过的提醒。
     */
    fun findDueForegroundAlarms(
        persisted: PersistedAppState,
        snapshot: FamilySnapshot,
        now: LocalDateTime,
        zoneId: ZoneId = ZoneId.systemDefault(),
        alreadyFiredKeys: Set<String> = emptySet()
    ): List<PlannedAlarm> {
        if (!persisted.deviceAlertsEnabled) return emptyList()

        val deviceChildFilter = resolveDeviceChildFilter(persisted)
        val today = now.toLocalDate()
        val expanded = ScheduleEngine.expandRange(
            snapshot = snapshot,
            startDate = today.minusDays(1),
            endDate = today.plusDays(1),
            childFilterId = deviceChildFilter,
            includeSkipped = false
        )

        val dueList = mutableListOf<PlannedAlarm>()
        for ((_, list) in expanded) {
            for (occ in list) {
                val configuredLead = occ.alertMinutesBefore ?: continue
                val date = runCatching { LocalDate.parse(occ.date) }.getOrNull() ?: continue
                val normalizedStart = TimeFormatter.normalizeHhMm(occ.startTime, "")
                val startTime = runCatching { LocalTime.parse(normalizedStart) }.getOrNull() ?: continue
                val startDt = date.atTime(startTime)
                val nominalTriggerDt = startDt.minusMinutes(configuredLead.toLong())
                val primaryDedupKey = buildAlertDedupKey(
                    taskId = occ.taskId,
                    childId = occ.childId,
                    date = occ.date,
                    startTime = normalizedStart,
                    leadMinutes = configuredLead
                )

                var matchedDt: LocalDateTime? = null
                var matchedKey = primaryDedupKey
                var matchedLead = configuredLead

                if (!now.isBefore(nominalTriggerDt) && !now.isAfter(nominalTriggerDt.plusSeconds(85))) {
                    if (primaryDedupKey !in alreadyFiredKeys) {
                        matchedDt = nominalTriggerDt
                    }
                } else if (configuredLead > 0 &&
                    !now.isBefore(startDt) &&
                    !now.isAfter(startDt.plusSeconds(85))
                ) {
                    val startDedupKey = buildAlertDedupKey(
                        taskId = occ.taskId,
                        childId = occ.childId,
                        date = occ.date,
                        startTime = normalizedStart,
                        leadMinutes = 0
                    )
                    if (primaryDedupKey !in alreadyFiredKeys && startDedupKey !in alreadyFiredKeys) {
                        matchedDt = startDt
                        matchedKey = startDedupKey
                        matchedLead = 0
                    }
                }

                val triggerDt = matchedDt ?: continue
                val reqCode = ((matchedKey.hashCode() and 0x7FFFFFFF) % 1_000_000_000) + 10_000
                val epochMillis = triggerDt.atZone(zoneId).toInstant().toEpochMilli()
                val effectiveOcc = occ.copy(
                    startTime = normalizedStart,
                    alertMinutesBefore = matchedLead
                )
                dueList.add(
                    PlannedAlarm(
                        alarmKey = matchedKey,
                        dedupKey = matchedKey,
                        requestCode = reqCode,
                        triggerEpochMillis = epochMillis,
                        triggerDateTimeIso = triggerDt.toString(),
                        effectiveLeadMinutes = matchedLead,
                        occurrence = effectiveOcc
                    )
                )
            }
        }

        return dueList.sortedWith(compareBy<PlannedAlarm> { it.triggerEpochMillis }.thenBy { it.dedupKey })
    }
}
