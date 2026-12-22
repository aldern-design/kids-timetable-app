package com.kidstimetable.app.data

import com.kidstimetable.app.data.JsonCodec.optNullableString
import com.kidstimetable.app.model.AccountRole
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.CloudSession
import com.kidstimetable.app.model.Family
import com.kidstimetable.app.model.FamilySnapshot
import com.kidstimetable.app.model.LocalTaskV12Meta
import com.kidstimetable.app.model.ScheduleTask
import com.kidstimetable.app.model.TaskException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val userEmail: String
)

data class FamilyMembershipResult(
    val familyId: String,
    val familyName: String,
    val parentInviteCode: String?,
    val role: AccountRole,
    val boundChildId: String?
)

class SupabaseSyncClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private var activeWebSocket: WebSocket? = null
    private var heartbeatTimer: Timer? = null
    private val refCounter = AtomicInteger(1)

    fun normalizeBaseUrl(rawUrl: String): String =
        rawUrl.trim().removeSuffix("/")

    // ---- 1. Supabase Auth 注册 / 登录 / 刷新令牌 ----

    fun signUpWithEmail(
        supabaseUrl: String,
        anonKey: String,
        email: String,
        password: String
    ): AuthTokens {
        val base = normalizeBaseUrl(supabaseUrl)
        val payload = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
        }
        val req = Request.Builder()
            .url("$base/auth/v1/signup")
            .header("apikey", anonKey.trim())
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        val bodyStr = executeChecked(req)
        val obj = JSONObject(bodyStr)
        val accessToken = obj.optString("access_token", "")
        if (accessToken.isBlank()) {
            throw IllegalStateException("注册成功！请先前往邮箱点击确认链接（或在 Supabase Authentication -> Email 中关闭 Confirm email），然后再点击登录。")
        }
        return parseAuthResponse(obj, email.trim())
    }

    fun signInWithEmail(
        supabaseUrl: String,
        anonKey: String,
        email: String,
        password: String
    ): AuthTokens {
        val base = normalizeBaseUrl(supabaseUrl)
        val payload = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
        }
        val req = Request.Builder()
            .url("$base/auth/v1/token?grant_type=password")
            .header("apikey", anonKey.trim())
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        val bodyStr = executeChecked(req)
        return parseAuthResponse(JSONObject(bodyStr), email.trim())
    }

    fun refreshSession(session: CloudSession): CloudSession {
        if (session.refreshToken.isBlank()) return session
        val base = normalizeBaseUrl(session.supabaseUrl)
        val payload = JSONObject().apply {
            put("refresh_token", session.refreshToken)
        }
        val req = Request.Builder()
            .url("$base/auth/v1/token?grant_type=refresh_token")
            .header("apikey", session.supabaseAnonKey.trim())
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        val tokens = parseAuthResponse(JSONObject(executeChecked(req)), session.userEmail)
        return session.copy(
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            userId = tokens.userId,
            userEmail = tokens.userEmail
        )
    }

    // ---- 2. 家庭创建、邀请码加入与现有绑定查询 ----

    fun createFamilyWithParent(
        session: CloudSession,
        familyName: String,
        displayName: String = "家长"
    ): FamilyMembershipResult {
        val payload = JSONObject().apply {
            put("p_family_name", familyName.trim().ifBlank { "温馨之家" })
            put("p_display_name", displayName.trim().ifBlank { "家长" })
        }
        val bodyStr = postRpc(session, "create_family_with_parent", payload)
        return parseMembershipRpc(JSONObject(bodyStr))
    }

    fun joinFamilyByInviteCode(
        session: CloudSession,
        inviteCode: String,
        displayName: String = ""
    ): FamilyMembershipResult {
        val payload = JSONObject().apply {
            put("p_invite_code", inviteCode.trim().uppercase())
            put("p_display_name", displayName.trim())
        }
        val bodyStr = postRpc(session, "join_family_by_invite_code", payload)
        return parseMembershipRpc(JSONObject(bodyStr))
    }

    fun fetchExistingMembership(session: CloudSession): FamilyMembershipResult? {
        val base = normalizeBaseUrl(session.supabaseUrl)
        val encodedUid = urlEncode(session.userId)
        val req = authedBuilder(
            session,
            "$base/rest/v1/family_members?user_id=eq.$encodedUid&select=family_id,role,bound_child_id&limit=1"
        ).get().build()

        val arr = JSONArray(executeChecked(req))
        if (arr.length() == 0) return null
        val row = arr.getJSONObject(0)
        val familyId = row.getString("family_id")
        val role = if (row.optString("role") == "child") AccountRole.CHILD else AccountRole.PARENT
        val boundChildId = row.optNullableString("bound_child_id")

        val famReq = authedBuilder(
            session,
            "$base/rest/v1/families?id=eq.${urlEncode(familyId)}&select=id,name,parent_invite_code&limit=1"
        ).get().build()
        val famArr = JSONArray(executeChecked(famReq))
        val famRow = if (famArr.length() > 0) famArr.getJSONObject(0) else null

        return FamilyMembershipResult(
            familyId = familyId,
            familyName = famRow?.optString("name", "我的家庭") ?: "我的家庭",
            parentInviteCode = if (role == AccountRole.PARENT) famRow?.optNullableString("parent_invite_code") else null,
            role = role,
            boundChildId = boundChildId
        )
    }

    // ---- 3. 全量家庭快照拉取与增删改 ----

    fun fetchFamilySnapshot(
        session: CloudSession,
        localTaskMetaFallback: Map<String, LocalTaskV12Meta> = emptyMap()
    ): FamilySnapshot {
        require(session.hasJoinedFamily) { "尚未绑定家庭，请先创建家庭或输入邀请码加入" }
        val base = normalizeBaseUrl(session.supabaseUrl)
        val fid = urlEncode(session.familyId)

        val famArr = JSONArray(
            executeChecked(
                authedBuilder(session, "$base/rest/v1/families?id=eq.$fid&select=*&limit=1").get().build()
            )
        )
        if (famArr.length() == 0) {
            throw IllegalStateException("未找到家庭数据，请确认已执行 supabase/schema.sql 且邀请码有效")
        }
        val rawFamily = JsonCodec.decodeFamilyRow(famArr.getJSONObject(0))
        val safeFamily = if (session.accountRole == AccountRole.CHILD) {
            rawFamily.copy(parentInviteCode = "")
        } else {
            rawFamily
        }

        val childrenArr = JSONArray(
            executeChecked(
                authedBuilder(session, "$base/rest/v1/children?family_id=eq.$fid&select=*&order=sort_order.asc,created_at.asc")
                    .get().build()
            )
        )
        val tasksArr = JSONArray(
            executeChecked(
                authedBuilder(session, "$base/rest/v1/schedule_tasks?family_id=eq.$fid&select=*&order=start_time.asc,created_at.asc")
                    .get().build()
            )
        )
        val exceptionsArr = JSONArray(
            executeChecked(
                authedBuilder(session, "$base/rest/v1/task_exceptions?family_id=eq.$fid&select=*")
                    .get().build()
            )
        )

        val stamp = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        return FamilySnapshot(
            family = safeFamily,
            children = (0 until childrenArr.length()).map { JsonCodec.decodeChildRow(childrenArr.getJSONObject(it)) },
            tasks = (0 until tasksArr.length()).map {
                JsonCodec.decodeTaskRow(tasksArr.getJSONObject(it), localTaskMetaFallback)
            },
            exceptions = (0 until exceptionsArr.length()).map { JsonCodec.decodeExceptionRow(exceptionsArr.getJSONObject(it)) },
            lastSyncedLabel = "云端已同步 $stamp"
        )
    }

    fun updateFamilyName(session: CloudSession, familyId: String, newName: String) {
        val base = normalizeBaseUrl(session.supabaseUrl)
        val payload = JSONObject().put("name", newName.trim())
        val req = authedBuilder(session, "$base/rest/v1/families?id=eq.${urlEncode(familyId)}")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody(jsonMediaType))
            .build()
        executeChecked(req)
    }

    fun upsertChild(session: CloudSession, child: ChildProfile) {
        val base = normalizeBaseUrl(session.supabaseUrl)
        val body = JsonCodec.encodeChildRow(child).toString().toRequestBody(jsonMediaType)
        val req = authedBuilder(session, "$base/rest/v1/children?on_conflict=id")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(body)
            .build()
        executeChecked(req)
    }

    fun deleteChild(session: CloudSession, childId: String) {
        val base = normalizeBaseUrl(session.supabaseUrl)
        val req = authedBuilder(session, "$base/rest/v1/children?id=eq.${urlEncode(childId)}")
            .delete()
            .build()
        executeChecked(req)
    }

    fun upsertTask(session: CloudSession, task: ScheduleTask) {
        val base = normalizeBaseUrl(session.supabaseUrl)
        val row = JsonCodec.encodeTaskRow(task).apply {
            if (session.userId.isNotBlank()) put("updated_by", session.userId)
        }
        val url = "$base/rest/v1/schedule_tasks?on_conflict=id"
        try {
            val req = authedBuilder(session, url)
                .header("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(row.toString().toRequestBody(jsonMediaType))
                .build()
            executeChecked(req)
        } catch (err: IllegalStateException) {
            val msg = err.message.orEmpty()
            val missingV12Columns = msg.contains("day_time_overrides", ignoreCase = true) ||
                msg.contains("alert_minutes_before", ignoreCase = true) ||
                msg.contains("voice_readout_enabled", ignoreCase = true) ||
                msg.contains("schema cache", ignoreCase = true)
            if (!missingV12Columns) throw err

            val legacyRow = JSONObject(row.toString()).apply {
                remove("day_time_overrides")
                remove("alert_minutes_before")
                remove("voice_readout_enabled")
            }
            val fallbackReq = authedBuilder(session, url)
                .header("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(legacyRow.toString().toRequestBody(jsonMediaType))
                .build()
            executeChecked(fallbackReq)
        }
    }

    fun deleteTask(session: CloudSession, taskId: String) {
        val base = normalizeBaseUrl(session.supabaseUrl)
        val req = authedBuilder(session, "$base/rest/v1/schedule_tasks?id=eq.${urlEncode(taskId)}")
            .delete()
            .build()
        executeChecked(req)
    }

    fun upsertException(session: CloudSession, exception: TaskException) {
        val base = normalizeBaseUrl(session.supabaseUrl)
        val row = JsonCodec.encodeExceptionRow(exception)
        val req = authedBuilder(
            session,
            "$base/rest/v1/task_exceptions?on_conflict=task_id,child_id,exception_date"
        )
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(row.toString().toRequestBody(jsonMediaType))
            .build()
        executeChecked(req)
    }

    fun deleteException(session: CloudSession, exceptionId: String) {
        val base = normalizeBaseUrl(session.supabaseUrl)
        val req = authedBuilder(session, "$base/rest/v1/task_exceptions?id=eq.${urlEncode(exceptionId)}")
            .delete()
            .build()
        executeChecked(req)
    }

    // ---- 4. Supabase Realtime WebSocket 实时监听 ----

    @Synchronized
    fun connectRealtime(
        session: CloudSession,
        onConnectionState: (Boolean) -> Unit,
        onRemoteChange: () -> Unit
    ) {
        disconnectRealtime()
        if (!session.hasJoinedFamily) return

        val httpBase = normalizeBaseUrl(session.supabaseUrl)
        val wsBase = when {
            httpBase.startsWith("https://") -> "wss://" + httpBase.removePrefix("https://")
            httpBase.startsWith("http://") -> "ws://" + httpBase.removePrefix("http://")
            else -> "wss://$httpBase"
        }
        val wsUrl = "$wsBase/realtime/v1/websocket?apikey=${urlEncode(session.supabaseAnonKey)}&vsn=1.0.0"
        val req = Request.Builder().url(wsUrl).build()

        val ws = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                onConnectionState(true)
                val fid = session.familyId
                val changesArray = JSONArray().apply {
                    listOf("children", "schedule_tasks", "task_exceptions").forEach { tbl ->
                        put(
                            JSONObject().apply {
                                put("event", "*")
                                put("schema", "public")
                                put("table", tbl)
                                put("filter", "family_id=eq.$fid")
                            }
                        )
                    }
                    put(
                        JSONObject().apply {
                            put("event", "*")
                            put("schema", "public")
                            put("table", "families")
                            put("filter", "id=eq.$fid")
                        }
                    )
                }

                val joinPayload = JSONObject().apply {
                    put("topic", "realtime:public:family:$fid")
                    put("event", "phx_join")
                    put(
                        "payload",
                        JSONObject().apply {
                            put("config", JSONObject().put("postgres_changes", changesArray))
                            put("access_token", session.accessToken)
                        }
                    )
                    put("ref", refCounter.getAndIncrement().toString())
                }
                webSocket.send(joinPayload.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val frame = JSONObject(text)
                    val event = frame.optString("event", "")
                    if (event == "postgres_changes" || event == "INSERT" || event == "UPDATE" || event == "DELETE") {
                        onRemoteChange()
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onConnectionState(false)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onConnectionState(false)
            }
        })

        activeWebSocket = ws
        val timer = Timer("supabase-realtime-heartbeat", true)
        timer.scheduleAtFixedRate(object : TimerTask() {
            override fun run() {
                val hb = JSONObject().apply {
                    put("topic", "phoenix")
                    put("event", "heartbeat")
                    put("payload", JSONObject())
                    put("ref", refCounter.getAndIncrement().toString())
                }
                ws.send(hb.toString())
            }
        }, 25_000L, 25_000L)
        heartbeatTimer = timer
    }

    @Synchronized
    fun disconnectRealtime() {
        heartbeatTimer?.cancel()
        heartbeatTimer = null
        activeWebSocket?.close(1000, "客户端关闭")
        activeWebSocket = null
    }

    // ---- 内部辅助 ----

    private fun postRpc(session: CloudSession, fnName: String, payload: JSONObject): String {
        val base = normalizeBaseUrl(session.supabaseUrl)
        val req = authedBuilder(session, "$base/rest/v1/rpc/$fnName")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        return executeChecked(req)
    }

    private fun authedBuilder(session: CloudSession, url: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("apikey", session.supabaseAnonKey.trim())
            .header("Authorization", "Bearer ${session.accessToken.trim()}")
            .header("Content-Type", "application/json")
    }

    private fun executeChecked(request: Request): String {
        httpClient.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val readable = extractReadableError(text, resp.code)
                throw IllegalStateException(readable)
            }
            return text
        }
    }

    private fun extractReadableError(raw: String, code: Int): String {
        if (raw.isBlank()) return "云端请求失败（HTTP $code）"
        return runCatching {
            val obj = JSONObject(raw)
            val msg = obj.optString("msg")
                .ifBlank { obj.optString("message") }
                .ifBlank { obj.optString("error_description") }
                .ifBlank { obj.optString("error") }
            when {
                msg.contains("Invalid login credentials", ignoreCase = true) -> "邮箱或密码不正确，请核对后重试"
                msg.contains("User already registered", ignoreCase = true) -> "该邮箱已注册，请直接点击“登录现有账号”"
                msg.contains("row-level security", ignoreCase = true) -> "权限不足：当前儿童只读账号不可修改日程"
                msg.isNotBlank() -> msg
                else -> "云端请求失败（HTTP $code）"
            }
        }.getOrDefault("云端请求失败（HTTP $code）")
    }

    private fun parseAuthResponse(obj: JSONObject, fallbackEmail: String): AuthTokens {
        val accessToken = obj.getString("access_token")
        val refreshToken = obj.optString("refresh_token", "")
        val userObj = obj.optJSONObject("user")
        val userId = userObj?.optString("id", "").orEmpty()
        val email = userObj?.optString("email", fallbackEmail) ?: fallbackEmail
        return AuthTokens(
            accessToken = accessToken,
            refreshToken = refreshToken,
            userId = userId,
            userEmail = email
        )
    }

    private fun parseMembershipRpc(obj: JSONObject): FamilyMembershipResult {
        val roleStr = obj.optString("role", "parent")
        return FamilyMembershipResult(
            familyId = obj.getString("family_id"),
            familyName = obj.optString("family_name", "温馨之家"),
            parentInviteCode = obj.optNullableString("parent_invite_code"),
            role = if (roleStr == "child") AccountRole.CHILD else AccountRole.PARENT,
            boundChildId = obj.optNullableString("bound_child_id")
        )
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())
}
