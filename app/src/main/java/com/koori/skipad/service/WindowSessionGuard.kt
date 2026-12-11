package com.koori.skipad.service

/**
 * 应用切换时间窗与防重复点击冷却锁状态机。
 *
 * 核心策略：
 * 1. 仅在切入新的非白名单 / 非系统桌面 App 时开启 4500ms 检测时间窗；
 * 2. 超时后自动进入休眠状态，避免后台持续扫描耗电或误触应用内正常按钮；
 * 3. 同一启动周期（sessionId）的冷却锁机制：
 *    - 若已执行过 dispatchGesture 真实触摸点击，直接彻底锁定本启动周期；
 *    - 若首次仅执行了 ACTION_CLICK（部分广告 SDK 会返回 true 但吞掉事件），加 650ms 冷却锁；
 *      若 650ms 后广告跳过按钮仍在，允许唯一一次强制手势补刀，补刀后彻底锁定；
 * 4. 高频 CONTENT_CHANGED 事件使用最小扫描间隔节流。
 */
class WindowSessionGuard(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val minScanIntervalMs: Long = DEFAULT_MIN_SCAN_INTERVAL_MS,
    private val nodeClickRetryCooldownMs: Long = DEFAULT_NODE_CLICK_RETRY_COOLDOWN_MS
) {

    data class ScanPermit(
        val sessionId: Long,
        val packageName: String,
        val elapsedMs: Long,
        val forceGestureOnly: Boolean
    )

    private data class LaunchSession(
        val sessionId: Long,
        val packageName: String,
        val startedAtMs: Long,
        val expiresAtMs: Long,
        var lastScanAtMs: Long = 0L,
        var nodeClickAttempted: Boolean = false,
        var gestureClickAttempted: Boolean = false,
        var inFlightAction: Boolean = false,
        var lastTriggerAtMs: Long = 0L
    ) {
        fun isFullyLocked(): Boolean = gestureClickAttempted
    }

    private var nextSessionId: Long = 1L
    private var activeSession: LaunchSession? = null

    /**
     * 收到 TYPE_WINDOW_STATE_CHANGED 时调用。
     * @return 若开启或延续了活跃窗口，返回 sessionId；若豁免/进入休眠，返回 null。
     */
    @Synchronized
    fun onWindowStateChanged(
        packageName: String,
        isExempt: Boolean,
        windowDurationMs: Long = DEFAULT_DETECTION_WINDOW_MS
    ): Long? {
        if (packageName.isBlank() || isExempt) {
            // 回到桌面、切到 SystemUI、输入法或白名单应用时立即关闭检测窗口并休眠
            activeSession = null
            return null
        }

        val now = clock()
        val current = activeSession

        // 同一 App 内部 Activity 跳转（如 SplashActivity -> MainActivity）不应重置时间窗和冷却锁
        if (current != null && current.packageName == packageName) {
            return if (now <= current.expiresAtMs && !current.isFullyLocked()) {
                current.sessionId
            } else {
                null
            }
        }

        return openNewSession(packageName, now, windowDurationMs)
    }

    /**
     * 部分 ROM 在从桌面切换进入 App 时可能先发 CONTENT_CHANGED 而延迟/漏发 STATE_CHANGED。
     * 仅在当前无活跃会话（刚离开豁免区）时补开时间窗；若已有同包名会话则绝不延长或重置。
     */
    @Synchronized
    fun ensureSessionOnContentChanged(
        packageName: String,
        isExempt: Boolean,
        windowDurationMs: Long = DEFAULT_DETECTION_WINDOW_MS
    ) {
        if (packageName.isBlank() || isExempt) return
        val current = activeSession
        if (current == null || current.packageName != packageName) {
            openNewSession(packageName, clock(), windowDurationMs)
        }
    }

    /**
     * 每次窗口状态或内容变化时询问是否允许执行节点扫描。
     */
    @Synchronized
    fun acquireScanPermit(
        packageName: String,
        isExempt: Boolean,
        ignoreThrottle: Boolean = false
    ): ScanPermit? {
        if (packageName.isBlank() || isExempt) return null
        val session = activeSession ?: return null
        if (session.packageName != packageName) return null

        val now = clock()
        // 时间窗到期 -> 自动休眠
        if (now > session.expiresAtMs) return null
        // 已彻底锁定或有手势正在异步派发
        if (session.isFullyLocked() || session.inFlightAction) return null
        // ACTION_CLICK 后的冷却窗口内禁止重复扫描触发
        if (session.nodeClickAttempted &&
            (now - session.lastTriggerAtMs) < nodeClickRetryCooldownMs
        ) {
            return null
        }
        // 高频内容变动节流
        if (!ignoreThrottle && session.lastScanAtMs > 0L && (now - session.lastScanAtMs) < minScanIntervalMs) {
            return null
        }

        session.lastScanAtMs = now
        return ScanPermit(
            sessionId = session.sessionId,
            packageName = session.packageName,
            elapsedMs = (now - session.startedAtMs).coerceAtLeast(0L),
            forceGestureOnly = session.nodeClickAttempted
        )
    }

    /**
     * 执行跳过前原子抢占当前启动周期的触发权。
     */
    @Synchronized
    fun tryBeginTrigger(sessionId: Long): Boolean {
        val session = activeSession ?: return false
        if (session.sessionId != sessionId) return false
        val now = clock()
        if (now > session.expiresAtMs) return false
        if (session.isFullyLocked() || session.inFlightAction) return false
        if (session.nodeClickAttempted &&
            (now - session.lastTriggerAtMs) < nodeClickRetryCooldownMs
        ) {
            return false
        }
        session.inFlightAction = true
        return true
    }

    /**
     * 节点/父节点 ACTION_CLICK 返回 true 后调用：进入 650ms 冷却观察期，
     * 若广告已被关掉则自然结束，若被广告 SDK 吞掉则 650ms 后允许唯一一次手势补刀。
     */
    @Synchronized
    fun markNodeClickDispatched(sessionId: Long) {
        val session = activeSession ?: return
        if (session.sessionId != sessionId) return
        session.inFlightAction = false
        session.nodeClickAttempted = true
        session.lastTriggerAtMs = clock()
    }

    /**
     * dispatchGesture 坐标手势点击完成后调用：彻底锁定当前启动周期，防止任何二次点击。
     */
    @Synchronized
    fun markGestureClickCompleted(sessionId: Long) {
        val session = activeSession ?: return
        if (session.sessionId != sessionId) return
        session.inFlightAction = false
        session.gestureClickAttempted = true
        session.lastTriggerAtMs = clock()
    }

    /**
     * 点击明确失败或被系统取消时释放 in-flight 锁，允许在剩余时间窗内重试。
     */
    @Synchronized
    fun releaseTriggerOnFailure(sessionId: Long) {
        val session = activeSession ?: return
        if (session.sessionId != sessionId) return
        session.inFlightAction = false
    }

    @Synchronized
    fun isWindowActiveNow(packageName: String): Boolean {
        val session = activeSession ?: return false
        return session.packageName == packageName &&
            clock() <= session.expiresAtMs &&
            !session.isFullyLocked()
    }

    @Synchronized
    fun reset() {
        activeSession = null
    }

    private fun openNewSession(
        packageName: String,
        now: Long,
        windowDurationMs: Long
    ): Long {
        val session = LaunchSession(
            sessionId = nextSessionId++,
            packageName = packageName,
            startedAtMs = now,
            expiresAtMs = now + windowDurationMs
        )
        activeSession = session
        return session.sessionId
    }

    companion object {
        const val DEFAULT_DETECTION_WINDOW_MS = 4500L
        const val DEFAULT_MIN_SCAN_INTERVAL_MS = 100L
        const val DEFAULT_NODE_CLICK_RETRY_COOLDOWN_MS = 650L
    }
}
