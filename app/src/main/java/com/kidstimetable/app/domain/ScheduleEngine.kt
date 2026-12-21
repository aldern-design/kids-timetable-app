package com.kidstimetable.app.domain

import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.ExceptionType
import com.kidstimetable.app.model.ExpandedOccurrence
import com.kidstimetable.app.model.FamilySnapshot
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.model.ScheduleType
import com.kidstimetable.app.model.TaskException
import java.time.LocalDate
import java.time.YearMonth

object ScheduleEngine {

    fun expandForDate(
        snapshot: FamilySnapshot,
        date: LocalDate,
        childFilterId: String? = null,
        includeSkipped: Boolean = false
    ): List<ExpandedOccurrence> {
        return expandRange(
            snapshot = snapshot,
            startDate = date,
            endDate = date,
            childFilterId = childFilterId,
            includeSkipped = includeSkipped
        )[date.toString()].orEmpty()
    }

    fun expandForWeek(
        snapshot: FamilySnapshot,
        anchorDate: LocalDate,
        childFilterId: String? = null,
        includeSkipped: Boolean = false
    ): Map<String, List<ExpandedOccurrence>> {
        val dates = TimeFormatter.weekDates(anchorDate)
        return expandRange(
            snapshot = snapshot,
            startDate = dates.first(),
            endDate = dates.last(),
            childFilterId = childFilterId,
            includeSkipped = includeSkipped
        )
    }

    fun expandForMonth(
        snapshot: FamilySnapshot,
        yearMonth: YearMonth,
        childFilterId: String? = null,
        includeSkipped: Boolean = false
    ): Map<String, List<ExpandedOccurrence>> {
        val gridDates = TimeFormatter.monthGridDates(yearMonth)
        return expandRange(
            snapshot = snapshot,
            startDate = gridDates.first(),
            endDate = gridDates.last(),
            childFilterId = childFilterId,
            includeSkipped = includeSkipped
        )
    }

    fun expandRange(
        snapshot: FamilySnapshot,
        startDate: LocalDate,
        endDate: LocalDate,
        childFilterId: String? = null,
        includeSkipped: Boolean = false
    ): Map<String, List<ExpandedOccurrence>> {
        if (endDate.isBefore(startDate)) return emptyMap()

        val orderedChildren: List<ChildProfile> = snapshot.children.sortedWith(
            compareBy<ChildProfile> { it.sortOrder }.thenBy { it.nickname }
        )
        val childMap: Map<String, ChildProfile> = orderedChildren.associateBy { it.id }
        val childRank: Map<String, Int> = orderedChildren.mapIndexed { idx, c -> c.id to idx }.toMap()

        val exceptionMap: Map<Triple<String, String, String>, TaskException> =
            snapshot.exceptions.associateBy { Triple(it.taskId, it.childId, it.exceptionDate) }

        val result = linkedMapOf<String, List<ExpandedOccurrence>>()
        var cursor = startDate
        while (!cursor.isAfter(endDate)) {
            val isoDate = cursor.toString()
            val dow = cursor.dayOfWeek.value
            val dailyList = mutableListOf<ExpandedOccurrence>()

            for (task in snapshot.tasks) {
                if (!matchesDate(task, isoDate, dow)) continue

                val weekdaySlot = if (task.scheduleType == ScheduleType.WEEKLY) {
                    task.dayTimeOverrides[dow]?.takeIf {
                        TimeFormatter.isValidTimeRange(it.startTime, it.endTime)
                    }
                } else {
                    null
                }
                val baseStartForDay = weekdaySlot?.startTime ?: task.startTime
                val baseEndForDay = weekdaySlot?.endTime ?: task.endTime

                for (childId in task.childIds.distinct()) {
                    if (childFilterId != null && childId != childFilterId) continue
                    val child = childMap[childId] ?: continue

                    val exception = exceptionMap[Triple(task.id, childId, isoDate)]
                    if (exception?.type == ExceptionType.SKIP && !includeSkipped) {
                        continue
                    }

                    val effectiveStart = if (exception?.type == ExceptionType.OVERRIDE && !exception.overrideStartTime.isNullOrBlank()) {
                        exception.overrideStartTime
                    } else {
                        baseStartForDay
                    }

                    val effectiveEnd = if (exception?.type == ExceptionType.OVERRIDE && !exception.overrideEndTime.isNullOrBlank()) {
                        exception.overrideEndTime
                    } else {
                        baseEndForDay
                    }

                    val effectiveResponsible = if (exception?.type == ExceptionType.OVERRIDE && exception.overrideResponsiblePerson != null) {
                        exception.overrideResponsiblePerson
                    } else {
                        task.responsiblePerson
                    }

                    val effectiveNotes = if (exception?.type == ExceptionType.OVERRIDE && exception.overrideNotes != null) {
                        exception.overrideNotes
                    } else {
                        task.notes
                    }

                    dailyList.add(
                        ExpandedOccurrence(
                            taskId = task.id,
                            childId = child.id,
                            childNickname = child.nickname,
                            childColorHex = child.colorHex,
                            date = isoDate,
                            title = task.title,
                            startTime = effectiveStart,
                            endTime = effectiveEnd,
                            baseStartTime = baseStartForDay,
                            baseEndTime = baseEndForDay,
                            responsiblePerson = effectiveResponsible,
                            category = task.category,
                            taskColorHex = task.colorHex,
                            notes = effectiveNotes,
                            scheduleType = task.scheduleType,
                            appliedException = exception,
                            hasWeekdayTimeOverride = weekdaySlot != null,
                            alertMinutesBefore = task.alertMinutesBefore,
                            voiceReadoutEnabled = task.voiceReadoutEnabled
                        )
                    )
                }
            }

            dailyList.sortWith(
                compareBy<ExpandedOccurrence> { it.startMinutesOfDay }
                    .thenBy { it.endMinutesOfDay }
                    .thenBy { childRank[it.childId] ?: Int.MAX_VALUE }
                    .thenBy { it.title }
            )
            result[isoDate] = dailyList
            cursor = cursor.plusDays(1)
        }

        return result
    }

    private fun matchesDate(task: ScheduleTask, isoDate: String, dayOfWeekValue: Int): Boolean {
        return when (task.scheduleType) {
            ScheduleType.SINGLE_DATE -> task.singleDate == isoDate
            ScheduleType.WEEKLY -> {
                if (dayOfWeekValue !in task.daysOfWeek) return false
                val startBound = task.startDate?.takeIf { it.isNotBlank() }
                if (startBound != null && isoDate < startBound) return false
                val endBound = task.endDate?.takeIf { it.isNotBlank() }
                if (endBound != null && isoDate > endBound) return false
                true
            }
        }
    }
}
