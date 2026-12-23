package com.kidstimetable.app.model

enum class AccountRole(val label: String) {
    PARENT("家长账号"),
    CHILD("儿童只读账号")
}

enum class DeviceViewMode(val label: String) {
    PARENT_MODE("家长模式"),
    KIDS_MODE_ON_PARENT_DEVICE("儿童模式")
}

enum class SyncBackendMode(val label: String) {
    LOCAL_DEMO("本机存储 · 文件同步"),
    SUPABASE_CLOUD("云端实时同步")
}

enum class TimeDisplayFormat(val label: String) {
    HOUR_24("24小时制"),
    HOUR_12("12小时制")
}

enum class CalendarViewType(val label: String) {
    DAY("日视图"),
    WEEK("周视图"),
    MONTH("月视图")
}

enum class ScheduleType(val label: String) {
    WEEKLY("每周重复"),
    SINGLE_DATE("单次日期")
}

enum class ExceptionType(val label: String) {
    SKIP("跳过本次"),
    OVERRIDE("单次调整")
}

data class Family(
    val id: String,
    val name: String,
    val parentInviteCode: String
)

data class ChildProfile(
    val id: String,
    val familyId: String,
    val nickname: String,
    val colorHex: String,
    val childInviteCode: String,
    val sortOrder: Int = 0
)

data class DayTimeSlot(
    val startTime: String,
    val endTime: String
)

data class ScheduleTask(
    val id: String,
    val familyId: String,
    val title: String,
    val childIds: List<String>,
    val startTime: String,
    val endTime: String,
    val scheduleType: ScheduleType,
    val daysOfWeek: Set<Int> = emptySet(),
    val dayTimeOverrides: Map<Int, DayTimeSlot> = emptyMap(),
    val singleDate: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val responsiblePerson: String = "",
    val category: String = "学习",
    val colorHex: String = "#2563EB",
    val notes: String = "",
    val alertMinutesBefore: Int? = null,
    val voiceReadoutEnabled: Boolean = false
)

data class TaskException(
    val id: String,
    val familyId: String,
    val taskId: String,
    val childId: String,
    val exceptionDate: String,
    val type: ExceptionType,
    val overrideStartTime: String? = null,
    val overrideEndTime: String? = null,
    val overrideResponsiblePerson: String? = null,
    val overrideNotes: String? = null
)

data class ExpandedOccurrence(
    val taskId: String,
    val childId: String,
    val childNickname: String,
    val childColorHex: String,
    val date: String,
    val title: String,
    val startTime: String,
    val endTime: String,
    val baseStartTime: String,
    val baseEndTime: String,
    val responsiblePerson: String,
    val category: String,
    val taskColorHex: String,
    val notes: String,
    val scheduleType: ScheduleType,
    val appliedException: TaskException? = null,
    val hasWeekdayTimeOverride: Boolean = false,
    val alertMinutesBefore: Int? = null,
    val voiceReadoutEnabled: Boolean = false
) {
    val startMinutesOfDay: Int
        get() = parseMinutesOfDay(startTime)

    val endMinutesOfDay: Int
        get() = parseMinutesOfDay(endTime)

    val isOverridden: Boolean
        get() = appliedException?.type == ExceptionType.OVERRIDE

    val isSkipped: Boolean
        get() = appliedException?.type == ExceptionType.SKIP

    companion object {
        fun parseMinutesOfDay(hhMm: String): Int {
            val parts = hhMm.trim().split(":")
            if (parts.size != 2) return 0
            val h = parts[0].toIntOrNull()?.coerceIn(0, 23) ?: 0
            val m = parts[1].toIntOrNull()?.coerceIn(0, 59) ?: 0
            return h * 60 + m
        }
    }
}

data class FamilySnapshot(
    val family: Family,
    val children: List<ChildProfile>,
    val tasks: List<ScheduleTask>,
    val exceptions: List<TaskException>,
    val lastSyncedLabel: String = "本地已保存"
)

data class CloudSession(
    val supabaseUrl: String = "",
    val supabaseAnonKey: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val userId: String = "",
    val userEmail: String = "",
    val familyId: String = "",
    val accountRole: AccountRole = AccountRole.PARENT,
    val boundChildId: String? = null
) {
    val isConfigured: Boolean
        get() = supabaseUrl.isNotBlank() && supabaseAnonKey.isNotBlank()

    val isAuthenticated: Boolean
        get() = isConfigured && accessToken.isNotBlank() && userId.isNotBlank()

    val hasJoinedFamily: Boolean
        get() = isAuthenticated && familyId.isNotBlank()
}

data class PinGuardState(
    val pinSalt: String = "",
    val pinHash: String = "",
    val failedAttempts: Int = 0,
    val lockoutUntilEpochMs: Long = 0L
) {
    val isPinSet: Boolean
        get() = pinSalt.isNotBlank() && pinHash.isNotBlank()
}

data class LocalTaskV12Meta(
    val dayTimeOverrides: Map<Int, DayTimeSlot> = emptyMap(),
    val alertMinutesBefore: Int? = null,
    val voiceReadoutEnabled: Boolean = false
)

data class PersistedAppState(
    val syncBackendMode: SyncBackendMode = SyncBackendMode.LOCAL_DEMO,
    val timeDisplayFormat: TimeDisplayFormat = TimeDisplayFormat.HOUR_24,
    val deviceViewMode: DeviceViewMode = DeviceViewMode.PARENT_MODE,
    val lockedChildIdOnParentDevice: String? = null,
    val selectedChildFilterId: String? = null,
    val deviceAlertsEnabled: Boolean = true,
    val deviceVoiceReadoutEnabled: Boolean = true,
    val pinGuard: PinGuardState = PinGuardState(),
    val cloudSession: CloudSession = CloudSession(),
    val localDemoSnapshot: FamilySnapshot,
    val cloudCachedSnapshot: FamilySnapshot? = null,
    val localTaskV12Meta: Map<String, LocalTaskV12Meta> = emptyMap()
)

object PresetPalette {
    val alertLeadOptions: List<Pair<Int?, String>> = listOf(
        null to "不提醒",
        0 to "准点提醒",
        5 to "提前 5 分钟",
        10 to "提前 10 分钟",
        15 to "提前 15 分钟",
        30 to "提前 30 分钟"
    )

    val childColors = listOf(
        "#2563EB" to "晴空蓝",
        "#DB2777" to "珊瑚粉",
        "#059669" to "翡翠绿",
        "#D97706" to "暖阳橙",
        "#7C3AED" to "薰衣草紫",
        "#0891B2" to "湖水青"
    )

    val categories = listOf(
        "学习" to "#2563EB",
        "运动" to "#059669",
        "艺术" to "#DB2777",
        "生活" to "#D97706",
        "出行" to "#0891B2",
        "休息" to "#7C3AED",
        "其他" to "#64748B"
    )

    val weekdayLabels = mapOf(
        1 to "周一",
        2 to "周二",
        3 to "周三",
        4 to "周四",
        5 to "周五",
        6 to "周六",
        7 to "周日"
    )
}
