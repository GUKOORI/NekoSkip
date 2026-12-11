package com.koori.skipad.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import com.koori.skipad.data.SkipRepository
import com.koori.skipad.data.model.AppSettings
import com.koori.skipad.data.model.ExactSkipRule
import com.koori.skipad.data.model.SkipActionChannel
import com.koori.skipad.data.model.SkipLogEntry
import com.koori.skipad.engine.AdRuleMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class AdSkipAccessibilityService : AccessibilityService() {

    private lateinit var repository: SkipRepository
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessionGuard = WindowSessionGuard(clock = { SystemClock.uptimeMillis() })

    @Volatile
    private var cachedSettings: AppSettings = AppSettings()

    @Volatile
    private var cachedRules: List<ExactSkipRule> = emptyList()

    @Volatile
    private var launcherPackages: Set<String> = emptySet()

    @Volatile
    private var imePackages: Set<String> = emptySet()

    private val appNameCache = ConcurrentHashMap<String, String>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        repository = SkipRepository.getInstance(applicationContext)
        _isRunning.value = true
        sessionGuard.reset()
        refreshSystemExemptPackages()

        serviceScope.launch {
            repository.settingsFlow.collect { settings ->
                cachedSettings = settings
                if (!settings.serviceEnabledByUser) {
                    sessionGuard.reset()
                }
            }
        }
        serviceScope.launch {
            repository.rulesConfigFlow.collect { config ->
                cachedRules = config.rules
            }
        }
        Log.i(TAG, "AdSkipAccessibilityService connected. Launchers=$launcherPackages")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val settings = cachedSettings
        if (!settings.serviceEnabledByUser) return

        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return
        }

        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() }
            ?: rootInActiveWindow?.packageName?.toString()?.takeIf { it.isNotBlank() }
            ?: return
        val exempt = isPackageExempt(pkg, settings)

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            sessionGuard.onWindowStateChanged(
                packageName = pkg,
                isExempt = exempt,
                windowDurationMs = settings.detectionWindowMs
            )
            if (exempt) return
        } else {
            if (exempt) return
            sessionGuard.ensureSessionOnContentChanged(
                packageName = pkg,
                isExempt = false,
                windowDurationMs = settings.detectionWindowMs
            )
        }

        val permit = sessionGuard.acquireScanPermit(
            packageName = pkg,
            isExempt = exempt,
            ignoreThrottle = (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        ) ?: return

        val candidateRoots = collectCandidateRoots(settings)
        if (candidateRoots.isEmpty()) return

        val metrics = resources.displayMetrics
        val screenWidth = metrics.widthPixels
        val screenHeight = metrics.heightPixels

        var matchResult: AdRuleMatcher.MatchResult? = null
        var matchedPkg = pkg
        for ((rootPkg, rootNode) in candidateRoots) {
            val effectivePkg = rootPkg.ifBlank { pkg }
            val result = AdRuleMatcher.findMatch(
                rootNode = rootNode,
                packageName = effectivePkg,
                exactRules = cachedRules,
                genericKeywordEnabled = settings.genericKeywordEnabled,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                sessionElapsedMs = permit.elapsedMs
            )
            if (result != null) {
                matchResult = result
                matchedPkg = effectivePkg
                break
            }
        }
        if (matchResult == null) return

        if (!sessionGuard.tryBeginTrigger(permit.sessionId)) {
            return
        }

        executeSkipAction(
            matchResult = matchResult,
            packageName = matchedPkg,
            sessionId = permit.sessionId,
            forceGestureOnly = permit.forceGestureOnly || matchResult.preferGesture,
            screenWidth = screenWidth,
            screenHeight = screenHeight
        )
    }

    override fun onInterrupt() {
        sessionGuard.reset()
        Log.w(TAG, "AdSkipAccessibilityService interrupted")
    }

    override fun onDestroy() {
        _isRunning.value = false
        sessionGuard.reset()
        serviceScope.cancel()
        super.onDestroy()
    }

    /**
     * 收集当前屏幕可见的应用窗口根节点：
     * 1. 优先扫描 rootInActiveWindow；
     * 2. 补充扫描其他 TYPE_APPLICATION 窗口（覆盖第三方广告 SDK 的 Dialog / PopupWindow / 浮层开屏）。
     */
    private fun collectCandidateRoots(settings: AppSettings): List<Pair<String, AccessibilityNodeInfo>> {
        val result = ArrayList<Pair<String, AccessibilityNodeInfo>>(3)
        val seenWindowIds = HashSet<Int>()

        rootInActiveWindow?.let { activeRoot ->
            val activePkg = activeRoot.packageName?.toString().orEmpty()
            if (activePkg.isBlank() || !isPackageExempt(activePkg, settings)) {
                seenWindowIds.add(activeRoot.windowId)
                result.add(activePkg to activeRoot)
            }
        }

        val allWindows = runCatching { windows }.getOrNull().orEmpty()
        for (window in allWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            if (window.id in seenWindowIds) continue
            val root = runCatching { window.root }.getOrNull() ?: continue
            val rootPkg = root.packageName?.toString().orEmpty()
            if (rootPkg.isNotBlank() && isPackageExempt(rootPkg, settings)) continue
            seenWindowIds.add(window.id)
            result.add(rootPkg to root)
        }
        return result
    }

    private fun executeSkipAction(
        matchResult: AdRuleMatcher.MatchResult,
        packageName: String,
        sessionId: Long,
        forceGestureOnly: Boolean,
        screenWidth: Int,
        screenHeight: Int
    ) {
        when (matchResult) {
            is AdRuleMatcher.MatchResult.NodeTarget -> {
                if (!forceGestureOnly) {
                    // 通道 1: 节点 / 父节点 ACTION_CLICK
                    val clickChannel = tryNodeOrParentClick(
                        node = matchResult.node,
                        screenWidth = screenWidth,
                        screenHeight = screenHeight
                    )
                    if (clickChannel != null) {
                        sessionGuard.markNodeClickDispatched(sessionId)
                        recordSkipLog(packageName, matchResult, clickChannel)
                        return
                    }
                }

                // 通道 2: dispatchGesture 坐标手势点击（ACTION_CLICK 不可用 / 广告 SDK 优先手势 / 二次补刀）
                val targetX = matchResult.bounds.exactCenterX()
                val targetY = matchResult.bounds.exactCenterY()
                dispatchTapGesture(
                    x = targetX,
                    y = targetY,
                    screenWidth = screenWidth,
                    screenHeight = screenHeight,
                    onSuccess = {
                        sessionGuard.markGestureClickCompleted(sessionId)
                        recordSkipLog(packageName, matchResult, SkipActionChannel.GESTURE_CLICK)
                    },
                    onFailure = {
                        sessionGuard.releaseTriggerOnFailure(sessionId)
                    }
                )
            }

            is AdRuleMatcher.MatchResult.CoordinateTarget -> {
                dispatchTapGesture(
                    x = matchResult.x,
                    y = matchResult.y,
                    screenWidth = screenWidth,
                    screenHeight = screenHeight,
                    onSuccess = {
                        sessionGuard.markGestureClickCompleted(sessionId)
                        recordSkipLog(packageName, matchResult, SkipActionChannel.GESTURE_CLICK)
                    },
                    onFailure = {
                        sessionGuard.releaseTriggerOnFailure(sessionId)
                    }
                )
            }
        }
    }

    private fun tryNodeOrParentClick(
        node: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int
    ): SkipActionChannel? {
        // 1. 尝试节点自身点击
        if (node.isClickable && runCatching {
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }.getOrDefault(false)
        ) {
            return SkipActionChannel.NODE_ACTION_CLICK
        }

        // 2. 向上回溯最多 3 层父节点，同时限制父容器尺寸防止回溯到全屏广告布局
        var currentParent = node.parent
        var depth = 0
        while (currentParent != null && depth < MAX_PARENT_CLIMB_DEPTH) {
            val parentRect = Rect()
            currentParent.getBoundsInScreen(parentRect)
            val safeContainerSize = parentRect.width() in 1..(screenWidth / 2) &&
                parentRect.height() in 1..(screenHeight / 3)

            if (safeContainerSize && currentParent.isClickable) {
                val clicked = runCatching {
                    currentParent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }.getOrDefault(false)
                if (clicked) {
                    return SkipActionChannel.PARENT_ACTION_CLICK
                }
            }
            currentParent = currentParent.parent
            depth++
        }
        return null
    }

    private fun dispatchTapGesture(
        x: Float,
        y: Float,
        screenWidth: Int,
        screenHeight: Int,
        onSuccess: () -> Unit,
        onFailure: () -> Unit
    ) {
        val safeX = x.coerceIn(1f, (screenWidth - 1).coerceAtLeast(1).toFloat())
        val safeY = y.coerceIn(1f, (screenHeight - 1).coerceAtLeast(1).toFloat())

        val tapPath = Path().apply {
            moveTo(safeX, safeY)
        }
        val stroke = GestureDescription.StrokeDescription(tapPath, 0L, GESTURE_TAP_DURATION_MS)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()

        val dispatched = runCatching {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        onSuccess()
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        onFailure()
                    }
                },
                null
            )
        }.getOrDefault(false)

        if (!dispatched) {
            onFailure()
        }
    }

    private fun recordSkipLog(
        packageName: String,
        matchResult: AdRuleMatcher.MatchResult,
        channel: SkipActionChannel
    ) {
        val appName = resolveAppName(packageName)
        val entry = SkipLogEntry(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            packageName = packageName,
            appName = appName,
            matchedText = matchResult.matchedText,
            matchType = matchResult.matchType,
            ruleName = matchResult.ruleName,
            actionChannel = channel
        )
        serviceScope.launch(Dispatchers.IO) {
            repository.recordSkip(entry)
        }
    }

    private fun isPackageExempt(packageName: String, settings: AppSettings): Boolean {
        if (packageName == applicationContext.packageName) return true
        if (packageName in BUILTIN_SYSTEM_EXEMPT_PACKAGES) return true
        if (packageName in launcherPackages) return true
        if (packageName in imePackages) return true
        if (packageName in settings.whitelistPackages) return true
        return false
    }

    private fun refreshSystemExemptPackages() {
        val pm = packageManager
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
        }
        val resolvedLaunchers = buildSet {
            runCatching {
                pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                    .mapNotNull { it.activityInfo?.packageName }
                    .forEach(::add)
            }
            runCatching {
                pm.queryIntentActivities(homeIntent, 0)
                    .mapNotNull { it.activityInfo?.packageName }
                    .forEach(::add)
            }
        }
        launcherPackages = resolvedLaunchers

        val resolvedImes = runCatching {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet().orEmpty()
        }.getOrDefault(emptySet())
        imePackages = resolvedImes
    }

    private fun resolveAppName(packageName: String): String {
        return appNameCache.getOrPut(packageName) {
            runCatching {
                val appInfo = packageManager.getApplicationInfo(packageName, 0)
                packageManager.getApplicationLabel(appInfo).toString()
            }.getOrDefault(packageName)
        }
    }

    companion object {
        private const val TAG = "AdSkipService"
        private const val MAX_PARENT_CLIMB_DEPTH = 3
        private const val GESTURE_TAP_DURATION_MS = 50L

        private val BUILTIN_SYSTEM_EXEMPT_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller"
        )

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
