package com.kidstimetable.app.alerts

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.kidstimetable.app.MainActivity
import com.kidstimetable.app.data.JsonStateStore
import com.kidstimetable.app.domain.AlertAndDragHelper
import com.kidstimetable.app.domain.PlannedAlarm
import com.kidstimetable.app.model.FamilySnapshot
import com.kidstimetable.app.model.PersistedAppState
import com.kidstimetable.app.model.SyncBackendMode
import java.io.File
import java.time.LocalDateTime
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

object ChineseTtsSpeaker {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ttsEngine: TextToSpeech? = null
    private var isEngineReady = false
    private var pendingUtterance: Pair<String, ((Boolean) -> Unit)?>? = null

    fun speak(
        context: Context,
        text: String,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        val clean = text.trim()
        if (clean.isBlank()) {
            onComplete?.invoke(false)
            return
        }
        val appContext = context.applicationContext
        mainHandler.post {
            val engine = ttsEngine
            if (engine != null && isEngineReady) {
                dispatchSpeak(engine, clean, onComplete)
                return@post
            }
            pendingUtterance = clean to onComplete
            if (ttsEngine == null) {
                ttsEngine = TextToSpeech(appContext) { status ->
                    mainHandler.post {
                        val initialized = ttsEngine
                        if (status == TextToSpeech.SUCCESS && initialized != null) {
                            configureChineseLocale(initialized)
                            isEngineReady = true
                            val pending = pendingUtterance
                            pendingUtterance = null
                            if (pending != null) {
                                dispatchSpeak(initialized, pending.first, pending.second)
                            }
                        } else {
                            isEngineReady = false
                            ttsEngine = null
                            val pending = pendingUtterance
                            pendingUtterance = null
                            pending?.second?.invoke(false)
                        }
                    }
                }
            }
        }
    }

    fun stop() {
        mainHandler.post {
            runCatching { ttsEngine?.stop() }
        }
    }

    private fun configureChineseLocale(engine: TextToSpeech) {
        val candidates = listOf(Locale.SIMPLIFIED_CHINESE, Locale.CHINESE, Locale.TAIWAN)
        for (loc in candidates) {
            val result = engine.setLanguage(loc)
            if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
                break
            }
        }
    }

    private fun dispatchSpeak(
        engine: TextToSpeech,
        text: String,
        onComplete: ((Boolean) -> Unit)?
    ) {
        val utteranceId = "kids_tt_${UUID.randomUUID()}"
        val finished = AtomicBoolean(false)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit

            override fun onDone(id: String?) {
                if (id == utteranceId && finished.compareAndSet(false, true)) {
                    onComplete?.invoke(true)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId && finished.compareAndSet(false, true)) {
                    onComplete?.invoke(false)
                }
            }

            override fun onError(id: String?, errorCode: Int) {
                if (id == utteranceId && finished.compareAndSet(false, true)) {
                    onComplete?.invoke(false)
                }
            }

            override fun onStop(id: String?, interrupted: Boolean) {
                if (id == utteranceId && finished.compareAndSet(false, true)) {
                    onComplete?.invoke(false)
                }
            }
        })
        val code = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (code == TextToSpeech.ERROR && finished.compareAndSet(false, true)) {
            onComplete?.invoke(false)
        }
    }
}

object AlarmScheduler {
    const val CHANNEL_ID = "kids_timetable_alerts_v1"
    const val ACTION_TASK_ALERT = "com.kidstimetable.app.ACTION_TASK_ALERT"

    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_CHILD_NAME = "extra_child_name"
    const val EXTRA_START_TIME = "extra_start_time"
    const val EXTRA_END_TIME = "extra_end_time"
    const val EXTRA_RESPONSIBLE = "extra_responsible"
    const val EXTRA_NOTES = "extra_notes"
    const val EXTRA_LEAD_MINUTES = "extra_lead_minutes"
    const val EXTRA_VOICE_ENABLED = "extra_voice_enabled"
    const val EXTRA_SPEECH_TEXT = "extra_speech_text"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    private const val PREFS_NAME = "kids_timetable_alarm_codes"
    private const val KEY_SCHEDULED_CODES = "scheduled_codes"

    fun ensureNotificationChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "儿童日程提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "按设定提前时间提醒孩子日程并支持中文语音朗读"
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun loadAndSyncAlarms(context: Context) {
        val appCtx = context.applicationContext
        val store = JsonStateStore(File(appCtx.filesDir, "kids_timetable_state.json"))
        val loaded = store.loadOrDefault()
        val snapshot = activeSnapshotOf(loaded)
        syncAlarms(appCtx, loaded, snapshot)
    }

