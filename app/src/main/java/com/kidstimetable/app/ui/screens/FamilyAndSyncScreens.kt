package com.kidstimetable.app.ui.screens

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.kidstimetable.app.data.ParsedSyncBundle
import com.kidstimetable.app.data.TimetableUiState
import com.kidstimetable.app.model.ChildProfile
import com.kidstimetable.app.model.PresetPalette
import com.kidstimetable.app.model.SyncBackendMode
import com.kidstimetable.app.ui.components.CollapsibleCardSection
import com.kidstimetable.app.ui.components.SelectorBoxField
import com.kidstimetable.app.ui.theme.parseHexColor
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val MAX_SYNC_FILE_BYTES = 5 * 1024 * 1024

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
    val family = state.activeSnapshot.family
    val children = state.activeSnapshot.children
    val isPinSet = state.persisted.pinGuard.isPinSet

    var familyNameDraft by remember(family.name) { mutableStateOf(family.name) }
    var editingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var addingNewChild by remember { mutableStateOf(false) }

    var oldPinInput by remember { mutableStateOf("") }
    var newPinInput by remember { mutableStateOf("") }
    var pinFeedback by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
                            onEdit = { editingChild = child },
                            onRemove = { onDeleteChild(child.id) }
                        )
                    }
                }
            }
        }

        // 折叠项 1：家庭名称
        item {
            CollapsibleCardSection(
                title = "家庭名称",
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

        // 折叠项 3：本地示例数据重置
        if (state.persisted.syncBackendMode == SyncBackendMode.LOCAL_DEMO) {
            item {
                CollapsibleCardSection(
                    title = "本地示例数据",
                    summary = "恢复初始模板",
                    initiallyExpanded = false
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "恢复初始双孩示例日程",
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
// 2. 跨设备文件下载 / 分享 / 上传导入同步页（v1.3.0）
// ============================================================================

@Composable
fun FileSyncScreen(
    state: TimetableUiState,
    onExportSyncBundle: (exportedAtLabel: String) -> Pair<String, String>?,
    onParseSyncBundle: (rawJson: String) -> Result<ParsedSyncBundle>,
    onApplyImportedBundle: (bundle: ParsedSyncBundle, mergeMode: Boolean, importedAtLabel: String) -> String?,
    onPostStatus: (String) -> Unit,
    onPostError: (String) -> Unit
) {
    val context = LocalContext.current
    val perms = state.permissions
    val activeSnapshot = state.activeSnapshot
    val family = activeSnapshot.family
    val children = activeSnapshot.children
    val tasks = activeSnapshot.tasks

    var pendingDownloadJson by remember { mutableStateOf<String?>(null) }
    var pendingImportBundle by remember { mutableStateOf<ParsedSyncBundle?>(null) }
    var selectedMergeMode by remember { mutableStateOf(false) }

    val saveDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val contentToWrite = pendingDownloadJson
        pendingDownloadJson = null
        if (uri == null || contentToWrite == null) return@rememberLauncherForActivityResult

        runCatching {
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("无法打开所选保存位置")
            out.use { stream ->
                stream.write(contentToWrite.toByteArray(Charsets.UTF_8))
                stream.flush()
            }
        }.onSuccess {
            onPostStatus("同步文件已保存，可发送给其他设备导入")
        }.onFailure { err ->
            onPostError("保存同步文件失败：${err.message ?: "存储写入异常"}")
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult

        val readResult = runCatching {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("无法读取所选文件")
            input.use { stream ->
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = stream.read(chunk)
                    if (read < 0) break
                    total += read
                    if (total > MAX_SYNC_FILE_BYTES) {
                        throw IllegalArgumentException("所选文件超过 5 MB 限制，请选择有效的时间表 .json 同步文件")
                    }
                    buffer.write(chunk, 0, read)
                }
                buffer.toByteArray().toString(Charsets.UTF_8)
            }
        }

        readResult.fold(
            onSuccess = { rawText ->
                onParseSyncBundle(rawText).fold(
                    onSuccess = { parsed ->
                        selectedMergeMode = false
                        pendingImportBundle = parsed
                    },
                    onFailure = { parseErr ->
                        onPostError(parseErr.message ?: "所选文件不是有效的家庭儿童时间表同步文件")
                    }
                )
            },
            onFailure = { ioErr ->
                onPostError(ioErr.message ?: "读取同步文件失败")
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 顶部摘要卡片
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "家庭：${family.name}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = state.persisted.syncBackendMode.label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Text(
                        text = "${children.size} 位孩子 · ${tasks.size} 项日程",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = activeSnapshot.lastSyncedLabel,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 儿童只读模式保护提示
        if (perms.isReadOnly) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "当前为儿童只读视图 — 请点击右上角「解锁」输入家长密码后再导出或导入同步文件",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            return@LazyColumn
        }

        // 卡片 1：导出时间表文件（下载保存 + 一键分享）
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "1. 导出时间表文件（发送给其他设备）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "将当前家庭档案、全部日程与提醒配置打包为 .json 同步文件。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                val nowLabel = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                                    .format(LocalDateTime.now())
                                val exported = onExportSyncBundle(nowLabel) ?: return@Button
                                pendingDownloadJson = exported.second
                                runCatching {
                                    saveDocumentLauncher.launch(exported.first)
                                }.onFailure { err ->
                                    pendingDownloadJson = null
                                    onPostError("无法打开系统文件保存器：${err.message ?: "请尝试右侧分享按钮"}")
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("⬇ 下载保存到本机")
                        }

                        OutlinedButton(
                            onClick = {
                                val nowLabel = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                                    .format(LocalDateTime.now())
                                val exported = onExportSyncBundle(nowLabel) ?: return@OutlinedButton
                                runCatching {
                                    val exportDir = File(context.cacheDir, "sync_exports").apply { mkdirs() }
                                    exportDir.listFiles()?.forEach { old ->
                                        runCatching { old.delete() }
                                    }
                                    val shareFile = File(exportDir, exported.first)
                                    shareFile.writeText(exported.second, Charsets.UTF_8)
                                    val contentUri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        shareFile
                                    )
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_STREAM, contentUri)
                                        putExtra(Intent.EXTRA_SUBJECT, "家庭儿童时间表同步文件 - ${family.name}")
                                        clipData = ClipData.newRawUri("家庭时间表同步文件", contentUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(sendIntent, "分享时间表同步文件")
                                    )
                                }.onFailure { err ->
                                    onPostError("无法调起系统分享面板：${err.message ?: "请使用左侧下载保存到本机"}")
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("📤 分享给家人（微信/邮件等）")
                        }
                    }
                }
            }
        }

        // 卡片 2：上传导入时间表文件
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "2. 上传导入时间表文件（同步到本机）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "选择另一台手机或平板发来的 .json 同步文件，更新本机日程并自动刷新到点提醒。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = {
                            runCatching {
                                openDocumentLauncher.launch(
                                    arrayOf(
                                        "application/json",
                                        "text/*",
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            }.onFailure { err ->
                                onPostError("无法打开系统文件选择器：${err.message ?: "系统组件不可用"}")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("⬆ 选择同步文件导入")
                    }
                }
            }
        }

        // 折叠说明卡片：跨设备同步说明
        item {
            CollapsibleCardSection(
                title = "跨设备同步说明",
                summary = "3 步完成多手机/平板同步",
                initiallyExpanded = false
            ) {
                Text(
                    text = "1. 导出或分享：一位家长排好日程后，点击上方「下载保存到本机」或「分享给家人」。",
                    fontSize = 13.sp
                )
                Text(
                    text = "2. 发送文件：通过微信、邮件、网盘或蓝牙，把生成的 .json 文件发到另一位家长手机或孩子的平板。",
                    fontSize = 13.sp
                )
                Text(
                    text = "3. 导入同步：另一台设备打开底部「同步」页，点击「选择同步文件导入」即可更新日程并自动刷新语音提醒；若为孩子的平板，导入后点击顶部「儿童模式」输入家长密码即可锁定只读视图。",
                    fontSize = 13.sp
                )
            }
        }
    }

    val bundlePreview = pendingImportBundle
    if (bundlePreview != null) {
        SyncImportConfirmDialog(
            bundle = bundlePreview,
            mergeMode = selectedMergeMode,
            onSelectMergeMode = { selectedMergeMode = it },
            onConfirm = {
                val nowLabel = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                    .format(LocalDateTime.now())
                val err = onApplyImportedBundle(bundlePreview, selectedMergeMode, nowLabel)
                pendingImportBundle = null
                if (err != null) {
                    onPostError(err)
                }
            },
            onDismiss = { pendingImportBundle = null }
        )
    }
}

@Composable
private fun SyncImportConfirmDialog(
    bundle: ParsedSyncBundle,
    mergeMode: Boolean,
    onSelectMergeMode: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val snap = bundle.snapshot
    val childNames = snap.children.joinToString("、") { it.nickname }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认导入时间表同步文件", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("家庭名称：${snap.family.name}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("文件时间：${bundle.exportedAtLabel}", fontSize = 12.sp)
                        Text("孩子档案：$childNames（共 ${snap.children.size} 人）", fontSize = 12.sp)
                        Text(
                            text = "日程数量：${snap.tasks.size} 项日程 · ${snap.exceptions.size} 条单日调课/请假",
                            fontSize = 12.sp
                        )
                    }
                }

                ImportModeOptionCard(
                    selected = !mergeMode,
                    title = "覆盖同步（推荐，与对方完全一致）",
                    subtitle = "用文件中的家庭与全部日程替换本机日程，保留本机家长密码与提醒开关。",
                    onClick = { onSelectMergeMode(false) }
                )

                ImportModeOptionCard(
                    selected = mergeMode,
                    title = "合并日程（保留本机独有日程）",
                    subtitle = "保留本机已有日程，按孩子昵称自动匹配并合并文件中的新增或修改项。",
                    onClick = { onSelectMergeMode(true) }
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("确认导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun ImportModeOptionCard(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        },
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}


