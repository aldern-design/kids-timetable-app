package com.kidstimetable.app.data

import com.kidstimetable.app.domain.AlertAndDragHelper
import com.kidstimetable.app.domain.EffectivePermissions
import com.kidstimetable.app.domain.PinAndPermissionManager
import com.kidstimetable.app.domain.PinVerifyResult
import com.kidstimetable.app.domain.TimeFormatter
import com.kidstimetable.app.model.CalendarViewType
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.CloudSession
import com.kidstimetable.app.model.DayTimeSlot
import com.kidstimetable.app.model.DeviceViewMode
import com.kidstimetable.app.model.ExceptionType
import com.kidstimetable.app.model.ExpandedOccurrence
import com.kidstimetable.app.model.FamilySnapshot
import com.kidstimetable.app.model.LocalTaskV12Meta
import com.kidstimetable.app.model.PersistedAppState
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.model.ScheduleType
import com.kidstimetable.app.model.SyncBackendMode
import com.kidstimetable.app.model.TaskException
import com.kidstimetable.app.model.TimeDisplayFormat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.security.SecureRandom
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

enum class TopDestination(val label: String) {
    TIMETABLE("日程"),
    FAMILY("家庭"),
    CLOUD_SYNC("同步")
}

data class TimetableUiState(
    val persisted: PersistedAppState,
    val activeSnapshot: FamilySnapshot,
    val permissions: EffectivePermissions,
    val currentTab: TopDestination = TopDestination.TIMETABLE,
    val calendarViewType: CalendarViewType = CalendarViewType.WEEK,
    val selectedDate: LocalDate = LocalDate.now(),
    val showAll24Hours: Boolean = false,
    val useGridInPhoneWeekView: Boolean = false,
    val realtimeConnected: Boolean = false,
    val isSyncing: Boolean = false,
    val statusBanner: String? = null,
    val errorBanner: String? = null
)

