package com.koori.skipad.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.koori.skipad.data.SkipRepository
import com.koori.skipad.data.model.AppSettings
import com.koori.skipad.data.model.CapturedTargetInfo
import com.koori.skipad.data.model.ExactSkipRule
import com.koori.skipad.data.model.InstalledAppInfo
import com.koori.skipad.data.model.RomVendorGuide
import com.koori.skipad.data.model.RulesConfig
import com.koori.skipad.data.model.SkipLogEntry
import com.koori.skipad.data.model.SkipStats
import com.koori.skipad.service.AdSkipAccessibilityService
import com.koori.skipad.util.SystemGuideHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SystemStatusUiState(
    val isAccessibilityEnabled: Boolean = false,
    val isServiceConnected: Boolean = false,
    val isBatteryOptimizationIgnored: Boolean = false,
    val isAndroid13OrHigher: Boolean = SystemGuideHelper.isAndroid13OrHigher(),
    val romVendorGuide: RomVendorGuide = SystemGuideHelper.detectRomVendorGuide()
)

data class MainUiState(
    val systemStatus: SystemStatusUiState = SystemStatusUiState(),
    val settings: AppSettings = AppSettings(),
    val stats: SkipStats = SkipStats(),
    val logs: List<SkipLogEntry> = emptyList(),
    val rulesConfig: RulesConfig = RulesConfig(),
    val rulesRawJson: String = "",
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false,
    val isInspectorOverlayOpen: Boolean = false,
    val lastCapturedTarget: CapturedTargetInfo? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = SkipRepository.getInstance(appContext)

    private val _systemStatus = MutableStateFlow(readSystemStatus())
    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val _isLoadingApps = MutableStateFlow(false)

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 6)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private val coreDataFlow = combine(
        repository.settingsFlow,
        repository.statsFlow,
        repository.logsFlow,
        repository.rulesConfigFlow,
        repository.rulesJsonFlow
    ) { settings, stats, logs, rulesConfig, rulesJson ->
        CoreDataBundle(settings, stats, logs, rulesConfig, rulesJson)
    }

    private val serviceOverlayFlow = combine(
        AdSkipAccessibilityService.isRunning,
        AdSkipAccessibilityService.isInspectorOverlayOpen,
        AdSkipAccessibilityService.lastCapturedTarget
    ) { running, overlayOpen, lastCaptured ->
        ServiceOverlayBundle(running, overlayOpen, lastCaptured)
    }

    val uiState: StateFlow<MainUiState> = combine(
        _systemStatus,
        serviceOverlayFlow,
        coreDataFlow,
        _installedApps,
        _isLoadingApps
    ) { sys, svc, core, apps, loadingApps ->
        MainUiState(
            systemStatus = sys.copy(
                isServiceConnected = svc.isRunning,
                isAccessibilityEnabled = sys.isAccessibilityEnabled || svc.isRunning
            ),
            settings = core.settings,
            stats = core.stats,
            logs = core.logs,
            rulesConfig = core.rulesConfig,
            rulesRawJson = core.rulesJson,
            installedApps = apps,
            isLoadingApps = loadingApps,
            isInspectorOverlayOpen = svc.isInspectorOverlayOpen,
            lastCapturedTarget = svc.lastCapturedTarget
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState(systemStatus = _systemStatus.value)
    )

    init {
        refreshInstalledApps()
    }

    fun emitMessage(message: String) {
        _snackbarMessages.tryEmit(message)
    }

    fun refreshSystemStatus() {
        _systemStatus.value = readSystemStatus()
    }

    fun refreshInstalledApps() {
        if (_isLoadingApps.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isLoadingApps.value = true
            _installedApps.value = SystemGuideHelper.loadLaunchableApps(appContext)
            _isLoadingApps.value = false
        }
    }

    fun toggleInspectorOverlay() {
        if (!AdSkipAccessibilityService.isRunning.value) {
            _snackbarMessages.tryEmit("请先在系统设置中开启「喵跳跳」无障碍服务，再启动悬浮抓点器")
            return
        }
        val ok = AdSkipAccessibilityService.toggleInspectorOverlay()
        if (!ok) {
            _snackbarMessages.tryEmit("无障碍服务尚未就绪，请稍候重试")
        }
    }

    fun setServiceEnabledByUser(enabled: Boolean) {
        viewModelScope.launch {
            repository.setServiceEnabledByUser(enabled)
            _snackbarMessages.tryEmit(if (enabled) "已恢复自动跳过检测" else "已暂停自动跳过检测")
        }
    }

    fun setGenericKeywordEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setGenericKeywordEnabled(enabled)
        }
    }

    fun setDetectionWindowMs(windowMs: Long) {
        viewModelScope.launch {
            repository.setDetectionWindowMs(windowMs)
        }
    }

    fun setHotResumeDetectionEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setHotResumeDetectionEnabled(enabled)
        }
    }

    fun setWechatMiniProgramSkipEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setWechatMiniProgramSkipEnabled(enabled)
        }
    }

    fun setShowToastOnSkip(enabled: Boolean) {
        viewModelScope.launch {
            repository.setShowToastOnSkip(enabled)
        }
    }

    fun setElderModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setElderModeEnabled(enabled)
            _snackbarMessages.tryEmit(if (enabled) "已切换为长辈大字引导模式" else "已切回标准模式")
        }
    }

    fun toggleRuleEnabled(ruleId: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.toggleRuleEnabled(ruleId, enabled)
        }
    }

    fun upsertExactRule(rule: ExactSkipRule) {
        viewModelScope.launch {
            repository.upsertExactRule(rule)
            _snackbarMessages.tryEmit("已保存精准规则：${rule.name}")
        }
    }

    fun deleteRule(ruleId: String, ruleName: String) {
        viewModelScope.launch {
            repository.deleteRule(ruleId)
            _snackbarMessages.tryEmit("已删除规则：$ruleName")
        }
    }

    fun saveCustomRulesJson(rawJson: String, onResult: (Result<RulesConfig>) -> Unit) {
        viewModelScope.launch {
            val result = repository.saveCustomRulesJson(rawJson)
            if (result.isSuccess) {
                _snackbarMessages.tryEmit("JSON 规则已校验并保存")
            }
            onResult(result)
        }
    }

    fun importRulesJson(
        rawJson: String,
        overwrite: Boolean,
        onResult: (Result<Int>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.importRulesJson(rawJson, overwrite)
            if (result.isSuccess) {
                val count = result.getOrDefault(0)
                val action = if (overwrite) "覆盖导入" else "合并导入"
                _snackbarMessages.tryEmit("已${action} $count 条精准规则")
            } else {
                _snackbarMessages.tryEmit(
                    "导入失败：${result.exceptionOrNull()?.message ?: "JSON 格式有误"}"
                )
            }
            onResult(result)
        }
    }

    fun resetRulesToDefault() {
        viewModelScope.launch {
            repository.resetRulesToDefault()
            _snackbarMessages.tryEmit("已恢复内置示例 JSON 规则")
        }
    }

    fun addToWhitelist(packageName: String, displayName: String? = null) {
        val cleaned = packageName.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            repository.addToWhitelist(cleaned)
            val label = displayName?.takeIf { it.isNotBlank() } ?: cleaned
            _snackbarMessages.tryEmit("已将「$label」加入白名单")
        }
    }

    fun removeFromWhitelist(packageName: String) {
        viewModelScope.launch {
            repository.removeFromWhitelist(packageName)
            _snackbarMessages.tryEmit("已从白名单移除：$packageName")
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogs()
            _snackbarMessages.tryEmit("已清空跳过日志")
        }
    }

    private fun readSystemStatus(): SystemStatusUiState {
        return SystemStatusUiState(
            isAccessibilityEnabled = SystemGuideHelper.isAccessibilityServiceEnabled(appContext),
            isServiceConnected = AdSkipAccessibilityService.isRunning.value,
            isBatteryOptimizationIgnored = SystemGuideHelper.isIgnoringBatteryOptimizations(appContext),
            isAndroid13OrHigher = SystemGuideHelper.isAndroid13OrHigher(),
            romVendorGuide = SystemGuideHelper.detectRomVendorGuide()
        )
    }

    private data class CoreDataBundle(
        val settings: AppSettings,
        val stats: SkipStats,
        val logs: List<SkipLogEntry>,
        val rulesConfig: RulesConfig,
        val rulesJson: String
    )

    private data class ServiceOverlayBundle(
        val isRunning: Boolean,
        val isInspectorOverlayOpen: Boolean,
        val lastCapturedTarget: CapturedTargetInfo?
    )
}
