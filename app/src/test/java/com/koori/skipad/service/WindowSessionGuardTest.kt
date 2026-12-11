package com.koori.skipad.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowSessionGuardTest {

    @Test
    fun opens4500msWindowForNewAppAndSleepsAfterTimeout() {
        var now = 1000L
        val guard = WindowSessionGuard(clock = { now })

        val sessionId = guard.onWindowStateChanged("com.demo.app", isExempt = false)
        assertNotNull(sessionId)
        assertNotNull(guard.acquireScanPermit("com.demo.app", isExempt = false, ignoreThrottle = true))

        // 4500ms 内仍处于活跃状态
        now += 4400L
        assertNotNull(guard.acquireScanPermit("com.demo.app", isExempt = false))

        // 超过 4500ms 自动休眠
        now += 200L
        assertNull(guard.acquireScanPermit("com.demo.app", isExempt = false))
        assertFalse(guard.isWindowActiveNow("com.demo.app"))
    }

    @Test
    fun nodeClickGetsCooldownThenAllowsSingleGestureFallbackAndLocks() {
        var now = 2000L
        val guard = WindowSessionGuard(clock = { now })

        val sessionId = guard.onWindowStateChanged("com.demo.app", isExempt = false)!!
        assertTrue(guard.tryBeginTrigger(sessionId))
        guard.markNodeClickDispatched(sessionId)

        // 650ms 冷却期内禁止重复触发
        now += 300L
        assertNull(guard.acquireScanPermit("com.demo.app", isExempt = false, ignoreThrottle = true))
        assertFalse(guard.tryBeginTrigger(sessionId))

        // 超过 650ms 且按钮仍在 -> 放行唯一一次强制手势补刀
        now += 400L
        val fallbackPermit = guard.acquireScanPermit("com.demo.app", isExempt = false, ignoreThrottle = true)
        assertNotNull(fallbackPermit)
        assertTrue(fallbackPermit!!.forceGestureOnly)

        assertTrue(guard.tryBeginTrigger(sessionId))
        guard.markGestureClickCompleted(sessionId)

        // 手势完成后，整个启动周期彻底锁定（即使 App 内部切 Activity 也不解锁）
        now += 1000L
        assertNull(guard.onWindowStateChanged("com.demo.app", isExempt = false))
        assertNull(guard.acquireScanPermit("com.demo.app", isExempt = false, ignoreThrottle = true))
        assertFalse(guard.tryBeginTrigger(sessionId))
    }

    @Test
    fun contentChangedOpensWindowWhenStateChangedWasMissed() {
        var now = 5000L
        val guard = WindowSessionGuard(clock = { now })

        guard.ensureSessionOnContentChanged("com.niche.app", isExempt = false)
        val permit = guard.acquireScanPermit("com.niche.app", isExempt = false, ignoreThrottle = true)
        assertNotNull(permit)
        assertFalse(permit!!.forceGestureOnly)

        // 再次调用不会延长原始 4500ms 窗口
        now += 4600L
        guard.ensureSessionOnContentChanged("com.niche.app", isExempt = false)
        assertNull(guard.acquireScanPermit("com.niche.app", isExempt = false, ignoreThrottle = true))
    }

    @Test
    fun exemptAppOrLauncherClearsWindowAndReentryStartsNewSession() {
        var now = 3000L
        val guard = WindowSessionGuard(clock = { now })

        val firstSession = guard.onWindowStateChanged("com.demo.app", isExempt = false)!!
        assertTrue(guard.tryBeginTrigger(firstSession))
        guard.markGestureClickCompleted(firstSession)

        // 回到桌面（豁免）关闭窗口
        now += 500L
        assertNull(guard.onWindowStateChanged("com.android.launcher", isExempt = true))

        // 重新进入同一 App 开启全新 4500ms 检测周期
        now += 500L
        val secondSession = guard.onWindowStateChanged("com.demo.app", isExempt = false)
        assertNotNull(secondSession)
        assertTrue(guard.tryBeginTrigger(secondSession!!))
    }
}
