package com.kidstimetable.app.data

import com.kidstimetable.app.domain.TimeFormatter
import com.kidstimetable.app.model.AccountRole
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.CloudSession
import com.kidstimetable.app.model.DayTimeSlot
import com.kidstimetable.app.model.DeviceViewMode
import com.kidstimetable.app.model.ExceptionType
import com.kidstimetable.app.model.Family
import com.kidstimetable.app.model.FamilySnapshot
import com.kidstimetable.app.model.LocalTaskV12Meta
import com.kidstimetable.app.model.PersistedAppState
import com.kidstimetable.app.model.PinGuardState
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.model.ScheduleType
import com.kidstimetable.app.model.SyncBackendMode
import com.kidstimetable.app.model.TaskException
import com.kidstimetable.app.model.TimeDisplayFormat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

class JsonStateStore(private val storageFile: File) {

    @Synchronized
    fun loadOrDefault(referenceDate: LocalDate = LocalDate.now()): PersistedAppState {
        if (!storageFile.exists()) {
            val initial = PersistedAppState(
                localDemoSnapshot = LocalDemoSeed.createSampleSnapshot(referenceDate)
            )
            save(initial)
            return initial
        }
        return runCatching {
            val raw = storageFile.readText(Charsets.UTF_8)
            JsonCodec.decodeAppState(JSONObject(raw))
        }.getOrElse {
            PersistedAppState(
                localDemoSnapshot = LocalDemoSeed.createSampleSnapshot(referenceDate)
            )
        }
    }

    @Synchronized
    fun save(state: PersistedAppState) {
        storageFile.parentFile?.mkdirs()
        val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
        val encoded = JsonCodec.encodeAppState(state).toString(2)
        tempFile.writeText(encoded, Charsets.UTF_8)
        if (!tempFile.renameTo(storageFile)) {
            tempFile.copyTo(storageFile, overwrite = true)
            tempFile.delete()
        }
    }
}

object JsonCodec {

    fun encodeAppState(state: PersistedAppState): JSONObject = JSONObject().apply {
        put("syncBackendMode", state.syncBackendMode.name)
        put("timeDisplayFormat", state.timeDisplayFormat.name)
        put("deviceViewMode", state.deviceViewMode.name)
        put("lockedChildIdOnParentDevice", state.lockedChildIdOnParentDevice ?: JSONObject.NULL)
        put("selectedChildFilterId", state.selectedChildFilterId ?: JSONObject.NULL)
        put("deviceAlertsEnabled", state.deviceAlertsEnabled)
        put("deviceVoiceReadoutEnabled", state.deviceVoiceReadoutEnabled)
        put("pinGuard", encodePinGuard(state.pinGuard))
        put("cloudSession", encodeCloudSession(state.cloudSession))
        put("localDemoSnapshot", encodeSnapshot(state.localDemoSnapshot))
        if (state.cloudCachedSnapshot != null) {
            put("cloudCachedSnapshot", encodeSnapshot(state.cloudCachedSnapshot))
        } else {
            put("cloudCachedSnapshot", JSONObject.NULL)
        }
        put("localTaskV12Meta", encodeLocalTaskV12MetaMap(state.localTaskV12Meta))
    }

    fun decodeAppState(obj: JSONObject): PersistedAppState {
        val localMetaMap = obj.optJSONObject("localTaskV12Meta")
            ?.let { decodeLocalTaskV12MetaMap(it) }
            .orEmpty()
        val demoObj = obj.optJSONObject("localDemoSnapshot")
        val demoSnapshot = if (demoObj != null) {
            decodeSnapshot(demoObj, localMetaMap)
        } else {
            LocalDemoSeed.createSampleSnapshot()
        }
        val cloudSnapObj = if (obj.isNull("cloudCachedSnapshot")) null else obj.optJSONObject("cloudCachedSnapshot")

        return PersistedAppState(
            syncBackendMode = runCatching {
                SyncBackendMode.valueOf(obj.optString("syncBackendMode", SyncBackendMode.LOCAL_DEMO.name))
            }.getOrDefault(SyncBackendMode.LOCAL_DEMO),
            timeDisplayFormat = runCatching {
                TimeDisplayFormat.valueOf(obj.optString("timeDisplayFormat", TimeDisplayFormat.HOUR_24.name))
            }.getOrDefault(TimeDisplayFormat.HOUR_24),
            deviceViewMode = runCatching {
                DeviceViewMode.valueOf(obj.optString("deviceViewMode", DeviceViewMode.PARENT_MODE.name))
            }.getOrDefault(DeviceViewMode.PARENT_MODE),
            lockedChildIdOnParentDevice = obj.optNullableString("lockedChildIdOnParentDevice"),
            selectedChildFilterId = obj.optNullableString("selectedChildFilterId"),
            deviceAlertsEnabled = obj.optBoolean("deviceAlertsEnabled", true),
            deviceVoiceReadoutEnabled = obj.optBoolean("deviceVoiceReadoutEnabled", true),
            pinGuard = obj.optJSONObject("pinGuard")?.let { decodePinGuard(it) } ?: PinGuardState(),
            cloudSession = obj.optJSONObject("cloudSession")?.let { decodeCloudSession(it) } ?: CloudSession(),
            localDemoSnapshot = demoSnapshot,
            cloudCachedSnapshot = cloudSnapObj?.let { decodeSnapshot(it, localMetaMap) },
            localTaskV12Meta = localMetaMap
        )
    }

