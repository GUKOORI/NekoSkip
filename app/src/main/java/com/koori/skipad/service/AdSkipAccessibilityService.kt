package com.koori.skipad.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.koori.skipad.data.SkipRepository
import com.koori.skipad.data.model.AppSettings
import com.koori.skipad.data.model.CapturedTargetInfo
import com.koori.skipad.data.model.ExactSkipRule
import com.koori.skipad.data.model.SkipActionChannel
import com.koori.skipad.data.model.SkipLogEntry
import com.koori.skipad.engine.AdRuleMatcher
import com.koori.skipad.engine.RuleInspectorEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class AdSkipAccessibilityService : AccessibilityService() {

    private lateinit var repository: SkipRepository
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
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
    private val activityClassCache = ConcurrentHashMap<String, Boolean>()
    private var isScreenReceiverRegistered = false
    private var overlayInspector: OverlayInspectorController? = null

    @Volatile
    private var currentForegroundPackage: String? = null

    @Volatile
    private var currentForegroundActivityClass: String? = null

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (cachedSettings.hotResumeDetectionEnabled &&
                (action == Intent.ACTION_SCREEN_OFF || action == Intent.ACTION_USER_PRESENT)
            ) {
                sessionGuard.reset()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        repository = SkipRepository.getInstance(applicationContext)
        activeServiceRef = WeakReference(this)
        _isRunning.value = true
        _isInspectorOverlayOpen.value = false
        sessionGuard.reset()
        refreshSystemExemptPackages()
        registerScreenStateReceiver()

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

        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return
        }

        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() }
            ?: rootInActiveWindow?.packageName?.toString()?.takeIf { it.isNotBlank() }
            ?: return
        val eventClassName = event.className?.toString()
        val isActivityWindow = if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            updateTrackedForegroundActivity(pkg, eventClassName)
        } else {
            false
        }

        // 悬浮抓点器开启期间自动挂起跳过，方便用户从容拖动准星对准按钮（但持续追踪前景 Activity 供抓点作用域绑定）
        if (_isInspectorOverlayOpen.value) return

        val settings = cachedSettings
        if (!settings.serviceEnabledByUser) return

        val exempt = isPackageExempt(pkg, settings)

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            sessionGuard.onWindowStateChanged(
                packageName = pkg,
                isExempt = exempt,
                windowDurationMs = settings.detectionWindowMs,
                windowClassName = eventClassName,
                windowId = event.windowId.takeIf { it >= 0 },
                isActivityWindow = isActivityWindow,
                allowHotResume = settings.hotResumeDetectionEnabled,
                allowWechatMiniProgram = settings.wechatMiniProgramSkipEnabled
            )
            if (exempt) return
        } else {
            if (exempt) {
                val activeRootPkg = rootInActiveWindow?.packageName?.toString()
                if (activeRootPkg == pkg) {
                    sessionGuard.onExemptForegroundConfirmed()
                }
                return
            }
            sessionGuard.ensureSessionOnContentChanged(
                packageName = pkg,
                isExempt = false,
                windowDurationMs = settings.detectionWindowMs,
                allowHotResume = settings.hotResumeDetectionEnabled
            )
        }

        val permit = sessionGuard.acquireScanPermit(
            packageName = pkg,
            isExempt = exempt,
            ignoreThrottle = (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        ) ?: return

        val candidateRoots = collectCandidateRoots(settings)
        if (candidateRoots.isEmpty()) return

        val (screenWidth, screenHeight) = resolveRealScreenSize(candidateRoots)
        val activeWindowClass = if (currentForegroundPackage == pkg) {
            currentForegroundActivityClass
        } else {
            null
        }
        val isWechatMiniProgram = permit.isWechatMiniProgram
        val allowGenericScan = if (pkg == WindowSessionGuard.WECHAT_PACKAGE_NAME &&
            settings.wechatMiniProgramSkipEnabled
        ) {
            // 微信聊天主界面无开屏广告，仅在小程序容器（AppBrandUI*）内启用通用匹配，杜绝聊天页误触
            isWechatMiniProgram
        } else {
            true
        }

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
                sessionElapsedMs = permit.elapsedMs,
                currentWindowClass = if (effectivePkg == currentForegroundPackage) activeWindowClass else null,
                allowGenericScan = if (effectivePkg == WindowSessionGuard.WECHAT_PACKAGE_NAME &&
                    settings.wechatMiniProgramSkipEnabled
                ) {
                    isWechatMiniProgram
                } else {
                    allowGenericScan
                },
                isMiniProgramContext = isWechatMiniProgram && effectivePkg == WindowSessionGuard.WECHAT_PACKAGE_NAME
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

        val effectiveMiniProgram = isWechatMiniProgram && matchedPkg == WindowSessionGuard.WECHAT_PACKAGE_NAME
        executeSkipAction(
            matchResult = matchResult,
            packageName = matchedPkg,
            sessionId = permit.sessionId,
            forceGestureOnly = permit.forceGestureOnly || matchResult.preferGesture || effectiveMiniProgram,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            isWechatMiniProgram = effectiveMiniProgram
        )
    }

    override fun onInterrupt() {
        sessionGuard.reset()
        Log.w(TAG, "AdSkipAccessibilityService interrupted")
    }

    override fun onDestroy() {
        mainHandler.post {
            overlayInspector?.hide(notifyClosed = false)
            overlayInspector = null
        }
        _isInspectorOverlayOpen.value = false
        _isRunning.value = false
        if (activeServiceRef?.get() === this) {
            activeServiceRef = null
        }
        sessionGuard.reset()
        unregisterScreenStateReceiver()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun toggleInspectorOverlayOnMain() {
        mainHandler.post {
            val current = overlayInspector
            if (current != null && current.isShowing) {
                current.hide(notifyClosed = true)
                return@post
            }
            val (screenW, screenH) = resolveRealScreenSize(emptyList())
            val controller = OverlayInspectorController(
                context = this,
                onCaptureRequested = { x, y, forceCoordOnly ->
                    handleOverlayCapture(x, y, forceCoordOnly)
                },
                onClosed = {
                    overlayInspector = null
                    _isInspectorOverlayOpen.value = false
                    sessionGuard.reset()
                }
            )
            val shown = controller.show(screenW, screenH)
            if (shown) {
                overlayInspector = controller
                _isInspectorOverlayOpen.value = true
                showToast("悬浮抓点器已开启：拖动红圈到跳过按钮上点击抓点")
            } else {
                _isInspectorOverlayOpen.value = false
                showToast("悬浮抓点器启动失败，请确认无障碍服务已正常运行")
            }
        }
    }

    private fun closeInspectorOverlayOnMain() {
        mainHandler.post {
            overlayInspector?.hide(notifyClosed = true)
        }
    }

    private fun handleOverlayCapture(
        screenX: Int,
        screenY: Int,
        forceCoordinateOnly: Boolean
    ) {
        val candidateRoots = collectInspectableRoots()
        if (candidateRoots.isEmpty()) {
            overlayInspector?.updateStatusHint("⚠️ 请先切到目标 App 的广告页再点抓点")
            showToast("请先切到目标 App 页面后再抓点")
            return
        }

        val (screenW, screenH) = resolveRealScreenSize(candidateRoots)
        val snapshot = RuleInspectorEngine.findBestNodeAtPoint(candidateRoots, screenX, screenY)
        val targetPkg = snapshot?.packageName?.takeIf { it.isNotBlank() }
            ?: candidateRoots.first().first.takeIf { it.isNotBlank() }

        if (targetPkg.isNullOrBlank()) {
            overlayInspector?.updateStatusHint("⚠️ 未识别到前景应用包名，请重试")
            showToast("未识别到前景应用包名")
            return
        }

        val isMiniProgramCapture = targetPkg == WindowSessionGuard.WECHAT_PACKAGE_NAME &&
            currentForegroundPackage == WindowSessionGuard.WECHAT_PACKAGE_NAME &&
            WindowSessionGuard.isWechatMiniProgramClass(currentForegroundActivityClass)
        val activityScope = if (isMiniProgramCapture) {
            resolveMiniProgramScopeKeyword(currentForegroundActivityClass)
        } else {
            null
        }
        val appName = if (isMiniProgramCapture) {
            WECHAT_MINI_PROGRAM_DISPLAY_NAME
        } else {
            resolveAppName(targetPkg)
        }
        val now = System.currentTimeMillis()
        val rule = RuleInspectorEngine.buildCapturedRule(
            packageName = targetPkg,
            appName = appName,
            viewId = snapshot?.viewId,
            text = snapshot?.text,
            x = screenX.toFloat(),
            y = screenY.toFloat(),
            screenWidth = screenW,
            screenHeight = screenH,
            forceCoordinateOnly = forceCoordinateOnly,
            activityKeywords = listOfNotNull(activityScope),
            timestampMs = now
        )

        val xRatio = RuleInspectorEngine.roundToThreeDecimals(
            (screenX.toFloat() / screenW.coerceAtLeast(1)).coerceIn(0.005f, 0.995f)
        )
        val yRatio = RuleInspectorEngine.roundToThreeDecimals(
            (screenY.toFloat() / screenH.coerceAtLeast(1)).coerceIn(0.005f, 0.995f)
        )

        serviceScope.launch(Dispatchers.IO) {
            repository.upsertExactRule(rule)
        }

        _lastCapturedTarget.value = CapturedTargetInfo(
            packageName = targetPkg,
            appName = appName,
            activityScope = activityScope,
            viewId = rule.viewIds.firstOrNull(),
            text = rule.texts.firstOrNull(),
            xRatio = xRatio,
            yRatio = yRatio,
            ruleId = rule.id,
            capturedAtMs = now
        )

        val summary = when {
            rule.viewIds.isNotEmpty() -> "viewId: ${rule.viewIds.first().substringAfter(":id/")}"
            rule.texts.isNotEmpty() -> "文本: ${rule.texts.first()}"
            else -> "坐标(${String.format(Locale.US, "%.3f", xRatio)}, ${String.format(Locale.US, "%.3f", yRatio)})"
        }
        overlayInspector?.updateStatusHint("✅ 已保存 $appName · $summary")
        showToast("已保存精准规则：$appName（$summary）")
    }

    /**
     * 抓点器专用窗口收集：排除自身应用、系统桌面、输入法与 SystemUI，避免误抓自己或系统栏。
     */
    private fun collectInspectableRoots(): List<Pair<String, AccessibilityNodeInfo>> {
        val result = ArrayList<Pair<String, AccessibilityNodeInfo>>(3)
        val seenWindowIds = HashSet<Int>()

        fun isSystemOrSelf(pkg: String): Boolean {
            if (pkg.isBlank()) return true
            if (pkg == applicationContext.packageName) return true
            if (pkg in BUILTIN_SYSTEM_EXEMPT_PACKAGES) return true
            if (pkg in launcherPackages) return true
            if (pkg in imePackages) return true
            return false
        }

        rootInActiveWindow?.let { activeRoot ->
            val pkg = activeRoot.packageName?.toString().orEmpty()
            if (!isSystemOrSelf(pkg)) {
                seenWindowIds.add(activeRoot.windowId)
                result.add(pkg to activeRoot)
            }
        }

        val allWindows = runCatching { windows }.getOrNull().orEmpty()
        for (window in allWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            if (window.id in seenWindowIds) continue
            val root = runCatching { window.root }.getOrNull() ?: continue
            val pkg = root.packageName?.toString().orEmpty()
            if (isSystemOrSelf(pkg)) continue
            seenWindowIds.add(window.id)
            result.add(pkg to root)
        }
        return result
    }

    /**
     * 获取包含状态栏与底部导航栏的真实物理屏幕分辨率：
     * - API 30+: WindowManager.maximumWindowMetrics.bounds（准确覆盖红米/小米 1.5K 2712px、2K 3200px 等高分屏）
     * - API 26-29: Display.getRealSize(Point)
     * - 同时与当前窗口根节点 bounds 取最大值兜底，避免部分 ROM 动态分辨率切换下裁掉右下角跳过按钮。
     */
    private fun resolveRealScreenSize(
        candidateRoots: List<Pair<String, AccessibilityNodeInfo>>
    ): Pair<Int, Int> {
        var width = 0
        var height = 0

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val wm = getSystemService(WindowManager::class.java)
                val bounds = wm?.maximumWindowMetrics?.bounds
                if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                    width = bounds.width()
                    height = bounds.height()
                }
            }
        } else {
            runCatching {
                val dm = getSystemService(DisplayManager::class.java)
                val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
                if (display != null) {
                    val point = Point()
                    @Suppress("DEPRECATION")
                    display.getRealSize(point)
                    if (point.x > 0 && point.y > 0) {
                        width = point.x
                        height = point.y
                    }
                }
            }
        }

        if (width <= 0 || height <= 0) {
            val metrics = resources.displayMetrics
            width = metrics.widthPixels
            height = metrics.heightPixels
        }

        val rootRect = Rect()
        for ((_, rootNode) in candidateRoots) {
            rootNode.getBoundsInScreen(rootRect)
            if (rootRect.right > width) width = rootRect.right
            if (rootRect.bottom > height) height = rootRect.bottom
        }

        return width to height
    }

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
        screenHeight: Int,
        isWechatMiniProgram: Boolean = false
    ) {
        when (matchResult) {
            is AdRuleMatcher.MatchResult.NodeTarget -> {
                if (!forceGestureOnly) {
                    val clickChannel = tryNodeOrParentClick(
                        node = matchResult.node,
                        screenWidth = screenWidth,
                        screenHeight = screenHeight
                    )
                    if (clickChannel != null) {
                        sessionGuard.markNodeClickDispatched(sessionId)
                        recordSkipLog(packageName, matchResult, clickChannel, isWechatMiniProgram)
                        return
                    }
                }

                val targetX = matchResult.bounds.exactCenterX()
                val targetY = matchResult.bounds.exactCenterY()
                dispatchTapGesture(
                    x = targetX,
                    y = targetY,
                    screenWidth = screenWidth,
                    screenHeight = screenHeight,
                    onSuccess = {
                        sessionGuard.markGestureClickCompleted(sessionId)
                        recordSkipLog(packageName, matchResult, SkipActionChannel.GESTURE_CLICK, isWechatMiniProgram)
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
                        recordSkipLog(packageName, matchResult, SkipActionChannel.GESTURE_CLICK, isWechatMiniProgram)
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
        if (node.isClickable && runCatching {
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }.getOrDefault(false)
        ) {
            return SkipActionChannel.NODE_ACTION_CLICK
        }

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
        channel: SkipActionChannel,
        isWechatMiniProgram: Boolean = false
    ) {
        val appName = if (isWechatMiniProgram) {
            WECHAT_MINI_PROGRAM_DISPLAY_NAME
        } else {
            resolveAppName(packageName)
        }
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
        if (cachedSettings.showToastOnSkip) {
            showToast("喵跳跳已跳过：$appName")
        }
    }

    private fun updateTrackedForegroundActivity(packageName: String, className: String?): Boolean {
        val isActivity = isRealActivityWindow(packageName, className)
        // 忽略自身悬浮层、SystemUI 状态栏/通知与输入法窗口，防止打断抓点作用域或小程序页面上下文追踪
        if (packageName == applicationContext.packageName ||
            packageName == "com.android.systemui" ||
            packageName in imePackages
        ) {
            return isActivity
        }
        if (packageName != currentForegroundPackage) {
            currentForegroundPackage = packageName
            currentForegroundActivityClass = if (isActivity) className else null
        } else if (isActivity) {
            currentForegroundActivityClass = className
        }
        return isActivity
    }

    private fun isRealActivityWindow(packageName: String, className: String?): Boolean {
        val cls = className?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (WindowSessionGuard.isWechatMiniProgramClass(cls)) return true
        if (cls.startsWith("android.widget.") ||
            cls.startsWith("android.view.") ||
            cls.startsWith("android.app.Dialog") ||
            cls.startsWith("android.app.AlertDialog")
        ) {
            return false
        }
        val key = "$packageName/$cls"
        return activityClassCache.getOrPut(key) {
            if (activityClassCache.size > 256) {
                activityClassCache.clear()
            }
            val queried = runCatching {
                packageManager.getActivityInfo(ComponentName(packageName, cls), 0)
                true
            }.getOrNull()
            queried ?: WindowSessionGuard.isLikelyActivityClass(cls)
        }
    }

    private fun resolveMiniProgramScopeKeyword(className: String?): String {
        val lower = className?.lowercase().orEmpty()
        return when {
            lower.contains("appbrandpluginui") -> "AppBrandPluginUI"
            lower.contains("appbrandintoolsui") -> "AppBrandInToolsUI"
            else -> "AppBrandUI"
        }
    }

    private fun showToast(message: String) {
        mainHandler.post {
            runCatching {
                Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
            }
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

    private fun registerScreenStateReceiver() {
        if (isScreenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isScreenReceiverRegistered = true
        }.onFailure {
            Log.w(TAG, "Failed to register screen state receiver", it)
        }
    }

    private fun unregisterScreenStateReceiver() {
        if (!isScreenReceiverRegistered) return
        runCatching {
            unregisterReceiver(screenStateReceiver)
        }
        isScreenReceiverRegistered = false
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
        private const val WECHAT_MINI_PROGRAM_DISPLAY_NAME = "微信·小程序"

        private val BUILTIN_SYSTEM_EXEMPT_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller"
        )

        @Volatile
        private var activeServiceRef: WeakReference<AdSkipAccessibilityService>? = null

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _isInspectorOverlayOpen = MutableStateFlow(false)
        val isInspectorOverlayOpen: StateFlow<Boolean> = _isInspectorOverlayOpen.asStateFlow()

        private val _lastCapturedTarget = MutableStateFlow<CapturedTargetInfo?>(null)
        val lastCapturedTarget: StateFlow<CapturedTargetInfo?> = _lastCapturedTarget.asStateFlow()

        fun toggleInspectorOverlay(): Boolean {
            val service = activeServiceRef?.get() ?: return false
            service.toggleInspectorOverlayOnMain()
            return true
        }

        fun closeInspectorOverlay() {
            activeServiceRef?.get()?.closeInspectorOverlayOnMain()
        }
    }
}
