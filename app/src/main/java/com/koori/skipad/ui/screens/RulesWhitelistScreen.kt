package com.koori.skipad.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.koori.skipad.data.model.ExactSkipRule
import com.koori.skipad.data.model.InstalledAppInfo
import com.koori.skipad.data.model.RelativePoint
import com.koori.skipad.data.model.RulesConfig
import com.koori.skipad.ui.MainUiState

@Composable
fun RulesWhitelistScreen(
    state: MainUiState,
    onToggleGenericKeyword: (Boolean) -> Unit,
    onToggleRuleEnabled: (String, Boolean) -> Unit,
    onUpsertExactRule: (ExactSkipRule) -> Unit,
    onDeleteRule: (String, String) -> Unit,
    onSaveCustomRulesJson: (String, (Result<RulesConfig>) -> Unit) -> Unit,
    onImportRulesJson: (String, Boolean, (Result<Int>) -> Unit) -> Unit,
    onCopyRulesJson: () -> Unit,
    onReadClipboardText: () -> String?,
    onExportRulesFile: () -> Unit,
    onImportRulesFile: () -> Unit,
    onToggleInspectorOverlay: () -> Unit,
    onResetRulesToDefault: () -> Unit,
    onAddWhitelist: (String, String?) -> Unit,
    onRemoveWhitelist: (String) -> Unit,
    onRefreshInstalledApps: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showJsonDialog by remember { mutableStateOf(false) }
    var showAddRuleDialog by remember { mutableStateOf(false) }
    var showClipboardImportDialog by remember { mutableStateOf(false) }
    var showAppPickerDialog by remember { mutableStateOf(false) }
    var showManualPkgDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("跳过规则 (${state.rulesConfig.rules.size})") }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("应用白名单 (${state.settings.whitelistPackages.size})") }
            )
        }

        if (selectedTab == 0) {
            RulesTabContent(
                state = state,
                onToggleGenericKeyword = onToggleGenericKeyword,
                onToggleRuleEnabled = onToggleRuleEnabled,
                onDeleteRule = onDeleteRule,
                onToggleInspectorOverlay = onToggleInspectorOverlay,
                onOpenAddRuleDialog = { showAddRuleDialog = true },
                onOpenJsonEditor = { showJsonDialog = true },
                onCopyRulesJson = onCopyRulesJson,
                onOpenClipboardImport = { showClipboardImportDialog = true },
                onExportRulesFile = onExportRulesFile,
                onImportRulesFile = onImportRulesFile,
                onResetRulesToDefault = onResetRulesToDefault
            )
        } else {
            WhitelistTabContent(
                whitelistPackages = state.settings.whitelistPackages,
                installedApps = state.installedApps,
                onRemoveWhitelist = onRemoveWhitelist,
                onOpenAppPicker = {
                    onRefreshInstalledApps()
                    showAppPickerDialog = true
                },
                onOpenManualDialog = { showManualPkgDialog = true }
            )
        }
    }

    if (showJsonDialog) {
        JsonRulesDialog(
            initialJson = state.rulesRawJson,
            onDismiss = { showJsonDialog = false },
            onSave = { edited, onError ->
                onSaveCustomRulesJson(edited) { result ->
                    if (result.isSuccess) {
                        showJsonDialog = false
                    } else {
                        onError(result.exceptionOrNull()?.message ?: "JSON 格式解析失败")
                    }
                }
            },
            onResetDefault = {
                onResetRulesToDefault()
                showJsonDialog = false
            }
        )
    }

    if (showAddRuleDialog) {
        AddExactRuleDialog(
            onDismiss = { showAddRuleDialog = false },
            onConfirm = { rule ->
                onUpsertExactRule(rule)
                showAddRuleDialog = false
            }
        )
    }

    if (showClipboardImportDialog) {
        ClipboardImportDialog(
            initialClipboard = onReadClipboardText().orEmpty(),
            onDismiss = { showClipboardImportDialog = false },
            onImport = { rawJson, overwrite, onError ->
                onImportRulesJson(rawJson, overwrite) { result ->
                    if (result.isSuccess) {
                        showClipboardImportDialog = false
                    } else {
                        onError(result.exceptionOrNull()?.message ?: "JSON 解析失败")
                    }
                }
            }
        )
    }

    if (showAppPickerDialog) {
        AppPickerDialog(
            apps = state.installedApps,
            isLoading = state.isLoadingApps,
            whitelistPackages = state.settings.whitelistPackages,
            onToggleApp = { app, checked ->
                if (checked) {
                    onAddWhitelist(app.packageName, app.appName)
                } else {
                    onRemoveWhitelist(app.packageName)
                }
            },
            onDismiss = { showAppPickerDialog = false }
        )
    }

    if (showManualPkgDialog) {
        ManualPackageDialog(
            onDismiss = { showManualPkgDialog = false },
            onConfirm = { pkg ->
                onAddWhitelist(pkg, null)
                showManualPkgDialog = false
            }
        )
    }
}