    fun encodeLocalTaskV12MetaMap(metaMap: Map<String, LocalTaskV12Meta>): JSONObject = JSONObject().apply {
        metaMap.forEach { (taskId, meta) ->
            put(
                taskId,
                JSONObject().apply {
                    put("alert_minutes_before", meta.alertMinutesBefore ?: JSONObject.NULL)
                    put("voice_readout_enabled", meta.voiceReadoutEnabled)
                    put(
                        "day_time_overrides",
                        JSONObject().apply {
                            meta.dayTimeOverrides.toSortedMap().forEach { (dow, slot) ->
                                put(
                                    dow.toString(),
                                    JSONObject().apply {
                                        put("start_time", slot.startTime)
                                        put("end_time", slot.endTime)
                                    }
                                )
                            }
                        }
                    )
                }
            )
        }
    }

    fun decodeLocalTaskV12MetaMap(obj: JSONObject): Map<String, LocalTaskV12Meta> {
        val result = mutableMapOf<String, LocalTaskV12Meta>()
        val taskIds = obj.keys()
        while (taskIds.hasNext()) {
            val taskId = taskIds.next()
            val item = obj.optJSONObject(taskId) ?: continue
            val overrides = decodeDayTimeOverridesObject(item.optJSONObject("day_time_overrides"))
            val alertMins = if (!item.has("alert_minutes_before") || item.isNull("alert_minutes_before")) {
                null
            } else {
                item.optInt("alert_minutes_before", -1).takeIf { it >= 0 }
            }
            val voice = alertMins != null && item.optBoolean("voice_readout_enabled", false)
            result[taskId] = LocalTaskV12Meta(
                dayTimeOverrides = overrides,
                alertMinutesBefore = alertMins,
                voiceReadoutEnabled = voice
            )
        }
        return result
    }

    fun encodePinGuard(pin: PinGuardState): JSONObject = JSONObject().apply {
        put("pinSalt", pin.pinSalt)
        put("pinHash", pin.pinHash)
        put("failedAttempts", pin.failedAttempts)
        put("lockoutUntilEpochMs", pin.lockoutUntilEpochMs)
    }

    fun decodePinGuard(obj: JSONObject): PinGuardState = PinGuardState(
        pinSalt = obj.optString("pinSalt", ""),
        pinHash = obj.optString("pinHash", ""),
        failedAttempts = obj.optInt("failedAttempts", 0),
        lockoutUntilEpochMs = obj.optLong("lockoutUntilEpochMs", 0L)
    )

    fun encodeCloudSession(session: CloudSession): JSONObject = JSONObject().apply {
        put("supabaseUrl", session.supabaseUrl)
        put("supabaseAnonKey", session.supabaseAnonKey)
        put("accessToken", session.accessToken)
        put("refreshToken", session.refreshToken)
        put("userId", session.userId)
        put("userEmail", session.userEmail)
        put("familyId", session.familyId)
        put("accountRole", session.accountRole.name)
        put("boundChildId", session.boundChildId ?: JSONObject.NULL)
    }

    fun decodeCloudSession(obj: JSONObject): CloudSession = CloudSession(
        supabaseUrl = obj.optString("supabaseUrl", ""),
        supabaseAnonKey = obj.optString("supabaseAnonKey", ""),
        accessToken = obj.optString("accessToken", ""),
        refreshToken = obj.optString("refreshToken", ""),
        userId = obj.optString("userId", ""),
        userEmail = obj.optString("userEmail", ""),
        familyId = obj.optString("familyId", ""),
        accountRole = runCatching {
            AccountRole.valueOf(obj.optString("accountRole", AccountRole.PARENT.name))
        }.getOrDefault(AccountRole.PARENT),
        boundChildId = obj.optNullableString("boundChildId")
    )

