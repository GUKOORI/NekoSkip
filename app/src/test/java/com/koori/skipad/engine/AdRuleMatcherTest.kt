package com.koori.skipad.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdRuleMatcherTest {

    @Test
    fun matchesCommonSplashSkipKeywords() {
        val validSamples = listOf(
            "跳过",
            "跳过广告",
            "点击跳过",
            "关闭广告",
            "3s 跳过",
            "跳过 5s",
            "5秒跳过",
            "Skip",
            "Skip Ad",
            "Skip 3s",
            "跳过(3)"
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
            "点击这里跳过本条非常长的开屏广告提示",
            "立即查看详情",
            ""
        )
        rejectedSamples.forEach { sample ->
            assertFalse("Expected rejection for: $sample", AdRuleMatcher.isGenericSkipText(sample))
        }
    }

    @Test
    fun enforcesOneThirdScreenSizeAndVisibilityGuard() {
        val screenW = 1080
        val screenH = 2400

        // 正常右上角跳过胶囊按钮
        assertTrue(
            AdRuleMatcher.isValidGenericCandidate(
                rawText = "跳过 3s",
                width = 200,
                height = 96,
                screenWidth = screenW,
                screenHeight = screenH,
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
}
