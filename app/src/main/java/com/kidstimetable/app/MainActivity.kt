package com.kidstimetable.app

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.kidstimetable.app.alerts.AlarmScheduler
import com.kidstimetable.app.alerts.ChineseTtsSpeaker
import com.kidstimetable.app.alerts.InAppAlertNotice
import com.kidstimetable.app.data.JsonStateStore
import com.kidstimetable.app.data.TimetableController
import com.kidstimetable.app.data.TopDestination
import com.kidstimetable.app.domain.AlertAndDragHelper
import com.kidstimetable.app.domain.DragUpdateScope
import com.kidstimetable.app.domain.SnapTimeResult
import com.kidstimetable.app.model.CalendarViewType
import com.kidstimetable.app.model.ExceptionType
import com.kidstimetable.app.model.ExpandedOccurrence
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.ui.components.CompactDateBar
import com.kidstimetable.app.ui.components.DragTimeScopeChoiceDialog
import com.kidstimetable.app.ui.components.EnterKidsModeDialog
import com.kidstimetable.app.ui.components.OccurrenceDetailAndExceptionDialog
import com.kidstimetable.app.ui.components.TaskEditorDialog
import com.kidstimetable.app.ui.components.TimetableTopBar
import com.kidstimetable.app.ui.components.UnlockParentPinDialog
import com.kidstimetable.app.ui.components.formatPeriodTitle
import com.kidstimetable.app.ui.screens.CloudSyncScreen
import com.kidstimetable.app.ui.screens.DayTimetableView
import com.kidstimetable.app.ui.screens.FamilyManagementScreen
import com.kidstimetable.app.ui.screens.MonthTimetableView
import com.kidstimetable.app.ui.screens.WeekTimetableView
import com.kidstimetable.app.ui.theme.KidsTimetableTheme
import kotlinx.coroutines.delay
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

private data class PendingDragMove(
    val moved: ExpandedOccurrence,
    val previousTitle: String,
    val newStartTime: String,
    val newEndTime: String
)

class TimetableAppViewModel(application: Application) : AndroidViewModel(application) {
    val controller = TimetableController(
        stateStore = JsonStateStore(File(application.filesDir, "kids_timetable_state.json")),
        onStatePersisted = { persisted, snapshot ->
            runCatching { AlarmScheduler.syncAlarms(application, persisted, snapshot) }
        }
    )

    override fun onCleared() {
        ChineseTtsSpeaker.stop()
        controller.close()
        super.onCleared()
    }
}

class MainActivity : ComponentActivity() {
    private val viewModel: TimetableAppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { ChineseTtsSpeaker.warmUp(this) }
        enableEdgeToEdge()
        setContent {
            KidsTimetableTheme {
                KidsTimetableRoot(controller = viewModel.controller)
            }
        }
    }
}

