package com.kidstimetable.app.alerts

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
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
import com.kidstimetable.app.model.TimeDisplayFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.LocalDateTime
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

data class InAppAlertNotice(
    val id: String,
    val childName: String,
    val title: String,
    val startTime: String,
    val endTime: String,
    val leadMinutes: Int
)

/**
 * 持久化记录最近 48 小时已触发过的提醒去重键，防止系统广播与前台准点巡检重复播报，
 * 同时避免同分钟内刚刚保存或已响过的提醒重复触发。
 */
object FiredAlertLedger {
    private const val PREFS_FIRED = "kids_timetable_fired_alerts"
    private const val RETENTION_MS = 48L * 3_600_000L

    @Synchronized
    fun getFiredKeys(context: Context, nowMs: Long = System.currentTimeMillis()): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_FIRED, Context.MODE_PRIVATE)
        val all = prefs.all
        if (all.isEmpty()) return emptySet()

        val active = mutableSetOf<String>()
        val expired = mutableListOf<String>()
        for ((k, v) in all) {
            val ts = (v as? Number)?.toLong() ?: 0L
            if (nowMs - ts <= RETENTION_MS) {
                active.add(k)
            } else {
                expired.add(k)
            }
        }
        if (expired.isNotEmpty()) {
            val editor = prefs.edit()
            expired.forEach { editor.remove(it) }
            editor.apply()
        }
        return active
    }

    @Synchronized
    fun tryMarkFired(
        context: Context,
        dedupKey: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (dedupKey.isBlank()) return true
        val prefs = context.applicationContext.getSharedPreferences(PREFS_FIRED, Context.MODE_PRIVATE)
        val existingTs = prefs.getLong(dedupKey, -1L)
        if (existingTs > 0L && nowMs - existingTs <= RETENTION_MS) {
            return false
        }
        val editor = prefs.edit()
        for ((k, v) in prefs.all) {
            val ts = (v as? Number)?.toLong() ?: 0L
            if (nowMs - ts > RETENTION_MS) {
                editor.remove(k)
            }
        }
        editor.putLong(dedupKey, nowMs).apply()
        return true
    }
}

sealed interface TtsUiState {
    data object Idle : TtsUiState
    data class Initializing(val engineLabel: String = "") : TtsUiState
    data class Speaking(val engineLabel: String = "") : TtsUiState
    data class MutedVolume(val pendingText: String) : TtsUiState
    data class Unavailable(
        val reason: String,
        val triedEngines: List<String> = emptyList()
    ) : TtsUiState
}

object ChineseTtsSpeaker {
    private data class ReadyEngine(
        val tts: TextToSpeech,
        val packageName: String?,
        val label: String,
        val locale: Locale,
        val useNetworkSynthesis: Boolean
    )

    private data class LocaleSelection(
        val locale: Locale,
        val useNetworkSynthesis: Boolean
    )

    private data class QueuedAlarmSpeech(
        val appContext: Context,
        val text: String,
        val onComplete: ((Boolean) -> Unit)?
    )

    private val chineseLocaleCandidates: List<Locale> = listOf(
        Locale.SIMPLIFIED_CHINESE,
        Locale.forLanguageTag("cmn-Hans-CN"),
        Locale.forLanguageTag("zh-Hans-CN"),
        Locale.forLanguageTag("zh-SG"),
        Locale.forLanguageTag("zh-HK"),
        Locale.TAIWAN,
        Locale.CHINESE
    )

    private const val INIT_TIMEOUT_MS = 3_500L
    private const val START_TIMEOUT_MS = 3_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _uiState = MutableStateFlow<TtsUiState>(TtsUiState.Idle)
    val uiState: StateFlow<TtsUiState> = _uiState.asStateFlow()

    private var activeEngine: ReadyEngine? = null
    private var initializingTts: TextToSpeech? = null
    private var warmingTts: TextToSpeech? = null
    private var requestGeneration: Long = 0L
    private var activeCompletion: ((Boolean) -> Unit)? = null
    private var activeFocusCleanup: (() -> Unit)? = null
    private var activeRequestIsAlarm: Boolean = false
    private val alarmQueue = ArrayDeque<QueuedAlarmSpeech>()

    /**
     * 应用启动时后台静默预热中文语音引擎，消除首次点击朗读的冷启动延迟。
     */
    fun warmUp(context: Context) {
        val appContext = context.applicationContext
        mainHandler.post {
            if (activeEngine != null || initializingTts != null || warmingTts != null) {
                return@post
            }
            val labelMap = discoverInstalledEngineLabels(appContext)
            val candidates = AlertAndDragHelper.orderTtsEngineCandidates(
                defaultEnginePackage = null,
                installedPackages = labelMap.keys
            ).toMutableList()
            warmUpCandidateAt(appContext, candidates, 0, labelMap, mutableSetOf())
        }
    }

