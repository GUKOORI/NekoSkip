package com.koori.skipad.data

import android.content.Context
import com.koori.skipad.data.model.ExactSkipRule
import com.koori.skipad.data.model.RelativePoint
import com.koori.skipad.data.model.RulesConfig
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object DefaultRulesProvider {

    val jsonFormat: Json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
        isLenient = true
    }

    private const val ASSET_FILE_NAME = "default_rules.json"

    fun loadDefaultRulesJson(context: Context): String {
        return runCatching {
            context.assets.open(ASSET_FILE_NAME).bufferedReader().use { it.readText() }
        }.getOrElse {
            jsonFormat.encodeToString(fallbackConfig())
        }
    }

    fun parseAndValidate(rawJson: String): Result<RulesConfig> {
        return runCatching {
            val config = jsonFormat.decodeFromString<RulesConfig>(rawJson)
            config.rules.forEachIndexed { index, rule ->
                require(rule.id.isNotBlank()) { "第 ${index + 1} 条规则缺少 id" }
                require(rule.packageName.isNotBlank()) { "规则 ${rule.id} 缺少 packageName" }
                val hasMatcher = rule.viewIds.isNotEmpty() ||
                    rule.texts.isNotEmpty() ||
                    rule.relativePoint != null
                require(hasMatcher) { "规则 ${rule.id} 至少需要配置 viewIds、texts 或 relativePoint 之一" }
                rule.relativePoint?.let { pt ->
                    require(pt.xRatio in 0f..1f && pt.yRatio in 0f..1f) {
                        "规则 ${rule.id} 的 relativePoint 坐标必须在 0.0 ~ 1.0 之间"
                    }
                }
                require(rule.delayMs in 0L..8000L) {
                    "规则 ${rule.id} 的 delayMs 必须在 0 ~ 8000ms 之间"
                }
            }
            config
        }
    }

    fun encodePretty(config: RulesConfig): String = jsonFormat.encodeToString(config)

    private fun fallbackConfig(): RulesConfig = RulesConfig(
        version = 1,
        updatedAt = "2026-12-11",
        rules = listOf(
            ExactSkipRule(
                id = "bili_splash",
                name = "哔哩哔哩开屏跳过（示例）",
                packageName = "tv.danmaku.bili",
                viewIds = listOf("tv.danmaku.bili:id/count_down", "tv.danmaku.bili:id/skip_tv"),
                texts = listOf("跳过")
            ),
            ExactSkipRule(
                id = "demo_coord_fallback",
                name = "无节点广告坐标兜底（示例-默认关闭）",
                packageName = "com.example.canvas.splash",
                relativePoint = RelativePoint(xRatio = 0.88f, yRatio = 0.08f),
                delayMs = 300L,
                enabled = false
            )
        )
    )
}
