package com.koori.skipad.service

/**
 * 应用切换时间窗与防重复点击冷却锁状态机。
 *
 * 核心策略：
 * 1. 仅在切入新的非白名单 / 非系统桌面 App 时开启 4500ms 检测时间窗；
 * 2. 超时后自动进入休眠状态，避免后台持续扫描耗电或误触应用内正常按钮；
 * 3. 同一启动周期（sessionId）成功跳过后立刻加锁，防止开屏消失动画期间连点误触主界面；
 * 4. 高频 CONTENT_CHANGED 事件使用最小扫描间隔节流。
 */
class WindowSessionGuard(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val minScanIntervalMs: Long = DEFAULT_MIN_SCAN_INTERVAL_MS,
    private val sameSessionCooldownMs: Long = DEFAULT_SAME_SESSION_COOLDOWN_MS,
    private val maxTriggersPerSession: Int = 1
) {

    data class ScanPermit(
        val sessionId: Long,
        val packageName: String,
        val elapsedMs: Long
    )

    private data class LaunchSession(
        val sessionId: Long,
        val packageName: String,
        val startedAtMs: Long,
        val expiresAtMs: Long,
        var lastScanAtMs: Long = 0L,
        var triggerCount: Int = 0,
        var lastTriggerAtMs: Long = 0L
    )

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
            return if (now <= current.expiresAtMs && current.triggerCount < maxTriggersPerSession) {
                current.sessionId
            } else {
                null
            }
        }

        val session = LaunchSession(
            sessionId = nextSessionId++,
            packageName = packageName,
            startedAtMs = now,
            expiresAtMs = now + windowDurationMs
        )
        activeSession = session
        return session.sessionId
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
        if (now > session.expiresAtMs) {
            return null
        }
        // 同一启动周期防重复点击锁
        if (session.triggerCount >= maxTriggersPerSession) {
            return null
        }
        if (session.lastTriggerAtMs > 0L && (now - session.lastTriggerAtMs) < sameSessionCooldownMs) {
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
            elapsedMs = (now - session.startedAtMs).coerceAtLeast(0L)
        )
    }

    /**
     * 执行跳过前尝试锁定当前启动周期。
     * @return true 表示成功获得本次启动周期的点击权；false 表示已触发过或会话已失效。
     */
    @Synchronized
    fun tryLockTrigger(sessionId: Long): Boolean {
        val session = activeSession ?: return false
        if (session.sessionId != sessionId) return false
        val now = clock()
        if (now > session.expiresAtMs) return false
        if (session.triggerCount >= maxTriggersPerSession) return false
        if (session.lastTriggerAtMs > 0L && (now - session.lastTriggerAtMs) < sameSessionCooldownMs) {
            return false
        }
        session.triggerCount += 1
        session.lastTriggerAtMs = now
        return true
    }

    /**
     * 若双通道点击均明确失败，允许释放锁以便在剩余时间窗内再次尝试。
     */
    @Synchronized
    fun releaseTriggerOnFailure(sessionId: Long) {
        val session = activeSession ?: return
        if (session.sessionId == sessionId && session.triggerCount > 0) {
            session.triggerCount -= 1
            session.lastTriggerAtMs = 0L
        }
    }

    @Synchronized
    fun isWindowActiveNow(packageName: String): Boolean {
        val session = activeSession ?: return false
        return session.packageName == packageName &&
            clock() <= session.expiresAtMs &&
            session.triggerCount < maxTriggersPerSession
    }

    @Synchronized
    fun reset() {
        activeSession = null
    }

    companion object {
        const val DEFAULT_DETECTION_WINDOW_MS = 4500L
        const val DEFAULT_MIN_SCAN_INTERVAL_MS = 100L
        const val DEFAULT_SAME_SESSION_COOLDOWN_MS = 2500L
    }
}
