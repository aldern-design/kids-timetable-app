package com.kidstimetable.app.data

import com.kidstimetable.app.domain.TimeFormatter
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.DayTimeSlot
import com.kidstimetable.app.model.ExceptionType
import com.kidstimetable.app.model.Family
import com.kidstimetable.app.model.FamilySnapshot
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.model.ScheduleType
import com.kidstimetable.app.model.TaskException
import java.time.LocalDate

object LocalDemoSeed {
    const val DEMO_FAMILY_ID = "00000000-0000-0000-0000-000000000001"
    const val CHILD_LELE_ID = "00000000-0000-0000-0000-000000000101"
    const val CHILD_DUODUO_ID = "00000000-0000-0000-0000-000000000102"

    fun createSampleSnapshot(referenceDate: LocalDate = LocalDate.now()): FamilySnapshot {
        val monday = TimeFormatter.mondayOfWeek(referenceDate)
        val wednesday = monday.plusDays(2).toString()
        val friday = monday.plusDays(4).toString()
        val saturday = monday.plusDays(5).toString()

        val family = Family(
            id = DEMO_FAMILY_ID,
            name = "阳光幸福家",
            parentInviteCode = "PR-886699"
        )

        val children = listOf(
            ChildProfile(
                id = CHILD_LELE_ID,
                familyId = DEMO_FAMILY_ID,
                nickname = "乐乐",
                colorHex = "#2563EB",
                childInviteCode = "KD-LELE01",
                sortOrder = 0
            ),
            ChildProfile(
                id = CHILD_DUODUO_ID,
                familyId = DEMO_FAMILY_ID,
                nickname = "朵朵",
                colorHex = "#DB2777",
                childInviteCode = "KD-DUOD02",
                sortOrder = 1
            )
        )

        val swimTaskId = "00000000-0000-0000-0000-000000001002"

        val tasks = listOf(
            ScheduleTask(
                id = "00000000-0000-0000-0000-000000001001",
                familyId = DEMO_FAMILY_ID,
                title = "晨间洗漱与营养早餐",
                childIds = listOf(CHILD_LELE_ID, CHILD_DUODUO_ID),
                startTime = "07:30",
                endTime = "08:15",
                scheduleType = ScheduleType.WEEKLY,
                daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7),
                responsiblePerson = "妈妈准备",
                category = "生活",
                colorHex = "#D97706",
                notes = "早餐后检查水壶与红领巾"
            ),
            ScheduleTask(
                id = swimTaskId,
                familyId = DEMO_FAMILY_ID,
                title = "游泳体能训练课",
                childIds = listOf(CHILD_LELE_ID, CHILD_DUODUO_ID),
                startTime = "16:30",
                endTime = "17:30",
                scheduleType = ScheduleType.WEEKLY,
                daysOfWeek = setOf(1, 3, 5),
                responsiblePerson = "爸爸接送",
                category = "运动",
                colorHex = "#059669",
                notes = "带好泳镜、泳帽与干毛巾",
                alertMinutesBefore = 10,
                voiceReadoutEnabled = true
            ),
            ScheduleTask(
                id = "00000000-0000-0000-0000-000000001003",
                familyId = DEMO_FAMILY_ID,
                title = "钢琴练习与乐理",
                childIds = listOf(CHILD_DUODUO_ID),
                startTime = "19:00",
                endTime = "19:45",
                scheduleType = ScheduleType.WEEKLY,
                daysOfWeek = setOf(2, 4, 6),
                responsiblePerson = "妈妈陪练",
                category = "艺术",
                colorHex = "#DB2777",
                notes = "先慢练音阶10分钟再弹练习曲",
                alertMinutesBefore = 5,
                voiceReadoutEnabled = false
            ),
            ScheduleTask(
                id = "00000000-0000-0000-0000-000000001004",
                familyId = DEMO_FAMILY_ID,
                title = "少儿编程与科学实验",
                childIds = listOf(CHILD_LELE_ID),
                startTime = "10:00",
                endTime = "11:30",
                scheduleType = ScheduleType.WEEKLY,
                daysOfWeek = setOf(6, 7),
                dayTimeOverrides = mapOf(
                    6 to DayTimeSlot("10:00", "11:30"),
                    7 to DayTimeSlot("14:30", "16:00")
                ),
                responsiblePerson = "爸爸辅导",
                category = "学习",
                colorHex = "#2563EB",
                notes = "周末创客练习"
            ),
            ScheduleTask(
                id = "00000000-0000-0000-0000-000000001005",
                familyId = DEMO_FAMILY_ID,
                title = "亲子绘本与阅读时间",
                childIds = listOf(CHILD_LELE_ID, CHILD_DUODUO_ID),
                startTime = "20:15",
                endTime = "21:00",
                scheduleType = ScheduleType.WEEKLY,
                daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7),
                responsiblePerson = "爸妈轮流",
                category = "学习",
                colorHex = "#7C3AED",
                notes = "阅读后整理次日书包并准备就寝"
            ),
            ScheduleTask(
                id = "00000000-0000-0000-0000-000000001006",
                familyId = DEMO_FAMILY_ID,
                title = "市自然科技馆特展参观",
                childIds = listOf(CHILD_LELE_ID, CHILD_DUODUO_ID),
                startTime = "14:00",
                endTime = "16:30",
                scheduleType = ScheduleType.SINGLE_DATE,
                singleDate = saturday,
                responsiblePerson = "爸妈同行",
                category = "出行",
                colorHex = "#0891B2",
                notes = "凭预约码入馆，带保温水杯"
            )
        )

        val exceptions = listOf(
            TaskException(
                id = "00000000-0000-0000-0000-000000002001",
                familyId = DEMO_FAMILY_ID,
                taskId = swimTaskId,
                childId = CHILD_DUODUO_ID,
                exceptionDate = wednesday,
                type = ExceptionType.OVERRIDE,
                overrideStartTime = "17:00",
                overrideEndTime = "18:00",
                overrideResponsiblePerson = "妈妈接送（单次调课）",
                overrideNotes = "朵朵周三先涂氟检查，顺延半小时；乐乐照常 16:30 上课"
            ),
            TaskException(
                id = "00000000-0000-0000-0000-000000002002",
                familyId = DEMO_FAMILY_ID,
                taskId = swimTaskId,
                childId = CHILD_LELE_ID,
                exceptionDate = friday,
                type = ExceptionType.SKIP,
                overrideNotes = "乐乐周五参加学校足球友谊赛请假一次，朵朵照常上课"
            )
        )

        return FamilySnapshot(
            family = family,
            children = children,
            tasks = tasks,
            exceptions = exceptions,
            lastSyncedLabel = "本地体验数据已就绪"
        )
    }
}
