package com.kidstimetable.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.kidstimetable.app.ui.components.CollapsibleCardSection
import com.kidstimetable.app.ui.components.SelectorBoxField
import com.kidstimetable.app.ui.theme.parseHexColor

// ============================================================================
// 1. 家庭管理页（极简列表 + 下拉菜单 + 折叠卡片）
// ============================================================================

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
    val isPinSet = state.persisted.pinGuard.isPinSet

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
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (copyFeedback != null) {
            item {
                Surface(color = Color(0xFFDCFCE7), shape = RoundedCornerShape(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = copyFeedback.orEmpty(),
                            color = Color(0xFF166534),
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { copyFeedback = null }) {
                            Text("关闭", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 核心常驻卡片：孩子列表 + 右侧 ⋮ 菜单
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "孩子档案（${children.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Button(onClick = { addingNewChild = true }) {
                            Text("+ 添加孩子")
                        }
                    }

                    children.forEach { child ->
                        ChildProfileCompactRow(
                            child = child,
                            canRemove = children.size > 1,
                            onCopyInvite = {
                                clipboard.setText(AnnotatedString(child.childInviteCode))
                                copyFeedback = "已复制「${child.nickname}」儿童邀请码：${child.childInviteCode}"
                            },
                            onEdit = { editingChild = child },
                            onRemove = { onDeleteChild(child.id) }
                        )
                    }
                }
            }
        }

        // 折叠项 1：家庭名称与家长邀请码
        item {
            CollapsibleCardSection(
                title = "家庭名称与家长邀请码",
                summary = family.name,
                initiallyExpanded = false
            ) {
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
                        Text("保存")
                    }
                }

                if (family.parentInviteCode.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "家长邀请码：${family.parentInviteCode}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            TextButton(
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

        // 折叠项 2：家长密码 (PIN)
        item {
            CollapsibleCardSection(
                title = "家长密码 (PIN)",
                summary = if (isPinSet) "已设置" else "未设置",
                initiallyExpanded = !isPinSet
            ) {
                if (pinFeedback != null) {
                    Text(pinFeedback.orEmpty(), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                }

                if (isPinSet) {
                    OutlinedTextField(
                        value = oldPinInput,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) oldPinInput = it },
                        label = { Text("原密码") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = newPinInput,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPinInput = it },
                    label = { Text(if (isPinSet) "新密码（4-6位数字）" else "设置密码（4-6位数字）") },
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
                            pinFeedback = "家长密码已保存"
                        }
                    }
                ) {
                    Text(if (isPinSet) "更新密码" else "保存密码")
                }
            }
        }

        // 折叠项 3：本地体验数据重置
        if (state.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            item {
                CollapsibleCardSection(
                    title = "本地示例数据",
                    summary = "体验模式",
                    initiallyExpanded = false
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "恢复初始示例日程",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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

@Composable
private fun ChildProfileCompactRow(
    child: ChildProfile,
    canRemove: Boolean,
    onCopyInvite: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit
) {
    val cColor = parseHexColor(child.colorHex)
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(cColor)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(child.nickname, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }

            Box {
                Surface(
                    modifier = Modifier.clickable { menuOpen = true },
                    color = Color.Transparent,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "⋮",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("复制儿童邀请码（${child.childInviteCode}）") },
                        onClick = {
                            menuOpen = false
                            onCopyInvite()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("编辑") },
                        onClick = {
                            menuOpen = false
                            onEdit()
                        }
                    )
                    if (canRemove) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("移除", color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                menuOpen = false
                                onRemove()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChildProfileEditorDialog(
    initial: ChildProfile?,
    onDismiss: () -> Unit,
    onSave: (id: String?, nickname: String, colorHex: String) -> String?
) {
    var nickname by remember { mutableStateOf(initial?.nickname.orEmpty()) }
    var colorHex by remember { mutableStateOf(initial?.colorHex ?: PresetPalette.childColors.first().first) }
    var colorMenuOpen by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val selectedColorLabel = PresetPalette.childColors
        .firstOrNull { it.first.equals(colorHex, ignoreCase = true) }
        ?.second ?: "自定义颜色"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加孩子" else "编辑孩子", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (errorMsg != null) {
                    Text(errorMsg.orEmpty(), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it; errorMsg = null },
                    label = { Text("昵称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Box {
                    SelectorBoxField(
                        label = "代表颜色",
                        value = selectedColorLabel,
                        leadingDotColor = parseHexColor(colorHex),
                        onClick = { colorMenuOpen = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(
                        expanded = colorMenuOpen,
                        onDismissRequest = { colorMenuOpen = false }
                    ) {
                        PresetPalette.childColors.forEach { (hex, label) ->
                            val active = colorHex.equals(hex, ignoreCase = true)
                            DropdownMenuItem(
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(parseHexColor(hex))
                                    )
                                },
                                text = {
                                    Text(
                                        text = if (active) "✓ $label" else label,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    colorHex = hex
                                    colorMenuOpen = false
                                }
                            )
                        }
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
// 2. 云同步页（紧凑状态栏 + 分步折叠手风琴 + 绑定方式下拉框）
// ============================================================================

private enum class FamilyBindMode(val label: String) {
    JOIN_BY_CODE("输入邀请码加入"),
    CREATE_NEW("创建新家庭")
}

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
    val isCloud = state.persisted.syncBackendMode == SyncBackendMode.SUPABASE_CLOUD
    val hasEndpoint = session.supabaseUrl.isNotBlank() && session.supabaseAnonKey.isNotBlank()

    var urlDraft by remember(session.supabaseUrl) { mutableStateOf(session.supabaseUrl) }
    var anonKeyDraft by remember(session.supabaseAnonKey) { mutableStateOf(session.supabaseAnonKey) }
    var emailDraft by remember(session.userEmail) { mutableStateOf(session.userEmail) }
    var passwordDraft by remember { mutableStateOf("") }
    var familyNameDraft by remember { mutableStateOf("阳光幸福家") }
    var displayNameDraft by remember { mutableStateOf("妈妈") }
    var inviteCodeDraft by remember { mutableStateOf("") }
    var bindMode by remember { mutableStateOf(FamilyBindMode.JOIN_BY_CODE) }
    var bindModeMenuOpen by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 顶部精简状态栏
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = state.persisted.syncBackendMode.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        val syncDetail = if (isCloud) {
                            val rt = if (state.realtimeConnected) "实时已连接" else "离线缓存"
                            "$rt · ${state.activeSnapshot.lastSyncedLabel}"
                        } else {
                            state.activeSnapshot.lastSyncedLabel
                        }
                        Text(
                            text = syncDetail,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isCloud && session.hasJoinedFamily) {
                        OutlinedButton(onClick = onRefreshNow, enabled = !state.isSyncing) {
                            Text("刷新")
                        }
                    }
                }
            }
        }

        // 儿童独立只读账号：极简只读面板
        if (perms.isChildIndependentAccount) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("儿童只读账号：${session.userEmail}", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "所属家庭：${state.activeSnapshot.family.name}",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = onSignOut) {
                            Text("退出账号")
                        }
                    }
                }
            }
            return@LazyColumn
        }

        // 同机儿童模式：锁定配置修改
        if (perms.isParentDeviceKidsMode) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("当前为儿童只读视图", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "请点击右上角「解锁」返回家长模式后再调整云同步。",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            return@LazyColumn
        }

        if (localError != null) {
            item {
                Surface(color = Color(0xFFFEE2E2), shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = localError.orEmpty(),
                        color = Color(0xFFB91C1C),
                        modifier = Modifier.padding(12.dp),
                        fontSize = 13.sp
                    )
                }
            }
        }

        // 步骤 1：服务器连接
        item {
            CollapsibleCardSection(
                title = "1. 服务器连接",
                summary = if (hasEndpoint) "已配置" else "未配置",
                initiallyExpanded = !hasEndpoint
            ) {
                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = { urlDraft = it; localError = null },
                    label = { Text("Supabase URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = anonKeyDraft,
                    onValueChange = { anonKeyDraft = it; localError = null },
                    label = { Text("Anon Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { localError = onSaveEndpoint(urlDraft, anonKeyDraft) }) {
                        Text("保存连接")
                    }
                    if (isCloud) {
                        OutlinedButton(onClick = onSwitchToLocalDemo) {
                            Text("切回本地体验")
                        }
                    }
                }
            }
        }

        // 步骤 2：账号登录
        item {
            CollapsibleCardSection(
                title = "2. 账号登录",
                summary = if (session.isAuthenticated) session.userEmail else "未登录",
                initiallyExpanded = hasEndpoint && !session.isAuthenticated
            ) {
                if (session.isAuthenticated) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(session.userEmail, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                text = if (session.hasJoinedFamily) session.accountRole.label else "未绑定家庭",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = onSignOut) {
                            Text("退出账号")
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = emailDraft,
                        onValueChange = { emailDraft = it },
                        label = { Text("邮箱") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = passwordDraft,
                        onValueChange = { passwordDraft = it },
                        label = { Text("密码（至少6位）") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onAuthenticate(emailDraft, passwordDraft, false) },
                            enabled = !state.isSyncing
                        ) {
                            Text("登录")
                        }
                        OutlinedButton(
                            onClick = { onAuthenticate(emailDraft, passwordDraft, true) },
                            enabled = !state.isSyncing
                        ) {
                            Text("注册")
                        }
                    }
                }
            }
        }

        // 步骤 3：绑定家庭（通过下拉框切换「输入邀请码加入」与「创建新家庭」）
        if (session.isAuthenticated) {
            item {
                CollapsibleCardSection(
                    title = "3. 绑定家庭",
                    summary = if (session.hasJoinedFamily) state.activeSnapshot.family.name else "未绑定",
                    initiallyExpanded = !session.hasJoinedFamily
                ) {
                    Box {
                        SelectorBoxField(
                            label = "绑定方式",
                            value = bindMode.label,
                            onClick = { bindModeMenuOpen = true },
                            modifier = Modifier.fillMaxWidth()
                        )
                        DropdownMenu(
                            expanded = bindModeMenuOpen,
                            onDismissRequest = { bindModeMenuOpen = false }
                        ) {
                            FamilyBindMode.entries.forEach { mode ->
                                val active = bindMode == mode
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (active) "✓ ${mode.label}" else mode.label,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        bindMode = mode
                                        bindModeMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = displayNameDraft,
                        onValueChange = { displayNameDraft = it },
                        label = { Text("您的称呼") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    when (bindMode) {
                        FamilyBindMode.JOIN_BY_CODE -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = inviteCodeDraft,
                                    onValueChange = { inviteCodeDraft = it.uppercase() },
                                    label = { Text("邀请码（PR-... 或 KD-...）") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = { onJoinCloudFamily(inviteCodeDraft, displayNameDraft) },
                                    enabled = !state.isSyncing
                                ) {
                                    Text("加入")
                                }
                            }
                        }

                        FamilyBindMode.CREATE_NEW -> {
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
                                    Text("创建")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

