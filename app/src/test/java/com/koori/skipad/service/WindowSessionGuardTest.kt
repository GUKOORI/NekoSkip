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
    fun samePackageActivityTransitionDoesNotResetWindowOrCooldownLock() {
        var now = 2000L
        val guard = WindowSessionGuard(clock = { now })

        val sessionId = guard.onWindowStateChanged("com.demo.app", isExempt = false)!!
        assertTrue(guard.tryLockTrigger(sessionId))

        // 同一 App 内部从 SplashActivity 切到 MainActivity，不应解锁重复触发
        now += 300L
        val secondState = guard.onWindowStateChanged("com.demo.app", isExempt = false)
        assertNull(secondState)
        assertNull(guard.acquireScanPermit("com.demo.app", isExempt = false, ignoreThrottle = true))
        assertFalse(guard.tryLockTrigger(sessionId))
    }

    @Test
    fun exemptAppOrLauncherClearsWindowAndReentryStartsNewSession() {
        var now = 3000L
        val guard = WindowSessionGuard(clock = { now })

        val firstSession = guard.onWindowStateChanged("com.demo.app", isExempt = false)!!
        assertTrue(guard.tryLockTrigger(firstSession))

        // 回到桌面（豁免）关闭窗口
        now += 500L
        assertNull(guard.onWindowStateChanged("com.android.launcher", isExempt = true))

        // 重新进入同一 App 开启全新 4500ms 检测周期
        now += 500L
        val secondSession = guard.onWindowStateChanged("com.demo.app", isExempt = false)
        assertNotNull(secondSession)
        assertTrue(guard.tryLockTrigger(secondSession!!))
    }
}
