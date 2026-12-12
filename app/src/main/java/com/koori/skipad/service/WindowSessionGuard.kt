package com.koori.skipad.service

/**
 * 应用切换时间窗与防重复点击冷却锁状态机。
 *
 * 核心策略：
 * 1. 仅在切入新的非白名单 / 非系统桌面 App 时开启 4500ms 检测时间窗；
 * 2. 超时后自动进入休眠状态，避免后台持续扫描耗电或误触应用内正常按钮；
 * 3. 支持热启动广告重开窗口（解决 B站等 App 切出去再切回来弹热启动广告漏跳问题）：
 *    - 息屏/解锁、切到桌面/白名单 App 时清空活跃会话；
 *    - 同包名下若检测到明显的 Splash/Ad 窗口类名且距上次触发超过 3 秒，强制重开窗口；
 *    - 同包名下若用户离开该 App（无任何事件）超过 10 秒后重新收到 STATE_CHANGED，视为切回并重开窗口；
 * 4. 同一启动周期（sessionId）冷却锁：
 *    - 若已执行过 dispatchGesture 真实触摸点击，直接彻底锁定本启动周期；
 *    - 若首次仅执行了 ACTION_CLICK（部分广告 SDK 返回 true 但吞事件），加 650ms 冷却锁，
 *      若 650ms 后广告跳过按钮仍在，允许唯一一次强制手势补刀，补刀后彻底锁定。
 */
class WindowSessionGuard(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val minScanIntervalMs: Long = DEFAULT_MIN_SCAN_INTERVAL_MS,
    private val nodeClickRetryCooldownMs: Long = DEFAULT_NODE_CLICK_RETRY_COOLDOWN_MS,
    private val hotResumeIdleThresholdMs: Long = DEFAULT_HOT_RESUME_IDLE_THRESHOLD_MS,
    private val splashReopenCooldownMs: Long = DEFAULT_SPLASH_REOPEN_COOLDOWN_MS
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
        var lastEventAtMs: Long = startedAtMs,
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
     * @param windowClassName 当前窗口类名（用于识别热启动弹出的 Splash/Ad Activity）
     * @return 若开启或延续了活跃窗口，返回 sessionId；若豁免/进入休眠，返回 null。
     */
    @Synchronized
    fun onWindowStateChanged(
        packageName: String,
        isExempt: Boolean,
        windowDurationMs: Long = DEFAULT_DETECTION_WINDOW_MS,
        windowClassName: String? = null,
        allowHotResume: Boolean = true
    ): Long? {
        if (packageName.isBlank() || isExempt) {
            activeSession = null
            return null
        }

        val now = clock()
        val current = activeSession

        if (current != null && current.packageName == packageName) {
            val idleSinceLastEvent = now - current.lastEventAtMs
            val sinceLastTrigger = if (current.lastTriggerAtMs > 0L) {
                now - current.lastTriggerAtMs
            } else {
                Long.MAX_VALUE
            }

            // 场景 1: 用户切出去较久（如 ROM 吞掉了桌面/白名单切出事件），超过 10s 后切回本 App -> 重开时间窗
            val isHotResumeAfterIdle = allowHotResume && idleSinceLastEvent >= hotResumeIdleThresholdMs
            // 场景 2: 明确拉起了热启动开屏广告 Activity/Dialog，且距上次点击已过冷却期 -> 重开时间窗
            val isExplicitHotSplash = allowHotResume &&
                isLikelySplashOrAdClass(windowClassName) &&
                sinceLastTrigger >= splashReopenCooldownMs &&
                (now > current.expiresAtMs || current.isFullyLocked())

            if (isHotResumeAfterIdle || isExplicitHotSplash) {
                return openNewSession(packageName, now, windowDurationMs)
            }

            current.lastEventAtMs = now
            return if (now <= current.expiresAtMs && !current.isFullyLocked()) {
                current.sessionId
            } else {
                null
            }
        }

        return openNewSession(packageName, now, windowDurationMs)
    }

    /**
     * 收到豁免包名（桌面/白名单/锁屏）的内容变更且确认当前前台确已切走时，清空旧会话，
     * 保证用户切回原 App 时 100% 重新开启检测窗。
     */
    @Synchronized
    fun onExemptForegroundConfirmed() {
        activeSession = null
    }

    /**
     * 部分 ROM 在从桌面切换进入 App 时可能先发 CONTENT_CHANGED 而延迟/漏发 STATE_CHANGED。
     * 仅在当前无活跃会话或包名变化时补开时间窗；若已有同包名会话则仅刷新 lastEventAtMs，绝不延长窗口。
     */
    @Synchronized
    fun ensureSessionOnContentChanged(
        packageName: String,
        isExempt: Boolean,
        windowDurationMs: Long = DEFAULT_DETECTION_WINDOW_MS,
        allowHotResume: Boolean = true
    ) {
        if (packageName.isBlank() || isExempt) return
        val now = clock()
        val current = activeSession
        if (current == null || current.packageName != packageName) {
            openNewSession(packageName, now, windowDurationMs)
        } else {
            val idleSinceLastEvent = now - current.lastEventAtMs
            if (allowHotResume && idleSinceLastEvent >= hotResumeIdleThresholdMs) {
                openNewSession(packageName, now, windowDurationMs)
            } else {
                current.lastEventAtMs = now
            }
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
        session.lastEventAtMs = now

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

    @Synchronized
    fun markNodeClickDispatched(sessionId: Long) {
        val session = activeSession ?: return
        if (session.sessionId != sessionId) return
        session.inFlightAction = false
        session.nodeClickAttempted = true
        session.lastTriggerAtMs = clock()
    }

    @Synchronized
    fun markGestureClickCompleted(sessionId: Long) {
        val session = activeSession ?: return
        if (session.sessionId != sessionId) return
        session.inFlightAction = false
        session.gestureClickAttempted = true
        session.lastTriggerAtMs = clock()
    }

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
            expiresAtMs = now + windowDurationMs,
            lastEventAtMs = now
        )
        activeSession = session
        return session.sessionId
    }

    companion object {
        const val DEFAULT_DETECTION_WINDOW_MS = 4500L
        const val DEFAULT_MIN_SCAN_INTERVAL_MS = 100L
        const val DEFAULT_NODE_CLICK_RETRY_COOLDOWN_MS = 650L
        const val DEFAULT_HOT_RESUME_IDLE_THRESHOLD_MS = 10_000L
        const val DEFAULT_SPLASH_REOPEN_COOLDOWN_MS = 3_000L

        private val SPLASH_CLASS_TOKENS = listOf(
            "splash",
            "hotsplash",
            "launchad",
            "welcomead",
            "adactivity",
            "advertactivity",
            "interstitial",
            "openad"
        )

        fun isLikelySplashOrAdClass(className: String?): Boolean {
            if (className.isNullOrBlank()) return false
            val lower = className.lowercase()
            return SPLASH_CLASS_TOKENS.any { lower.contains(it) }
        }
    }
}