@Composable
private fun RulesTabContent(
    state: MainUiState,
    onToggleGenericKeyword: (Boolean) -> Unit,
    onToggleRuleEnabled: (String, Boolean) -> Unit,
    onDeleteRule: (String, String) -> Unit,
    onToggleInspectorOverlay: () -> Unit,
    onOpenAddRuleDialog: () -> Unit,
    onOpenJsonEditor: () -> Unit,
    onCopyRulesJson: () -> Unit,
    onOpenClipboardImport: () -> Unit,
    onExportRulesFile: () -> Unit,
    onImportRulesFile: () -> Unit,
    onResetRulesToDefault: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "通用关键词正则 + 广告 SDK 匹配",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "精准规则未命中时，自动匹配「跳过 / 跳过广告 / Skip」及主流广告 SDK 节点；强制校验文本 ≤ 12 字且控件宽高 ≤ 屏幕 1/3。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.genericKeywordEnabled,
                        onCheckedChange = onToggleGenericKeyword
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onToggleInspectorOverlay,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.isInspectorOverlayOpen) "关闭抓点器" else "悬浮抓点")
                }
                FilledTonalButton(
                    onClick = onOpenAddRuleDialog,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("手动新建")
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "规则分享与备份（JSON）",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCopyRulesJson,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("复制JSON", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = onOpenClipboardImport,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.ContentPaste, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("剪贴板导入", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onExportRulesFile,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Download, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("导出文件", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = onImportRulesFile,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.UploadFile, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("导入文件", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onOpenJsonEditor,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Code, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("查看/编辑 JSON", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = onResetRulesToDefault,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.RestartAlt, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("重置示例", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "精准规则列表（按包名优先匹配，抓点规则排在最前）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }

        items(state.rulesConfig.rules, key = { it.id }) { rule ->
            ExactRuleCard(
                rule = rule,
                onToggleEnabled = { enabled -> onToggleRuleEnabled(rule.id, enabled) },
                onDelete = { onDeleteRule(rule.id, rule.name) }
            )
        }
    }
}

@Composable
private fun ExactRuleCard(
    rule: ExactSkipRule,
    onToggleEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = rule.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = onToggleEnabled
                )
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "删除规则",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (rule.activityKeywords.isNotEmpty()) {
                Text(
                    text = "限定页面: ${rule.activityKeywords.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (rule.viewIds.isNotEmpty()) {
                Text(
                    text = "viewId: ${rule.viewIds.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (rule.texts.isNotEmpty()) {
                Text(
                    text = "text: ${rule.texts.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            rule.relativePoint?.let { pt ->
                Text(
                    text = "相对坐标: (${pt.xRatio}, ${pt.yRatio}) · 延迟 ${rule.delayMs}ms",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
    }
}

@Composable
private fun AddExactRuleDialog(
    onDismiss: () -> Unit,
    onConfirm: (ExactSkipRule) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    var activityKeywordsText by remember { mutableStateOf("") }
    var viewIdText by remember { mutableStateOf("") }
    var textKeywords by remember { mutableStateOf("") }
    var xRatioStr by remember { mutableStateOf("") }
    var yRatioStr by remember { mutableStateOf("") }
    var delayMsStr by remember { mutableStateOf("0") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动新建精准规则") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    label = { Text("规则名称") },
                    placeholder = { Text("例如：某 App 开屏跳过") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it; errorMsg = null },
                    label = { Text("应用包名（必填）") },
                    placeholder = { Text("例如：com.example.app") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = activityKeywordsText,
                    onValueChange = { activityKeywordsText = it; errorMsg = null },
                    label = { Text("限定页面类名（逗号分隔，可选）") },
                    placeholder = { Text("例如：AppBrandUI（留空全应用生效）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = viewIdText,
                    onValueChange = { viewIdText = it; errorMsg = null },
                    label = { Text("viewId（逗号分隔，可选）") },
                    placeholder = { Text("例如：skip_btn, count_down") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = textKeywords,
                    onValueChange = { textKeywords = it; errorMsg = null },
                    label = { Text("匹配文本（逗号分隔，可选）") },
                    placeholder = { Text("例如：跳过, Skip") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = xRatioStr,
                        onValueChange = { xRatioStr = it; errorMsg = null },
                        label = { Text("X 比例(0-1)") },
                        placeholder = { Text("0.88") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = yRatioStr,
                        onValueChange = { yRatioStr = it; errorMsg = null },
                        label = { Text("Y 比例(0-1)") },
                        placeholder = { Text("0.08") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = delayMsStr,
                    onValueChange = { delayMsStr = it; errorMsg = null },
                    label = { Text("延迟点击（ms，0-8000）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                errorMsg?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val pkg = packageName.trim()
                if (pkg.isEmpty()) {
                    errorMsg = "请填写应用包名"
                    return@Button
                }
                val activityKeywords = activityKeywordsText.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                val viewIds = viewIdText.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                val texts = textKeywords.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                val point = if (xRatioStr.isNotBlank() || yRatioStr.isNotBlank()) {
                    val x = xRatioStr.trim().toFloatOrNull()
                    val y = yRatioStr.trim().toFloatOrNull()
                    if (x == null || y == null || x !in 0f..1f || y !in 0f..1f) {
                        errorMsg = "相对坐标 X / Y 必须在 0.0 ~ 1.0 之间"
                        return@Button
                    }
                    RelativePoint(x, y)
                } else {
                    null
                }
                if (viewIds.isEmpty() && texts.isEmpty() && point == null) {
                    errorMsg = "viewId、匹配文本、相对坐标至少填写一项"
                    return@Button
                }
                val delayMs = delayMsStr.trim().toLongOrNull()?.coerceIn(0L, 8000L) ?: 0L
                val ruleName = name.trim().ifEmpty { "$pkg（自定义规则）" }
                val safeId = "custom_${pkg.replace(Regex("""[^a-zA-Z0-9_]"""), "_").take(24)}_${System.currentTimeMillis() % 100000}"
                onConfirm(
                    ExactSkipRule(
                        id = safeId,
                        name = ruleName,
                        packageName = pkg,
                        activityKeywords = activityKeywords,
                        viewIds = viewIds,
                        texts = texts,
                        relativePoint = point,
                        delayMs = delayMs,
                        enabled = true
                    )
                )
            }) {
                Text("保存规则")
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
private fun ClipboardImportDialog(
    initialClipboard: String,
    onDismiss: () -> Unit,
    onImport: (rawJson: String, overwrite: Boolean, onError: (String) -> Unit) -> Unit
) {
    var jsonText by remember(initialClipboard) { mutableStateOf(initialClipboard) }
    var overwrite by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("从剪贴板导入规则 JSON") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it; errorMsg = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 300.dp),
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    placeholder = { Text("粘贴朋友分享的 RulesConfig JSON") },
                    isError = errorMsg != null
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = overwrite, onCheckedChange = { overwrite = it })
                    Text(
                        text = "完全覆盖现有规则（不勾选则智能合并）",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                errorMsg?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(jsonText, overwrite) { err -> errorMsg = err } },
                enabled = jsonText.isNotBlank()
            ) {
                Text(if (overwrite) "覆盖导入" else "合并导入")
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
private fun WhitelistTabContent(
    whitelistPackages: Set<String>,
    installedApps: List<InstalledAppInfo>,
    onRemoveWhitelist: (String) -> Unit,
    onOpenAppPicker: () -> Unit,
    onOpenManualDialog: () -> Unit
) {
    val appNameMap = remember(installedApps) {
        installedApps.associate { it.packageName to it.appName }
    }
    val sortedWhitelist = remember(whitelistPackages) {
        whitelistPackages.sorted()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "白名单中的应用不会开启检测窗口，也不会执行任何跳过点击。系统桌面、SystemUI、输入法及本应用已自动豁免。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onOpenAppPicker) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("选择应用加入")
                        }
                        OutlinedButton(onClick = onOpenManualDialog) {
                            Text("手动输包名")
                        }
                    }
                }
            }
        }

        if (sortedWhitelist.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "暂无自定义白名单应用",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "若某应用发生误触，可在此处或在「日志」页一键加白",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(sortedWhitelist, key = { it }) { pkg ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = appNameMap[pkg] ?: pkg,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = pkg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onRemoveWhitelist(pkg) }) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "移除白名单",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JsonRulesDialog(
    initialJson: String,
    onDismiss: () -> Unit,
    onSave: (String, (String) -> Unit) -> Unit,
    onResetDefault: () -> Unit
) {
    var text by remember(initialJson) { mutableStateOf(initialJson) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("精准规则 JSON") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "支持按 packageName、activityKeywords、viewIds、texts、relativePoint(xRatio/yRatio) 配置规则：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        errorMsg = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp, max = 360.dp),
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    ),
                    isError = errorMsg != null
                )
                errorMsg?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(text) { err -> errorMsg = err } }) {
                Text("校验并保存")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onResetDefault) {
                    Text("恢复默认")
                }
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
            }
        }
    )
}

@Composable
private fun AppPickerDialog(
    apps: List<InstalledAppInfo>,
    isLoading: Boolean,
    whitelistPackages: Set<String>,
    onToggleApp: (InstalledAppInfo, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps
        else apps.filter {
            it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择白名单应用") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("搜索应用名或包名") },
                    leadingIcon = {
                        Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (isLoading) {
                    Text(
                        text = "正在加载已安装应用…",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            val checked = app.packageName in whitelistPackages
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onToggleApp(app, it) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.appName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = app.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成")
            }
        }
    )
}

@Composable
private fun ManualPackageDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var pkg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动添加白名单包名") },
        text = {
            OutlinedTextField(
                value = pkg,
                onValueChange = { pkg = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("应用包名") },
                placeholder = { Text("例如 com.tencent.mm") }
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(pkg) },
                enabled = pkg.isNotBlank()
            ) {
                Text("加入白名单")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