    fun encodeSnapshot(snapshot: FamilySnapshot): JSONObject = JSONObject().apply {
        put("family", encodeFamilyRow(snapshot.family))
        put("children", JSONArray().apply {
            snapshot.children.forEach { put(encodeChildRow(it)) }
        })
        put("tasks", JSONArray().apply {
            snapshot.tasks.forEach { put(encodeTaskRow(it)) }
        })
        put("exceptions", JSONArray().apply {
            snapshot.exceptions.forEach { put(encodeExceptionRow(it)) }
        })
        put("lastSyncedLabel", snapshot.lastSyncedLabel)
    }

    fun decodeSnapshot(
        obj: JSONObject,
        localTaskMetaFallback: Map<String, LocalTaskV12Meta> = emptyMap()
    ): FamilySnapshot {
        val family = decodeFamilyRow(obj.getJSONObject("family"))
        val childrenArr = obj.optJSONArray("children") ?: JSONArray()
        val tasksArr = obj.optJSONArray("tasks") ?: JSONArray()
        val exceptionsArr = obj.optJSONArray("exceptions") ?: JSONArray()

        return FamilySnapshot(
            family = family,
            children = (0 until childrenArr.length()).map { decodeChildRow(childrenArr.getJSONObject(it)) },
            tasks = (0 until tasksArr.length()).map {
                decodeTaskRow(tasksArr.getJSONObject(it), localTaskMetaFallback)
            },
            exceptions = (0 until exceptionsArr.length()).map { decodeExceptionRow(exceptionsArr.getJSONObject(it)) },
            lastSyncedLabel = obj.optString("lastSyncedLabel", "本地缓存")
        )
    }

    // ---- Supabase PostgREST snake_case 行协议（本地缓存共用，保证云地一致） ----

    fun encodeFamilyRow(family: Family): JSONObject = JSONObject().apply {
        put("id", family.id)
        put("name", family.name)
        put("parent_invite_code", family.parentInviteCode)
    }

    fun decodeFamilyRow(obj: JSONObject): Family = Family(
        id = obj.getString("id"),
        name = obj.optString("name", "温馨之家"),
        parentInviteCode = obj.optNullableString("parent_invite_code") ?: ""
    )

    fun encodeChildRow(child: ChildProfile): JSONObject = JSONObject().apply {
        put("id", child.id)
        put("family_id", child.familyId)
        put("nickname", child.nickname)
        put("color_hex", child.colorHex)
        put("child_invite_code", child.childInviteCode)
        put("sort_order", child.sortOrder)
    }

    fun decodeChildRow(obj: JSONObject): ChildProfile = ChildProfile(
        id = obj.getString("id"),
        familyId = obj.getString("family_id"),
        nickname = obj.getString("nickname"),
        colorHex = obj.optString("color_hex", "#2563EB"),
        childInviteCode = obj.optString("child_invite_code", ""),
        sortOrder = obj.optInt("sort_order", 0)
    )

    fun encodeTaskRow(task: ScheduleTask): JSONObject = JSONObject().apply {
        put("id", task.id)
        put("family_id", task.familyId)
        put("title", task.title)
        put("child_ids", JSONArray(task.childIds))
        put("start_time", task.startTime)
        put("end_time", task.endTime)
        put("schedule_type", task.scheduleType.name)
        put("days_of_week", JSONArray(task.daysOfWeek.sorted()))
        put(
            "day_time_overrides",
            JSONObject().apply {
                task.dayTimeOverrides.toSortedMap().forEach { (dow, slot) ->
                    put(
                        dow.toString(),
                        JSONObject().apply {
                            put("start_time", slot.startTime)
                            put("end_time", slot.endTime)
                        }
                    )
                }
            }
        )
        put("single_date", task.singleDate ?: JSONObject.NULL)
        put("start_date", task.startDate ?: JSONObject.NULL)
        put("end_date", task.endDate ?: JSONObject.NULL)
        put("responsible_person", task.responsiblePerson)
        put("category", task.category)
        put("color_hex", task.colorHex)
        put("notes", task.notes)
        put("alert_minutes_before", task.alertMinutesBefore ?: JSONObject.NULL)
        put("voice_readout_enabled", task.voiceReadoutEnabled)
    }