    private fun warmUpCandidateAt(
        appContext: Context,
        candidates: MutableList<String?>,
        index: Int,
        labelMap: MutableMap<String, String>,
        seenPackages: MutableSet<String>
    ) {
        if (activeEngine != null || initializingTts != null || index >= candidates.size) {
            warmingTts = null
            return
        }
        val candidatePkg = candidates[index]
        if (candidatePkg != null && !seenPackages.add(candidatePkg)) {
            warmUpCandidateAt(appContext, candidates, index + 1, labelMap, seenPackages)
            return
        }

        val settled = AtomicBoolean(false)
        var holder: TextToSpeech? = null
        val timeoutRunnable = Runnable {
            if (settled.compareAndSet(false, true)) {
                runCatching { holder?.shutdown() }
                if (warmingTts === holder) warmingTts = null
                warmUpCandidateAt(appContext, candidates, index + 1, labelMap, seenPackages)
            }
        }
        mainHandler.postDelayed(timeoutRunnable, INIT_TIMEOUT_MS)

        val listener = TextToSpeech.OnInitListener { status ->
            mainHandler.post {
                if (!settled.compareAndSet(false, true)) return@post
                mainHandler.removeCallbacks(timeoutRunnable)
                val tts = holder ?: return@post
                if (warmingTts === tts) warmingTts = null

                // 若用户已主动发起朗读请求，则放弃后台预热实例以免抢占连接
                if (activeEngine != null || initializingTts != null) {
                    runCatching { tts.shutdown() }
                    return@post
                }

                if (status == TextToSpeech.SUCCESS) {
                    mergeDiscoveredEngines(tts, candidates, labelMap)
                    val resolvedPkg = candidatePkg ?: runCatching { tts.defaultEngine }.getOrNull()
                    if (!resolvedPkg.isNullOrBlank()) {
                        seenPackages.add(resolvedPkg)
                    }
                    val localeSel = negotiateChineseLocale(tts)
                    if (localeSel != null) {
                        val label = resolveEngineLabel(resolvedPkg, labelMap)
                        activeEngine = ReadyEngine(
                            tts = tts,
                            packageName = resolvedPkg,
                            label = label,
                            locale = localeSel.locale,
                            useNetworkSynthesis = localeSel.useNetworkSynthesis
                        )
                        return@post
                    }
                }
                runCatching { tts.shutdown() }
                warmUpCandidateAt(appContext, candidates, index + 1, labelMap, seenPackages)
            }
        }

        holder = runCatching {
            if (candidatePkg == null) TextToSpeech(appContext, listener)
            else TextToSpeech(appContext, listener, candidatePkg)
        }.getOrNull()

        if (holder == null) {
            if (settled.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                warmUpCandidateAt(appContext, candidates, index + 1, labelMap, seenPackages)
            }
        } else {
            warmingTts = holder
        }
    }

