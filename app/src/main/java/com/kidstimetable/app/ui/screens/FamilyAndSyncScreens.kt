package com.kidstimetable.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kidstimetable.app.data.TimetableUiState
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.PresetPalette
import com.kidstimetable.app.model.SyncBackendMode
import com.kidstimetable.app.ui.theme.parseHexColor

// ============================================================================
// 1. 家庭与孩子管理页（仅家长权限可访问：家庭名称、家长邀请码、多孩子档案、儿童邀请码、家长 PIN）
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FamilyManagementScreen(
    state: TimetableUiState,
    onUpdateFamilyName: (String) -> String?,
    onSaveChild: (id: String?, nickname: String, colorHex: String) -> String?,
    onDeleteChild: (String) -> String?,
    onConfigurePin: (currentPin: String?, newPin: String) -> String?,
    onResetDemoData: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val family = state.activeSnapshot.family
    val children = state.activeSnapshot.children

    var familyNameDraft by remember(family.name) { mutableStateOf(family.name) }
    var editingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var addingNewChild by remember { mutableStateOf(false) }

    var oldPinInput by remember { mutableStateOf("") }
    var newPinInput by remember { mutableStateOf("") }
    var pinFeedback by remember { mutableStateOf<String?>(null) }
    var copyFeedback by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (copyFeedback != null) {
            item {
                Surface(color = Color(0xFFDCFCE7), shape = RoundedCornerShape(10.dp)) {
                    Text(
                        text = copyFeedback!!,
                        color = Color(0xFF166534),
                        modifier = Modifier.padding(12.dp),
                        fontSize = 13.sp
                    )
                }
            }
        }

        // 家庭信息与家长邀请码
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("家庭信息与双家长共享邀请码", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = familyNameDraft,
                            onValueChange = { familyNameDraft = it },
                            label = { Text("家庭名称") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { onUpdateFamilyName(familyNameDraft) }) {
                            Text("保存名称")
                        }
                    }

                    if (family.parentInviteCode.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "家长邀请码：${family.parentInviteCode}",
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "另一位家长（爸爸/妈妈）用自己账号登录后输入此码，即可双端同步共同编辑。",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(family.parentInviteCode))
                                        copyFeedback = "已复制家长邀请码：${family.parentInviteCode}"
                                    }
                                ) {
                                    Text("复制")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 孩子档案与儿童只读邀请码
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("孩子档案管理（支持多孩家庭）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("仅需昵称与代表色，保护儿童隐私；每个孩子拥有专属只读邀请码。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(onClick = { addingNewChild = true }) {
                            Text("+ 添加孩子")
                        }
                    }

                    children.forEach { child ->
                        val cColor = parseHexColor(child.colorHex)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(cColor)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(child.nickname, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        Text(
                                            text = "儿童设备只读邀请码：${child.childInviteCode}",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(child.childInviteCode))
                                            copyFeedback = "已复制「${child.nickname}」儿童邀请码：${child.childInviteCode}"
                                        }
                                    ) {
                                        Text("复制邀请码")
                                    }
                                    TextButton(onClick = { editingChild = child }) {
                                        Text("编辑")
                                    }
                                    if (children.size > 1) {
                                        TextButton(
                                            onClick = { onDeleteChild(child.id) }
                                        ) {
                                            Text("移除", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 家长密码 (PIN) 设置卡片
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val isSet = state.persisted.pinGuard.isPinSet
                    Text("同机儿童模式 · 家长密码 (PIN) 保护", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (isSet) "当前状态：已设置家长密码。把手机/平板交给孩子查看儿童模式后，需输入此密码才能切回家长模式。"
                        else "当前状态：尚未设置家长密码。建议设置 4-6 位数字密码，防止孩子误改时间表。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (pinFeedback != null) {
                        Text(pinFeedback!!, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                    }

                    if (isSet) {
                        OutlinedTextField(
                            value = oldPinInput,
                            onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) oldPinInput = it },
                            label = { Text("原家长密码") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = newPinInput,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPinInput = it },
                        label = { Text(if (isSet) "新家长密码（4-6位数字）" else "设置家长密码（4-6位数字）") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            val err = onConfigurePin(oldPinInput, newPinInput)
                            if (err != null) {
                                pinFeedback = err
                            } else {
                                oldPinInput = ""
                                newPinInput = ""
                                pinFeedback = "家长密码已成功更新！"
                            }
                        }
                    ) {
                        Text(if (isSet) "修改家长密码" else "保存家长密码")
                    }
                }
            }
        }

        if (state.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("恢复本地示例课程表", fontWeight = FontWeight.Bold)
                            Text("将本地体验模式恢复为初始的“乐乐、朵朵”示例安排。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(onClick = onResetDemoData) {
                            Text("重置示例数据")
                        }
                    }
                }
            }
        }
    }

    if (addingNewChild || editingChild != null) {
        ChildProfileEditorDialog(
            initial = editingChild,
            onDismiss = {
                addingNewChild = false
                editingChild = null
            },
            onSave = { id, nick, hex ->
                onSaveChild(id, nick, hex)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChildProfileEditorDialog(
    initial: ChildProfile?,
    onDismiss: () -> Unit,
    onSave: (id: String?, nickname: String, colorHex: String) -> String?
) {
    var nickname by remember { mutableStateOf(initial?.nickname.orEmpty()) }
    var colorHex by remember { mutableStateOf(initial?.colorHex ?: PresetPalette.childColors.first().first) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加孩子档案" else "编辑孩子档案", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (errorMsg != null) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it; errorMsg = null },
                    label = { Text("孩子昵称（如：乐乐、朵朵、小宝）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("选择专属颜色标签：", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PresetPalette.childColors.forEach { (hex, label) ->
                        val c = parseHexColor(hex)
                        FilterChip(
                            selected = colorHex.equals(hex, ignoreCase = true),
                            onClick = { colorHex = hex },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(c)
                                )
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val err = onSave(initial?.id, nickname, colorHex)
                    if (err != null) errorMsg = err else onDismiss()
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

// ============================================================================
// 2. 云同步与多账号设置页（本地体验模式 + Supabase 双家长/儿童独立只读账号同步）
// ============================================================================

@Composable
fun CloudSyncScreen(
    state: TimetableUiState,
    onSaveEndpoint: (url: String, anonKey: String) -> String?,
    onAuthenticate: (email: String, password: String, isSignUp: Boolean) -> Unit,
    onCreateCloudFamily: (familyName: String, displayName: String) -> Unit,
    onJoinCloudFamily: (inviteCode: String, displayName: String) -> Unit,
    onRefreshNow: () -> Unit,
    onSwitchToLocalDemo: () -> Unit,
    onSignOut: () -> Unit
) {
    val perms = state.permissions
    val session = state.persisted.cloudSession

    var urlDraft by remember(session.supabaseUrl) { mutableStateOf(session.supabaseUrl) }
    var anonKeyDraft by remember(session.supabaseAnonKey) { mutableStateOf(session.supabaseAnonKey) }
    var emailDraft by remember(session.userEmail) { mutableStateOf(session.userEmail) }
    var passwordDraft by remember { mutableStateOf("") }
    var familyNameDraft by remember { mutableStateOf("阳光幸福家") }
    var displayNameDraft by remember { mutableStateOf("妈妈") }
    var inviteCodeDraft by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 状态总览卡片
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("多设备云同步状态", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("当前数据源：${state.persisted.syncBackendMode.label}")
                    Text("最近同步：${state.activeSnapshot.lastSyncedLabel}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    if (state.persisted.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD) {
                        Text(
                            text = if (state.realtimeConnected) "实时通道：WebSocket 已连接（任一家长修改将自动刷新）"
                            else "实时通道：重连或离线缓存模式（仍可正常浏览本地缓存日程）",
                            fontSize = 13.sp,
                            color = if (state.realtimeConnected) Color(0xFF047857) else Color(0xFFB45309)
                        )
                    }
                }
            }
        }

        // 若当前为儿童独立只读账号：仅提供刷新与退出，严禁越权配置或切家长模式
        if (perms.isChildIndependentAccount) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("儿童独立只读账号", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("登录邮箱：${session.userEmail}")
                        Text("所属家庭：${state.activeSnapshot.family.name}")
                        Text(
                            text = "说明：儿童独立账号仅用于查看自己的课程与活动安排，无法修改内容，也不支持切换家长模式。",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onRefreshNow) {
                                Text("立即刷新日程")
                            }
                            OutlinedButton(onClick = onSignOut) {
                                Text("退出儿童账号")
                            }
                        }
                    }
                }
            }
            return@LazyColumn
        }

        // 若在家长设备上开启了同设备儿童模式：锁定云配置修改
        if (perms.isParentDeviceKidsMode) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("当前处于同机儿童只读模式", fontWeight = FontWeight.Bold)
                        Text("如需配置云同步或切换账号，请先点击顶部「家长密码解锁」返回家长管理模式。", fontSize = 13.sp)
                        if (session.hasJoinedFamily) {
                            Button(onClick = onRefreshNow) {
                                Text("刷新最新日程")
                            }
                        }
                    }
                }
            }
            return@LazyColumn
        }

        if (localError != null) {
            item {
                Surface(color = Color(0xFFFEE2E2), shape = RoundedCornerShape(10.dp)) {
                    Text(
                        text = localError!!,
                        color = Color(0xFFB91C1C),
                        modifier = Modifier.padding(12.dp),
                        fontSize = 13.sp
                    )
                }
            }
        }

        // 第一步：配置 Supabase URL 与 Anon Key
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("第一步：连接 Supabase 云服务", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "未配置前可直接使用「本地体验模式」。配置免费 Supabase 后（先在 SQL Editor 运行仓库内 supabase/schema.sql），即可支持父母双账号实时同步与儿童平板独立只读登录。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it; localError = null },
                        label = { Text("Supabase Project URL (https://xxx.supabase.co)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = anonKeyDraft,
                        onValueChange = { anonKeyDraft = it; localError = null },
                        label = { Text("Supabase anon public 密钥") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                localError = onSaveEndpoint(urlDraft, anonKeyDraft)
                            }
                        ) {
                            Text("保存连接配置")
                        }
                        if (state.persisted.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD) {
                            OutlinedButton(onClick = onSwitchToLocalDemo) {
                                Text("切回本地体验模式")
                            }
                        }
                    }
                }
            }
        }

        // 第二步：注册或登录独立账号
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("第二步：家长 / 儿童独立账号登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "爸爸、妈妈及孩子平板请分别使用各自邮箱注册独立账号。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (session.isAuthenticated) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("当前已登录：${session.userEmail}", fontWeight = FontWeight.Bold)
                                    Text(
                                        text = if (session.hasJoinedFamily) "已绑定家庭（${session.accountRole.label}）" else "尚未绑定家庭，请在下方创建或输入邀请码加入",
                                        fontSize = 12.sp
                                    )
                                }
                                OutlinedButton(onClick = onSignOut) {
                                    Text("退出账号")
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = emailDraft,
                            onValueChange = { emailDraft = it },
                            label = { Text("邮箱账号") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = passwordDraft,
                            onValueChange = { passwordDraft = it },
                            label = { Text("登录密码（至少 6 位）") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { onAuthenticate(emailDraft, passwordDraft, false) },
                                enabled = !state.isSyncing
                            ) {
                                Text("登录现有账号")
                            }
                            OutlinedButton(
                                onClick = { onAuthenticate(emailDraft, passwordDraft, true) },
                                enabled = !state.isSyncing
                            ) {
                                Text("注册新账号")
                            }
                        }
                    }
                }
            }
        }

        // 第三步：创建家庭或通过家长/儿童邀请码加入家庭
        if (session.isAuthenticated) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("第三步：绑定家庭与角色权限", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                        if (session.hasJoinedFamily) {
                            Text("当前已同步家庭：「${state.activeSnapshot.family.name}」", fontWeight = FontWeight.SemiBold)
                            if (state.activeSnapshot.family.parentInviteCode.isNotBlank()) {
                                Text("家长邀请码：${state.activeSnapshot.family.parentInviteCode}（可在“家庭与孩子”页查看各孩子的儿童邀请码）", fontSize = 13.sp)
                            }
                            Button(onClick = onRefreshNow, enabled = !state.isSyncing) {
                                Text("立即手动同步最新数据")
                            }
                            HorizontalDivider()
                        }

                        OutlinedTextField(
                            value = displayNameDraft,
                            onValueChange = { displayNameDraft = it },
                            label = { Text("您的称呼（如：妈妈、爸爸、乐乐）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("方式 A：我是第一位家长，创建新家庭", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = familyNameDraft,
                                onValueChange = { familyNameDraft = it },
                                label = { Text("新家庭名称") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { onCreateCloudFamily(familyNameDraft, displayNameDraft) },
                                enabled = !state.isSyncing
                            ) {
                                Text("创建家庭")
                            }
                        }

                        HorizontalDivider()

                        Text(
                            text = "方式 B：输入邀请码加入现有家庭（输入 PR-... 成为共同管理家长；输入 KD-... 绑定为儿童只读设备）",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = inviteCodeDraft,
                                onValueChange = { inviteCodeDraft = it.uppercase() },
                                label = { Text("家长邀请码 (PR-...) 或 儿童邀请码 (KD-...)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { onJoinCloudFamily(inviteCodeDraft, displayNameDraft) },
                                enabled = !state.isSyncing,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                            ) {
                                Text("加入家庭")
                            }
                        }
                    }
                }
            }
        }
    }
}
