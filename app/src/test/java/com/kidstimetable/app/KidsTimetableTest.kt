package com.kidstimetable.app

import com.kidstimetable.app.data.JsonCodec
import com.kidstimetable.app.data.JsonStateStore
import com.kidstimetable.app.data.LocalDemoSeed
import com.kidstimetable.app.data.TimetableController
import com.kidstimetable.app.domain.AlertAndDragHelper
import com.kidstimetable.app.domain.DragUpdateScope
import com.kidstimetable.app.domain.PinAndPermissionManager
import com.kidstimetable.app.domain.PinVerifyResult
import com.kidstimetable.app.domain.ScheduleEngine
import com.kidstimetable.app.domain.SnapTimeResult
import com.kidstimetable.app.domain.TimeFormatter
import com.kidstimetable.app.model.AccountRole
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.CloudSession
import com.kidstimetable.app.model.DayTimeSlot
import com.kidstimetable.app.model.DeviceViewMode
import com.kidstimetable.app.model.ExceptionType
import com.kidstimetable.app.model.Family
import com.kidstimetable.app.model.FamilySnapshot
import com.kidstimetable.app.model.PersistedAppState
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.model.ScheduleType
import com.kidstimetable.app.model.SyncBackendMode
import com.kidstimetable.app.model.TaskException
import com.kidstimetable.app.model.TimeDisplayFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

class KidsTimetableTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun weeklyRepeatingAndSingleDateExpansion_acrossDayWeekAndMonth() {
        val monday = LocalDate.of(2026, 12, 21) // 周一
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)

        val childA = ChildProfile("c1", "f1", "乐乐", "#2563EB", "KD-000001", 0)
        val weeklySwim = ScheduleTask(
            id = "t-swim",
            familyId = "f1",
            title = "游泳课",
            childIds = listOf("c1"),
            startTime = "16:30",
            endTime = "17:30",
            scheduleType = ScheduleType.WEEKLY,
            daysOfWeek = setOf(1, 3, 5), // 周一、周三、周五
            startDate = "2026-12-01",
            endDate = "2026-12-25" // 周五截止，12月28日不再出现
        )
        val museumTrip = ScheduleTask(
            id = "t-museum",
            familyId = "f1",
            title = "自然博物馆",
            childIds = listOf("c1"),
            startTime = "09:00",
            endTime = "11:30",
            scheduleType = ScheduleType.SINGLE_DATE,
            singleDate = "2026-12-26" // 周六单次
        )

        val snapshot = FamilySnapshot(
            family = Family("f1", "测试家庭", "PR-111111"),
            children = listOf(childA),
            tasks = listOf(weeklySwim, museumTrip),
            exceptions = emptyList()
        )

        // 1) 日视图验证
        assertEquals(1, ScheduleEngine.expandForDate(snapshot, monday).size)
        assertEquals(0, ScheduleEngine.expandForDate(snapshot, monday.plusDays(1)).size) // 周二无安排

        // 2) 周视图（周一..周日）验证
        val weekMap = ScheduleEngine.expandForWeek(snapshot, monday.plusDays(3))
        assertEquals(7, weekMap.size)
        assertEquals(1, weekMap["2026-12-21"]?.size) // 周一
        assertEquals(0, weekMap["2026-12-22"]?.size) // 周二
        assertEquals(1, weekMap["2026-12-23"]?.size) // 周三
        assertEquals(1, weekMap["2026-12-25"]?.size) // 周五
        assertEquals("自然博物馆", weekMap["2026-12-26"]?.single()?.title) // 周六单次
        assertEquals(0, weekMap["2026-12-27"]?.size) // 周日

        // 3) 月视图与日期边界（12月28日已超 endDate 2026-12-25）验证
        val monthMap = ScheduleEngine.expandForMonth(snapshot, YearMonth.of(2026, 12))
        assertTrue(monthMap.containsKey("2026-12-02")) // 12月第一个周三
        assertEquals(1, monthMap["2026-12-02"]?.size)
        assertEquals(0, monthMap["2026-12-28"]?.size) // 超过 endDate 不再展开
    }

    @Test
    fun multiChildSharedTask_singleChildSkipAndOverride_isolatedFromSiblingsAndFutureWeeks() {
        val family = Family("fam-1", "三宝之家", "PR-223344")
        val lele = ChildProfile("c-lele", "fam-1", "乐乐", "#2563EB", "KD-LELE", 0)
        val duoduo = ChildProfile("c-duoduo", "fam-1", "朵朵", "#DB2777", "KD-DUOD", 1)
        val guoguo = ChildProfile("c-guoguo", "fam-1", "果果", "#059669", "KD-GUOG", 2)

        val sharedTask = ScheduleTask(
            id = "task-shared-swim",
            familyId = "fam-1",
            title = "羽毛球集训",
            childIds = listOf(lele.id, duoduo.id, guoguo.id),
            startTime = "16:30",
            endTime = "17:30",
            scheduleType = ScheduleType.WEEKLY,
            daysOfWeek = setOf(1, 3, 5),
            responsiblePerson = "爸爸接送",
            notes = "带球拍与水杯"
        )

        val wedThisWeek = LocalDate.of(2026, 12, 23)
        val friThisWeek = LocalDate.of(2026, 12, 25)
        val wedNextWeek = LocalDate.of(2026, 12, 30)

        val skipLeleOnWed = TaskException(
            id = "ex-1",
            familyId = "fam-1",
            taskId = sharedTask.id,
            childId = lele.id,
            exceptionDate = wedThisWeek.toString(),
            type = ExceptionType.SKIP,
            overrideNotes = "乐乐校队比赛请假"
        )

        val overrideDuoduoOnWed = TaskException(
            id = "ex-2",
            familyId = "fam-1",
            taskId = sharedTask.id,
            childId = duoduo.id,
            exceptionDate = wedThisWeek.toString(),
            type = ExceptionType.OVERRIDE,
            overrideStartTime = "18:00",
            overrideEndTime = "19:00",
            overrideResponsiblePerson = "外婆接送",
            overrideNotes = "调至晚班"
        )

        val snapshot = FamilySnapshot(
            family = family,
            children = listOf(lele, duoduo, guoguo),
            tasks = listOf(sharedTask),
            exceptions = listOf(skipLeleOnWed, overrideDuoduoOnWed)
        )

        // 当周周三：乐乐被跳过，果果维持 16:30 爸爸接送，朵朵变为 18:00 外婆接送（按时间排序果果在前、朵朵在后）
        val wedOccurrences = ScheduleEngine.expandForDate(snapshot, wedThisWeek)
        assertEquals(2, wedOccurrences.size)

        val guoguoOcc = wedOccurrences[0]
        assertEquals(guoguo.id, guoguoOcc.childId)
        assertEquals("16:30", guoguoOcc.startTime)
        assertEquals("爸爸接送", guoguoOcc.responsiblePerson)
        assertFalse(guoguoOcc.isOverridden)

        val duoduoOcc = wedOccurrences[1]
        assertEquals(duoduo.id, duoduoOcc.childId)
        assertEquals("18:00", duoduoOcc.startTime)
        assertEquals("19:00", duoduoOcc.endTime)
        assertEquals("16:30", duoduoOcc.baseStartTime)
        assertEquals("外婆接送", duoduoOcc.responsiblePerson)
        assertEquals("调至晚班", duoduoOcc.notes)
        assertTrue(duoduoOcc.isOverridden)

        // 当周周五与下周周三：三个孩子全部恢复默认 16:30-17:30 爸爸接送
        val friOccurrences = ScheduleEngine.expandForDate(snapshot, friThisWeek)
        assertEquals(3, friOccurrences.size)
        assertTrue(friOccurrences.all { it.startTime == "16:30" && it.responsiblePerson == "爸爸接送" && !it.isOverridden })

        val nextWedOccurrences = ScheduleEngine.expandForDate(snapshot, wedNextWeek)
        assertEquals(3, nextWedOccurrences.size)
        assertTrue(nextWedOccurrences.all { it.startTime == "16:30" && it.responsiblePerson == "爸爸接送" })
    }

    @Test
    fun timeFormatter_24hAnd12hDisplay_neverMutatesStoredTime() {
        assertEquals("00:00", TimeFormatter.formatTime("00:00", TimeDisplayFormat.HOUR_24))
        assertEquals("上午 12:00", TimeFormatter.formatTime("00:00", TimeDisplayFormat.HOUR_12))

        assertEquals("07:30", TimeFormatter.formatTime("07:30", TimeDisplayFormat.HOUR_24))
        assertEquals("上午 7:30", TimeFormatter.formatTime("07:30", TimeDisplayFormat.HOUR_12))

        assertEquals("12:00", TimeFormatter.formatTime("12:00", TimeDisplayFormat.HOUR_24))
        assertEquals("下午 12:00", TimeFormatter.formatTime("12:00", TimeDisplayFormat.HOUR_12))

        assertEquals("18:00", TimeFormatter.formatTime("18:00", TimeDisplayFormat.HOUR_24))
        assertEquals("下午 6:00", TimeFormatter.formatTime("18:00", TimeDisplayFormat.HOUR_12))

        assertEquals("23:59", TimeFormatter.formatTime("23:59", TimeDisplayFormat.HOUR_24))
        assertEquals("下午 11:59", TimeFormatter.formatTime("23:59", TimeDisplayFormat.HOUR_12))

        val storeFile = File(tempFolder.newFolder(), "state.json")
        val controller = TimetableController(JsonStateStore(storeFile), initialDate = LocalDate.of(2026, 12, 21))
        try {
            val originalTimes = controller.uiState.value.activeSnapshot.tasks.map { it.id to (it.startTime to it.endTime) }
            assertEquals(TimeDisplayFormat.HOUR_24, controller.uiState.value.persisted.timeDisplayFormat)

            controller.toggleTimeDisplayFormat()
            assertEquals(TimeDisplayFormat.HOUR_12, controller.uiState.value.persisted.timeDisplayFormat)
            val after12hTimes = controller.uiState.value.activeSnapshot.tasks.map { it.id to (it.startTime to it.endTime) }
            assertEquals(originalTimes, after12hTimes)

            controller.toggleTimeDisplayFormat()
            assertEquals(TimeDisplayFormat.HOUR_24, controller.uiState.value.persisted.timeDisplayFormat)
            val after24hTimes = controller.uiState.value.activeSnapshot.tasks.map { it.id to (it.startTime to it.endTime) }
            assertEquals(originalTimes, after24hTimes)
        } finally {
            controller.close()
        }
    }

    @Test
    fun parentPinVerification_lockoutAfterFiveFailures_andRecoveryAfterCooldown() {
        assertFalse(PinAndPermissionManager.isValidPinFormat("123"))
        assertFalse(PinAndPermissionManager.isValidPinFormat("1234567"))
        assertFalse(PinAndPermissionManager.isValidPinFormat("12ab"))
        assertTrue(PinAndPermissionManager.isValidPinFormat("2580"))
        assertTrue(PinAndPermissionManager.isValidPinFormat("258096"))

        var guard = PinAndPermissionManager.createPinGuard("2580")
        val t0 = 1_000_000L

        // 前 4 次输错：返回剩余尝试次数
        for (attempt in 1..4) {
            val res = PinAndPermissionManager.verifyPin("9999", guard, t0 + attempt * 100L)
            assertTrue(res is PinVerifyResult.InvalidPin)
            val invalid = res as PinVerifyResult.InvalidPin
            assertEquals(5 - attempt, invalid.remainingAttempts)
            guard = invalid.updatedGuard
        }

        // 第 5 次输错：触发 30 秒锁定
        val fifth = PinAndPermissionManager.verifyPin("9999", guard, t0 + 500L)
        assertTrue(fifth is PinVerifyResult.LockedOut)
        guard = (fifth as PinVerifyResult.LockedOut).updatedGuard

        // 锁定期间即使输入正确密码也拒绝解锁
        val duringLockout = PinAndPermissionManager.verifyPin("2580", guard, t0 + 10_000L)
        assertTrue(duringLockout is PinVerifyResult.LockedOut)

        // 冷却 30 秒结束后输入正确密码：解锁成功并清零计数
        val afterCooldown = PinAndPermissionManager.verifyPin("2580", guard, t0 + 31_000L)
        assertTrue(afterCooldown is PinVerifyResult.Success)
        val cleanGuard = (afterCooldown as PinVerifyResult.Success).updatedGuard
        assertEquals(0, cleanGuard.failedAttempts)
        assertEquals(0L, cleanGuard.lockoutUntilEpochMs)
    }

    @Test
    fun permissionRules_parentDeviceKidsModeVsChildIndependentAccount() {
        val storeFile = File(tempFolder.newFolder(), "perm_state.json")
        val store = JsonStateStore(storeFile)
        val controller = TimetableController(store, initialDate = LocalDate.of(2026, 12, 21))

        try {
            // 1) 未设置 PIN 前不允许裸进同机儿童模式，防止无锁状态
            assertNotNull(controller.enterKidsModeOnDevice(LocalDemoSeed.CHILD_LELE_ID))

            // 2) 设置家长 PIN 后进入「乐乐」同机儿童模式
            assertNull(controller.configureParentPin(null, "1357"))
            assertNull(controller.enterKidsModeOnDevice(LocalDemoSeed.CHILD_LELE_ID))

            val kidsModeState = controller.uiState.value
            assertTrue(kidsModeState.permissions.isReadOnly)
            assertFalse(kidsModeState.permissions.canEditSchedule)
            assertTrue(kidsModeState.permissions.canUnlockParentModeWithPin)
            assertEquals(LocalDemoSeed.CHILD_LELE_ID, kidsModeState.permissions.effectiveChildFilterId)

            // 儿童模式下尝试新增或删除日程必须被拒绝
            val blockedSave = controller.saveScheduleTask(
                ScheduleTask(
                    id = "",
                    familyId = LocalDemoSeed.DEMO_FAMILY_ID,
                    title = "偷改游戏时间",
                    childIds = listOf(LocalDemoSeed.CHILD_LELE_ID),
                    startTime = "21:00",
                    endTime = "23:00",
                    scheduleType = ScheduleType.WEEKLY,
                    daysOfWeek = setOf(1, 2, 3, 4, 5)
                )
            )
            assertNotNull(blockedSave)

            // 错误 PIN 无法切回家长模式，正确 PIN 解锁成功
            assertNotNull(controller.unlockParentModeWithPin("0000"))
            assertTrue(controller.uiState.value.permissions.isReadOnly)
            assertNull(controller.unlockParentModeWithPin("1357"))
            assertFalse(controller.uiState.value.permissions.isReadOnly)
            assertTrue(controller.uiState.value.permissions.canEditSchedule)
        } finally {
            controller.close()
        }

        // 3) 儿童独立账号 (AccountRole.CHILD) 权限矩阵 + 旧版云状态升级自动归并至本机文件同步模式
        val demoSnap = LocalDemoSeed.createSampleSnapshot(LocalDate.of(2026, 12, 21))
        val legacyChildAccountState = PersistedAppState(
            syncBackendMode = SyncBackendMode.SUPABASE_CLOUD,
            pinGuard = PinAndPermissionManager.createPinGuard("1357"),
            cloudSession = CloudSession(
                supabaseUrl = "https://example.supabase.co",
                supabaseAnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.example_anon_key",
                accessToken = "offline-jwt-token",
                userId = "child-user-99",
                userEmail = "duoduo@example.com",
                familyId = demoSnap.family.id,
                accountRole = AccountRole.CHILD,
                boundChildId = LocalDemoSeed.CHILD_DUODUO_ID
            ),
            localDemoSnapshot = demoSnap,
            cloudCachedSnapshot = demoSnap
        )
        val childPerms = PinAndPermissionManager.resolvePermissions(legacyChildAccountState)
        assertTrue(childPerms.isChildIndependentAccount)
        assertTrue(childPerms.isReadOnly)
        assertFalse(childPerms.canEditSchedule)
        assertFalse(childPerms.canManageFamilyAndPin)
        assertFalse(childPerms.canUnlockParentModeWithPin)
        assertEquals(LocalDemoSeed.CHILD_DUODUO_ID, childPerms.effectiveChildFilterId)

        val childAccountFile = File(tempFolder.newFolder(), "child_account.json")
        val childAccountStore = JsonStateStore(childAccountFile)
        childAccountStore.save(legacyChildAccountState)
        val loadedChildState = childAccountStore.loadOrDefault()
        assertEquals(SyncBackendMode.LOCAL_DEMO, loadedChildState.syncBackendMode)
    }

    @Test
    fun jsonCodecAndFileStore_supabasePayloadAndOfflineCacheRoundTrip() {
        val refDate = LocalDate.of(2026, 12, 21)
        val sample = LocalDemoSeed.createSampleSnapshot(refDate)

        // 验证 Supabase PostgREST 行协议往返无损
        val encodedTask = JsonCodec.encodeTaskRow(sample.tasks.first())
        assertTrue(encodedTask.has("days_of_week"))
        assertTrue(encodedTask.has("child_ids"))
        assertEquals(sample.tasks.first(), JsonCodec.decodeTaskRow(encodedTask))

        val encodedEx = JsonCodec.encodeExceptionRow(sample.exceptions.first())
        assertEquals("OVERRIDE", encodedEx.getString("exception_type"))
        assertEquals(sample.exceptions.first(), JsonCodec.decodeExceptionRow(encodedEx))

        // 验证旧版 SUPABASE_CLOUD 缓存写入磁盘后重新读取时无损迁移至 LOCAL_DEMO 并将 cloudCachedSnapshot 提升为主快照
        val cacheFile = File(tempFolder.newFolder(), "offline_cache.json")
        val store = JsonStateStore(cacheFile)
        val stateToSave = PersistedAppState(
            syncBackendMode = SyncBackendMode.SUPABASE_CLOUD,
            timeDisplayFormat = TimeDisplayFormat.HOUR_12,
            pinGuard = PinAndPermissionManager.createPinGuard("8866"),
            cloudSession = CloudSession(
                supabaseUrl = "https://demo-family.supabase.co",
                supabaseAnonKey = "anon_public_key_12345678901234567890",
                accessToken = "token_abc",
                refreshToken = "refresh_xyz",
                userId = "parent-uid-1",
                userEmail = "mama@example.com",
                familyId = sample.family.id,
                accountRole = AccountRole.PARENT
            ),
            localDemoSnapshot = LocalDemoSeed.createSampleSnapshot(refDate).copy(
                family = Family("old-demo", "初始未改模板", "PR-OLD")
            ),
            cloudCachedSnapshot = sample.copy(lastSyncedLabel = "云端已同步 12:00:00")
        )
        store.save(stateToSave)

        val reloaded = store.loadOrDefault(refDate)
        assertEquals(SyncBackendMode.LOCAL_DEMO, reloaded.syncBackendMode)
        assertEquals(TimeDisplayFormat.HOUR_12, reloaded.timeDisplayFormat)
        assertEquals("mama@example.com", reloaded.cloudSession.userEmail)
        assertEquals(sample.family, reloaded.localDemoSnapshot.family)
        assertEquals(sample.children, reloaded.localDemoSnapshot.children)
        assertEquals(sample.tasks, reloaded.localDemoSnapshot.tasks)
        assertEquals(sample.exceptions, reloaded.localDemoSnapshot.exceptions)
        assertEquals("云端已同步 12:00:00", reloaded.localDemoSnapshot.lastSyncedLabel)
    }

    @Test
    fun progressiveDisclosureHelpers_andCompactUiDefaults() {
        val slots = TimeFormatter.timeSlotOptions(15)
        assertEquals("00:00", slots.first())
        assertTrue(slots.contains("16:30"))
        assertTrue(slots.contains("23:45"))
        assertEquals("23:59", slots.last())

        assertEquals("17:00", TimeFormatter.plusMinutesClamped("16:00", 60))
        assertEquals("23:59", TimeFormatter.plusMinutesClamped("23:30", 60))

        val children = listOf(
            ChildProfile("c1", "f1", "乐乐", "#2563EB", "KD-1", 0),
            ChildProfile("c2", "f1", "朵朵", "#DB2777", "KD-2", 1),
            ChildProfile("c3", "f1", "果果", "#059669", "KD-3", 2)
        )
        assertEquals("请选择孩子", TimeFormatter.summarizeChildrenSelection(children, emptySet()))
        assertEquals("乐乐", TimeFormatter.summarizeChildrenSelection(children, setOf("c1")))
        assertEquals("乐乐、朵朵", TimeFormatter.summarizeChildrenSelection(children, setOf("c1", "c2")))
        assertEquals("全部孩子（3人）", TimeFormatter.summarizeChildrenSelection(children, setOf("c1", "c2", "c3")))
        assertEquals("乐乐、朵朵 等3人", TimeFormatter.summarizeChildrenSelection(children + ChildProfile("c4", "f1", "小宝", "#D97706", "KD-4", 3), setOf("c1", "c2", "c3")))

        assertEquals("每天", TimeFormatter.summarizeWeekdaysSelection(setOf(1, 2, 3, 4, 5, 6, 7)))
        assertEquals("工作日（周一至周五）", TimeFormatter.summarizeWeekdaysSelection(setOf(1, 2, 3, 4, 5)))
        assertEquals("周末（周六、周日）", TimeFormatter.summarizeWeekdaysSelection(setOf(6, 7)))
        assertEquals("周一、周三、周五", TimeFormatter.summarizeWeekdaysSelection(setOf(5, 1, 3)))

        val storeFile = File(tempFolder.newFolder(), "ui_defaults.json")
        val controller = TimetableController(JsonStateStore(storeFile), initialDate = LocalDate.of(2026, 12, 21))
        try {
            assertFalse(controller.uiState.value.showAll24Hours)
            assertFalse(controller.uiState.value.useGridInPhoneWeekView)

            controller.toggleShowAll24Hours()
            assertTrue(controller.uiState.value.showAll24Hours)

            controller.togglePhoneWeekLayout()
            assertTrue(controller.uiState.value.useGridInPhoneWeekView)
        } finally {
            controller.close()
        }
    }

    @Test
    fun weeklyTask_perWeekdayCustomTimeSlots_andOverridePrecedence() {
        val child = ChildProfile("c1", "f1", "乐乐", "#2563EB", "KD-1", 0)
        val multiSlotTask = ScheduleTask(
            id = "t-soccer",
            familyId = "f1",
            title = "足球训练",
            childIds = listOf("c1"),
            startTime = "16:00",
            endTime = "17:00",
            scheduleType = ScheduleType.WEEKLY,
            daysOfWeek = setOf(1, 3, 6), // 周一、周三、周六不同时间
            dayTimeOverrides = mapOf(
                1 to DayTimeSlot("16:30", "17:30"),
                3 to DayTimeSlot("17:15", "18:15"),
                6 to DayTimeSlot("09:30", "11:00")
            ),
            alertMinutesBefore = 15,
            voiceReadoutEnabled = true
        )
        // 周六临时调课到下午：单日例外优先级高于按星期设置的时间
        val satOverride = TaskException(
            id = "ex-sat",
            familyId = "f1",
            taskId = "t-soccer",
            childId = "c1",
            exceptionDate = "2026-12-26",
            type = ExceptionType.OVERRIDE,
            overrideStartTime = "15:00",
            overrideEndTime = "16:30"
        )
        val snap = FamilySnapshot(
            family = Family("f1", "测试家庭", "PR-100"),
            children = listOf(child),
            tasks = listOf(multiSlotTask),
            exceptions = listOf(satOverride)
        )

        val monOcc = ScheduleEngine.expandForDate(snapshot = snap, date = LocalDate.of(2026, 12, 21)).single()
        assertEquals("16:30", monOcc.startTime)
        assertEquals("17:30", monOcc.endTime)
        assertTrue(monOcc.hasWeekdayTimeOverride)
        assertEquals(15, monOcc.alertMinutesBefore)
        assertTrue(monOcc.voiceReadoutEnabled)

        val wedOcc = ScheduleEngine.expandForDate(snapshot = snap, date = LocalDate.of(2026, 12, 23)).single()
        assertEquals("17:15", wedOcc.startTime)
        assertEquals("18:15", wedOcc.endTime)

        val satThisWeek = ScheduleEngine.expandForDate(snapshot = snap, date = LocalDate.of(2026, 12, 26)).single()
        assertEquals("15:00", satThisWeek.startTime)
        assertEquals("16:30", satThisWeek.endTime)
        assertEquals("09:30", satThisWeek.baseStartTime)
        assertEquals("11:00", satThisWeek.baseEndTime)
        assertTrue(satThisWeek.isOverridden)

        // 下周六无单次例外，恢复周六专属时段 09:30-11:00
        val satNextWeek = ScheduleEngine.expandForDate(snapshot = snap, date = LocalDate.of(2027, 1, 2)).single()
        assertEquals("09:30", satNextWeek.startTime)
        assertEquals("11:00", satNextWeek.endTime)
        assertFalse(satNextWeek.isOverridden)

        // 验证 JSON 行序列化无损保留 day_time_overrides / alert_minutes_before / voice_readout_enabled
        val encoded = JsonCodec.encodeTaskRow(multiSlotTask)
        val decoded = JsonCodec.decodeTaskRow(encoded)
        assertEquals(multiSlotTask, decoded)
    }

    @Test
    fun dayViewDragSnapAfterPrevious_preservesDuration_clampsMidnight_andUpdatesSingleOrWeeklyScope() {
        val monday = LocalDate.of(2026, 12, 21)
        val storeFile = File(tempFolder.newFolder(), "drag_state.json")
        val controller = TimetableController(JsonStateStore(storeFile), initialDate = monday)

        try {
            val dayItems = ScheduleEngine.expandForDate(controller.uiState.value.activeSnapshot, monday)
            val breakfast = dayItems.first { it.startTime == "07:30" } // 07:30 - 08:15
            val swimLele = dayItems.first { it.title.contains("游泳") && it.childId == LocalDemoSeed.CHILD_LELE_ID } // 16:30 - 17:30 (60m)

            // 1) 计算拖拽衔接：将 60 分钟游泳课拖到 07:30-08:15 早餐之后 -> 08:15-09:15
            val snapRes = AlertAndDragHelper.computeSnapAfterPrevious(moved = swimLele, previousAbove = breakfast)
            assertTrue(snapRes is SnapTimeResult.Success)
            val success = snapRes as SnapTimeResult.Success
            assertEquals("08:15", success.newStartTime)
            assertEquals("09:15", success.newEndTime)

            val rawSwim = controller.uiState.value.activeSnapshot.tasks.first { it.id == swimLele.taskId }
            assertEquals(DragUpdateScope.NEEDS_USER_SCOPE_CHOICE, AlertAndDragHelper.resolveDragScope(rawSwim, swimLele))

            // 2) 选择“仅调整当天”：仅乐乐周一变为 08:00-09:00，朵朵与下周一不受影响
            assertNull(controller.applyDraggedOccurrenceTime(swimLele, "08:00", "09:00", singleDateOnly = true))
            val updatedMon = ScheduleEngine.expandForDate(controller.uiState.value.activeSnapshot, monday)
            val leleUpdated = updatedMon.first { it.taskId == swimLele.taskId && it.childId == LocalDemoSeed.CHILD_LELE_ID }
            val duoduoSameDay = updatedMon.first { it.taskId == swimLele.taskId && it.childId == LocalDemoSeed.CHILD_DUODUO_ID }
            assertEquals("08:00", leleUpdated.startTime)
            assertTrue(leleUpdated.isOverridden)
            assertEquals("16:30", duoduoSameDay.startTime)

            // 3) 选择“修改每周一固定时间”：周一变为 09:00-10:00，周三仍保持 16:30-17:30
            assertNull(controller.applyDraggedOccurrenceTime(leleUpdated, "09:00", "10:00", singleDateOnly = false))
            val nextMon = ScheduleEngine.expandForDate(controller.uiState.value.activeSnapshot, monday.plusWeeks(1))
                .filter { it.taskId == swimLele.taskId }
            assertTrue(nextMon.all { it.startTime == "09:00" && it.endTime == "10:00" })
            val wedSameWeek = ScheduleEngine.expandForDate(controller.uiState.value.activeSnapshot, monday.plusDays(2))
                .first { it.taskId == swimLele.taskId && it.childId == LocalDemoSeed.CHILD_LELE_ID }
            assertEquals("16:30", wedSameWeek.startTime)

            // 4) 午夜边界保护：23:55 之后结束的任务拒绝顺延，23:20 结束的任务顺延截断至 23:59
            val latePrev = breakfast.copy(startTime = "23:00", endTime = "23:20")
            val clamped = AlertAndDragHelper.computeSnapAfterPrevious(swimLele, latePrev) as SnapTimeResult.Success
            assertEquals("23:20", clamped.newStartTime)
            assertEquals("23:59", clamped.newEndTime)

            val midnightPrev = breakfast.copy(startTime = "23:30", endTime = "23:58")
            assertTrue(AlertAndDragHelper.computeSnapAfterPrevious(swimLele, midnightPrev) is SnapTimeResult.Error)
        } finally {
            controller.close()
        }
    }

    @Test
    fun chineseTtsSpeechScript_andUpcomingAlarmPlanning() {
        val monday = LocalDate.of(2026, 12, 21)
        val sample = LocalDemoSeed.createSampleSnapshot(monday)
        val swimOcc = ScheduleEngine.expandForDate(sample, monday)
            .first { it.title.contains("游泳") && it.childId == LocalDemoSeed.CHILD_LELE_ID }

        // 验证中文语音朗读脚本同时包含孩子昵称、自然口语报时、标题、负责人及备注（24h 与 12h）
        val alarmSpeech = AlertAndDragHelper.buildSpeechText(
            swimOcc,
            timeFormat = TimeDisplayFormat.HOUR_24,
            isAlarmTrigger = true
        )
        assertTrue(alarmSpeech.contains("乐乐"))
        assertTrue(alarmSpeech.contains("距离开始还有10分钟"))
        assertTrue(alarmSpeech.contains("16点30分"))
        assertTrue(alarmSpeech.contains("游泳体能训练课"))
        assertTrue(alarmSpeech.contains("爸爸接送"))
        assertTrue(alarmSpeech.contains("备注：带好泳镜、泳帽与干毛巾"))

        val tapSpeech24 = AlertAndDragHelper.buildSpeechText(
            swimOcc,
            timeFormat = TimeDisplayFormat.HOUR_24,
            isAlarmTrigger = false
        )
        assertTrue(tapSpeech24.contains("16点30分至17点30分"))
        assertTrue(tapSpeech24.contains("备注：带好泳镜、泳帽与干毛巾"))

        val tapSpeech12 = AlertAndDragHelper.buildSpeechText(
            swimOcc.copy(startTime = "08:05", endTime = "16:00"),
            timeFormat = TimeDisplayFormat.HOUR_12,
            isAlarmTrigger = false
        )
        assertTrue(tapSpeech12.contains("上午8点05分至下午4点整"))

        // 验证多引擎候选排序：先尝试系统默认，再优先排中文语音引擎（讯飞/Google/品牌自带），最后其余引擎并自动去重
        val orderedWithUnknownDefault = AlertAndDragHelper.orderTtsEngineCandidates(
            defaultEnginePackage = null,
            installedPackages = listOf(
                "com.example.englishonly.tts",
                "com.xiaomi.mibrain.speech",
                "com.google.android.tts",
                "com.iflytek.speechcloud"
            )
        )
        assertEquals(
            listOf<String?>(
                null,
                "com.google.android.tts",
                "com.iflytek.speechcloud",
                "com.xiaomi.mibrain.speech",
                "com.example.englishonly.tts"
            ),
            orderedWithUnknownDefault
        )

        val orderedWithExplicitDefault = AlertAndDragHelper.orderTtsEngineCandidates(
            defaultEnginePackage = "com.example.englishonly.tts",
            installedPackages = listOf(
                "com.example.englishonly.tts",
                "com.samsung.SMT",
                "com.google.android.tts"
            )
        )
        assertEquals(
            listOf<String?>(
                "com.example.englishonly.tts",
                "com.google.android.tts",
                "com.samsung.SMT"
            ),
            orderedWithExplicitDefault
        )

        // 验证未来提醒规划：周一 15:00 时，16:30 游泳课（提前 10 分钟 -> 16:20 触发）应排入队列
        val now = LocalDateTime.of(2026, 12, 21, 15, 0)
        val parentState = PersistedAppState(localDemoSnapshot = sample)
        val parentAlarms = AlertAndDragHelper.computeUpcomingAlarms(parentState, sample, now)
        assertTrue(parentAlarms.isNotEmpty())
        val firstSwimAlarm = parentAlarms.first { it.occurrence.date == "2026-12-21" && it.occurrence.childId == LocalDemoSeed.CHILD_LELE_ID }
        assertTrue(firstSwimAlarm.occurrence.title.contains("游泳"))

        // 若处于「朵朵」儿童只读模式，则只为朵朵本人规划提醒，不混入其他孩子无该安排的项
        val duoduoKidsMode = parentState.copy(
            deviceViewMode = DeviceViewMode.KIDS_MODE_ON_PARENT_DEVICE,
            lockedChildIdOnParentDevice = LocalDemoSeed.CHILD_DUODUO_ID
        )
        val duoduoAlarms = AlertAndDragHelper.computeUpcomingAlarms(duoduoKidsMode, sample, now)
        assertTrue(duoduoAlarms.all { it.occurrence.childId == LocalDemoSeed.CHILD_DUODUO_ID })

        // 关闭本机提醒开关后，规划列表应为空
        val mutedState = parentState.copy(deviceAlertsEnabled = false)
        assertTrue(AlertAndDragHelper.computeUpcomingAlarms(mutedState, sample, now).isEmpty())
    }

    @Test
    fun exactStartAlertGraceWindow_pastLeadFallback_timeNormalization_andLegacyCloudMetaRestore() {
        // 1) 验证时间规范化保留任务真实起止时间，绝不把有效时间重置为 00:00
        assertEquals("16:30", TimeFormatter.normalizeHhMm("16:30", "08:00"))
        assertEquals("08:05", TimeFormatter.normalizeHhMm("8:05", "16:00"))
        assertEquals("09:15", TimeFormatter.normalizeHhMm("09:15:00", "16:00"))
        assertEquals("00:00", TimeFormatter.normalizeHhMm("00:00", "16:00"))
        assertEquals("16:00", TimeFormatter.normalizeHhMm("bad-input", "16:00"))

        val child = ChildProfile("c1", "f1", "乐乐", "#2563EB", "KD-1", 0)
        val onTimeTask = ScheduleTask(
            id = "t-ontime",
            familyId = "f1",
            title = "英语绘本跟读",
            childIds = listOf("c1"),
            startTime = "10:45",
            endTime = "11:15",
            scheduleType = ScheduleType.SINGLE_DATE,
            singleDate = "2026-12-21",
            alertMinutesBefore = 0,
            voiceReadoutEnabled = true
        )
        val snapOnTime = FamilySnapshot(
            family = Family("f1", "测试家庭", "PR-100"),
            children = listOf(child),
            tasks = listOf(onTimeTask),
            exceptions = emptyList()
        )
        val persistedOnTime = PersistedAppState(localDemoSnapshot = snapOnTime)

        // 2) 同分钟宽限：用户在 10:45:15 刚刚保存或打开一个 10:45 准点提醒任务，仍须排入提醒并触发前台巡检
        val nowSameMinute = LocalDateTime.of(2026, 12, 21, 10, 45, 15)
        val plannedSameMin = AlertAndDragHelper.computeUpcomingAlarms(
            persisted = persistedOnTime,
            snapshot = snapOnTime,
            now = nowSameMinute
        )
        assertEquals(1, plannedSameMin.size)
        val expectedKey0 = "t-ontime|c1|2026-12-21|10:45|0"
        assertEquals(expectedKey0, plannedSameMin.single().dedupKey)
        assertEquals(0, plannedSameMin.single().effectiveLeadMinutes)

        val dueForeground = AlertAndDragHelper.findDueForegroundAlarms(
            persisted = persistedOnTime,
            snapshot = snapOnTime,
            now = nowSameMinute
        )
        assertEquals(1, dueForeground.size)
        assertEquals(expectedKey0, dueForeground.single().dedupKey)

        // 一旦去重账本标记该键已触发，闹钟规划与前台巡检均跳过，不会同分钟反复播报
        assertTrue(
            AlertAndDragHelper.computeUpcomingAlarms(
                persisted = persistedOnTime,
                snapshot = snapOnTime,
                now = nowSameMinute,
                alreadyFiredKeys = setOf(expectedKey0)
            ).isEmpty()
        )
        assertTrue(
            AlertAndDragHelper.findDueForegroundAlarms(
                persisted = persistedOnTime,
                snapshot = snapOnTime,
                now = nowSameMinute,
                alreadyFiredKeys = setOf(expectedKey0)
            ).isEmpty()
        )

        // 3) 提前量已过但开始时刻未到：10:42 保存了 10:45 开始且设为“提前 5 分钟（10:40）”的日程 -> 自动回退在 10:45 准点提醒
        val leadTask = onTimeTask.copy(id = "t-lead", alertMinutesBefore = 5)
        val snapLead = snapOnTime.copy(tasks = listOf(leadTask))
        val persistedLead = PersistedAppState(localDemoSnapshot = snapLead)
        val nowAfterLeadBeforeStart = LocalDateTime.of(2026, 12, 21, 10, 42, 0)
        val fallbackPlanned = AlertAndDragHelper.computeUpcomingAlarms(
            persisted = persistedLead,
            snapshot = snapLead,
            now = nowAfterLeadBeforeStart
        )
        assertEquals(1, fallbackPlanned.size)
        assertEquals("t-lead|c1|2026-12-21|10:45|0", fallbackPlanned.single().dedupKey)
        assertEquals(0, fallbackPlanned.single().effectiveLeadMinutes)

        // 4) 单次日程先拖拽产生 OVERRIDE 时间例外，后编辑整个任务修改起止时间 -> 自动清除旧的时间覆盖，生效新起止时间
        val storeFile = File(tempFolder.newFolder(), "single_edit_override.json")
        val controller = TimetableController(JsonStateStore(storeFile), initialDate = LocalDate.of(2026, 12, 21))
        try {
            val demoSnap = controller.uiState.value.activeSnapshot
            val demoChildId = demoSnap.children.first().id
            val demoSingleTask = onTimeTask.copy(
                id = "t-single-demo",
                familyId = demoSnap.family.id,
                childIds = listOf(demoChildId)
            )
            assertNull(controller.saveScheduleTask(demoSingleTask))
            assertNull(
                controller.saveSingleOccurrenceException(
                    taskId = demoSingleTask.id,
                    childId = demoChildId,
                    date = "2026-12-21",
                    type = ExceptionType.OVERRIDE,
                    overrideStartTime = "14:00",
                    overrideEndTime = "14:30"
                )
            )
            val afterOverride = ScheduleEngine.expandForDate(
                controller.uiState.value.activeSnapshot,
                LocalDate.of(2026, 12, 21)
            ).first { it.taskId == demoSingleTask.id }
            assertEquals("14:00", afterOverride.startTime)

            assertNull(
                controller.saveScheduleTask(
                    demoSingleTask.copy(startTime = "15:20", endTime = "16:10")
                )
            )
            val afterWholeEdit = ScheduleEngine.expandForDate(
                controller.uiState.value.activeSnapshot,
                LocalDate.of(2026, 12, 21)
            ).first { it.taskId == demoSingleTask.id }
            assertEquals("15:20", afterWholeEdit.startTime)
            assertEquals("16:10", afterWholeEdit.endTime)
            assertFalse(afterWholeEdit.isOverridden)
        } finally {
            controller.close()
        }

        // 5) 旧版 Supabase 表结构未包含 alert_minutes_before 列时，拉取云端快照应保留本机保存的提醒配置；显式 null 则保持不提醒
        val fullRow = JsonCodec.encodeTaskRow(leadTask)
        val legacyCloudRow = org.json.JSONObject(fullRow.toString()).apply {
            remove("alert_minutes_before")
            remove("voice_readout_enabled")
            remove("day_time_overrides")
        }
        val fallbackMap = mapOf(
            leadTask.id to com.kidstimetable.app.model.LocalTaskV12Meta(
                dayTimeOverrides = emptyMap(),
                alertMinutesBefore = 5,
                voiceReadoutEnabled = true
            )
        )
        val restoredFromLegacy = JsonCodec.decodeTaskRow(legacyCloudRow, fallbackMap)
        assertEquals(5, restoredFromLegacy.alertMinutesBefore)
        assertTrue(restoredFromLegacy.voiceReadoutEnabled)

        val explicitDisabledRow = org.json.JSONObject(fullRow.toString()).apply {
            put("alert_minutes_before", org.json.JSONObject.NULL)
            put("voice_readout_enabled", false)
        }
        val explicitDisabled = JsonCodec.decodeTaskRow(explicitDisabledRow, fallbackMap)
        assertNull(explicitDisabled.alertMinutesBefore)
        assertFalse(explicitDisabled.voiceReadoutEnabled)
    }

    @Test
    fun fileSyncBundleRoundTrip_replaceAndMergeImport_andKidsModeGuard() {
        val refDate = LocalDate.of(2026, 12, 21)

        // 1) 验证便携同步包编码/解码往返无损（含 UTF-8 BOM 容错、dayTimeOverrides、alertMinutesBefore、exceptions）与非法文件中文报错
        val childLeleB = ChildProfile("uuid-b-lele", "fam-b", "乐乐", "#059669", "KD-B1", 0)
        val childGuoguoB = ChildProfile("uuid-b-guoguo", "fam-b", "果果", "#D97706", "KD-B2", 1)
        val calligraphyTask = ScheduleTask(
            id = "task-b-calligraphy",
            familyId = "fam-b",
            title = "硬笔书法课",
            childIds = listOf("uuid-b-lele", "uuid-b-guoguo"),
            startTime = "18:30",
            endTime = "19:30",
            scheduleType = ScheduleType.WEEKLY,
            daysOfWeek = setOf(2, 5),
            dayTimeOverrides = mapOf(5 to DayTimeSlot("19:00", "20:00")),
            responsiblePerson = "妈妈陪练",
            notes = "带田字格本与钢笔",
            alertMinutesBefore = 10,
            voiceReadoutEnabled = true
        )
        val calligraphySkipEx = TaskException(
            id = "ex-b-1",
            familyId = "fam-b",
            taskId = "task-b-calligraphy",
            childId = "uuid-b-lele",
            exceptionDate = "2026-12-22",
            type = ExceptionType.OVERRIDE,
            overrideStartTime = "18:45",
            overrideEndTime = "19:45",
            overrideResponsiblePerson = "外婆接送"
        )
        val sourceSnapB = FamilySnapshot(
            family = Family("fam-b", "阳光书香家", "PR-B99"),
            children = listOf(childLeleB, childGuoguoB),
            tasks = listOf(calligraphyTask),
            exceptions = listOf(calligraphySkipEx),
            lastSyncedLabel = "已导出 2026-12-21 20:00"
        )

        val encodedBundle = JsonCodec.encodeSyncBundle(
            snapshot = sourceSnapB,
            exportedAtIso = "2026-12-21T20:00:00+08:00",
            exportedAtLabel = "2026-12-21 20:00"
        )
        val parsedWithBom = JsonCodec.decodeSyncBundle("\uFEFF  $encodedBundle  ").getOrThrow()
        assertEquals("2026-12-21 20:00", parsedWithBom.exportedAtLabel)
        assertEquals(sourceSnapB.family.name, parsedWithBom.snapshot.family.name)
        assertEquals(sourceSnapB.children, parsedWithBom.snapshot.children)
        assertEquals(sourceSnapB.tasks, parsedWithBom.snapshot.tasks)
        assertEquals(sourceSnapB.exceptions, parsedWithBom.snapshot.exceptions)

        assertTrue(JsonCodec.decodeSyncBundle("   ").isFailure)
        assertTrue(JsonCodec.decodeSyncBundle("{not-json").isFailure)
        assertTrue(JsonCodec.decodeSyncBundle("""{"app_id":"other.app","snapshot":{}}""").isFailure)
        val wrongObjErr = JsonCodec.decodeSyncBundle("""{"hello":"world"}""").exceptionOrNull()
        assertEquals("所选文件不是有效的家庭儿童时间表同步文件", wrongObjErr?.message)

        // 2) 验证覆盖同步（Replace 模式）：完整替换家庭与日程，但保留本机 PIN 锁与设备提醒/时间制偏好，并刷新持久化通知回调
        var persistedCallbackCount = 0
        val replaceFile = File(tempFolder.newFolder(), "replace_sync.json")
        val replaceController = TimetableController(
            stateStore = JsonStateStore(replaceFile),
            initialDate = refDate,
            onStatePersisted = { _, _ -> persistedCallbackCount++ }
        )
        try {
            assertNull(replaceController.configureParentPin(null, "2468"))
            replaceController.toggleTimeDisplayFormat() // 切为 12 小时制
            replaceController.toggleDeviceVoiceReadoutEnabled() // 切为 false

            // 进入儿童只读模式时，禁止导出和导入
            assertNull(replaceController.enterKidsModeOnDevice(LocalDemoSeed.CHILD_LELE_ID))
            assertNull(replaceController.exportSyncBundleJson("2026-12-21 20:05"))
            assertNotNull(replaceController.applyImportedSyncBundle(parsedWithBom, mergeMode = false, importedAtLabel = "2026-12-21 20:06"))

            // 输入家长 PIN 解锁后执行导出与覆盖导入
            assertNull(replaceController.unlockParentModeWithPin("2468"))
            val exportedPair = replaceController.exportSyncBundleJson("2026-12-21 20:10", timestampSlug = "20261221_2010")
            assertNotNull(exportedPair)
            assertTrue(exportedPair!!.first.startsWith("家庭时间表_"))
            assertTrue(exportedPair.first.endsWith("_20261221_2010.json"))

            val countBeforeImport = persistedCallbackCount
            assertNull(
                replaceController.applyImportedSyncBundle(
                    bundle = parsedWithBom,
                    mergeMode = false,
                    importedAtLabel = "2026-12-21 20:15"
                )
            )
            assertTrue(persistedCallbackCount > countBeforeImport)

            val afterReplace = replaceController.uiState.value
            assertEquals("阳光书香家", afterReplace.activeSnapshot.family.name)
            assertEquals(listOf("乐乐", "果果"), afterReplace.activeSnapshot.children.map { it.nickname })
            assertEquals(1, afterReplace.activeSnapshot.tasks.size)
            assertEquals("硬笔书法课", afterReplace.activeSnapshot.tasks.single().title)
            assertEquals(10, afterReplace.activeSnapshot.tasks.single().alertMinutesBefore)
            assertEquals("已从文件同步 2026-12-21 20:15", afterReplace.activeSnapshot.lastSyncedLabel)
            // 验证本机 PIN 与偏好保留不变
            assertTrue(afterReplace.persisted.pinGuard.isPinSet)
            assertEquals(TimeDisplayFormat.HOUR_12, afterReplace.persisted.timeDisplayFormat)
            assertFalse(afterReplace.persisted.deviceVoiceReadoutEnabled)
        } finally {
            replaceController.close()
        }

        // 3) 验证合并同步（Merge 模式）：两台独立手机各自创建了不同 UUID 的「乐乐」，合并时按昵称自动匹配不重复创建「乐乐」，并重映射任务与单次调课 ID，同时保留本机独有日程
        val mergeFile = File(tempFolder.newFolder(), "merge_sync.json")
        val mergeController = TimetableController(JsonStateStore(mergeFile), initialDate = refDate)
        try {
            val localLeleId = mergeController.uiState.value.activeSnapshot.children.first { it.nickname == "乐乐" }.id
            val localTaskCountBefore = mergeController.uiState.value.activeSnapshot.tasks.size

            assertNull(
                mergeController.applyImportedSyncBundle(
                    bundle = parsedWithBom,
                    mergeMode = true,
                    importedAtLabel = "2026-12-21 20:30"
                )
            )

            val mergedSnap = mergeController.uiState.value.activeSnapshot
            // 原有「乐乐」「朵朵」 + 新增「果果」= 3 位孩子，「乐乐」绝不重复且保留本机 localLeleId
            assertEquals(listOf("乐乐", "朵朵", "果果"), mergedSnap.children.map { it.nickname })
            assertEquals(localLeleId, mergedSnap.children.first { it.nickname == "乐乐" }.id)

            // 原有全部日程保留 + 新增「硬笔书法课」
            assertEquals(localTaskCountBefore + 1, mergedSnap.tasks.size)
            val mergedCalligraphy = mergedSnap.tasks.first { it.title == "硬笔书法课" }
            assertTrue(localLeleId in mergedCalligraphy.childIds)
            assertFalse("uuid-b-lele" in mergedCalligraphy.childIds)

            // 验证「乐乐」在周二 2026-12-22 的单次调课记录也已自动重映射到本机 localLeleId
            val tueExpanded = ScheduleEngine.expandForDate(mergedSnap, LocalDate.of(2026, 12, 22))
                .first { it.taskId == mergedCalligraphy.id && it.childId == localLeleId }
            assertEquals("18:45", tueExpanded.startTime)
            assertEquals("外婆接送", tueExpanded.responsiblePerson)
            assertTrue(tueExpanded.isOverridden)
        } finally {
            mergeController.close()
        }
    }
}

