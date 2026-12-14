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

        // 手势完成后，整个启动周期彻底锁定（即使 App 内部切普通 Activity 也不解锁）
        now += 1000L
        assertNull(guard.onWindowStateChanged("com.demo.app", isExempt = false, windowClassName = "MainActivity"))
        assertNull(guard.acquireScanPermit("com.demo.app", isExempt = false, ignoreThrottle = true))
        assertFalse(guard.tryBeginTrigger(sessionId))
    }

    @Test
    fun hotResumeReopensWindowAfterIdleOrExplicitSplashActivity() {
        var now = 10_000L
        val guard = WindowSessionGuard(clock = { now })

        val firstSession = guard.onWindowStateChanged("tv.danmaku.bili", isExempt = false)!!
        assertTrue(guard.tryBeginTrigger(firstSession))
        guard.markGestureClickCompleted(firstSession)

        // 连续刷视频（每隔 2 秒有内容事件）不应重开窗口
        now += 2_000L
        guard.ensureSessionOnContentChanged("tv.danmaku.bili", isExempt = false)
        now += 2_000L
        guard.ensureSessionOnContentChanged("tv.danmaku.bili", isExempt = false)
        assertNull(guard.acquireScanPermit("tv.danmaku.bili", isExempt = false, ignoreThrottle = true))

        // 场景 A: 切回后直接拉起热启动 SplashActivity（距上次点击已超 3 秒）-> 立即重开窗口
        val hotSplashSession = guard.onWindowStateChanged(
            packageName = "tv.danmaku.bili",
            isExempt = false,
            windowClassName = "tv.danmaku.bili.ui.splash.HotSplashActivity"
        )
        assertNotNull(hotSplashSession)
        assertTrue(guard.tryBeginTrigger(hotSplashSession!!))
        guard.markGestureClickCompleted(hotSplashSession)

        // 场景 B: 切出去 12 秒（即便 ROM 吞掉桌面事件）再切回 -> 自动重开窗口
        now += 12_000L
        val afterIdleSession = guard.onWindowStateChanged("tv.danmaku.bili", isExempt = false)
        assertNotNull(afterIdleSession)
        assertNotNull(guard.acquireScanPermit("tv.danmaku.bili", isExempt = false, ignoreThrottle = true))
    }

    @Test
    fun disablesHotResumeReopenWhenSettingTurnedOff() {
        var now = 20_000L
        val guard = WindowSessionGuard(clock = { now })

        val first = guard.onWindowStateChanged("tv.danmaku.bili", isExempt = false, allowHotResume = false)!!
        assertTrue(guard.tryBeginTrigger(first))
        guard.markGestureClickCompleted(first)

        now += 15_000L
        val blockedSplash = guard.onWindowStateChanged(
            packageName = "tv.danmaku.bili",
            isExempt = false,
            windowClassName = "HotSplashActivity",
            allowHotResume = false
        )
        assertNull(blockedSplash)
    }

    @Test
    fun exemptForegroundConfirmedClearsSessionForCleanReentry() {
        var now = 1_000L
        val guard = WindowSessionGuard(clock = { now })

        val first = guard.onWindowStateChanged("tv.danmaku.bili", isExempt = false)!!
        assertTrue(guard.tryBeginTrigger(first))
        guard.markGestureClickCompleted(first)

        // 切去白名单或桌面且通过 CONTENT_CHANGED 确认前台已切走
        now += 1_000L
        guard.onExemptForegroundConfirmed()

        // 切回 B站 立即开启全新窗口
        now += 500L
        val second = guard.onWindowStateChanged("tv.danmaku.bili", isExempt = false)
        assertNotNull(second)
        assertTrue(guard.tryBeginTrigger(second!!))
    }

    @Test
    fun contentChangedOpensWindowWhenStateChangedWasMissed() {
        var now = 5000L
        val guard = WindowSessionGuard(clock = { now })

        guard.ensureSessionOnContentChanged("com.niche.app", isExempt = false)
        val permit = guard.acquireScanPermit("com.niche.app", isExempt = false, ignoreThrottle = true)
        assertNotNull(permit)
        assertFalse(permit!!.forceGestureOnly)

        // 正常使用期间持续刷新事件不会延长原始 4500ms 窗口
        now += 2000L
        guard.ensureSessionOnContentChanged("com.niche.app", isExempt = false)
        now += 2600L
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

    @Test
    fun reopensExtendedWindowWhenEnteringWechatMiniProgramAfterWechatIdleSleep() {
        var now = 10_000L
        val guard = WindowSessionGuard(clock = { now })

        // 1. 打开微信聊天主界面
        val wechatMainSession = guard.onWindowStateChanged(
            packageName = WindowSessionGuard.WECHAT_PACKAGE_NAME,
            isExempt = false,
            windowClassName = "com.tencent.mm.ui.LauncherUI"
        )
        assertNotNull(wechatMainSession)

        // 2. 在微信里聊了 6 秒（常规 4500ms 窗口已休眠，但期间一直在聊天未超过 10s 静默阈值）
        now += 3_000L
        guard.ensureSessionOnContentChanged(WindowSessionGuard.WECHAT_PACKAGE_NAME, isExempt = false)
        now += 3_000L
        guard.ensureSessionOnContentChanged(WindowSessionGuard.WECHAT_PACKAGE_NAME, isExempt = false)
        assertNull(guard.acquireScanPermit(WindowSessionGuard.WECHAT_PACKAGE_NAME, isExempt = false, ignoreThrottle = true))

        // 3. 在微信里点开小程序（同包名 com.tencent.mm，容器为 AppBrandUI0）-> 立即开启 >= 6500ms 小程序检测窗
        now += 500L
        val miniSession = guard.onWindowStateChanged(
            packageName = WindowSessionGuard.WECHAT_PACKAGE_NAME,
            isExempt = false,
            windowClassName = "com.tencent.mm.plugin.appbrand.ui.AppBrandUI0",
            windowId = 41
        )
        assertNotNull(miniSession)
        val permitStart = guard.acquireScanPermit(WindowSessionGuard.WECHAT_PACKAGE_NAME, isExempt = false, ignoreThrottle = true)
        assertNotNull(permitStart)
        assertTrue(permitStart!!.isWechatMiniProgram)

        // 4. 加载转圈 5.5 秒后仍处于小程序检测窗内（超过普通 4.5s 阈值）
        now += 5_500L
        val permitLate = guard.acquireScanPermit(WindowSessionGuard.WECHAT_PACKAGE_NAME, isExempt = false, ignoreThrottle = true)
        assertNotNull(permitLate)
        assertTrue(permitLate!!.isWechatMiniProgram)

        // 5. 超过 6500ms 自动休眠
        now += 1_200L
        assertNull(guard.acquireScanPermit(WindowSessionGuard.WECHAT_PACKAGE_NAME, isExempt = false, ignoreThrottle = true))
    }

    @Test
    fun handlesSequentialWechatMiniProgramsAndIgnoresInAppDialogs() {
        var now = 20_000L
        val guard = WindowSessionGuard(clock = { now })

        // 进入微信聊天页 -> 进入小程序 A (AppBrandUI0)
        guard.onWindowStateChanged(
            packageName = WindowSessionGuard.WECHAT_PACKAGE_NAME,
            isExempt = false,
            windowClassName = "com.tencent.mm.ui.LauncherUI"
        )
        now += 500L
        val miniA = guard.onWindowStateChanged(
            packageName = WindowSessionGuard.WECHAT_PACKAGE_NAME,
            isExempt = false,
            windowClassName = "com.tencent.mm.plugin.appbrand.ui.AppBrandUI0",
            windowId = 101
        )!!
        assertTrue(guard.tryBeginTrigger(miniA))
        guard.markGestureClickCompleted(miniA)

        // 小程序 A 内部弹出 Dialog / FrameLayout，不应误重开检测窗
        now += 500L
        assertNull(
            guard.onWindowStateChanged(
                packageName = WindowSessionGuard.WECHAT_PACKAGE_NAME,
                isExempt = false,
                windowClassName = "com.tencent.mm.ui.widget.dialog.MMAlertDialog",
                windowId = 102
            )
        )
        assertNull(guard.acquireScanPermit(WindowSessionGuard.WECHAT_PACKAGE_NAME, isExempt = false, ignoreThrottle = true))

        // 退出小程序 A 返回微信聊天主界面 -> 微信主界面保持休眠不扫描
        now += 500L
        assertNull(
            guard.onWindowStateChanged(
                packageName = WindowSessionGuard.WECHAT_PACKAGE_NAME,
                isExempt = false,
                windowClassName = "com.tencent.mm.ui.LauncherUI",
                windowId = 100
            )
        )
        assertNull(guard.acquireScanPermit(WindowSessionGuard.WECHAT_PACKAGE_NAME, isExempt = false, ignoreThrottle = true))

        // 1 秒后立刻点开小程序 B（即使系统复用 AppBrandUI0）-> 立即开启全新检测窗
        now += 1_000L
        val miniB = guard.onWindowStateChanged(
            packageName = WindowSessionGuard.WECHAT_PACKAGE_NAME,
            isExempt = false,
            windowClassName = "com.tencent.mm.plugin.appbrand.ui.AppBrandUI0",
            windowId = 103
        )
        assertNotNull(miniB)
        assertTrue(guard.tryBeginTrigger(miniB!!))
        guard.markGestureClickCompleted(miniB)

        // 1.5 秒后从小程序 B 直接跳转到小程序 C（AppBrandUI1）-> 立即重开检测窗
        now += 1_500L
        val miniC = guard.onWindowStateChanged(
            packageName = WindowSessionGuard.WECHAT_PACKAGE_NAME,
            isExempt = false,
            windowClassName = "com.tencent.mm.plugin.appbrand.ui.AppBrandUI1",
            windowId = 104
        )
        assertNotNull(miniC)
        val permitC = guard.acquireScanPermit(WindowSessionGuard.WECHAT_PACKAGE_NAME, isExempt = false, ignoreThrottle = true)
        assertNotNull(permitC)
        assertTrue(permitC!!.isWechatMiniProgram)
    }

    @Test
    fun respectsWechatMiniProgramSwitchWhenDisabled() {
        var now = 30_000L
        val guard = WindowSessionGuard(clock = { now })

        guard.onWindowStateChanged(
            packageName = WindowSessionGuard.WECHAT_PACKAGE_NAME,
            isExempt = false,
            windowClassName = "com.tencent.mm.ui.LauncherUI",
            allowWechatMiniProgram = false
        )
        now += 5_000L
        assertNull(
            guard.onWindowStateChanged(
                packageName = WindowSessionGuard.WECHAT_PACKAGE_NAME,
                isExempt = false,
                windowClassName = "com.tencent.mm.plugin.appbrand.ui.AppBrandUI0",
                allowWechatMiniProgram = false
            )
        )
    }
}
