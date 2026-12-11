package com.koori.skipad.engine

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.koori.skipad.data.model.ExactSkipRule
import com.koori.skipad.data.model.RuleMatchType
import java.util.ArrayDeque
import java.util.Locale

/**
 * 两级广告跳过规则匹配引擎：
 * - Level 1: JSON 精准规则（packageName + viewId / text / 相对坐标）
 * - Level 2: 通用关键词正则（跳过 / Skip 等）+ 严格防误触校验（文本 <= 12，宽高 <= 屏幕 1/3）
 */
object AdRuleMatcher {

    const val MAX_GENERIC_TEXT_LENGTH = 12
    private const val MAX_EXACT_TEXT_LENGTH = 24
    private const val MAX_TRAVERSE_NODES = 260
    private const val MAX_TRAVERSE_DEPTH = 18

    /**
     * 通用开屏跳过按钮正则：
     * 覆盖常见形态：跳过、跳过广告、点击跳过、关闭广告、3s 跳过、跳过 5、5秒跳过、Skip、Skip Ad、Skip 3s
     */
    private val GENERIC_SKIP_REGEX = Regex(
        pattern = """^(?:\d{1,2}\s*[sS秒]?\s*)?(?:点击\s*)?(?:跳过(?:广告)?|关闭广告|skip(?:\s*ad)?)(?:\s*[\|·•/\(\[]?\s*\d{1,2}\s*[sS秒]?[\)\]]?)?$""",
        option = RegexOption.IGNORE_CASE
    )

    /**
     * 常见非广告“跳过”误触词黑名单
     */
    private val EXCLUDED_PHRASES = listOf(
        "跳过此步",
        "跳过登录",
        "跳过引导",
        "跳过绑定",
        "跳过设置",
        "跳过更新",
        "跳过片头",
        "跳过片尾",
        "跳过开头",
        "跳过验证",
        "跳过实名",
        "跳过权限",
        "跳过教程",
        "skip login",
        "skip intro",
        "skip setup"
    )

    sealed class MatchResult {
        abstract val matchType: RuleMatchType
        abstract val ruleName: String
        abstract val matchedText: String

        data class NodeTarget(
            val node: AccessibilityNodeInfo,
            val bounds: Rect,
            override val matchType: RuleMatchType,
            override val ruleName: String,
            override val matchedText: String
        ) : MatchResult()

        data class CoordinateTarget(
            val x: Float,
            val y: Float,
            override val matchType: RuleMatchType,
            override val ruleName: String,
            override val matchedText: String
        ) : MatchResult()
    }

    fun findMatch(
        rootNode: AccessibilityNodeInfo,
        packageName: String,
        exactRules: List<ExactSkipRule>,
        genericKeywordEnabled: Boolean,
        screenWidth: Int,
        screenHeight: Int,
        sessionElapsedMs: Long
    ): MatchResult? {
        if (screenWidth <= 0 || screenHeight <= 0) return null

        // Level 1: JSON 精准规则优先
        val exactMatch = matchExactRules(
            rootNode = rootNode,
            packageName = packageName,
            rules = exactRules,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            sessionElapsedMs = sessionElapsedMs
        )
        if (exactMatch != null) return exactMatch

        // Level 2: 通用关键词正则 + 防误触校验
        if (!genericKeywordEnabled) return null
        return matchGenericKeyword(
            rootNode = rootNode,
            screenWidth = screenWidth,
            screenHeight = screenHeight
        )
    }

    private fun matchExactRules(
        rootNode: AccessibilityNodeInfo,
        packageName: String,
        rules: List<ExactSkipRule>,
        screenWidth: Int,
        screenHeight: Int,
        sessionElapsedMs: Long
    ): MatchResult? {
        val packageRules = rules.filter { it.enabled && it.packageName == packageName }
        if (packageRules.isEmpty()) return null

        for (rule in packageRules) {
            if (sessionElapsedMs < rule.delayMs) continue

            // 1.1 按 viewId 精准定位
            for (rawId in rule.viewIds) {
                val fullId = normalizeViewId(packageName, rawId) ?: continue
                val nodes = runCatching {
                    rootNode.findAccessibilityNodeInfosByViewId(fullId)
                }.getOrNull().orEmpty()

                for (node in nodes) {
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    if (isVisibleOnScreen(node, rect, screenWidth, screenHeight)) {
                        val label = extractNodeText(node)?.take(MAX_EXACT_TEXT_LENGTH) ?: fullId
                        return MatchResult.NodeTarget(
                            node = node,
                            bounds = rect,
                            matchType = RuleMatchType.EXACT_RULE,
                            ruleName = rule.name,
                            matchedText = label
                        )
                    }
                }
            }

            // 1.2 按精准文本定位
            for (keyword in rule.texts) {
                val trimmedKeyword = keyword.trim()
                if (trimmedKeyword.isEmpty()) continue
                val nodes = runCatching {
                    rootNode.findAccessibilityNodeInfosByText(trimmedKeyword)
                }.getOrNull().orEmpty()

                for (node in nodes) {
                    val text = extractNodeText(node) ?: continue
                    if (text.length > MAX_EXACT_TEXT_LENGTH) continue
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    if (isVisibleOnScreen(node, rect, screenWidth, screenHeight) &&
                        isValidGenericBounds(rect.width(), rect.height(), screenWidth, screenHeight)
                    ) {
                        return MatchResult.NodeTarget(
                            node = node,
                            bounds = rect,
                            matchType = RuleMatchType.EXACT_RULE,
                            ruleName = rule.name,
                            matchedText = text
                        )
                    }
                }
            }

            // 1.3 若规则显式配置了相对坐标，作为兜底手势目标
            rule.relativePoint?.let { pt ->
                val x = (pt.xRatio.coerceIn(0f, 1f) * screenWidth)
                val y = (pt.yRatio.coerceIn(0f, 1f) * screenHeight)
                return MatchResult.CoordinateTarget(
                    x = x,
                    y = y,
                    matchType = RuleMatchType.EXACT_RULE,
                    ruleName = rule.name,
                    matchedText = "相对坐标(${String.format(Locale.US, "%.2f", pt.xRatio)}, ${String.format(Locale.US, "%.2f", pt.yRatio)})"
                )
            }
        }
        return null
    }

