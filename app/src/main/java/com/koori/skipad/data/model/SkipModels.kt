package com.koori.skipad.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class RuleMatchType {
    EXACT_RULE,
    GENERIC_KEYWORD
}

@Serializable
enum class SkipActionChannel {
    NODE_ACTION_CLICK,
    PARENT_ACTION_CLICK,
    GESTURE_CLICK
}

@Serializable
data class RelativePoint(
    val xRatio: Float,
    val yRatio: Float
)

@Serializable
data class ExactSkipRule(
    val id: String,
    val name: String,
    val packageName: String,
    val activityKeywords: List<String> = emptyList(),
    val viewIds: List<String> = emptyList(),
    val texts: List<String> = emptyList(),
    val relativePoint: RelativePoint? = null,
    val delayMs: Long = 0L,
    val enabled: Boolean = true
)

@Serializable
data class RulesConfig(
    val version: Int = 1,
    val updatedAt: String = "",
    val rules: List<ExactSkipRule> = emptyList()
)

@Serializable
data class SkipLogEntry(
    val id: String,
    val timestampMs: Long,
    val packageName: String,
    val appName: String,
    val matchedText: String,
    val matchType: RuleMatchType,
    val ruleName: String,
    val actionChannel: SkipActionChannel
)

data class SkipStats(
    val totalSkipCount: Int = 0,
    val todaySkipCount: Int = 0,
    val lastSkipDate: String = ""
)

data class AppSettings(
    val serviceEnabledByUser: Boolean = true,
    val genericKeywordEnabled: Boolean = true,
    val detectionWindowMs: Long = 4500L,
    val whitelistPackages: Set<String> = emptySet(),
    val hotResumeDetectionEnabled: Boolean = true,
    val wechatMiniProgramSkipEnabled: Boolean = true,
    val showToastOnSkip: Boolean = false,
    val elderModeEnabled: Boolean = false
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String
)

data class CapturedTargetInfo(
    val packageName: String,
    val appName: String,
    val activityScope: String? = null,
    val viewId: String?,
    val text: String?,
    val xRatio: Float,
    val yRatio: Float,
    val ruleId: String,
    val capturedAtMs: Long
)

data class RomVendorGuide(
    val vendorName: String,
    val accessibilityPathHint: String,
    val keepAliveHint: String
)
