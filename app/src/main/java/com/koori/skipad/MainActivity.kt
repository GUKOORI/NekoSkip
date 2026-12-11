package com.koori.skipad

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
                title = { Text(currentTab.title) }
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
                    onToggleServiceByUser = viewModel::setServiceEnabledByUser
                )

                MainTab.RULES -> RulesWhitelistScreen(
                    state = uiState,
                    onToggleGenericKeyword = viewModel::setGenericKeywordEnabled,
                    onToggleRuleEnabled = viewModel::toggleRuleEnabled,
                    onSaveCustomRulesJson = viewModel::saveCustomRulesJson,
                    onResetRulesToDefault = viewModel::resetRulesToDefault,
                    onAddWhitelist = viewModel::addToWhitelist,
                    onRemoveWhitelist = viewModel::removeFromWhitelist,
                    onRefreshInstalledApps = viewModel::refreshInstalledApps
                )

                MainTab.LOGS -> LogsScreen(
                    state = uiState,
                    onAddPackageToWhitelist = viewModel::addToWhitelist,
                    onClearLogs = viewModel::clearLogs
                )
            }
        }
    }
}
