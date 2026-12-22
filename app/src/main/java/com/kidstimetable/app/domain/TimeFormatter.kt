package com.kidstimetable.app.domain

import com.kidstimetable.app.model.CalendarViewType
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.PresetPalette
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.model.ScheduleType
import com.kidstimetable.app.model.TimeDisplayFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

object TimeFormatter {
    private val time24Regex = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$")
    private val flexibleTimeRegex = Regex("^(\\d{1,2}):(\\d{1,2})(?::\\d{1,2}(?:\\.\\d+)?)?$")
    private val isoDateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun isValidTime24(value: String): Boolean = time24Regex.matches(value.trim())

    fun isValidIsoDate(value: String): Boolean {
        val trimmed = value.trim()
        if (!isoDateRegex.matches(trimmed)) return false
        return runCatching { LocalDate.parse(trimmed) }.isSuccess
    }

    fun normalizeTime24(hour: Int, minute: Int): String {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        return "%02d:%02d".format(h, m)
    }

    /**
     * 规范化各种合法时间字符串（如 "16:30"、"8:05"、"09:15:00"、"00:00"）为标准 "HH:mm"，
     * 绝不会把有效非零时间误重置为 "00:00"；仅在空值或无法解析时返回 fallback。
     */
    fun normalizeHhMm(raw: String?, fallback: String = "08:00"): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return fallback
        val match = flexibleTimeRegex.matchEntire(trimmed) ?: return fallback
        val h = match.groupValues[1].toIntOrNull() ?: return fallback
        val m = match.groupValues[2].toIntOrNull() ?: return fallback
        if (h !in 0..23 || m !in 0..59) return fallback
        return normalizeTime24(h, m)
    }

    fun isValidTimeRange(startTime: String, endTime: String): Boolean {
        if (!isValidTime24(startTime) || !isValidTime24(endTime)) return false
        return parseMinutes(startTime) < parseMinutes(endTime)
    }

    fun parseMinutes(hhMm: String): Int {
        val normalized = normalizeHhMm(hhMm, "")
        val match = time24Regex.matchEntire(normalized) ?: return -1
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toInt()
        return hour * 60 + minute
    }

    /**
     * 将内部保存的 24 小时制 HH:mm 转换为用户偏好的显示格式，绝不改动底层数据。
     * 24小时制示例：07:30、18:00、00:05
     * 12小时制示例：上午 7:30、下午 6:00、上午 12:05、下午 12:00
     */
    fun formatTime(hhMm: String, format: TimeDisplayFormat): String {
        val normalized = normalizeHhMm(hhMm, "")
        val match = time24Regex.matchEntire(normalized) ?: return hhMm
        val hour24 = match.groupValues[1].toInt()
        val minuteStr = match.groupValues[2]

        return when (format) {
            TimeDisplayFormat.HOUR_24 -> "%02d:%s".format(hour24, minuteStr)
            TimeDisplayFormat.HOUR_12 -> {
                val period = if (hour24 < 12) "上午" else "下午"
                val hour12 = when {
                    hour24 == 0 -> 12
                    hour24 > 12 -> hour24 - 12
                    else -> hour24
                }
                "$period $hour12:$minuteStr"
            }
        }
    }

    fun formatHourSlot(hour24: Int, format: TimeDisplayFormat): String {
        val h = hour24.coerceIn(0, 23)
        return formatTime("%02d:00".format(h), format)
    }

    fun formatRange(startTime: String, endTime: String, format: TimeDisplayFormat): String {
        return "${formatTime(startTime, format)} - ${formatTime(endTime, format)}"
    }

    /**
     * 将 HH:mm 转为适合中文语音引擎自然播报的口语时间（避免英文冒号导致漏读或读成数字串）：
     * - 24小时制：16:00 -> "16点整"，16:30 -> "16点30分"，08:05 -> "8点05分"
     * - 12小时制：16:00 -> "下午4点整"，16:30 -> "下午4点30分"，08:05 -> "上午8点05分"
     */
    fun formatSpokenTime(hhMm: String, format: TimeDisplayFormat): String {
        val normalized = normalizeHhMm(hhMm, "")
        val match = time24Regex.matchEntire(normalized) ?: return hhMm
        val hour24 = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toInt()
        val minutePart = when {
            minute == 0 -> "整"
            minute < 10 -> "0${minute}分"
            else -> "${minute}分"
        }
        return when (format) {
            TimeDisplayFormat.HOUR_24 -> "${hour24}点${minutePart}"
            TimeDisplayFormat.HOUR_12 -> {
                val period = if (hour24 < 12) "上午" else "下午"
                val hour12 = when {
                    hour24 == 0 -> 12
                    hour24 > 12 -> hour24 - 12
                    else -> hour24
                }
                "${period}${hour12}点${minutePart}"
            }
        }
    }

    fun mondayOfWeek(date: LocalDate): LocalDate = date.with(DayOfWeek.MONDAY)

    fun weekDates(anchorDate: LocalDate): List<LocalDate> {
        val monday = mondayOfWeek(anchorDate)
        return (0L..6L).map { monday.plusDays(it) }
    }

    fun monthGridDates(yearMonth: YearMonth): List<LocalDate> {
        val firstOfMonth = yearMonth.atDay(1)
        val gridStart = firstOfMonth.with(DayOfWeek.MONDAY)
        val lastOfMonth = yearMonth.atEndOfMonth()
        val lastWeekSunday = if (lastOfMonth.dayOfWeek == DayOfWeek.SUNDAY) {
            lastOfMonth
        } else {
            lastOfMonth.plusWeeks(1).with(DayOfWeek.SUNDAY)
        }
        val dates = mutableListOf<LocalDate>()
        var cursor = gridStart
        while (!cursor.isAfter(lastWeekSunday)) {
            dates.add(cursor)
            cursor = cursor.plusDays(1)
        }
        return dates
    }

    fun weekdayChinese(dayOfWeekValue: Int): String {
        return PresetPalette.weekdayLabels[dayOfWeekValue] ?: "周一"
    }

    fun shortWeekdayChinese(dayOfWeekValue: Int): String {
        return when (dayOfWeekValue) {
            1 -> "一"
            2 -> "二"
            3 -> "三"
            4 -> "四"
            5 -> "五"
            6 -> "六"
            7 -> "日"
            else -> "一"
        }
    }

    fun timeSlotOptions(stepMinutes: Int = 15): List<String> {
        val safeStep = stepMinutes.coerceIn(5, 60)
        val slots = mutableListOf<String>()
        var total = 0
        while (total < 24 * 60) {
            slots.add(normalizeTime24(total / 60, total % 60))
            total += safeStep
        }
        if (slots.lastOrNull() != "23:59") {
            slots.add("23:59")
        }
        return slots
    }

    fun plusMinutesClamped(hhMm: String, deltaMinutes: Int = 60): String {
        val base = parseMinutes(hhMm)
        if (base < 0) return "17:00"
        val next = (base + deltaMinutes).coerceIn(15, 23 * 60 + 59)
        return normalizeTime24(next / 60, next % 60)
    }

    fun formatShortPeriodTitle(
        viewType: CalendarViewType,
        selectedDate: LocalDate,
        referenceYear: Int = LocalDate.now().year
    ): String {
        return when (viewType) {
            CalendarViewType.DAY -> {
                val prefix = if (selectedDate.year != referenceYear) "${selectedDate.year}年" else ""
                "$prefix${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 ${weekdayChinese(selectedDate.dayOfWeek.value)}"
            }
            CalendarViewType.WEEK -> formatChineseWeekRange(selectedDate)
            CalendarViewType.MONTH -> formatChineseMonth(YearMonth.from(selectedDate))
        }
    }

    fun summarizeChildrenSelection(children: List<ChildProfile>, selectedIds: Set<String>): String {
        if (children.isEmpty()) return "未添加孩子"
        val picked = children.filter { it.id in selectedIds }
        return when {
            picked.isEmpty() -> "请选择孩子"
            picked.size == children.size && children.size > 1 -> "全部孩子（${children.size}人）"
            picked.size <= 2 -> picked.joinToString("、") { it.nickname }
            else -> "${picked.take(2).joinToString("、") { it.nickname }} 等${picked.size}人"
        }
    }

    fun summarizeWeekdaysSelection(daysOfWeek: Set<Int>): String {
        val sorted = daysOfWeek.sorted()
        return when {
            sorted.isEmpty() -> "请选择星期"
            sorted == listOf(1, 2, 3, 4, 5, 6, 7) -> "每天"
            sorted == listOf(1, 2, 3, 4, 5) -> "工作日（周一至周五）"
            sorted == listOf(6, 7) -> "周末（周六、周日）"
            else -> sorted.joinToString("、") { weekdayChinese(it) }
        }
    }

    fun formatChineseDate(date: LocalDate): String {
        return "${date.year}年${date.monthValue}月${date.dayOfMonth}日 ${weekdayChinese(date.dayOfWeek.value)}"
    }

    fun formatChineseWeekRange(anchorDate: LocalDate): String {
        val dates = weekDates(anchorDate)
        val start = dates.first()
        val end = dates.last()
        return "${start.monthValue}月${start.dayOfMonth}日 - ${end.monthValue}月${end.dayOfMonth}日"
    }

    fun formatChineseMonth(yearMonth: YearMonth): String {
        return "${yearMonth.year}年${yearMonth.monthValue}月"
    }

    fun describeScheduleRule(
        task: ScheduleTask,
        format: TimeDisplayFormat = TimeDisplayFormat.HOUR_24
    ): String {
        return when (task.scheduleType) {
            ScheduleType.SINGLE_DATE -> "单次日期：${task.singleDate ?: "未指定"}"
            ScheduleType.WEEKLY -> {
                val sorted = task.daysOfWeek.sorted()
                val base = when {
                    sorted == listOf(1, 2, 3, 4, 5, 6, 7) -> "每天（周一至周日）"
                    sorted == listOf(1, 2, 3, 4, 5) -> "工作日（周一至周五）"
                    sorted == listOf(6, 7) -> "周末（周六、周日）"
                    sorted.isEmpty() -> "未选择重复星期"
                    else -> "每" + sorted.joinToString("、") { weekdayChinese(it) }
                }
                val bounds = buildList {
                    if (!task.startDate.isNullOrBlank()) add("自 ${task.startDate}")
                    if (!task.endDate.isNullOrBlank()) add("至 ${task.endDate}")
                }.joinToString(" ")
                val withBounds = if (bounds.isBlank()) base else "$base（$bounds）"
                val validOverrides = task.dayTimeOverrides
                    .filterKeys { it in task.daysOfWeek }
                    .toSortedMap()
                if (validOverrides.isEmpty()) {
                    withBounds
                } else {
                    val detail = validOverrides.entries.take(3).joinToString("，") { (dow, slot) ->
                        "${weekdayChinese(dow)} ${formatRange(slot.startTime, slot.endTime, format)}"
                    }
                    val suffix = if (validOverrides.size > 3) " 等" else ""
                    "$withBounds · 分日时段：$detail$suffix"
                }
            }
        }
    }

    fun formatAlertLabel(alertMinutesBefore: Int?, voiceReadoutEnabled: Boolean): String {
        if (alertMinutesBefore == null) return "不提醒"
        val base = if (alertMinutesBefore <= 0) "准点提醒" else "提前 ${alertMinutesBefore} 分钟"
        return if (voiceReadoutEnabled) "$base · 语音朗读" else base
    }
}