    fun speak(
        context: Context,
        text: String,
        useAlarmStream: Boolean = false,
        bypassMuteCheck: Boolean = false,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        val clean = text.trim()
        if (clean.isBlank()) {
            onComplete?.invoke(false)
            return
        }
        val appContext = context.applicationContext
        mainHandler.post {
            // 若多个孩子的准点提醒在同一秒到达，顺序排队播报而不打断前一条语音
            if (useAlarmStream &&
                activeRequestIsAlarm &&
                (_uiState.value is TtsUiState.Initializing || _uiState.value is TtsUiState.Speaking)
            ) {
                alarmQueue.addLast(QueuedAlarmSpeech(appContext, clean, onComplete))
                return@post
            }

            // 手动点击朗读时先检测媒体音量是否为 0，避免“看似已播报但手机静音听不见”
            if (!useAlarmStream && !bypassMuteCheck) {
                val audioManager = appContext.getSystemService(AudioManager::class.java)
                val mediaVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 1
                if (mediaVol <= 0) {
                    cancelActiveSpeechInternal(treatAsHandled = true)
                    _uiState.value = TtsUiState.MutedVolume(pendingText = clean)
                    onComplete?.invoke(false)
                    return@post
                }
            }

            cancelActiveSpeechInternal(treatAsHandled = true)
            runCatching { warmingTts?.shutdown() }
            warmingTts = null

            val gen = ++requestGeneration
            activeCompletion = onComplete
            activeRequestIsAlarm = useAlarmStream

            val labelMap = discoverInstalledEngineLabels(appContext)
            val cached = activeEngine
            if (cached != null) {
                attemptSpeakOnReadyEngine(
                    appContext = appContext,
                    gen = gen,
                    ready = cached,
                    text = clean,
                    useAlarmStream = useAlarmStream,
                    onEngineFailed = {
                        if (activeEngine?.tts === cached.tts) {
                            activeEngine = null
                        }
                        runCatching { cached.tts.stop(); cached.tts.shutdown() }
                        val candidates = AlertAndDragHelper.orderTtsEngineCandidates(
                            defaultEnginePackage = null,
                            installedPackages = labelMap.keys
                        ).toMutableList()
                        val seen = mutableSetOf<String>()
                        val triedLabels = mutableListOf<String>()
                        if (!cached.packageName.isNullOrBlank()) {
                            seen.add(cached.packageName)
                        }
                        if (cached.label.isNotBlank()) {
                            triedLabels.add(cached.label)
                        }
                        trySpeakAcrossCandidates(
                            appContext = appContext,
                            gen = gen,
                            candidates = candidates,
                            index = 0,
                            labelMap = labelMap,
                            seenPackages = seen,
                            triedLabels = triedLabels,
                            text = clean,
                            useAlarmStream = useAlarmStream
                        )
                    }
                )
            } else {
                val candidates = AlertAndDragHelper.orderTtsEngineCandidates(
                    defaultEnginePackage = null,
                    installedPackages = labelMap.keys
                ).toMutableList()
                trySpeakAcrossCandidates(
                    appContext = appContext,
                    gen = gen,
                    candidates = candidates,
                    index = 0,
                    labelMap = labelMap,
                    seenPackages = mutableSetOf(),
                    triedLabels = mutableListOf(),
                    text = clean,
                    useAlarmStream = useAlarmStream
                )
            }
        }
    }