@Composable
fun KidsTimetableRoot(controller: TimetableController) {
    val state by controller.uiState.collectAsState()
    val ttsUiState by ChineseTtsSpeaker.uiState.collectAsState()
    val inAppAlertBanner by AlarmScheduler.inAppAlertBanner.collectAsState()
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val isTabletWide = config.screenWidthDp >= 720

    var showTaskEditor by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<ScheduleTask?>(null) }
    var editingOccurrence by remember { mutableStateOf<ExpandedOccurrence?>(null) }
    var defaultEditorDate by remember { mutableStateOf<LocalDate?>(null) }
    var activeOccurrence by remember { mutableStateOf<ExpandedOccurrence?>(null) }
    var pendingDragMove by remember { mutableStateOf<PendingDragMove?>(null) }
    var showEnterKidsDialog by remember { mutableStateOf(false) }
    var showUnlockPinDialog by remember { mutableStateOf(false) }
    var notifPermissionRequested by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { }
    )
    LaunchedEffect(state.persisted.deviceAlertsEnabled) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            state.persisted.deviceAlertsEnabled &&
            !notifPermissionRequested &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionRequested = true
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 前台准点巡检：界面打开期间每 3 秒校验一次到点日程，配合 FiredAlertLedger 幂等触发横幅、通知与语音播报
    LaunchedEffect(state.persisted.deviceAlertsEnabled) {
        if (!state.persisted.deviceAlertsEnabled) return@LaunchedEffect
        while (true) {
            val curState = controller.uiState.value
            if (curState.persisted.deviceAlertsEnabled) {
                val firedKeys = AlarmScheduler.getFiredAlertKeys(context)
                val dueList = AlertAndDragHelper.findDueForegroundAlarms(
                    persisted = curState.persisted,
                    snapshot = curState.activeSnapshot,
                    now = LocalDateTime.now(),
                    alreadyFiredKeys = firedKeys
                )
                for (due in dueList) {
                    val occ = due.occurrence
                    val speech = AlertAndDragHelper.buildSpeechText(
                        occurrence = occ,
                        timeFormat = curState.persisted.timeDisplayFormat,
                        isAlarmTrigger = true
                    )
                    AlarmScheduler.dispatchDueAlert(
                        context = context,
                        persisted = curState.persisted,
                        snapshot = curState.activeSnapshot,
                        dedupKey = due.dedupKey,
                        notificationId = due.requestCode,
                        childName = occ.childNickname,
                        title = occ.title,
                        startTime = occ.startTime,
                        endTime = occ.endTime,
                        responsible = occ.responsiblePerson,
                        notes = occ.notes,
                        leadMinutes = due.effectiveLeadMinutes,
                        voiceEnabled = occ.voiceReadoutEnabled,
                        speechText = speech
                    )
                }
            }
            delay(3_000L)
        }
    }

    val handleDragDropAfter: (ExpandedOccurrence, ExpandedOccurrence) -> Unit = { moved, previous ->
        when (val snapRes = AlertAndDragHelper.computeSnapAfterPrevious(moved, previous)) {
            is SnapTimeResult.Error -> controller.postUserError(snapRes.message)
            is SnapTimeResult.Success -> {
                val rawTask = state.activeSnapshot.tasks.firstOrNull { it.id == moved.taskId }
                if (rawTask != null) {
                    when (AlertAndDragHelper.resolveDragScope(rawTask, moved)) {
                        DragUpdateScope.DIRECT_SINGLE_TASK -> {
                            val err = controller.applyDraggedOccurrenceTime(
                                occurrence = moved,
                                newStartTime = snapRes.newStartTime,
                                newEndTime = snapRes.newEndTime,
                                singleDateOnly = false
                            )
                            if (err != null) controller.postUserError(err)
                        }
                        DragUpdateScope.NEEDS_USER_SCOPE_CHOICE -> {
                            pendingDragMove = PendingDragMove(
                                moved = moved,
                                previousTitle = previous.title,
                                newStartTime = snapRes.newStartTime,
                                newEndTime = snapRes.newEndTime
                            )
                        }
                    }
                }
            }
        }
    }

    val availableDestinations = remember(state.permissions.canManageFamilyAndPin) {
        if (state.permissions.canManageFamilyAndPin) {
            listOf(TopDestination.TIMETABLE, TopDestination.FAMILY, TopDestination.CLOUD_SYNC)
        } else {
            listOf(TopDestination.TIMETABLE, TopDestination.CLOUD_SYNC)
        }
    }

    val navBadge: (TopDestination) -> String = { dest ->
        when (dest) {
            TopDestination.TIMETABLE -> "历"
            TopDestination.FAMILY -> "家"
            TopDestination.CLOUD_SYNC -> "云"
        }
    }
    val canShowAddFab = state.currentTab == TopDestination.TIMETABLE && state.permissions.canEditSchedule

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        if (isTabletWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    availableDestinations.forEach { dest ->
                        NavigationRailItem(
                            selected = state.currentTab == dest,
                            onClick = { controller.selectTab(dest) },
                            icon = {
                                Text(
                                    text = navBadge(dest),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            },
                            label = { Text(dest.label) }
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    MainScreenBody(
                        state = state,
                        isWideScreen = true,
                        controller = controller,
                        inAppAlert = inAppAlertBanner,
                        onDismissInAppAlert = {
                            ChineseTtsSpeaker.stop()
                            AlarmScheduler.dismissInAppBanner()
                        },
                        onOpenNewTask = { date ->
                            editingTask = null
                            editingOccurrence = null
                            defaultEditorDate = date
                            showTaskEditor = true
                        },
                        onSelectOccurrence = { activeOccurrence = it },
                        onDragMoveAfter = handleDragDropAfter,
                        onRequestEnterKidsMode = { showEnterKidsDialog = true },
                        onRequestUnlockParentMode = { showUnlockPinDialog = true }
                    )

                    if (canShowAddFab) {
                        FloatingActionButton(
                            onClick = {
                                editingTask = null
                                editingOccurrence = null
                                defaultEditorDate = state.selectedDate
                                showTaskEditor = true
                            },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(20.dp)
                        ) {
                            Text(
                                text = "+ 日程",
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                }
            }
        } else {
            Scaffold(
                floatingActionButton = {
                    if (canShowAddFab) {
                        FloatingActionButton(
                            onClick = {
                                editingTask = null
                                editingOccurrence = null
                                defaultEditorDate = state.selectedDate
                                showTaskEditor = true
                            },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Text(
                                text = "+ 日程",
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        }
                    }
                },
                bottomBar = {
                    NavigationBar {
                        availableDestinations.forEach { dest ->
                            NavigationBarItem(
                                selected = state.currentTab == dest,
                                onClick = { controller.selectTab(dest) },
                                icon = {
                                    Text(
                                        text = navBadge(dest),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                },
                                label = { Text(dest.label) }
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    MainScreenBody(
                        state = state,
                        isWideScreen = false,
                        controller = controller,
                        inAppAlert = inAppAlertBanner,
                        onDismissInAppAlert = {
                            ChineseTtsSpeaker.stop()
                            AlarmScheduler.dismissInAppBanner()
                        },
                        onOpenNewTask = { date ->
                            editingTask = null
                            editingOccurrence = null
                            defaultEditorDate = date
                            showTaskEditor = true
                        },
                        onSelectOccurrence = { activeOccurrence = it },
                        onDragMoveAfter = handleDragDropAfter,
                        onRequestEnterKidsMode = { showEnterKidsDialog = true },
                        onRequestUnlockParentMode = { showUnlockPinDialog = true }
                    )
                }
            }
        }
    }

    // ---- 弹窗层 ----

    if (showTaskEditor && state.permissions.canEditSchedule) {
        TaskEditorDialog(
            initialTask = editingTask,
            children = state.activeSnapshot.children,
            defaultDate = defaultEditorDate ?: state.selectedDate,
            timeFormat = state.persisted.timeDisplayFormat,
            editingOccurrence = editingOccurrence,
            onDismiss = {
                showTaskEditor = false
                editingTask = null
                editingOccurrence = null
                defaultEditorDate = null
            },
            onSave = { draft -> controller.saveScheduleTask(draft) }
        )
    }

    val selectedOcc = activeOccurrence
    if (selectedOcc != null) {
        val rawTask = state.activeSnapshot.tasks.firstOrNull { it.id == selectedOcc.taskId }
        val speechText = remember(selectedOcc, state.persisted.timeDisplayFormat) {
            AlertAndDragHelper.buildSpeechText(
                occurrence = selectedOcc,
                timeFormat = state.persisted.timeDisplayFormat,
                isAlarmTrigger = false
            )
        }
        OccurrenceDetailAndExceptionDialog(
            occurrence = selectedOcc,
            underlyingTask = rawTask,
            canEdit = state.permissions.canEditSchedule,
            timeFormat = state.persisted.timeDisplayFormat,
            ttsUiState = ttsUiState,
            onDismiss = {
                ChineseTtsSpeaker.stopAndResetNotice()
                activeOccurrence = null
            },
            onSpeakOccurrence = {
                ChineseTtsSpeaker.speak(context, speechText)
            },
            onStopSpeaking = {
                ChineseTtsSpeaker.stop()
            },
            onRaiseVolumeAndSpeak = {
                ChineseTtsSpeaker.raiseMediaVolumeAndSpeak(context, speechText)
            },
            onInstallTtsData = {
                ChineseTtsSpeaker.openInstallTtsData(context)
            },
            onOpenTtsSettings = {
                ChineseTtsSpeaker.openSystemTtsSettings(context)
            },
            onSkipSingleOccurrence = { notes ->
                controller.saveSingleOccurrenceException(
                    taskId = selectedOcc.taskId,
                    childId = selectedOcc.childId,
                    date = selectedOcc.date,
                    type = ExceptionType.SKIP,
                    overrideNotes = notes
                )
            },
            onOverrideSingleOccurrence = { st, et, resp, notes ->
                controller.saveSingleOccurrenceException(
                    taskId = selectedOcc.taskId,
                    childId = selectedOcc.childId,
                    date = selectedOcc.date,
                    type = ExceptionType.OVERRIDE,
                    overrideStartTime = st,
                    overrideEndTime = et,
                    overrideResponsiblePerson = resp,
                    overrideNotes = notes
                )
            },
            onRestoreDefaultOccurrence = {
                controller.clearSingleOccurrenceException(
                    taskId = selectedOcc.taskId,
                    childId = selectedOcc.childId,
                    date = selectedOcc.date
                )
            },
            onRequestEditWholeSeries = {
                if (rawTask != null) {
                    editingTask = rawTask
                    editingOccurrence = selectedOcc
                    defaultEditorDate = LocalDate.parse(selectedOcc.date)
                    showTaskEditor = true
                }
            },
            onRequestDeleteWholeSeries = {
                controller.deleteScheduleTask(selectedOcc.taskId)
            }
        )
    }

    val pendingMove = pendingDragMove
    if (pendingMove != null) {
        DragTimeScopeChoiceDialog(
            movedOccurrence = pendingMove.moved,
            previousTitle = pendingMove.previousTitle,
            newStartTime = pendingMove.newStartTime,
            newEndTime = pendingMove.newEndTime,
            timeFormat = state.persisted.timeDisplayFormat,
            onApplySingleDateOnly = {
                val err = controller.applyDraggedOccurrenceTime(
                    occurrence = pendingMove.moved,
                    newStartTime = pendingMove.newStartTime,
                    newEndTime = pendingMove.newEndTime,
                    singleDateOnly = true
                )
                if (err != null) controller.postUserError(err)
                pendingDragMove = null
            },
            onApplyWeeklyWeekday = {
                val err = controller.applyDraggedOccurrenceTime(
                    occurrence = pendingMove.moved,
                    newStartTime = pendingMove.newStartTime,
                    newEndTime = pendingMove.newEndTime,
                    singleDateOnly = false
                )
                if (err != null) controller.postUserError(err)
                pendingDragMove = null
            },
            onDismiss = { pendingDragMove = null }
        )
    }

    if (showEnterKidsDialog) {
        EnterKidsModeDialog(
            children = state.activeSnapshot.children,
            isPinAlreadySet = controller.isPinConfigured(),
            onSetPinAndEnter = { newPin, childId ->
                val pinErr = controller.configureParentPin(null, newPin)
                pinErr ?: controller.enterKidsModeOnDevice(childId)
            },
            onEnterWithExistingPin = { childId ->
                controller.enterKidsModeOnDevice(childId)
            },
            onDismiss = { showEnterKidsDialog = false }
        )
    }

    if (showUnlockPinDialog) {
        UnlockParentPinDialog(
            onVerifyPin = { pin -> controller.unlockParentModeWithPin(pin) },
            onDismiss = { showUnlockPinDialog = false }
        )
    }
}

@Composable
private fun MainScreenBody(
    state: com.kidstimetable.app.data.TimetableUiState,
    isWideScreen: Boolean,
    controller: TimetableController,
    inAppAlert: InAppAlertNotice?,
    onDismissInAppAlert: () -> Unit,
    onOpenNewTask: (LocalDate) -> Unit,
    onSelectOccurrence: (ExpandedOccurrence) -> Unit,
    onDragMoveAfter: (ExpandedOccurrence, ExpandedOccurrence) -> Unit,
    onRequestEnterKidsMode: () -> Unit,
    onRequestUnlockParentMode: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TimetableTopBar(
            state = state,
            isWideScreen = isWideScreen,
            onSelectChild = { controller.selectChildFilter(it) },
            onSelectViewType = { controller.setCalendarViewType(it) },
            onToggleTimeFormat = { controller.toggleTimeDisplayFormat() },
            onToggleShowAll24Hours = { controller.toggleShowAll24Hours() },
            onTogglePhoneWeekLayout = { controller.togglePhoneWeekLayout() },
            onToggleDeviceAlerts = { controller.toggleDeviceAlertsEnabled() },
            onToggleDeviceVoiceReadout = { controller.toggleDeviceVoiceReadoutEnabled() },
            onRequestEnterKidsMode = onRequestEnterKidsMode,
            onRequestUnlockParentMode = onRequestUnlockParentMode
        )

        if (inAppAlert != null) {
            val leadTag = if (inAppAlert.leadMinutes > 0) {
                "（${inAppAlert.leadMinutes}分钟后开始）"
            } else {
                "（现在开始）"
            }
            Surface(
                color = Color(0xFFFEF3C7),
                shape = RoundedCornerShape(0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🔔 到点提醒：${inAppAlert.childName} · ${inAppAlert.title} ${inAppAlert.startTime}-${inAppAlert.endTime}$leadTag",
                        color = Color(0xFF92400E),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismissInAppAlert) {
                        Text("我知道了", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (state.errorBanner != null || state.statusBanner != null) {
            val isErr = state.errorBanner != null
            Surface(
                color = if (isErr) Color(0xFFFEE2E2) else Color(0xFFDBEAFE),
                shape = RoundedCornerShape(0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = (state.errorBanner ?: state.statusBanner).orEmpty(),
                        color = if (isErr) Color(0xFFB91C1C) else Color(0xFF1E3A8A),
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { controller.dismissBanners() }) {
                        Text("关闭", fontSize = 12.sp)
                    }
                }
            }
        }

        when (state.currentTab) {
            TopDestination.TIMETABLE -> {
                CompactDateBar(
                    dateTitle = formatPeriodTitle(state.calendarViewType, state.selectedDate),
                    isToday = state.selectedDate == LocalDate.now(),
                    onPrevPeriod = { controller.stepDate(-1) },
                    onToday = { controller.jumpToToday() },
                    onNextPeriod = { controller.stepDate(1) }
                )

                Box(modifier = Modifier.weight(1f)) {
                    when (state.calendarViewType) {
                        CalendarViewType.DAY -> DayTimetableView(
                            snapshot = state.activeSnapshot,
                            selectedDate = state.selectedDate,
                            childFilterId = state.permissions.effectiveChildFilterId,
                            timeFormat = state.persisted.timeDisplayFormat,
                            showAll24Hours = state.showAll24Hours,
                            canEdit = state.permissions.canEditSchedule,
                            isWideScreen = isWideScreen,
                            onClickOccurrence = onSelectOccurrence,
                            onRequestAddAtDate = onOpenNewTask,
                            onMoveOccurrenceAfter = onDragMoveAfter
                        )
                        CalendarViewType.WEEK -> WeekTimetableView(
                            snapshot = state.activeSnapshot,
                            selectedDate = state.selectedDate,
                            childFilterId = state.permissions.effectiveChildFilterId,
                            timeFormat = state.persisted.timeDisplayFormat,
                            showAll24Hours = state.showAll24Hours,
                            canEdit = state.permissions.canEditSchedule,
                            isWideScreen = isWideScreen,
                            useGridOnPhone = state.useGridInPhoneWeekView,
                            onSelectDate = { date ->
                                controller.selectDate(date)
                            },
                            onClickOccurrence = onSelectOccurrence,
                            onRequestAddAtDate = onOpenNewTask
                        )
                        CalendarViewType.MONTH -> MonthTimetableView(
                            snapshot = state.activeSnapshot,
                            selectedDate = state.selectedDate,
                            childFilterId = state.permissions.effectiveChildFilterId,
                            timeFormat = state.persisted.timeDisplayFormat,
                            canEdit = state.permissions.canEditSchedule,
                            isWideScreen = isWideScreen,
                            onSelectDate = { controller.selectDate(it) },
                            onClickOccurrence = onSelectOccurrence,
                            onRequestAddAtDate = onOpenNewTask
                        )
                    }
                }
            }

            TopDestination.FAMILY -> {
                FamilyManagementScreen(
                    state = state,
                    onUpdateFamilyName = { controller.updateFamilyName(it) },
                    onSaveChild = { id, nick, hex -> controller.saveChildProfile(id, nick, hex) },
                    onDeleteChild = { controller.deleteChildProfile(it) },
                    onConfigurePin = { cur, next -> controller.configureParentPin(cur, next) },
                    onResetDemoData = { controller.resetLocalDemoData() }
                )
            }

            TopDestination.CLOUD_SYNC -> {
                CloudSyncScreen(
                    state = state,
                    onSaveEndpoint = { u, k -> controller.saveSupabaseEndpoint(u, k) },
                    onAuthenticate = { e, p, up -> controller.authenticateSupabase(e, p, up) },
                    onCreateCloudFamily = { fn, dn -> controller.createCloudFamily(fn, dn) },
                    onJoinCloudFamily = { code, dn -> controller.joinCloudFamilyByInvite(code, dn) },
                    onRefreshNow = { controller.refreshCloudNow() },
                    onSwitchToLocalDemo = { controller.switchToLocalDemoMode() },
                    onSignOut = { controller.signOutCloudAccount() }
                )
            }
        }
    }
}