    private fun matchGenericKeyword(
        rootNode: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int
    ): MatchResult? {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(rootNode to 0)
        var visited = 0

        while (queue.isNotEmpty() && visited < MAX_TRAVERSE_NODES) {
            val (node, depth) = queue.removeFirst()
            visited++

            val text = extractNodeText(node)
            if (text != null) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val isEditable = node.isEditable ||
                    node.className?.toString()?.contains("EditText", ignoreCase = true) == true
                val isOnScreen = isCenterInsideScreen(rect, screenWidth, screenHeight)

                if (isOnScreen && isValidGenericCandidate(
                        rawText = text,
                        width = rect.width(),
                        height = rect.height(),
                        screenWidth = screenWidth,
                        screenHeight = screenHeight,
                        isVisible = node.isVisibleToUser,
                        isEditable = isEditable
                    )
                ) {
                    return MatchResult.NodeTarget(
                        node = node,
                        bounds = rect,
                        matchType = RuleMatchType.GENERIC_KEYWORD,
                        ruleName = "通用关键词规则",
                        matchedText = normalizeText(text)
                    )
                }
            }

            if (depth < MAX_TRAVERSE_DEPTH) {
                val childCount = node.childCount
                for (i in 0 until childCount) {
                    val child = node.getChild(i) ?: continue
                    queue.addLast(child to (depth + 1))
                }
            }
        }
        return null
    }

    /**
     * 纯逻辑防误触校验函数（可直接用于 JVM 单元测试）：
     * - 文本清理后长度 <= 12
     * - 匹配开屏跳过通用正则且不在误触黑名单内
     * - 控件可见、非输入框
     * - 控件宽高 > 0 且均不超过屏幕的 1/3
     */
    fun isValidGenericCandidate(
        rawText: String?,
        width: Int,
        height: Int,
        screenWidth: Int,
        screenHeight: Int,
        isVisible: Boolean,
        isEditable: Boolean
    ): Boolean {
        if (!isVisible || isEditable) return false
        if (!isValidGenericBounds(width, height, screenWidth, screenHeight)) return false
        return isGenericSkipText(rawText)
    }

    fun isValidGenericBounds(
        width: Int,
        height: Int,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return false
        if (width <= 0 || height <= 0) return false
        return width <= screenWidth / 3 && height <= screenHeight / 3
    }

    fun isGenericSkipText(rawText: String?): Boolean {
        if (rawText.isNullOrBlank()) return false
        val normalized = normalizeText(rawText)
        if (normalized.isEmpty() || normalized.length > MAX_GENERIC_TEXT_LENGTH) return false

        val lower = normalized.lowercase()
        if (EXCLUDED_PHRASES.any { lower.contains(it) }) return false

        return GENERIC_SKIP_REGEX.matches(normalized)
    }

    fun normalizeText(raw: String): String {
        return raw.replace(Regex("""[\r\n\t]+"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    fun normalizeViewId(packageName: String, rawId: String): String? {
        val trimmed = rawId.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.contains(":id/")) trimmed else "$packageName:id/$trimmed"
    }

    private fun extractNodeText(node: AccessibilityNodeInfo): String? {
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty()) return text
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrEmpty()) return desc
        return null
    }

    private fun isVisibleOnScreen(
        node: AccessibilityNodeInfo,
        rect: Rect,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (!node.isVisibleToUser) return false
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return isCenterInsideScreen(rect, screenWidth, screenHeight)
    }

    private fun isCenterInsideScreen(rect: Rect, screenWidth: Int, screenHeight: Int): Boolean {
        val cx = rect.centerX()
        val cy = rect.centerY()
        return cx in 0..screenWidth && cy in 0..screenHeight
    }
}