    private fun decodeDayTimeOverridesObject(overridesObj: JSONObject?): Map<Int, DayTimeSlot> {
        if (overridesObj == null) return emptyMap()
        val dayOverrides = mutableMapOf<Int, DayTimeSlot>()
        val keys = overridesObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val dow = key.toIntOrNull() ?: continue
            if (dow !in 1..7) continue
            val slotObj = overridesObj.optJSONObject(key) ?: continue
            val st = TimeFormatter.normalizeHhMm(slotObj.optString("start_time", ""), "")
            val et = TimeFormatter.normalizeHhMm(slotObj.optString("end_time", ""), "")
            if (st.isNotBlank() && et.isNotBlank()) {
                dayOverrides[dow] = DayTimeSlot(st, et)
            }
        }
        return dayOverrides
    }

    fun decodeTaskRow(
        obj: JSONObject,
        localTaskMetaFallback: Map<String, LocalTaskV12Meta> = emptyMap()
    ): ScheduleTask {
        val taskId = obj.getString("id")
        val localMeta = localTaskMetaFallback[taskId]
        val childIdsArr = obj.optJSONArray("child_ids") ?: JSONArray()
        val daysArr = obj.optJSONArray("days_of_week") ?: JSONArray()
        val overridesObj = obj.optJSONObject("day_time_overrides")
            ?: obj.optNullableString("day_time_overrides")?.let { raw ->
                runCatching { JSONObject(raw) }.getOrNull()
            }
        val dayOverrides = if (obj.has("day_time_overrides") && !obj.isNull("day_time_overrides")) {
            decodeDayTimeOverridesObject(overridesObj)
        } else {
            localMeta?.dayTimeOverrides.orEmpty()
        }
        val alertMinutes = when {
            !obj.has("alert_minutes_before") -> localMeta?.alertMinutesBefore
            obj.isNull("alert_minutes_before") -> null
            else -> obj.optInt("alert_minutes_before", -1).takeIf { it >= 0 }
        }
        val voiceReadout = when {
            alertMinutes == null -> false
            !obj.has("voice_readout_enabled") -> localMeta?.voiceReadoutEnabled ?: false
            obj.isNull("voice_readout_enabled") -> false
            else -> obj.optBoolean("voice_readout_enabled", false)
        }

        return ScheduleTask(
            id = taskId,
            familyId = obj.getString("family_id"),
            title = obj.getString("title"),
            childIds = (0 until childIdsArr.length()).map { childIdsArr.getString(it) },
            startTime = TimeFormatter.normalizeHhMm(obj.optString("start_time", ""), "08:00"),
            endTime = TimeFormatter.normalizeHhMm(obj.optString("end_time", ""), "09:00"),
            scheduleType = runCatching {
                ScheduleType.valueOf(obj.optString("schedule_type", ScheduleType.WEEKLY.name))
            }.getOrDefault(ScheduleType.WEEKLY),
            daysOfWeek = (0 until daysArr.length()).map { daysArr.getInt(it) }.toSet(),
            dayTimeOverrides = dayOverrides,
            singleDate = obj.optNullableString("single_date"),
            startDate = obj.optNullableString("start_date"),
            endDate = obj.optNullableString("end_date"),
            responsiblePerson = obj.optString("responsible_person", ""),
            category = obj.optString("category", "学习"),
            colorHex = obj.optString("color_hex", "#2563EB"),
            notes = obj.optString("notes", ""),
            alertMinutesBefore = alertMinutes,
            voiceReadoutEnabled = voiceReadout
        )
    }

    fun encodeExceptionRow(ex: TaskException): JSONObject = JSONObject().apply {
        put("id", ex.id)
        put("family_id", ex.familyId)
        put("task_id", ex.taskId)
        put("child_id", ex.childId)
        put("exception_date", ex.exceptionDate)
        put("exception_type", ex.exceptionTypeName())
        put("override_start_time", ex.overrideStartTime ?: JSONObject.NULL)
        put("override_end_time", ex.overrideEndTime ?: JSONObject.NULL)
        put("override_responsible_person", ex.overrideResponsiblePerson ?: JSONObject.NULL)
        put("override_notes", ex.overrideNotes ?: JSONObject.NULL)
    }

    fun decodeExceptionRow(obj: JSONObject): TaskException = TaskException(
        id = obj.getString("id"),
        familyId = obj.getString("family_id"),
        taskId = obj.getString("task_id"),
        childId = obj.getString("child_id"),
        exceptionDate = obj.getString("exception_date").take(10),
        type = runCatching {
            ExceptionType.valueOf(obj.optString("exception_type", ExceptionType.SKIP.name))
        }.getOrDefault(ExceptionType.SKIP),
        overrideStartTime = obj.optNullableString("override_start_time")
            ?.let { TimeFormatter.normalizeHhMm(it, "") }
            ?.takeIf { it.isNotEmpty() },
        overrideEndTime = obj.optNullableString("override_end_time")
            ?.let { TimeFormatter.normalizeHhMm(it, "") }
            ?.takeIf { it.isNotEmpty() },
        overrideResponsiblePerson = obj.optNullableString("override_responsible_person"),
        overrideNotes = obj.optNullableString("override_notes")
    )

    private fun TaskException.exceptionTypeName(): String = type.name

    fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "")
        return value.takeIf { it.isNotBlank() && it != "null" }
    }
}