    /**
     * 一键将媒体音量调高至约 45% 并立即重播刚才点击的日程内容。
     */
    fun raiseMediaVolumeAndSpeak(context: Context, fallbackText: String = "") {
        val appContext = context.applicationContext
        mainHandler.post {
            val audioManager = appContext.getSystemService(AudioManager::class.java)
            if (audioManager != null) {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val targetVol = (maxVol * 0.45f).roundToInt().coerceIn(1, maxVol)
                runCatching {
                    audioManager.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        targetVol,
                        AudioManager.FLAG_SHOW_UI
                    )
                }
            }
            val textToSpeak = (uiState.value as? TtsUiState.MutedVolume)?.pendingText
                ?.takeIf { it.isNotBlank() }
                ?: fallbackText
            if (textToSpeak.isNotBlank()) {
                speak(
                    context = appContext,
                    text = textToSpeak,
                    useAlarmStream = false,
                    bypassMuteCheck = true
                )
            } else {
                _uiState.value = TtsUiState.Idle
            }
        }
    }

    fun stop() {
        mainHandler.post {
            cancelActiveSpeechInternal(treatAsHandled = true)
            _uiState.value = TtsUiState.Idle
        }
    }

    fun stopAndResetNotice() {
        mainHandler.post {
            cancelActiveSpeechInternal(treatAsHandled = true)
            _uiState.value = TtsUiState.Idle
        }
    }

    fun openInstallTtsData(context: Context) {
        val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            context.startActivity(installIntent)
            true
        }.getOrDefault(false)
        if (!launched) {
            openSystemTtsSettings(context)
        }
    }

    fun openSystemTtsSettings(context: Context) {
        val intents = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (candidate in intents) {
            candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching {
                context.startActivity(candidate)
                true
            }.getOrDefault(false)
            if (ok) break
        }
    }

    private fun cancelActiveSpeechInternal(treatAsHandled: Boolean) {
        requestGeneration++
        activeRequestIsAlarm = false
        abandonActiveAudioFocus()
        runCatching { initializingTts?.shutdown() }
        initializingTts = null
        runCatching { activeEngine?.tts?.stop() }
        val cb = activeCompletion
        activeCompletion = null
        cb?.invoke(treatAsHandled)
        while (alarmQueue.isNotEmpty()) {
            val queued = alarmQueue.removeFirst()
            queued.onComplete?.invoke(treatAsHandled)
        }
    }

    private fun trySpeakAcrossCandidates(
        appContext: Context,
        gen: Long,
        candidates: MutableList<String?>,
        index: Int,
        labelMap: MutableMap<String, String>,
        seenPackages: MutableSet<String>,
        triedLabels: MutableList<String>,
        text: String,
        useAlarmStream: Boolean
    ) {
        if (gen != requestGeneration) return

        if (index >= candidates.size) {
            val distinctLabels = triedLabels.distinct()
            val reason = if (distinctLabels.isEmpty()) {
                "本机未安装可用的文字转语音（TTS）服务"
            } else {
                "本机语音引擎尚未安装或启用中文语音包"
            }
            _uiState.value = TtsUiState.Unavailable(
                reason = reason,
                triedEngines = distinctLabels
            )
            finishActiveRequest(gen, false)
            return
        }

        val candidatePkg = candidates[index]
        if (candidatePkg != null && !seenPackages.add(candidatePkg)) {
            trySpeakAcrossCandidates(
                appContext, gen, candidates, index + 1, labelMap, seenPackages, triedLabels, text, useAlarmStream
            )
            return
        }

        val previewLabel = resolveEngineLabel(candidatePkg, labelMap)
        _uiState.value = TtsUiState.Initializing(previewLabel)

        val initSettled = AtomicBoolean(false)
        var holder: TextToSpeech? = null

        val initWatchdog = Runnable {
            if (initSettled.compareAndSet(false, true)) {
                runCatching { holder?.shutdown() }
                if (initializingTts === holder) initializingTts = null
                if (gen == requestGeneration) {
                    if (previewLabel.isNotBlank()) triedLabels.add(previewLabel)
                    trySpeakAcrossCandidates(
                        appContext, gen, candidates, index + 1, labelMap, seenPackages, triedLabels, text, useAlarmStream
                    )
                }
            }
        }
        mainHandler.postDelayed(initWatchdog, INIT_TIMEOUT_MS)

        val initListener = TextToSpeech.OnInitListener { status ->
            mainHandler.post {
                if (!initSettled.compareAndSet(false, true)) return@post
                mainHandler.removeCallbacks(initWatchdog)
                val tts = holder ?: return@post
                if (initializingTts === tts) initializingTts = null

                if (gen != requestGeneration) {
                    runCatching { tts.shutdown() }
                    return@post
                }

                if (status != TextToSpeech.SUCCESS) {
                    if (previewLabel.isNotBlank()) triedLabels.add(previewLabel)
                    runCatching { tts.shutdown() }
                    trySpeakAcrossCandidates(
                        appContext, gen, candidates, index + 1, labelMap, seenPackages, triedLabels, text, useAlarmStream
                    )
                    return@post
                }

                mergeDiscoveredEngines(tts, candidates, labelMap)
                val resolvedPkg = candidatePkg ?: runCatching { tts.defaultEngine }.getOrNull()
                if (!resolvedPkg.isNullOrBlank()) {
                    seenPackages.add(resolvedPkg)
                }
                val resolvedLabel = resolveEngineLabel(resolvedPkg, labelMap)
                if (resolvedLabel.isNotBlank()) {
                    triedLabels.add(resolvedLabel)
                }

                val localeSel = negotiateChineseLocale(tts)
                if (localeSel == null) {
                    runCatching { tts.shutdown() }
                    trySpeakAcrossCandidates(
                        appContext, gen, candidates, index + 1, labelMap, seenPackages, triedLabels, text, useAlarmStream
                    )
                    return@post
                }

                val ready = ReadyEngine(
                    tts = tts,
                    packageName = resolvedPkg,
                    label = resolvedLabel,
                    locale = localeSel.locale,
                    useNetworkSynthesis = localeSel.useNetworkSynthesis
                )
                attemptSpeakOnReadyEngine(
                    appContext = appContext,
                    gen = gen,
                    ready = ready,
                    text = text,
                    useAlarmStream = useAlarmStream,
                    onEngineFailed = {
                        if (activeEngine?.tts === ready.tts) {
                            activeEngine = null
                        }
                        runCatching { ready.tts.stop(); ready.tts.shutdown() }
                        trySpeakAcrossCandidates(
                            appContext, gen, candidates, index + 1, labelMap, seenPackages, triedLabels, text, useAlarmStream
                        )
                    }
                )
            }
        }

        holder = runCatching {
            if (candidatePkg == null) TextToSpeech(appContext, initListener)
            else TextToSpeech(appContext, initListener, candidatePkg)
        }.getOrNull()

        if (holder == null) {
            if (initSettled.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(initWatchdog)
                trySpeakAcrossCandidates(
                    appContext, gen, candidates, index + 1, labelMap, seenPackages, triedLabels, text, useAlarmStream
                )
            }
        } else {
            initializingTts = holder
        }
    }

    private fun attemptSpeakOnReadyEngine(
        appContext: Context,
        gen: Long,
        ready: ReadyEngine,
        text: String,
        useAlarmStream: Boolean,
        onEngineFailed: () -> Unit
    ) {
        if (gen != requestGeneration) return

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(if (useAlarmStream) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        runCatching {
            ready.tts.setAudioAttributes(audioAttrs)
            ready.tts.setLanguage(ready.locale)
            ready.tts.setSpeechRate(1.0f)
            ready.tts.setPitch(1.0f)
        }

        requestTransientSpeechFocus(appContext, audioAttrs)

        val utteranceId = "kids_tt_${UUID.randomUUID()}"
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            putInt(
                TextToSpeech.Engine.KEY_PARAM_STREAM,
                if (useAlarmStream) AudioManager.STREAM_ALARM else AudioManager.STREAM_MUSIC
            )
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            if (ready.useNetworkSynthesis) {
                putString(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS, "true")
            }
        }

        val settled = AtomicBoolean(false)
        val startWatchdog = Runnable {
            if (settled.compareAndSet(false, true)) {
                abandonActiveAudioFocus()
                if (gen == requestGeneration) {
                    onEngineFailed()
                }
            }
        }
        mainHandler.postDelayed(startWatchdog, START_TIMEOUT_MS)

        _uiState.value = TtsUiState.Initializing(ready.label)

        ready.tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                if (id != utteranceId) return
                mainHandler.post {
                    mainHandler.removeCallbacks(startWatchdog)
                    if (gen == requestGeneration && !settled.get()) {
                        activeEngine = ready
                        _uiState.value = TtsUiState.Speaking(ready.label)
                    }
                }
            }

            override fun onDone(id: String?) {
                if (id != utteranceId) return
                mainHandler.post {
                    mainHandler.removeCallbacks(startWatchdog)
                    if (settled.compareAndSet(false, true)) {
                        abandonActiveAudioFocus()
                        if (gen == requestGeneration) {
                            activeEngine = ready
                            _uiState.value = TtsUiState.Idle
                            finishActiveRequest(gen, true)
                        }
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                handleUtteranceFailure(id)
            }

            override fun onError(id: String?, errorCode: Int) {
                handleUtteranceFailure(id)
            }

            override fun onStop(id: String?, interrupted: Boolean) {
                if (id != utteranceId) return
                mainHandler.post {
                    mainHandler.removeCallbacks(startWatchdog)
                    if (settled.compareAndSet(false, true)) {
                        abandonActiveAudioFocus()
                        if (gen == requestGeneration) {
                            _uiState.value = TtsUiState.Idle
                            finishActiveRequest(gen, true)
                        }
                    }
                }
            }

            private fun handleUtteranceFailure(id: String?) {
                if (id != utteranceId) return
                mainHandler.post {
                    mainHandler.removeCallbacks(startWatchdog)
                    if (settled.compareAndSet(false, true)) {
                        abandonActiveAudioFocus()
                        if (gen == requestGeneration) {
                            onEngineFailed()
                        }
                    }
                }
            }
        })

        val code = runCatching {
            ready.tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)

        if (code == TextToSpeech.ERROR && settled.compareAndSet(false, true)) {
            mainHandler.removeCallbacks(startWatchdog)
            abandonActiveAudioFocus()
            if (gen == requestGeneration) {
                onEngineFailed()
            }
        }
    }

    private fun finishActiveRequest(gen: Long, success: Boolean) {
        if (gen != requestGeneration) return
        activeRequestIsAlarm = false
        val cb = activeCompletion
        activeCompletion = null
        cb?.invoke(success)

        if (alarmQueue.isNotEmpty()) {
            val next = alarmQueue.removeFirst()
            speak(
                context = next.appContext,
                text = next.text,
                useAlarmStream = true,
                bypassMuteCheck = true,
                onComplete = next.onComplete
            )
        }
    }

    private fun requestTransientSpeechFocus(context: Context, audioAttrs: AudioAttributes) {
        abandonActiveAudioFocus()
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return
        val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(audioAttrs)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { }
            .build()
        runCatching { audioManager.requestAudioFocus(focusReq) }
        activeFocusCleanup = {
            runCatching { audioManager.abandonAudioFocusRequest(focusReq) }
        }
    }

    private fun abandonActiveAudioFocus() {
        val cleanup = activeFocusCleanup
        activeFocusCleanup = null
        cleanup?.invoke()
    }

    private fun negotiateChineseLocale(tts: TextToSpeech): LocaleSelection? {
        // 第一轮：优先选择已安装本地离线中文语音数据的 Locale
        for (loc in chineseLocaleCandidates) {
            val avail = runCatching { tts.isLanguageAvailable(loc) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (avail >= TextToSpeech.LANG_AVAILABLE) {
                val setRes = runCatching { tts.setLanguage(loc) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                if (setRes >= TextToSpeech.LANG_AVAILABLE) {
                    @Suppress("DEPRECATION")
                    val features = runCatching { tts.getFeatures(loc) }.getOrNull().orEmpty()
                    val notInstalled = features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                    if (!notInstalled) {
                        return LocaleSelection(loc, useNetworkSynthesis = false)
                    }
                }
            }
        }

        // 第二轮：若本地语音包尚未下载完，尝试支持在线网络合成或声明可用的中文 Locale
        for (loc in chineseLocaleCandidates) {
            val setRes = runCatching { tts.setLanguage(loc) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (setRes == TextToSpeech.LANG_NOT_SUPPORTED) continue
            @Suppress("DEPRECATION")
            val features = runCatching { tts.getFeatures(loc) }.getOrNull().orEmpty()
            val hasNetwork = features.contains(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS)
            if (hasNetwork) {
                return LocaleSelection(loc, useNetworkSynthesis = true)
            }
            if (setRes >= TextToSpeech.LANG_AVAILABLE) {
                return LocaleSelection(loc, useNetworkSynthesis = false)
            }
        }
        return null
    }

    private fun discoverInstalledEngineLabels(context: Context): MutableMap<String, String> {
        val pm = context.packageManager
        val serviceIntent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
        val services = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentServices(serviceIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentServices(serviceIntent, 0)
            }
        }.getOrDefault(emptyList())

        val map = linkedMapOf<String, String>()
        for (ri in services) {
            val pkg = ri.serviceInfo?.packageName?.trim().orEmpty()
            if (pkg.isEmpty()) continue
            val label = runCatching { ri.loadLabel(pm).toString().trim() }.getOrDefault("")
            map[pkg] = label.ifEmpty { friendlyEngineName(pkg) }
        }
        return map
    }

    private fun mergeDiscoveredEngines(
        tts: TextToSpeech,
        candidates: MutableList<String?>,
        labelMap: MutableMap<String, String>
    ) {
        val runtimeEngines = runCatching { tts.engines }.getOrNull().orEmpty()
        for (info in runtimeEngines) {
            val pkg = info.name?.trim().orEmpty()
            if (pkg.isEmpty()) continue
            if (!labelMap.containsKey(pkg)) {
                labelMap[pkg] = info.label?.trim().orEmpty().ifEmpty { friendlyEngineName(pkg) }
            }
        }
        val reordered = AlertAndDragHelper.orderTtsEngineCandidates(
            defaultEnginePackage = null,
            installedPackages = labelMap.keys
        )
        for (pkg in reordered) {
            if (pkg != null && pkg !in candidates) {
                candidates.add(pkg)
            }
        }
    }

    private fun resolveEngineLabel(packageName: String?, labelMap: Map<String, String>): String {
        if (packageName.isNullOrBlank()) return "系统默认语音"
        return labelMap[packageName]?.takeIf { it.isNotBlank() } ?: friendlyEngineName(packageName)
    }

    private fun friendlyEngineName(packageName: String): String {
        val lower = packageName.lowercase(Locale.ROOT)
        return when {
            "google" in lower -> "Google 语音服务"
            "iflytek" in lower -> "讯飞语音引擎"
            "xiaomi" in lower || "miui" in lower -> "小米系统语音"
            "huawei" in lower || "hihonor" in lower -> "华为/荣耀语音"
            "oppo" in lower || "coloros" in lower || "heytap" in lower -> "OPPO 系统语音"
            "vivo" in lower -> "vivo 系统语音"
            "samsung" in lower -> "三星 TTS"
            "baidu" in lower -> "百度语音"
            "multitts" in lower -> "MultiTTS"
            else -> packageName.substringAfterLast('.')
        }
    }
}

object AlarmScheduler {
    const val CHANNEL_ID = "kids_timetable_alerts_v2"
    const val ACTION_TASK_ALERT = "com.kidstimetable.app.ACTION_TASK_ALERT"

    const val EXTRA_DEDUP_KEY = "extra_dedup_key"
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

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _inAppAlertBanner = MutableStateFlow<InAppAlertNotice?>(null)
    val inAppAlertBanner: StateFlow<InAppAlertNotice?> = _inAppAlertBanner.asStateFlow()

    fun dismissInAppBanner() {
        _inAppAlertBanner.value = null
    }

    fun getFiredAlertKeys(context: Context): Set<String> =
        FiredAlertLedger.getFiredKeys(context)

    fun ensureNotificationChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val soundAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val channel = NotificationChannel(
            CHANNEL_ID,
            "儿童日程准点提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "在日程开始时或设定提前时间准点提醒，并支持中文语音播报"
            enableVibration(true)
            if (soundUri != null) {
                setSound(soundUri, soundAttrs)
            }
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
        val firedKeys = FiredAlertLedger.getFiredKeys(appCtx)

        // 1. 规划未来 7 天提醒闹钟（自动过滤已触发去重键，并支持同分钟宽限与回退到开始时刻）
        val upcoming = AlertAndDragHelper.computeUpcomingAlarms(
            persisted = persisted,
            snapshot = snapshot,
            now = LocalDateTime.now(),
            alreadyFiredKeys = firedKeys
        )
        val upcomingCodes = upcoming.map { it.requestCode.toString() }.toSet()

        // 2. 仅取消不再属于最新规划集合的旧闹钟，绝不误删同分钟尚未触发的兄弟闹钟
        val oldCodes = prefs.getStringSet(KEY_SCHEDULED_CODES, emptySet()).orEmpty()
        for (codeStr in (oldCodes - upcomingCodes)) {
            val code = codeStr.toIntOrNull() ?: continue
            val existingPi = buildPendingIntent(
                appCtx,
                code,
                null,
                persisted.timeDisplayFormat,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (existingPi != null) {
                alarmManager.cancel(existingPi)
                existingPi.cancel()
            }
        }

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
                persisted.timeDisplayFormat,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ) ?: continue
            scheduleAlarmSafely(
                context = appCtx,
                alarmManager = alarmManager,
                requestCode = planned.requestCode,
                triggerEpochMillis = planned.triggerEpochMillis,
                pi = pi
            )
            scheduledCodes.add(planned.requestCode.toString())
        }
        prefs.edit().putStringSet(KEY_SCHEDULED_CODES, scheduledCodes).apply()
    }

    /**
     * 统一执行提醒触发逻辑（供系统广播闹钟与前台准点巡检共同调用，通过 FiredAlertLedger 严格幂等去重）。
     */
    fun dispatchDueAlert(
        context: Context,
        persisted: PersistedAppState,
        snapshot: FamilySnapshot,
        dedupKey: String,
        notificationId: Int,
        childName: String,
        title: String,
        startTime: String,
        endTime: String,
        responsible: String,
        notes: String,
        leadMinutes: Int,
        voiceEnabled: Boolean,
        speechText: String,
        onComplete: (() -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        if (!persisted.deviceAlertsEnabled || title.isBlank()) {
            onComplete?.invoke()
            return
        }
        if (dedupKey.isNotBlank() && !FiredAlertLedger.tryMarkFired(appCtx, dedupKey)) {
            onComplete?.invoke()
            return
        }

        // 先写入已触发账本，再同步后续闹钟，确保同分钟其他孩子的待响提醒不会被取消
        runCatching { syncAlarms(appCtx, persisted, snapshot) }

        _inAppAlertBanner.value = InAppAlertNotice(
            id = dedupKey.ifBlank { UUID.randomUUID().toString() },
            childName = childName,
            title = title,
            startTime = startTime,
            endTime = endTime,
            leadMinutes = leadMinutes
        )

        postAlertNotification(
            context = appCtx,
            notificationId = notificationId,
            childName = childName,
            title = title,
            startTime = startTime,
            endTime = endTime,
            leadMinutes = leadMinutes,
            responsible = responsible,
            notes = notes
        )

        val powerManager = appCtx.getSystemService(PowerManager::class.java)
        val wakeLock = runCatching {
            powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "KidsTimetableApp:TaskAlertWakeLock"
            )?.apply {
                setReferenceCounted(false)
                acquire(15_000L)
            }
        }.getOrNull()

        val completed = AtomicBoolean(false)
        fun releaseAndFinish() {
            if (completed.compareAndSet(false, true)) {
                runCatching {
                    if (wakeLock?.isHeld == true) {
                        wakeLock.release()
                    }
                }
                onComplete?.invoke()
            }
        }

        if (voiceEnabled && persisted.deviceVoiceReadoutEnabled && speechText.isNotBlank()) {
            ChineseTtsSpeaker.speak(
                context = appCtx,
                text = speechText,
                useAlarmStream = true,
                bypassMuteCheck = true
            ) { spokenOk ->
                if (!spokenOk) {
                    playAlertChime(appCtx, durationMs = 2_600L) {
                        releaseAndFinish()
                    }
                } else {
                    releaseAndFinish()
                }
            }
        } else {
            // 未勾选语音朗读时仍播放柔和闹钟提示音，确保息屏或通知权限受限时准点有声提醒
            playAlertChime(appCtx, durationMs = 2_400L) {
                releaseAndFinish()
            }
        }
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
        timeFormat: TimeDisplayFormat,
        flags: Int
    ): PendingIntent? {
        val intent = Intent(context, TaskAlertReceiver::class.java).apply {
            action = ACTION_TASK_ALERT
            if (planned != null) {
                val occ = planned.occurrence
                putExtra(EXTRA_DEDUP_KEY, planned.dedupKey)
                putExtra(EXTRA_TITLE, occ.title)
                putExtra(EXTRA_CHILD_NAME, occ.childNickname)
                putExtra(EXTRA_START_TIME, occ.startTime)
                putExtra(EXTRA_END_TIME, occ.endTime)
                putExtra(EXTRA_RESPONSIBLE, occ.responsiblePerson)
                putExtra(EXTRA_NOTES, occ.notes)
                putExtra(EXTRA_LEAD_MINUTES, planned.effectiveLeadMinutes)
                putExtra(EXTRA_VOICE_ENABLED, occ.voiceReadoutEnabled)
                putExtra(
                    EXTRA_SPEECH_TEXT,
                    AlertAndDragHelper.buildSpeechText(
                        occurrence = occ,
                        timeFormat = timeFormat,
                        isAlarmTrigger = true
                    )
                )
                putExtra(EXTRA_NOTIFICATION_ID, requestCode)
            }
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    @SuppressLint("MissingPermission", "ScheduleExactAlarm")
    private fun scheduleAlarmSafely(
        context: Context,
        alarmManager: AlarmManager,
        requestCode: Int,
        triggerEpochMillis: Long,
        pi: PendingIntent
    ) {
        val showIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val showPi = PendingIntent.getActivity(
            context,
            requestCode,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
        if (canExact) {
            val scheduledClock = runCatching {
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerEpochMillis, showPi),
                    pi
                )
                true
            }.getOrDefault(false)
            if (scheduledClock) return

            val scheduledExact = runCatching {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerEpochMillis, pi)
                true
            }.getOrDefault(false)
            if (scheduledExact) return
        }
        runCatching {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerEpochMillis, pi)
        }
    }

    private fun playAlertChime(
        context: Context,
        durationMs: Long,
        onDone: () -> Unit
    ) {
        val played = runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val ringtone = RingtoneManager.getRingtone(context.applicationContext, uri)
            if (ringtone != null) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ringtone.isLooping = false
                }
                ringtone.play()
                mainHandler.postDelayed({
                    runCatching { if (ringtone.isPlaying) ringtone.stop() }
                    onDone()
                }, durationMs)
                true
            } else {
                false
            }
        }.getOrDefault(false)

        if (!played) {
            onDone()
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
        ensureNotificationChannel(context)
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

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("$childName · $title")
            .setContentText(bodyLines)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyLines))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()

        manager.notify(notificationId, notification)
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

        val dedupKey = intent.getStringExtra(AlarmScheduler.EXTRA_DEDUP_KEY).orEmpty()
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

        val pendingResult = goAsync()
        val finished = AtomicBoolean(false)
        val mainHandler = Handler(Looper.getMainLooper())
        val safetyRelease = Runnable {
            if (finished.compareAndSet(false, true)) {
                runCatching { pendingResult.finish() }
            }
        }
        mainHandler.postDelayed(safetyRelease, 9_500L)

        AlarmScheduler.dispatchDueAlert(
            context = context,
            persisted = persisted,
            snapshot = snapshot,
            dedupKey = dedupKey,
            notificationId = notificationId,
            childName = childName,
            title = title,
            startTime = startTime,
            endTime = endTime,
            responsible = responsible,
            notes = notes,
            leadMinutes = leadMinutes,
            voiceEnabled = voiceEnabled,
            speechText = speechText,
            onComplete = {
                mainHandler.removeCallbacks(safetyRelease)
                if (finished.compareAndSet(false, true)) {
                    runCatching { pendingResult.finish() }
                }
            }
        )
    }
}