    @Synchronized
    fun syncAlarms(
        context: Context,
        persisted: PersistedAppState,
        snapshot: FamilySnapshot
    ) {
        val appCtx = context.applicationContext
        ensureNotificationChannel(appCtx)
        val alarmManager = appCtx.getSystemService(AlarmManager::class.java) ?: return
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // 1. 清除旧闹钟，避免已删除或修改时间的旧任务误响
        val oldCodes = prefs.getStringSet(KEY_SCHEDULED_CODES, emptySet()).orEmpty()
        for (codeStr in oldCodes) {
            val code = codeStr.toIntOrNull() ?: continue
            val existingPi = buildPendingIntent(
                appCtx,
                code,
                null,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (existingPi != null) {
                alarmManager.cancel(existingPi)
                existingPi.cancel()
            }
        }

        // 2. 规划未来 7 天提醒闹钟
        val upcoming = AlertAndDragHelper.computeUpcomingAlarms(
            persisted = persisted,
            snapshot = snapshot,
            now = LocalDateTime.now()
        )
        if (upcoming.isEmpty()) {
            prefs.edit().putStringSet(KEY_SCHEDULED_CODES, emptySet()).apply()
            return
        }

        val scheduledCodes = mutableSetOf<String>()
        for (planned in upcoming) {
            val pi = buildPendingIntent(
                appCtx,
                planned.requestCode,
                planned,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ) ?: continue
            scheduleAlarmSafely(alarmManager, planned.triggerEpochMillis, pi)
            scheduledCodes.add(planned.requestCode.toString())
        }
        prefs.edit().putStringSet(KEY_SCHEDULED_CODES, scheduledCodes).apply()
    }

    internal fun activeSnapshotOf(persisted: PersistedAppState): FamilySnapshot {
        return if (persisted.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD) {
            persisted.cloudCachedSnapshot ?: persisted.localDemoSnapshot
        } else {
            persisted.localDemoSnapshot
        }
    }

    private fun buildPendingIntent(
        context: Context,
        requestCode: Int,
        planned: PlannedAlarm?,
        flags: Int
    ): PendingIntent? {
        val intent = Intent(context, TaskAlertReceiver::class.java).apply {
            action = ACTION_TASK_ALERT
            if (planned != null) {
                val occ = planned.occurrence
                putExtra(EXTRA_TITLE, occ.title)
                putExtra(EXTRA_CHILD_NAME, occ.childNickname)
                putExtra(EXTRA_START_TIME, occ.startTime)
                putExtra(EXTRA_END_TIME, occ.endTime)
                putExtra(EXTRA_RESPONSIBLE, occ.responsiblePerson)
                putExtra(EXTRA_NOTES, occ.notes)
                putExtra(EXTRA_LEAD_MINUTES, occ.alertMinutesBefore ?: 0)
                putExtra(EXTRA_VOICE_ENABLED, occ.voiceReadoutEnabled)
                putExtra(
                    EXTRA_SPEECH_TEXT,
                    AlertAndDragHelper.buildSpeechText(occ, isAlarmTrigger = true)
                )
                putExtra(EXTRA_NOTIFICATION_ID, requestCode)
            }
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    private fun scheduleAlarmSafely(
        alarmManager: AlarmManager,
        triggerEpochMillis: Long,
        pi: PendingIntent
    ) {
        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerEpochMillis, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerEpochMillis, pi)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerEpochMillis, pi)
        }
    }
}

class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            runCatching { AlarmScheduler.loadAndSyncAlarms(context) }
        }
    }
}

class TaskAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != AlarmScheduler.ACTION_TASK_ALERT) return

        val store = JsonStateStore(File(context.filesDir, "kids_timetable_state.json"))
        val persisted = store.loadOrDefault()
        val snapshot = AlarmScheduler.activeSnapshotOf(persisted)

        // 触发后顺带滚动补齐后续新闹钟
        runCatching { AlarmScheduler.syncAlarms(context, persisted, snapshot) }

        if (!persisted.deviceAlertsEnabled) return

        val title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE).orEmpty()
        if (title.isBlank()) return
        val childName = intent.getStringExtra(AlarmScheduler.EXTRA_CHILD_NAME).orEmpty()
        val startTime = intent.getStringExtra(AlarmScheduler.EXTRA_START_TIME).orEmpty()
        val endTime = intent.getStringExtra(AlarmScheduler.EXTRA_END_TIME).orEmpty()
        val responsible = intent.getStringExtra(AlarmScheduler.EXTRA_RESPONSIBLE).orEmpty()
        val notes = intent.getStringExtra(AlarmScheduler.EXTRA_NOTES).orEmpty()
        val leadMinutes = intent.getIntExtra(AlarmScheduler.EXTRA_LEAD_MINUTES, 0)
        val voiceEnabled = intent.getBooleanExtra(AlarmScheduler.EXTRA_VOICE_ENABLED, false)
        val speechText = intent.getStringExtra(AlarmScheduler.EXTRA_SPEECH_TEXT).orEmpty()
        val notificationId = intent.getIntExtra(AlarmScheduler.EXTRA_NOTIFICATION_ID, 20001)

        postAlertNotification(
            context = context,
            notificationId = notificationId,
            childName = childName,
            title = title,
            startTime = startTime,
            endTime = endTime,
            leadMinutes = leadMinutes,
            responsible = responsible,
            notes = notes
        )

        if (voiceEnabled && persisted.deviceVoiceReadoutEnabled && speechText.isNotBlank()) {
            val pendingResult = goAsync()
            val finished = AtomicBoolean(false)
            val mainHandler = Handler(Looper.getMainLooper())
            val safetyRelease = Runnable {
                if (finished.compareAndSet(false, true)) {
                    runCatching { pendingResult.finish() }
                }
            }
            mainHandler.postDelayed(safetyRelease, 8_500L)
            ChineseTtsSpeaker.speak(context, speechText) {
                mainHandler.removeCallbacks(safetyRelease)
                if (finished.compareAndSet(false, true)) {
                    runCatching { pendingResult.finish() }
                }
            }
        }
    }

    private fun postAlertNotification(
        context: Context,
        notificationId: Int,
        childName: String,
        title: String,
        startTime: String,
        endTime: String,
        leadMinutes: Int,
        responsible: String,
        notes: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        AlarmScheduler.ensureNotificationChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val leadBadge = if (leadMinutes > 0) "（${leadMinutes}分钟后开始）" else "（现在开始）"
        val bodyLines = buildList {
            add("时间：$startTime - $endTime$leadBadge")
            if (responsible.isNotBlank()) add("负责人：$responsible")
            if (notes.isNotBlank()) add("备注：$notes")
        }.joinToString("\n")

        val notification = NotificationCompat.Builder(context, AlarmScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("$childName · $title")
            .setContentText(bodyLines)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyLines))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()

        manager.notify(notificationId, notification)
    }
}
