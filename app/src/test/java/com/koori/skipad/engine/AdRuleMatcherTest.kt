package com.koori.skipad.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdRuleMatcherTest {

    @Test
    fun matchesCommonAndNicheSplashSkipKeywords() {
        val validSamples = listOf(
            "跳过",
            "跳过广告",
            "跳过此广告",
            "点击跳过",
            "关闭广告",
            "3s 跳过",
            "3s | 跳过",
            "3秒·跳过",
            "5 | 跳过广告",
            "跳过 5s",
            "跳过 | 3s",
            "跳过 5 秒",
            "5秒跳过",
            "Skip",
            "Skip Ad",
            "Skip 3s",
            "3s | Skip",
            "跳过(3)",
            "跳过（3s）",
            "跳过>",
            "3s 关闭",
            "关闭 3s",
            "广告 | 跳过",
            "广告 跳过",
            "广告 3s | 跳过",
            "广告 | 跳过 3s"
        )
        validSamples.forEach { sample ->
            assertTrue("Expected match for: $sample", AdRuleMatcher.isGenericSkipText(sample))
        }
    }

    @Test
    fun rejectsExcludedAndOverlongTexts() {
        val rejectedSamples = listOf(
            "跳过此步",
            "跳过登录",
            "跳过片头",
            "跳过权限",
            "Skip Login",
            "关闭", // 无倒计时的纯“关闭”拒绝以防误触普通弹窗
            "3秒后可跳过",
            "5秒后跳过",
            "3s后可关闭",
            "退出小程序",
            "关闭小程序",
            "重新进入小程序",
            "点击这里跳过本条非常长的开屏广告提示",
            "立即查看详情",
            ""
        )
        rejectedSamples.forEach { sample ->
            assertFalse("Expected rejection for: $sample", AdRuleMatcher.isGenericSkipText(sample))
        }
    }

    @Test
    fun matchesKnownThirdPartyAdSdkSkipViewIds() {
        assertTrue(AdRuleMatcher.isGenericAdSdkSkipViewId("com.niche.app:id/tt_splash_skip_btn"))
        assertTrue(AdRuleMatcher.isGenericAdSdkSkipViewId("com.niche.app:id/ksad_splash_skip_view"))
        assertTrue(AdRuleMatcher.isGenericAdSdkSkipViewId("com.niche.app:id/anythink_myoffer_splash_skip"))
        assertFalse(AdRuleMatcher.isGenericAdSdkSkipViewId("com.niche.app:id/btn_submit_order"))
    }

    @Test
    fun enforcesOneThirdScreenSizeAndVisibilityGuard() {
        val screenW = 1080
        val screenH = 2400

        // 正常右上角跳过胶囊按钮
        assertTrue(
            AdRuleMatcher.isValidGenericCandidate(
                rawText = "跳过 | 3s",
                width = 200,
                height = 96,
                screenWidth = screenW,
                screenHeight = screenH,
                isVisible = true,
                isEditable = false
            )
        )

        // 1.5K 高分屏 (1220x2712，如红米机型) 右下角跳过按钮
        assertTrue(
            AdRuleMatcher.isValidGenericCandidate(
                rawText = "跳过 5",
                width = 240,
                height = 110,
                screenWidth = 1220,
                screenHeight = 2712,
                isVisible = true,
                isEditable = false
            )
        )

        // 宽度超过屏幕 1/3 (360px) -> 拦截防误触
        assertFalse(
            AdRuleMatcher.isValidGenericCandidate(
                rawText = "跳过",
                width = 400,
                height = 96,
                screenWidth = screenW,
                screenHeight = screenH,
                isVisible = true,
                isEditable = false
            )
        )

        // 高度超过屏幕 1/3 (800px) -> 拦截防误触
        assertFalse(
            AdRuleMatcher.isValidGenericCandidate(
                rawText = "跳过",
                width = 200,
                height = 850,
                screenWidth = screenW,
                screenHeight = screenH,
                isVisible = true,
                isEditable = false
            )
        )

        // 输入框或不可见节点 -> 拦截
        assertFalse(
            AdRuleMatcher.isValidGenericCandidate(
                rawText = "跳过",
                width = 180,
                height = 80,
                screenWidth = screenW,
                screenHeight = screenH,
                isVisible = true,
                isEditable = true
            )
        )
    }

    @Test
    fun enforcesActivityKeywordScopingForExactRules() {
        // 未限定页面类名时，任何页面均放行（兼容旧规则）
        assertTrue(AdRuleMatcher.matchesActivityKeywords(emptyList(), null))
        assertTrue(AdRuleMatcher.matchesActivityKeywords(emptyList(), "com.tencent.mm.ui.LauncherUI"))

        // 限定 AppBrandUI 时，仅微信小程序容器命中，微信聊天主界面严格拦截
        val scope = listOf("AppBrandUI")
        assertTrue(AdRuleMatcher.matchesActivityKeywords(scope, "com.tencent.mm.plugin.appbrand.ui.AppBrandUI0"))
        assertFalse(AdRuleMatcher.matchesActivityKeywords(scope, "com.tencent.mm.ui.LauncherUI"))
        assertFalse(AdRuleMatcher.matchesActivityKeywords(scope, null))
    }
}
