package com.koori.skipad.engine

import com.koori.skipad.data.DefaultRulesProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleInspectorEngineTest {

    @Test
    fun buildsNodeRuleWhenViewIdAndTextAvailable() {
        val rule = RuleInspectorEngine.buildCapturedRule(
            packageName = "com.hard.splash",
            appName = "硬碴软件",
            viewId = "com.hard.splash:id/btn_ad_skip",
            text = "跳过 3s",
            x = 1050f,
            y = 2560f,
            screenWidth = 1220,
            screenHeight = 2712,
            forceCoordinateOnly = false,
            timestampMs = 12345L
        )

        assertEquals("com.hard.splash", rule.packageName)
        assertEquals(listOf("com.hard.splash:id/btn_ad_skip"), rule.viewIds)
        assertEquals(listOf("跳过 3s"), rule.texts)
        assertNull(rule.relativePoint)
        assertEquals(0L, rule.delayMs)
        assertTrue(rule.enabled)
    }

    @Test
    fun fallsBackToNormalizedCoordinatesOnCanvasAdsWithoutNodeInfo() {
        val rule = RuleInspectorEngine.buildCapturedRule(
            packageName = "com.canvas.ad",
            appName = "纯画布广告",
            viewId = null,
            text = null,
            x = 1074f,
            y = 2576f,
            screenWidth = 1220,
            screenHeight = 2712,
            forceCoordinateOnly = false,
            timestampMs = 54321L
        )

        assertTrue(rule.viewIds.isEmpty())
        assertTrue(rule.texts.isEmpty())
        assertNotNull(rule.relativePoint)
        assertEquals(0.880f, rule.relativePoint!!.xRatio, 0.002f)
        assertEquals(0.950f, rule.relativePoint!!.yRatio, 0.002f)
        assertEquals(250L, rule.delayMs)
    }

    @Test
    fun forcesCoordinateRuleEvenWhenNodeSignalsExist() {
        val rule = RuleInspectorEngine.buildCapturedRule(
            packageName = "com.obfuscated.ad",
            appName = "混淆广告",
            viewId = "com.obfuscated.ad:id/a1",
            text = "跳过",
            x = 950f,
            y = 200f,
            screenWidth = 1080,
            screenHeight = 2400,
            forceCoordinateOnly = true,
            timestampMs = 99999L
        )

        assertTrue(rule.viewIds.isEmpty())
        assertTrue(rule.texts.isEmpty())
        assertNotNull(rule.relativePoint)
        assertEquals(0.880f, rule.relativePoint!!.xRatio, 0.002f)
        assertEquals(0.083f, rule.relativePoint!!.yRatio, 0.002f)
    }

    @Test
    fun bindsActivityScopeForWechatMiniProgramCaptureAndKeepsLegacyJsonCompatible() {
        val miniRule = RuleInspectorEngine.buildCapturedRule(
            packageName = "com.tencent.mm",
            appName = "微信·小程序",
            viewId = null,
            text = null,
            x = 960f,
            y = 320f,
            screenWidth = 1080,
            screenHeight = 2400,
            forceCoordinateOnly = true,
            activityKeywords = listOf("AppBrandUI"),
            timestampMs = 11223L
        )

        assertEquals("com.tencent.mm", miniRule.packageName)
        assertEquals(listOf("AppBrandUI"), miniRule.activityKeywords)
        assertTrue(miniRule.name.contains("微信·小程序"))

        // 旧版 JSON 不含 activityKeywords 字段时仍可正常解析
        val legacyJson = """
            {
              "version": 1,
              "updatedAt": "2026-12-11",
              "rules": [
                {
                  "id": "legacy_rule",
                  "name": "旧规则",
                  "packageName": "tv.danmaku.bili",
                  "texts": ["跳过"]
                }
              ]
            }
        """.trimIndent()
        val parsed = DefaultRulesProvider.parseAndValidate(legacyJson)
        assertTrue(parsed.isSuccess)
        assertTrue(parsed.getOrThrow().rules.first().activityKeywords.isEmpty())
    }
}