class TimetableController(
    private val stateStore: JsonStateStore,
    private val syncClient: SupabaseSyncClient = SupabaseSyncClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    initialDate: LocalDate = LocalDate.now(),
    private val onStatePersisted: ((PersistedAppState, FamilySnapshot) -> Unit)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val inviteRandom = SecureRandom()

    private val _uiState: MutableStateFlow<TimetableUiState>
    val uiState: StateFlow<TimetableUiState>

    init {
        val loadedRaw = stateStore.loadOrDefault(initialDate)
        val loaded = if (loadedRaw.syncBackendMode != SyncBackendMode.LOCAL_DEMO) {
            val migrated = loadedRaw.copy(
                syncBackendMode = SyncBackendMode.LOCAL_DEMO,
                localDemoSnapshot = loadedRaw.cloudCachedSnapshot ?: loadedRaw.localDemoSnapshot
            )
            stateStore.save(migrated)
            migrated
        } else {
            loadedRaw
        }
        val initialUi = buildUiState(loaded, selectedDate = initialDate)
        _uiState = MutableStateFlow(initialUi)
        uiState = _uiState.asStateFlow()
        onStatePersisted?.invoke(loaded, initialUi.activeSnapshot)
    }

    fun close() {
        syncClient.disconnectRealtime()
        scope.cancel()
    }

    // ---- 导航与显示偏好（个人视图切换，不改变底层时间数据） ----

    fun selectTab(tab: TopDestination) {
        val perms = _uiState.value.permissions
        if (tab == TopDestination.FAMILY && !perms.canManageFamilyAndPin) {
            postError("儿童只读视图下不可进入家庭管理")
            return
        }
        _uiState.value = _uiState.value.copy(currentTab = tab, errorBanner = null)
    }

    fun setCalendarViewType(viewType: CalendarViewType) {
        _uiState.value = _uiState.value.copy(calendarViewType = viewType)
    }

    fun selectDate(date: LocalDate) {
        _uiState.value = _uiState.value.copy(selectedDate = date)
    }

    fun stepDate(offset: Long) {
        val cur = _uiState.value
        val nextDate = when (cur.calendarViewType) {
            CalendarViewType.DAY -> cur.selectedDate.plusDays(offset)
            CalendarViewType.WEEK -> cur.selectedDate.plusWeeks(offset)
            CalendarViewType.MONTH -> cur.selectedDate.plusMonths(offset)
        }
        _uiState.value = cur.copy(selectedDate = nextDate)
    }

    fun jumpToToday() {
        _uiState.value = _uiState.value.copy(selectedDate = LocalDate.now())
    }

    fun toggleTimeDisplayFormat() {
        val cur = _uiState.value.persisted
        val nextFormat = if (cur.timeDisplayFormat == TimeDisplayFormat.HOUR_24) {
            TimeDisplayFormat.HOUR_12
        } else {
            TimeDisplayFormat.HOUR_24
        }
        persistAndPublish(
            cur.copy(timeDisplayFormat = nextFormat),
            status = "已切换为${nextFormat.label}"
        )
    }

    fun toggleShowAll24Hours() {
        val cur = _uiState.value
        _uiState.value = cur.copy(showAll24Hours = !cur.showAll24Hours)
    }

    fun togglePhoneWeekLayout() {
        val cur = _uiState.value
        _uiState.value = cur.copy(useGridInPhoneWeekView = !cur.useGridInPhoneWeekView)
    }

    fun toggleDeviceAlertsEnabled() {
        val cur = _uiState.value.persisted
        val next = !cur.deviceAlertsEnabled
        persistAndPublish(
            cur.copy(deviceAlertsEnabled = next),
            status = if (next) "已开启本机提醒通知" else "已关闭本机提醒通知"
        )
    }

    fun toggleDeviceVoiceReadoutEnabled() {
        val cur = _uiState.value.persisted
        val next = !cur.deviceVoiceReadoutEnabled
        persistAndPublish(
            cur.copy(deviceVoiceReadoutEnabled = next),
            status = if (next) "已开启本机到点语音播报" else "已关闭本机到点语音播报"
        )
    }

    fun postUserError(msg: String) {
        postError(msg)
    }

    fun postUserStatus(msg: String) {
        _uiState.value = _uiState.value.copy(statusBanner = msg, errorBanner = null)
    }

    fun selectChildFilter(childId: String?) {
        val cur = _uiState.value
        if (cur.permissions.isReadOnly) return
        persistAndPublish(cur.persisted.copy(selectedChildFilterId = childId))
    }

    fun dismissBanners() {
        _uiState.value = _uiState.value.copy(statusBanner = null, errorBanner = null)
    }

    // ---- 家长密码 (PIN) 与同设备儿童模式切换 ----

    fun isPinConfigured(): Boolean = _uiState.value.persisted.pinGuard.isPinSet

    fun configureParentPin(currentPinIfSet: String?, newPin: String): String? {
        val state = _uiState.value
        if (!state.permissions.canManageFamilyAndPin) {
            return "当前为儿童只读模式，无法修改家长密码"
        }
        if (!PinAndPermissionManager.isValidPinFormat(newPin)) {
            return "请输入 4 至 6 位数字作为家长密码"
        }
        if (state.persisted.pinGuard.isPinSet) {
            val verify = PinAndPermissionManager.verifyPin(
                pinInput = currentPinIfSet.orEmpty(),
                current = state.persisted.pinGuard
            )
            when (verify) {
                is PinVerifyResult.LockedOut -> {
                    persistAndPublish(state.persisted.copy(pinGuard = verify.updatedGuard))
                    return "原密码连续错误过多，请等待 ${verify.remainingSeconds} 秒后再试"
                }
                is PinVerifyResult.InvalidPin -> {
                    persistAndPublish(state.persisted.copy(pinGuard = verify.updatedGuard))
                    return "原家长密码不正确（剩余 ${verify.remainingAttempts} 次机会）"
                }
                PinVerifyResult.PinNotConfigured -> Unit
                is PinVerifyResult.Success -> Unit
            }
        }
        val newGuard = PinAndPermissionManager.createPinGuard(newPin)
        persistAndPublish(
            state.persisted.copy(pinGuard = newGuard),
            status = "家长密码已保存"
        )
        return null
    }

    fun enterKidsModeOnDevice(childId: String): String? {
        val state = _uiState.value
        if (!state.permissions.canSwitchToKidsModeOnDevice) {
            return "当前状态无法切换同设备儿童模式"
        }
        if (!state.persisted.pinGuard.isPinSet) {
            return "请先设置 4-6 位家长密码，以防孩子自行切回家长模式"
        }
        val targetChild = state.activeSnapshot.children.firstOrNull { it.id == childId }
            ?: state.activeSnapshot.children.firstOrNull()
            ?: return "请先添加至少一位孩子档案"

        val updated = state.persisted.copy(
            deviceViewMode = DeviceViewMode.KIDS_MODE_ON_PARENT_DEVICE,
            lockedChildIdOnParentDevice = targetChild.id
        )
        persistAndPublish(
            updated,
            forceTab = TopDestination.TIMETABLE,
            status = "已进入「${targetChild.nickname}」的儿童只读模式"
        )
        return null
    }

    fun unlockParentModeWithPin(pinInput: String, nowEpochMs: Long = System.currentTimeMillis()): String? {
        val state = _uiState.value
        if (state.permissions.isChildIndependentAccount) {
            return "儿童独立账号仅限查看日程，不支持解锁家长模式"
        }
        if (!state.permissions.canUnlockParentModeWithPin) {
            return null
        }
        return when (val res = PinAndPermissionManager.verifyPin(pinInput, state.persisted.pinGuard, nowEpochMs)) {
            is PinVerifyResult.Success -> {
                val updated = state.persisted.copy(
                    deviceViewMode = DeviceViewMode.PARENT_MODE,
                    lockedChildIdOnParentDevice = null,
                    pinGuard = res.updatedGuard
                )
                persistAndPublish(updated, status = "验证通过，已返回家长管理模式")
                null
            }
            is PinVerifyResult.InvalidPin -> {
                persistAndPublish(state.persisted.copy(pinGuard = res.updatedGuard))
                "家长密码错误，还可尝试 ${res.remainingAttempts} 次"
            }
            is PinVerifyResult.LockedOut -> {
                persistAndPublish(state.persisted.copy(pinGuard = res.updatedGuard))
                "密码错误次数过多，请 ${res.remainingSeconds} 秒后再试"
            }
            PinVerifyResult.PinNotConfigured -> {
                val updated = state.persisted.copy(
                    deviceViewMode = DeviceViewMode.PARENT_MODE,
                    lockedChildIdOnParentDevice = null
                )
                persistAndPublish(updated)
                null
            }
        }
    }

    // ---- 家庭与孩子档案增删改（仅家长权限可执行） ----

    fun updateFamilyName(newName: String): String? {
        val clean = newName.trim()
        if (clean.isBlank()) return "家庭名称不能为空"
        val cur = _uiState.value
        if (!cur.permissions.canManageFamilyAndPin) return "仅家长模式可修改家庭名称"

        if (cur.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            val snap = cur.persisted.localDemoSnapshot
            val updatedSnap = snap.copy(
                family = snap.family.copy(name = clean),
                lastSyncedLabel = "本地已保存"
            )
            persistAndPublish(cur.persisted.copy(localDemoSnapshot = updatedSnap), status = "家庭名称已更新")
            return null
        }

        runCloudMutation("家庭名称已同步更新") { session ->
            syncClient.updateFamilyName(session, session.familyId, clean)
        }
        return null
    }

    fun saveChildProfile(existingId: String?, nickname: String, colorHex: String): String? {
        val cleanName = nickname.trim()
        if (cleanName.isBlank()) return "请输入孩子昵称"
        val cur = _uiState.value
        if (!cur.permissions.canManageFamilyAndPin) return "仅家长模式可管理孩子档案"

        val snap = cur.activeSnapshot
        val existing = existingId?.let { id -> snap.children.firstOrNull { it.id == id } }
        val profile = ChildProfile(
            id = existing?.id ?: UUID.randomUUID().toString(),
            familyId = snap.family.id,
            nickname = cleanName,
            colorHex = colorHex,
            childInviteCode = existing?.childInviteCode ?: generateInviteCode("KD"),
            sortOrder = existing?.sortOrder ?: snap.children.size
        )

        if (cur.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            val nextChildren = if (existing != null) {
                snap.children.map { if (it.id == profile.id) profile else it }
            } else {
                snap.children + profile
            }
            persistAndPublish(
                cur.persisted.copy(localDemoSnapshot = snap.copy(children = nextChildren)),
                status = "已保存孩子档案：${profile.nickname}"
            )
            return null
        }

        runCloudMutation("已同步保存孩子档案：${profile.nickname}") { session ->
            syncClient.upsertChild(session, profile.copy(familyId = session.familyId))
        }
        return null
    }

    fun deleteChildProfile(childId: String): String? {
        val cur = _uiState.value
        if (!cur.permissions.canManageFamilyAndPin) return "仅家长模式可删除孩子档案"
        val snap = cur.activeSnapshot
        if (snap.children.size <= 1) return "家庭至少需保留一位孩子档案"

        if (cur.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            val nextChildren = snap.children.filterNot { it.id == childId }
            val nextTasks = snap.tasks.mapNotNull { task ->
                val remaining = task.childIds.filterNot { it == childId }
                if (remaining.isEmpty()) null else task.copy(childIds = remaining)
            }
            val nextExceptions = snap.exceptions.filterNot { it.childId == childId }
            val nextFilter = cur.persisted.selectedChildFilterId?.takeIf { it != childId }
            persistAndPublish(
                cur.persisted.copy(
                    selectedChildFilterId = nextFilter,
                    localDemoSnapshot = snap.copy(
                        children = nextChildren,
                        tasks = nextTasks,
                        exceptions = nextExceptions
                    )
                ),
                status = "已移除该孩子档案及关联安排"
            )
            return null
        }

        runCloudMutation("已从云端移除该孩子档案") { session ->
            val affectedTasks = snap.tasks.filter { childId in it.childIds }
            for (task in affectedTasks) {
                val remaining = task.childIds.filterNot { it == childId }
                if (remaining.isEmpty()) {
                    syncClient.deleteTask(session, task.id)
                } else {
                    syncClient.upsertTask(session, task.copy(childIds = remaining))
                }
            }
            syncClient.deleteChild(session, childId)
        }
        return null
    }

    // ---- 日程任务与单日单孩例外增删改（仅家长权限可执行） ----

    fun saveScheduleTask(draft: ScheduleTask): String? {
        val cur = _uiState.value
        if (!cur.permissions.canEditSchedule) return "当前为儿童只读模式，仅家长可编辑日程"
        if (draft.title.trim().isBlank()) return "请填写日程名称"
        if (draft.childIds.isEmpty()) return "请至少勾选一位孩子"
        val normStart = TimeFormatter.normalizeHhMm(draft.startTime, "")
        val normEnd = TimeFormatter.normalizeHhMm(draft.endTime, "")
        if (!TimeFormatter.isValidTimeRange(normStart, normEnd)) {
            return "请设置有效的开始与结束时间（格式 HH:mm，且结束时间晚于开始时间）"
        }
        when (draft.scheduleType) {
            ScheduleType.WEEKLY -> {
                if (draft.daysOfWeek.isEmpty()) return "每周重复任务请至少选择一天（周一至周日）"
                if (!draft.startDate.isNullOrBlank() && !TimeFormatter.isValidIsoDate(draft.startDate)) {
                    return "生效开始日期格式应为 YYYY-MM-DD"
                }
                if (!draft.endDate.isNullOrBlank() && !TimeFormatter.isValidIsoDate(draft.endDate)) {
                    return "生效结束日期格式应为 YYYY-MM-DD"
                }
                if (!draft.startDate.isNullOrBlank() && !draft.endDate.isNullOrBlank() && draft.endDate < draft.startDate) {
                    return "生效结束日期不能早于开始日期"
                }
                for ((dow, slot) in draft.dayTimeOverrides) {
                    if (dow in draft.daysOfWeek && !TimeFormatter.isValidTimeRange(slot.startTime, slot.endTime)) {
                        return "${TimeFormatter.weekdayChinese(dow)} 的时间段无效（需结束晚于开始）"
                    }
                }
            }
            ScheduleType.SINGLE_DATE -> {
                if (draft.singleDate.isNullOrBlank() || !TimeFormatter.isValidIsoDate(draft.singleDate)) {
                    return "单次日程请填写有效日期（YYYY-MM-DD）"
                }
            }
        }

        val cleanDayOverrides: Map<Int, DayTimeSlot> =
            if (draft.scheduleType == ScheduleType.WEEKLY && draft.daysOfWeek.size >= 2) {
                draft.dayTimeOverrides
                    .filterKeys { it in draft.daysOfWeek }
                    .mapValues { (_, slot) ->
                        DayTimeSlot(
                            TimeFormatter.normalizeHhMm(slot.startTime, normStart),
                            TimeFormatter.normalizeHhMm(slot.endTime, normEnd)
                        )
                    }
            } else {
                emptyMap()
            }
        val cleanAlertMinutes = draft.alertMinutesBefore?.takeIf { it >= 0 }
        val cleanVoiceReadout = cleanAlertMinutes != null && draft.voiceReadoutEnabled

        val snap = cur.activeSnapshot
        val normalized = draft.copy(
            id = draft.id.ifBlank { UUID.randomUUID().toString() },
            familyId = snap.family.id,
            title = draft.title.trim(),
            startTime = normStart,
            endTime = normEnd,
            responsiblePerson = draft.responsiblePerson.trim(),
            notes = draft.notes.trim(),
            singleDate = if (draft.scheduleType == ScheduleType.SINGLE_DATE) draft.singleDate?.trim() else null,
            daysOfWeek = if (draft.scheduleType == ScheduleType.WEEKLY) draft.daysOfWeek else emptySet(),
            dayTimeOverrides = cleanDayOverrides,
            startDate = if (draft.scheduleType == ScheduleType.WEEKLY) draft.startDate?.trim()?.ifBlank { null } else null,
            endDate = if (draft.scheduleType == ScheduleType.WEEKLY) draft.endDate?.trim()?.ifBlank { null } else null,
            alertMinutesBefore = cleanAlertMinutes,
            voiceReadoutEnabled = cleanVoiceReadout
        )
        val updatedMeta = cur.persisted.localTaskV12Meta + (
            normalized.id to LocalTaskV12Meta(
                dayTimeOverrides = normalized.dayTimeOverrides,
                alertMinutesBefore = normalized.alertMinutesBefore,
                voiceReadoutEnabled = normalized.voiceReadoutEnabled
            )
        )

        // 若单次日程本身被重新编辑了起止时间，清理同日期旧的时间覆盖例外以免遮盖新时间
        val staleSingleDateOverrides = if (normalized.scheduleType == ScheduleType.SINGLE_DATE) {
            snap.exceptions.filter {
                it.taskId == normalized.id &&
                    it.exceptionDate == normalized.singleDate &&
                    it.type == ExceptionType.OVERRIDE &&
                    (!it.overrideStartTime.isNullOrBlank() || !it.overrideEndTime.isNullOrBlank())
            }
        } else {
            emptyList()
        }

        if (cur.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            val exists = snap.tasks.any { it.id == normalized.id }
            val nextTasks = if (exists) {
                snap.tasks.map { if (it.id == normalized.id) normalized else it }
            } else {
                snap.tasks + normalized
            }
            val validExceptions = snap.exceptions
                .filterNot { it.taskId == normalized.id && it.childId !in normalized.childIds }
                .mapNotNull { ex ->
                    if (staleSingleDateOverrides.any { it.id == ex.id }) {
                        if (ex.overrideResponsiblePerson.isNullOrBlank() && ex.overrideNotes.isNullOrBlank()) {
                            null
                        } else {
                            ex.copy(overrideStartTime = null, overrideEndTime = null)
                        }
                    } else {
                        ex
                    }
                }
            persistAndPublish(
                cur.persisted.copy(
                    localDemoSnapshot = snap.copy(tasks = nextTasks, exceptions = validExceptions),
                    localTaskV12Meta = updatedMeta
                ),
                status = "已保存日程：${normalized.title}"
            )
            return null
        }

        val preCloudPersisted = cur.persisted.copy(localTaskV12Meta = updatedMeta)
        stateStore.save(preCloudPersisted)
        _uiState.value = _uiState.value.copy(persisted = preCloudPersisted)

        runCloudMutation("已同步日程：${normalized.title}") { session ->
            for (ex in staleSingleDateOverrides) {
                if (ex.overrideResponsiblePerson.isNullOrBlank() && ex.overrideNotes.isNullOrBlank()) {
                    syncClient.deleteException(session, ex.id)
                } else {
                    syncClient.upsertException(
                        session,
                        ex.copy(familyId = session.familyId, overrideStartTime = null, overrideEndTime = null)
                    )
                }
            }
            syncClient.upsertTask(session, normalized.copy(familyId = session.familyId))
        }
        return null
    }

    fun deleteScheduleTask(taskId: String): String? {
        val cur = _uiState.value
        if (!cur.permissions.canEditSchedule) return "当前为儿童只读模式，无法删除日程"
        val updatedMeta = cur.persisted.localTaskV12Meta - taskId

        if (cur.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            val snap = cur.persisted.localDemoSnapshot
            persistAndPublish(
                cur.persisted.copy(
                    localDemoSnapshot = snap.copy(
                        tasks = snap.tasks.filterNot { it.id == taskId },
                        exceptions = snap.exceptions.filterNot { it.taskId == taskId }
                    ),
                    localTaskV12Meta = updatedMeta
                ),
                status = "已删除该日程任务"
            )
            return null
        }

        val preCloudPersisted = cur.persisted.copy(localTaskV12Meta = updatedMeta)
        stateStore.save(preCloudPersisted)
        _uiState.value = _uiState.value.copy(persisted = preCloudPersisted)

        runCloudMutation("已从云端删除该日程任务") { session ->
            syncClient.deleteTask(session, taskId)
        }
        return null
    }

    fun saveSingleOccurrenceException(
        taskId: String,
        childId: String,
        date: String,
        type: ExceptionType,
        overrideStartTime: String? = null,
        overrideEndTime: String? = null,
        overrideResponsiblePerson: String? = null,
        overrideNotes: String? = null
    ): String? {
        val cur = _uiState.value
        if (!cur.permissions.canEditSchedule) return "当前为儿童只读模式，无法调整日程"

        if (type == ExceptionType.OVERRIDE) {
            val st = overrideStartTime?.trim().orEmpty()
            val et = overrideEndTime?.trim().orEmpty()
            if (!TimeFormatter.isValidTimeRange(st, et)) {
                return "单次调整时间格式需为 HH:mm，且结束时间晚于开始时间"
            }
        }

        val snap = cur.activeSnapshot
        val existing = snap.exceptions.firstOrNull {
            it.taskId == taskId && it.childId == childId && it.exceptionDate == date
        }
        val ex = TaskException(
            id = existing?.id ?: UUID.randomUUID().toString(),
            familyId = snap.family.id,
            taskId = taskId,
            childId = childId,
            exceptionDate = date,
            type = type,
            overrideStartTime = if (type == ExceptionType.OVERRIDE) overrideStartTime?.trim() else null,
            overrideEndTime = if (type == ExceptionType.OVERRIDE) overrideEndTime?.trim() else null,
            overrideResponsiblePerson = if (type == ExceptionType.OVERRIDE) overrideResponsiblePerson?.trim() else null,
            overrideNotes = overrideNotes?.trim()
        )

        val childName = snap.children.firstOrNull { it.id == childId }?.nickname ?: "孩子"
        val feedback = if (type == ExceptionType.SKIP) {
            "已跳过 $childName 在 $date 的本次安排（其他孩子与后续周不受影响）"
        } else {
            "已单独调整 $childName 在 $date 的本次安排（其他孩子与后续周不受影响）"
        }

        if (cur.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            val nextExceptions = snap.exceptions.filterNot {
                it.taskId == taskId && it.childId == childId && it.exceptionDate == date
            } + ex
            persistAndPublish(
                cur.persisted.copy(localDemoSnapshot = snap.copy(exceptions = nextExceptions)),
                status = feedback
            )
            return null
        }

        runCloudMutation(feedback) { session ->
            syncClient.upsertException(session, ex.copy(familyId = session.familyId))
        }
        return null
    }

    fun clearSingleOccurrenceException(taskId: String, childId: String, date: String): String? {
        val cur = _uiState.value
        if (!cur.permissions.canEditSchedule) return "当前为儿童只读模式，无法恢复默认安排"
        val snap = cur.activeSnapshot
        val target = snap.exceptions.firstOrNull {
            it.taskId == taskId && it.childId == childId && it.exceptionDate == date
        } ?: return null

        if (cur.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            persistAndPublish(
                cur.persisted.copy(
                    localDemoSnapshot = snap.copy(exceptions = snap.exceptions.filterNot { it.id == target.id })
                ),
                status = "已恢复本次默认安排"
            )
            return null
        }

        runCloudMutation("已同步恢复本次默认安排") { session ->
            syncClient.deleteException(session, target.id)
        }
        return null
    }

    fun applyDraggedOccurrenceTime(
        occurrence: ExpandedOccurrence,
        newStartTime: String,
        newEndTime: String,
        singleDateOnly: Boolean
    ): String? {
        val cur = _uiState.value
        if (!cur.permissions.canEditSchedule) return "当前为儿童只读模式，无法拖拽调整日程"
        if (!TimeFormatter.isValidTimeRange(newStartTime, newEndTime)) {
            return "拖拽后的时间范围无效"
        }

        if (singleDateOnly) {
            return saveSingleOccurrenceException(
                taskId = occurrence.taskId,
                childId = occurrence.childId,
                date = occurrence.date,
                type = ExceptionType.OVERRIDE,
                overrideStartTime = newStartTime,
                overrideEndTime = newEndTime,
                overrideResponsiblePerson = occurrence.responsiblePerson,
                overrideNotes = occurrence.notes
            )
        }

        val snap = cur.activeSnapshot
        val rawTask = snap.tasks.firstOrNull { it.id == occurrence.taskId } ?: return "未找到对应日程任务"
        val dow = LocalDate.parse(occurrence.date).dayOfWeek.value
        val updatedTask = if (rawTask.scheduleType == ScheduleType.SINGLE_DATE) {
            rawTask.copy(startTime = newStartTime, endTime = newEndTime)
        } else {
            AlertAndDragHelper.applyWeeklyWeekdayTimeChange(rawTask, dow, newStartTime, newEndTime)
        }
        val updatedMeta = cur.persisted.localTaskV12Meta + (
            updatedTask.id to LocalTaskV12Meta(
                dayTimeOverrides = updatedTask.dayTimeOverrides,
                alertMinutesBefore = updatedTask.alertMinutesBefore,
                voiceReadoutEnabled = updatedTask.voiceReadoutEnabled
            )
        )
        val existingOverride = snap.exceptions.firstOrNull {
            it.taskId == occurrence.taskId &&
                it.childId == occurrence.childId &&
                it.exceptionDate == occurrence.date &&
                it.type == ExceptionType.OVERRIDE
        }
        val statusMsg = if (rawTask.scheduleType == ScheduleType.SINGLE_DATE) {
            "已调整「${updatedTask.title}」为 $newStartTime - $newEndTime"
        } else {
            "已将「${updatedTask.title}」每${TimeFormatter.weekdayChinese(dow)}时间设为 $newStartTime - $newEndTime"
        }

        if (cur.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            val nextTasks = snap.tasks.map { if (it.id == updatedTask.id) updatedTask else it }
            val nextExceptions = if (existingOverride != null) {
                snap.exceptions.filterNot { it.id == existingOverride.id }
            } else {
                snap.exceptions
            }
            persistAndPublish(
                cur.persisted.copy(
                    localDemoSnapshot = snap.copy(tasks = nextTasks, exceptions = nextExceptions),
                    localTaskV12Meta = updatedMeta
                ),
                status = statusMsg
            )
            return null
        }

        val preCloudPersisted = cur.persisted.copy(localTaskV12Meta = updatedMeta)
        stateStore.save(preCloudPersisted)
        _uiState.value = _uiState.value.copy(persisted = preCloudPersisted)

        runCloudMutation(statusMsg) { session ->
            if (existingOverride != null) {
                syncClient.deleteException(session, existingOverride.id)
            }
            syncClient.upsertTask(session, updatedTask.copy(familyId = session.familyId))
        }
        return null
    }

    fun resetLocalDemoData() {
        val cur = _uiState.value
        if (!cur.permissions.canManageFamilyAndPin) return
        val freshDemo = LocalDemoSeed.createSampleSnapshot(cur.selectedDate)
        val freshMeta = freshDemo.tasks.associate { t ->
            t.id to LocalTaskV12Meta(
                dayTimeOverrides = t.dayTimeOverrides,
                alertMinutesBefore = t.alertMinutesBefore,
                voiceReadoutEnabled = t.voiceReadoutEnabled
            )
        }
        persistAndPublish(
            cur.persisted.copy(
                syncBackendMode = SyncBackendMode.LOCAL_DEMO,
                selectedChildFilterId = null,
                localDemoSnapshot = freshDemo,
                localTaskV12Meta = freshMeta
            ),
            status = "已重置本地示例日程数据"
        )
    }

    // ---- 跨设备文件下载导出 / 分享 / 上传导入同步（v1.3.0） ----

    fun exportSyncBundleJson(
        exportedAtLabel: String,
        exportedAtIso: String = OffsetDateTime.now().toString(),
        timestampSlug: String = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm").format(LocalDateTime.now())
    ): Pair<String, String>? {
        val cur = _uiState.value
        if (!cur.permissions.canEditSchedule) {
            postError("当前为儿童只读模式，仅家长可导出同步文件")
            return null
        }
        val exportedSnapshot = cur.activeSnapshot.copy(
            lastSyncedLabel = "已导出 $exportedAtLabel"
        )
        persistAndPublish(
            cur.persisted.copy(
                syncBackendMode = SyncBackendMode.LOCAL_DEMO,
                localDemoSnapshot = exportedSnapshot
            ),
            status = "已生成同步文件（$exportedAtLabel）"
        )
        val safeFamilySlug = sanitizeFileName(exportedSnapshot.family.name)
        val suggestedFileName = "家庭时间表_${safeFamilySlug}_${timestampSlug}.json"
        val jsonContent = JsonCodec.encodeSyncBundle(
            snapshot = exportedSnapshot,
            exportedAtIso = exportedAtIso,
            exportedAtLabel = exportedAtLabel
        )
        return suggestedFileName to jsonContent
    }

    fun parseSyncBundleForPreview(rawJson: String): Result<ParsedSyncBundle> =
        JsonCodec.decodeSyncBundle(rawJson)

    fun applyImportedSyncBundle(
        bundle: ParsedSyncBundle,
        mergeMode: Boolean,
        importedAtLabel: String
    ): String? {
        val cur = _uiState.value
        if (!cur.permissions.canEditSchedule) {
            return "当前为儿童只读模式，仅家长可导入同步文件"
        }

        if (!mergeMode) {
            // 覆盖同步（推荐，与发送方完全一致），保留本机独立的家长 PIN 与提醒/时间格式偏好
            val nextSnap = bundle.snapshot.copy(
                lastSyncedLabel = "已从文件同步 $importedAtLabel"
            )
            val rebuiltMeta = nextSnap.tasks.associate { t ->
                t.id to LocalTaskV12Meta(
                    dayTimeOverrides = t.dayTimeOverrides,
                    alertMinutesBefore = t.alertMinutesBefore,
                    voiceReadoutEnabled = t.voiceReadoutEnabled
                )
            }
            val validChildFilter = cur.persisted.selectedChildFilterId
                ?.takeIf { id -> nextSnap.children.any { it.id == id } }
            val validLockedChild = cur.persisted.lockedChildIdOnParentDevice
                ?.takeIf { id -> nextSnap.children.any { it.id == id } }

            persistAndPublish(
                cur.persisted.copy(
                    syncBackendMode = SyncBackendMode.LOCAL_DEMO,
                    selectedChildFilterId = validChildFilter,
                    lockedChildIdOnParentDevice = validLockedChild,
                    localDemoSnapshot = nextSnap,
                    localTaskV12Meta = rebuiltMeta
                ),
                status = "覆盖同步成功：已更新「${nextSnap.family.name}」（${nextSnap.children.size} 位孩子 · ${nextSnap.tasks.size} 项日程），本机提醒已刷新"
            )
            return null
        }

        // 合并日程：保留本机已有孩子与独有日程，按 ID 优先、昵称次之匹配孩子并自动重映射任务与单次调课
        val local = cur.activeSnapshot
        val targetFamilyId = local.family.id
        val mergedChildren = local.children.toMutableList()
        val childIdRemap = mutableMapOf<String, String>()

        for (impChild in bundle.snapshot.children) {
            val byIdIndex = mergedChildren.indexOfFirst { it.id == impChild.id }
            if (byIdIndex >= 0) {
                childIdRemap[impChild.id] = impChild.id
                mergedChildren[byIdIndex] = mergedChildren[byIdIndex].copy(
                    nickname = impChild.nickname,
                    colorHex = impChild.colorHex
                )
            } else {
                val byNicknameIndex = mergedChildren.indexOfFirst {
                    it.nickname.trim() == impChild.nickname.trim()
                }
                if (byNicknameIndex >= 0) {
                    val matched = mergedChildren[byNicknameIndex]
                    childIdRemap[impChild.id] = matched.id
                } else {
                    val appended = impChild.copy(
                        familyId = targetFamilyId,
                        sortOrder = mergedChildren.size
                    )
                    mergedChildren.add(appended)
                    childIdRemap[impChild.id] = appended.id
                }
            }
        }

        val validChildIdSet = mergedChildren.map { it.id }.toSet()
        val mergedTasks = local.tasks.toMutableList()
        val taskIdRemap = mutableMapOf<String, String>()

        for (impTask in bundle.snapshot.tasks) {
            val remappedChildIds = impTask.childIds
                .mapNotNull { cid -> childIdRemap[cid] ?: cid.takeIf { it in validChildIdSet } }
                .distinct()
            if (remappedChildIds.isEmpty()) continue

            val normalizedImp = impTask.copy(
                familyId = targetFamilyId,
                childIds = remappedChildIds
            )
            val byIdIndex = mergedTasks.indexOfFirst { it.id == normalizedImp.id }
            if (byIdIndex >= 0) {
                mergedTasks[byIdIndex] = normalizedImp
                taskIdRemap[impTask.id] = normalizedImp.id
            } else {
                val bySignatureIndex = mergedTasks.indexOfFirst { existing ->
                    existing.title.trim() == normalizedImp.title.trim() &&
                        existing.startTime == normalizedImp.startTime &&
                        existing.endTime == normalizedImp.endTime &&
                        existing.scheduleType == normalizedImp.scheduleType &&
                        existing.daysOfWeek == normalizedImp.daysOfWeek &&
                        existing.singleDate == normalizedImp.singleDate &&
                        existing.childIds.toSet() == remappedChildIds.toSet()
                }
                if (bySignatureIndex >= 0) {
                    val existingId = mergedTasks[bySignatureIndex].id
                    mergedTasks[bySignatureIndex] = normalizedImp.copy(id = existingId)
                    taskIdRemap[impTask.id] = existingId
                } else {
                    mergedTasks.add(normalizedImp)
                    taskIdRemap[impTask.id] = normalizedImp.id
                }
            }
        }

        val mergedTaskMap = mergedTasks.associateBy { it.id }
        val exceptionMap = LinkedHashMap<Triple<String, String, String>, TaskException>()
        for (localEx in local.exceptions) {
            val t = mergedTaskMap[localEx.taskId] ?: continue
            if (localEx.childId in t.childIds) {
                exceptionMap[Triple(localEx.taskId, localEx.childId, localEx.exceptionDate)] = localEx
            }
        }
        for (impEx in bundle.snapshot.exceptions) {
            val mappedTaskId = taskIdRemap[impEx.taskId] ?: impEx.taskId
            val mappedChildId = childIdRemap[impEx.childId] ?: impEx.childId
            val targetTask = mergedTaskMap[mappedTaskId] ?: continue
            if (mappedChildId !in targetTask.childIds) continue
            val key = Triple(mappedTaskId, mappedChildId, impEx.exceptionDate)
            val keepId = exceptionMap[key]?.id ?: impEx.id
            exceptionMap[key] = impEx.copy(
                id = keepId,
                familyId = targetFamilyId,
                taskId = mappedTaskId,
                childId = mappedChildId
            )
        }

        val mergedMeta = cur.persisted.localTaskV12Meta + mergedTasks.associate { t ->
            t.id to LocalTaskV12Meta(
                dayTimeOverrides = t.dayTimeOverrides,
                alertMinutesBefore = t.alertMinutesBefore,
                voiceReadoutEnabled = t.voiceReadoutEnabled
            )
        }
        val mergedSnap = local.copy(
            children = mergedChildren,
            tasks = mergedTasks,
            exceptions = exceptionMap.values.toList(),
            lastSyncedLabel = "已合并同步文件 $importedAtLabel"
        )
        persistAndPublish(
            cur.persisted.copy(
                syncBackendMode = SyncBackendMode.LOCAL_DEMO,
                localDemoSnapshot = mergedSnap,
                localTaskV12Meta = mergedMeta
            ),
            status = "合并同步成功：当前共 ${mergedChildren.size} 位孩子 · ${mergedTasks.size} 项日程，本机提醒已刷新"
        )
        return null
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_')
        return cleaned.ifBlank { "我的家庭" }
    }

    // ---- Supabase 云端配置、注册登录、邀请码绑定与实时同步 ----

    fun switchToLocalDemoMode() {
        syncClient.disconnectRealtime()
        val cur = _uiState.value.persisted
        persistAndPublish(
            cur.copy(
                syncBackendMode = SyncBackendMode.LOCAL_DEMO,
                deviceViewMode = DeviceViewMode.PARENT_MODE,
                lockedChildIdOnParentDevice = null
            ),
            realtimeConnected = false,
            status = "已切换至本地体验模式"
        )
    }

    fun saveSupabaseEndpoint(url: String, anonKey: String): String? {
        val cleanUrl = url.trim().removeSuffix("/")
        val cleanKey = anonKey.trim()
        if (!cleanUrl.startsWith("https://") && !cleanUrl.startsWith("http://")) {
            return "Supabase Project URL 需以 https:// 开头"
        }
        if (cleanKey.length < 20) {
            return "请粘贴完整的 Supabase anon public 密钥"
        }
        val cur = _uiState.value.persisted
        val updatedSession = cur.cloudSession.copy(
            supabaseUrl = cleanUrl,
            supabaseAnonKey = cleanKey
        )
        persistAndPublish(
            cur.copy(cloudSession = updatedSession),
            status = "已保存 Supabase 连接参数，请继续注册或登录账号"
        )
        return null
    }

    fun authenticateSupabase(email: String, password: String, isSignUp: Boolean) {
        val curSession = _uiState.value.persisted.cloudSession
        if (!curSession.isConfigured) {
            postError("请先填写并保存 Supabase Project URL 与 Anon Key")
            return
        }
        if (email.trim().isBlank() || password.length < 6) {
            postError("请输入有效邮箱，且登录密码不少于 6 位")
            return
        }
        _uiState.value = _uiState.value.copy(isSyncing = true, errorBanner = null)
        scope.launch {
            runCatching {
                val tokens = if (isSignUp) {
                    syncClient.signUpWithEmail(
                        curSession.supabaseUrl,
                        curSession.supabaseAnonKey,
                        email,
                        password
                    )
                } else {
                    syncClient.signInWithEmail(
                        curSession.supabaseUrl,
                        curSession.supabaseAnonKey,
                        email,
                        password
                    )
                }
                val authedSession = curSession.copy(
                    accessToken = tokens.accessToken,
                    refreshToken = tokens.refreshToken,
                    userId = tokens.userId,
                    userEmail = tokens.userEmail,
                    familyId = "",
                    boundChildId = null
                )
                val existingMembership = syncClient.fetchExistingMembership(authedSession)
                if (existingMembership != null) {
                    val joinedSession = authedSession.copy(
                        familyId = existingMembership.familyId,
                        accountRole = existingMembership.role,
                        boundChildId = existingMembership.boundChildId
                    )
                    val remoteSnap = syncClient.fetchFamilySnapshot(
                        joinedSession,
                        _uiState.value.persisted.localTaskV12Meta
                    )
                    val nextPersisted = _uiState.value.persisted.copy(
                        syncBackendMode = SyncBackendMode.SUPABASE_CLOUD,
                        deviceViewMode = DeviceViewMode.PARENT_MODE,
                        lockedChildIdOnParentDevice = null,
                        cloudSession = joinedSession,
                        cloudCachedSnapshot = remoteSnap
                    )
                    persistAndPublish(
                        nextPersisted,
                        isSyncing = false,
                        status = "登录成功，已同步家庭「${remoteSnap.family.name}」（${joinedSession.accountRole.label}）"
                    )
                    startRealtimeAndRefresh()
                } else {
                    val nextPersisted = _uiState.value.persisted.copy(cloudSession = authedSession)
                    persistAndPublish(
                        nextPersisted,
                        isSyncing = false,
                        status = "账号已登录！请创建新家庭，或输入家长/儿童邀请码加入家庭。"
                    )
                }
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    errorBanner = err.message ?: "账号验证失败"
                )
            }
        }
    }

    fun createCloudFamily(familyName: String, displayName: String) {
        val curSession = _uiState.value.persisted.cloudSession
        if (!curSession.isAuthenticated) {
            postError("请先登录账号后再创建家庭")
            return
        }
        _uiState.value = _uiState.value.copy(isSyncing = true, errorBanner = null)
        scope.launch {
            runCatching {
                val membership = syncClient.createFamilyWithParent(curSession, familyName, displayName)
                val joinedSession = curSession.copy(
                    familyId = membership.familyId,
                    accountRole = membership.role,
                    boundChildId = null
                )
                val starterChild = ChildProfile(
                    id = UUID.randomUUID().toString(),
                    familyId = membership.familyId,
                    nickname = "宝贝",
                    colorHex = "#2563EB",
                    childInviteCode = generateInviteCode("KD"),
                    sortOrder = 0
                )
                syncClient.upsertChild(joinedSession, starterChild)
                val remoteSnap = syncClient.fetchFamilySnapshot(
                    joinedSession,
                    _uiState.value.persisted.localTaskV12Meta
                )
                val nextPersisted = _uiState.value.persisted.copy(
                    syncBackendMode = SyncBackendMode.SUPABASE_CLOUD,
                    deviceViewMode = DeviceViewMode.PARENT_MODE,
                    lockedChildIdOnParentDevice = null,
                    cloudSession = joinedSession,
                    cloudCachedSnapshot = remoteSnap
                )
                persistAndPublish(
                    nextPersisted,
                    isSyncing = false,
                    status = "家庭「${remoteSnap.family.name}」创建成功！家长邀请码：${remoteSnap.family.parentInviteCode}"
                )
                startRealtimeAndRefresh()
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    errorBanner = err.message ?: "创建家庭失败"
                )
            }
        }
    }

    fun joinCloudFamilyByInvite(inviteCode: String, displayName: String) {
        val curSession = _uiState.value.persisted.cloudSession
        if (!curSession.isAuthenticated) {
            postError("请先登录账号后再输入邀请码")
            return
        }
        if (inviteCode.trim().isBlank()) {
            postError("请输入家长邀请码（PR-...）或儿童邀请码（KD-...）")
            return
        }
        _uiState.value = _uiState.value.copy(isSyncing = true, errorBanner = null)
        scope.launch {
            runCatching {
                val membership = syncClient.joinFamilyByInviteCode(curSession, inviteCode, displayName)
                val joinedSession = curSession.copy(
                    familyId = membership.familyId,
                    accountRole = membership.role,
                    boundChildId = membership.boundChildId
                )
                val remoteSnap = syncClient.fetchFamilySnapshot(
                    joinedSession,
                    _uiState.value.persisted.localTaskV12Meta
                )
                val nextPersisted = _uiState.value.persisted.copy(
                    syncBackendMode = SyncBackendMode.SUPABASE_CLOUD,
                    deviceViewMode = DeviceViewMode.PARENT_MODE,
                    lockedChildIdOnParentDevice = null,
                    cloudSession = joinedSession,
                    cloudCachedSnapshot = remoteSnap
                )
                persistAndPublish(
                    nextPersisted,
                    forceTab = TopDestination.TIMETABLE,
                    isSyncing = false,
                    status = "成功加入「${remoteSnap.family.name}」，当前身份：${joinedSession.accountRole.label}"
                )
                startRealtimeAndRefresh()
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    errorBanner = err.message ?: "加入家庭失败"
                )
            }
        }
    }

    fun refreshCloudNow() {
        val cur = _uiState.value.persisted
        if (!cur.cloudSession.hasJoinedFamily) {
            postError("当前尚未加入云端家庭")
            return
        }
        _uiState.value = _uiState.value.copy(isSyncing = true, errorBanner = null)
        scope.launch {
            runCatching {
                val activeSession = fetchWithAutoRefresh(cur.cloudSession) { session ->
                    session to syncClient.fetchFamilySnapshot(
                        session,
                        _uiState.value.persisted.localTaskV12Meta
                    )
                }
                val nextPersisted = _uiState.value.persisted.copy(
                    syncBackendMode = SyncBackendMode.SUPABASE_CLOUD,
                    cloudSession = activeSession.first,
                    cloudCachedSnapshot = activeSession.second
                )
                persistAndPublish(
                    nextPersisted,
                    isSyncing = false,
                    status = "已拉取最新云端时间表"
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    errorBanner = "离线缓存已保留；云端刷新失败：${err.message}"
                )
            }
        }
    }

    fun signOutCloudAccount() {
        syncClient.disconnectRealtime()
        val cur = _uiState.value.persisted
        val clearedSession = cur.cloudSession.copy(
            accessToken = "",
            refreshToken = "",
            userId = "",
            userEmail = "",
            familyId = "",
            boundChildId = null
        )
        persistAndPublish(
            cur.copy(
                syncBackendMode = SyncBackendMode.LOCAL_DEMO,
                deviceViewMode = DeviceViewMode.PARENT_MODE,
                lockedChildIdOnParentDevice = null,
                cloudSession = clearedSession
            ),
            realtimeConnected = false,
            status = "已退出云端账号并切回本地体验模式"
        )
    }

    // ---- 内部同步与状态协调 ----

    private fun startRealtimeAndRefresh() {
        val session = _uiState.value.persisted.cloudSession
        if (!session.hasJoinedFamily) return

        syncClient.connectRealtime(
            session = session,
            onConnectionState = { connected ->
                _uiState.value = _uiState.value.copy(realtimeConnected = connected)
            },
            onRemoteChange = {
                scope.launch {
                    runCatching {
                        val current = _uiState.value.persisted
                        if (current.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD && current.cloudSession.hasJoinedFamily) {
                            val snap = syncClient.fetchFamilySnapshot(
                                current.cloudSession,
                                current.localTaskV12Meta
                            )
                            persistAndPublish(current.copy(cloudCachedSnapshot = snap))
                        }
                    }
                }
            }
        )

        scope.launch {
            runCatching {
                val (freshSession, snap) = fetchWithAutoRefresh(session) { s ->
                    s to syncClient.fetchFamilySnapshot(
                        s,
                        _uiState.value.persisted.localTaskV12Meta
                    )
                }
                val current = _uiState.value.persisted
                persistAndPublish(
                    current.copy(
                        cloudSession = freshSession,
                        cloudCachedSnapshot = snap
                    )
                )
            }
        }
    }

    private fun runCloudMutation(successStatus: String, block: (CloudSession) -> Unit) {
        val curSession = _uiState.value.persisted.cloudSession
        if (!curSession.hasJoinedFamily) {
            postError("尚未连接云端家庭")
            return
        }
        _uiState.value = _uiState.value.copy(isSyncing = true, errorBanner = null)
        scope.launch {
            runCatching {
                val (validSession, freshSnapshot) = fetchWithAutoRefresh(curSession) { s ->
                    block(s)
                    s to syncClient.fetchFamilySnapshot(
                        s,
                        _uiState.value.persisted.localTaskV12Meta
                    )
                }
                val latest = _uiState.value.persisted
                persistAndPublish(
                    latest.copy(
                        cloudSession = validSession,
                        cloudCachedSnapshot = freshSnapshot
                    ),
                    isSyncing = false,
                    status = successStatus
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    errorBanner = err.message ?: "云端同步保存失败"
                )
            }
        }
    }

    private fun <T> fetchWithAutoRefresh(session: CloudSession, action: (CloudSession) -> T): T {
        return try {
            action(session)
        } catch (firstErr: Exception) {
            if (session.refreshToken.isNotBlank()) {
                val refreshed = syncClient.refreshSession(session)
                action(refreshed)
            } else {
                throw firstErr
            }
        }
    }

    private fun persistAndPublish(
        nextPersisted: PersistedAppState,
        forceTab: TopDestination? = null,
        realtimeConnected: Boolean = _uiState.value.realtimeConnected,
        isSyncing: Boolean = _uiState.value.isSyncing,
        status: String? = _uiState.value.statusBanner
    ) {
        stateStore.save(nextPersisted)
        val prev = _uiState.value
        val resolvedPerms = PinAndPermissionManager.resolvePermissions(nextPersisted)
        val safeTab = when {
            forceTab != null -> forceTab
            prev.currentTab == TopDestination.FAMILY && !resolvedPerms.canManageFamilyAndPin -> TopDestination.TIMETABLE
            else -> prev.currentTab
        }
        val nextUi = buildUiState(
            persisted = nextPersisted,
            selectedDate = prev.selectedDate,
            currentTab = safeTab,
            calendarViewType = prev.calendarViewType,
            showAll24Hours = prev.showAll24Hours,
            useGridInPhoneWeekView = prev.useGridInPhoneWeekView,
            realtimeConnected = realtimeConnected,
            isSyncing = isSyncing,
            statusBanner = status,
            errorBanner = null
        )
        _uiState.value = nextUi
        onStatePersisted?.invoke(nextPersisted, nextUi.activeSnapshot)
    }

    private fun postError(msg: String) {
        _uiState.value = _uiState.value.copy(errorBanner = msg, statusBanner = null)
    }

    private fun buildUiState(
        persisted: PersistedAppState,
        selectedDate: LocalDate,
        currentTab: TopDestination = TopDestination.TIMETABLE,
        calendarViewType: CalendarViewType = CalendarViewType.WEEK,
        showAll24Hours: Boolean = false,
        useGridInPhoneWeekView: Boolean = false,
        realtimeConnected: Boolean = false,
        isSyncing: Boolean = false,
        statusBanner: String? = null,
        errorBanner: String? = null
    ): TimetableUiState {
        val activeSnap = if (persisted.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD) {
            persisted.cloudCachedSnapshot ?: persisted.localDemoSnapshot
        } else {
            persisted.localDemoSnapshot
        }
        val perms = PinAndPermissionManager.resolvePermissions(persisted)
        return TimetableUiState(
            persisted = persisted,
            activeSnapshot = activeSnap,
            permissions = perms,
            currentTab = currentTab,
            calendarViewType = calendarViewType,
            selectedDate = selectedDate,
            showAll24Hours = showAll24Hours,
            useGridInPhoneWeekView = useGridInPhoneWeekView,
            realtimeConnected = realtimeConnected,
            isSyncing = isSyncing,
            statusBanner = statusBanner,
            errorBanner = errorBanner
        )
    }

    private fun generateInviteCode(prefix: String): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val sb = StringBuilder(prefix.uppercase()).append('-')
        repeat(6) {
            sb.append(alphabet[inviteRandom.nextInt(alphabet.length)])
        }
        return sb.toString()
    }
}
