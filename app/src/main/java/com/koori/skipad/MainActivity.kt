package com.koori.skipad

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.koori.skipad.service.WindowSessionGuard
import com.koori.skipad.ui.MainViewModel
import com.koori.skipad.ui.screens.HomeScreen
import com.koori.skipad.ui.screens.LogsScreen
import com.koori.skipad.ui.screens.RulesWhitelistScreen
import com.koori.skipad.ui.theme.SkipAdTheme
import com.koori.skipad.util.SystemGuideHelper

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SkipAdTheme {
                SkipAdAppRoot()
            }
        }
    }
}

private enum class MainTab(
    val label: String,
    val title: String,
    val icon: ImageVector
) {
    HOME("首页", "喵跳跳 · 开屏跳过", Icons.Rounded.Shield),
    RULES("规则与白名单", "规则与白名单", Icons.Rounded.Tune),
    LOGS("日志", "跳过日志", Icons.Rounded.History)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SkipAdAppRoot(
    viewModel: MainViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val currentTab = MainTab.entries[selectedTabIndex]

    val exportRulesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                writer.write(uiState.rulesRawJson)
            } != null
        }.getOrDefault(false)
        viewModel.emitMessage(if (ok) "已导出规则 JSON 文件" else "导出规则文件失败")
    }

    val importRulesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val content = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (content.isNullOrBlank()) {
            viewModel.emitMessage("读取规则文件失败或文件为空")
        } else {
            viewModel.importRulesJson(content, overwrite = false)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshSystemStatus()
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(currentTab.title) },
                actions = {
                    if (currentTab == MainTab.HOME) {
                        IconButton(
                            onClick = {
                                viewModel.setElderModeEnabled(!uiState.settings.elderModeEnabled)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccessibilityNew,
                                contentDescription = "切换长辈大字模式",
                                tint = if (uiState.settings.elderModeEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar {
                MainTab.entries.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        icon = { Icon(imageVector = tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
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
            when (currentTab) {
                MainTab.HOME -> HomeScreen(
                    state = uiState,
                    onOpenAccessibilitySettings = {
                        SystemGuideHelper.openAccessibilitySettings(context)
                    },
                    onOpenAppDetailsSettings = {
                        SystemGuideHelper.openAppDetailsSettings(context)
                    },
                    onRequestIgnoreBatteryOptimizations = {
                        SystemGuideHelper.requestIgnoreBatteryOptimizations(context)
                    },
                    onToggleServiceByUser = viewModel::setServiceEnabledByUser,
                    onToggleInspectorOverlay = viewModel::toggleInspectorOverlay,
                    onDetectionWindowChange = viewModel::setDetectionWindowMs,
                    onToggleHotResume = viewModel::setHotResumeDetectionEnabled,
                    onToggleWechatMiniProgram = viewModel::setWechatMiniProgramSkipEnabled,
                    onRemoveWechatFromWhitelist = {
                        viewModel.removeFromWhitelist(WindowSessionGuard.WECHAT_PACKAGE_NAME)
                    },
                    onToggleShowToast = viewModel::setShowToastOnSkip,
                    onToggleElderMode = viewModel::setElderModeEnabled
                )

                MainTab.RULES -> RulesWhitelistScreen(
                    state = uiState,
                    onToggleGenericKeyword = viewModel::setGenericKeywordEnabled,
                    onToggleRuleEnabled = viewModel::toggleRuleEnabled,
                    onUpsertExactRule = viewModel::upsertExactRule,
                    onDeleteRule = viewModel::deleteRule,
                    onSaveCustomRulesJson = viewModel::saveCustomRulesJson,
                    onImportRulesJson = { raw, overwrite, onResult ->
                        viewModel.importRulesJson(raw, overwrite, onResult)
                    },
                    onCopyRulesJson = {
                        val copied = SystemGuideHelper.copyToClipboard(
                            context,
                            "NekoSkip Rules JSON",
                            uiState.rulesRawJson
                        )
                        viewModel.emitMessage(if (copied) "已复制全部规则 JSON 到剪贴板" else "复制失败")
                    },
                    onReadClipboardText = {
                        SystemGuideHelper.readFromClipboard(context)
                    },
                    onExportRulesFile = {
                        exportRulesLauncher.launch("nekoskip-rules.json")
                    },
                    onImportRulesFile = {
                        importRulesLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                    onToggleInspectorOverlay = viewModel::toggleInspectorOverlay,
                    onResetRulesToDefault = viewModel::resetRulesToDefault,
                    onAddWhitelist = viewModel::addToWhitelist,
                    onRemoveWhitelist = viewModel::removeFromWhitelist,
                    onRefreshInstalledApps = viewModel::refreshInstalledApps
                )

                MainTab.LOGS -> LogsScreen(
                    state = uiState,
                    onAddPackageToWhitelist = viewModel::addToWhitelist,
                    onCopyPackageName = { pkg ->
                        val copied = SystemGuideHelper.copyToClipboard(context, "Package Name", pkg)
                        viewModel.emitMessage(if (copied) "已复制包名：$pkg" else "复制失败")
                    },
                    onClearLogs = viewModel::clearLogs
                )
            }
        }
    }
}
