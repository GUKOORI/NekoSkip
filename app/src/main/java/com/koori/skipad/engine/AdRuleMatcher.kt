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
 * - Level 2: 通用匹配（系统原生文本索引 + 通用关键词正则 + 主流广告 SDK 通用 viewId 兜底）
 *   所有通用匹配均强制校验防误触底线：文本 <= 12 字、可见非输入框、控件宽高均 <= 屏幕 1/3。
 */
object AdRuleMatcher {

    const val MAX_GENERIC_TEXT_LENGTH = 12
    private const val MAX_EXACT_TEXT_LENGTH = 24
    private const val MAX_TRAVERSE_NODES = 600
    private const val MAX_TRAVERSE_DEPTH = 30

    /**
     * 系统原生 findAccessibilityNodeInfosByText 快速检索种子词
     * （可穿透深层节点树，避免 BFS 截断漏掉广告 SDK 嵌套控件）
     */
    private val NATIVE_TEXT_SEEDS = listOf(
        "跳过",
        "Skip",
        "SKIP",
        "关闭广告",
        "关闭"
    )

    /**
     * 通用开屏跳过按钮正则：
     * 覆盖常见变体：
     * 跳过、跳过广告、跳过此广告、点击跳过、关闭广告、
     * 广告 | 跳过、广告 跳过、广告 3s | 跳过、
     * 3s 跳过、3s | 跳过、3秒·跳过、5 | 跳过广告、
     * 跳过 5、跳过 5s、跳过 5 秒、跳过 | 3s、跳过(3)、跳过（3s）、跳过>、
     * Skip、Skip Ad、Skip 3s、3s | Skip、3s 关闭、关闭 3s
     */
    private val GENERIC_SKIP_REGEX = Regex(
        pattern = """^(?:广告\s*[\|丨·•/\-\s]\s*)?(?:\d{1,2}\s*[sS秒]?\s*[\|丨·•/\-\s]?\s*)?(?:点击\s*)?(?:跳过(?:此?广告)?|关闭广告|skip(?:\s*ad)?)(?:\s*[\|丨·•/\(\[（【\-\s]?\s*\d{1,2}\s*[sS秒]?[\)\]）】]?)?\s*[>›»]?$""",
        option = RegexOption.IGNORE_CASE
    )

    /**
     * 仅在带有明确倒计时数字时才匹配纯“关闭”按钮（如 "3s 关闭"、"关闭 3s"、"关闭|3"），防止误点普通关闭按钮
     */
    private val COUNTDOWN_CLOSE_REGEX = Regex(
        pattern = """^(?:\d{1,2}\s*[sS秒]\s*[\|丨·•/\-\s]?\s*关闭|关闭\s*[\|丨·•/\(\[（【\-\s]?\s*\d{1,2}\s*[sS秒]?[\)\]）】]?)$""",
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
        "跳过检测",
        "跳过认证",
        "跳过注册",
        "后可跳过",
        "后跳过",
        "后可关闭",
        "后关闭",
        "秒后",
        "s后",
        "退出小程序",
        "关闭小程序",
        "重新进入小程序",
        "skip login",
        "skip intro",
        "skip setup",
        "skip step"
    )

    /**
     * 小众 App 常见聚合/第三方广告 SDK（穿山甲、优量汇、快手、TopOn、百青藤、SigMob 等）
     * 的高置信度开屏跳过按钮 viewId 关键词（需同时满足可见 + 尺寸 <= 屏幕 1/3）
     */
    private val GENERIC_AD_SDK_VIEW_ID_TOKENS = listOf(
        "tt_splash_skip",
        "tt_splash_top_skip",
        "ksad_splash_skip",
        "ksad_skip_view",
        "anythink_myoffer_splash_skip",
        "gdt_splash_skip",
        "splash_skip_btn",
        "splash_skip_view",
        "splash_skip_tv",
        "ad_skip_btn",
        "ad_skip_view",
        "btn_splash_skip",
        "tv_splash_skip",
        "iv_splash_skip",
        "ms_skipview",
        "beizi_skip",
        "sig_ad_close",
        "wind_skip"
    )

    sealed class MatchResult {
        abstract val matchType: RuleMatchType
        abstract val ruleName: String
        abstract val matchedText: String
        abstract val preferGesture: Boolean

        data class NodeTarget(
            val node: AccessibilityNodeInfo,
            val bounds: Rect,
            override val matchType: RuleMatchType,
            override val ruleName: String,
            override val matchedText: String,
            override val preferGesture: Boolean = false
        ) : MatchResult()

        data class CoordinateTarget(
            val x: Float,
            val y: Float,
            override val matchType: RuleMatchType,
            override val ruleName: String,
            override val matchedText: String,
            override val preferGesture: Boolean = true
        ) : MatchResult()
    }

    fun findMatch(
        rootNode: AccessibilityNodeInfo,
        packageName: String,
        exactRules: List<ExactSkipRule>,
        genericKeywordEnabled: Boolean,
        screenWidth: Int,
        screenHeight: Int,
        sessionElapsedMs: Long,
        currentWindowClass: String? = null,
        allowGenericScan: Boolean = true,
        isMiniProgramContext: Boolean = false
    ): MatchResult? {
        if (screenWidth <= 0 || screenHeight <= 0) return null

        // Level 1: JSON 精准规则优先
        val exactMatch = matchExactRules(
            rootNode = rootNode,
            packageName = packageName,
            rules = exactRules,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            sessionElapsedMs = sessionElapsedMs,
            currentWindowClass = currentWindowClass,
            isMiniProgramContext = isMiniProgramContext
        )
        if (exactMatch != null) return exactMatch

        // Level 2: 通用关键词正则 + 广告 SDK 通用 viewId 兜底
        if (!genericKeywordEnabled || !allowGenericScan) return null
        return matchGeneric(
            rootNode = rootNode,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            isMiniProgramContext = isMiniProgramContext
        )
    }

    private fun matchExactRules(
        rootNode: AccessibilityNodeInfo,
        packageName: String,
        rules: List<ExactSkipRule>,
        screenWidth: Int,
        screenHeight: Int,
        sessionElapsedMs: Long,
        currentWindowClass: String?,
        isMiniProgramContext: Boolean
    ): MatchResult? {
        val packageRules = rules.filter {
            it.enabled &&
                it.packageName == packageName &&
                matchesActivityKeywords(it.activityKeywords, currentWindowClass)
        }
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
                            matchedText = label,
                            preferGesture = isMiniProgramContext || isAdSdkNode(node)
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
                            matchedText = text,
                            preferGesture = isMiniProgramContext || isAdSdkNode(node)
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

    private fun matchGeneric(
        rootNode: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int,
        isMiniProgramContext: Boolean
    ): MatchResult? {
        // 2.1 优先使用系统原生文本索引：无视嵌套深度和节点数上限，快速定位深层广告 SDK / 小程序 WebView 的跳过按钮
        for (seed in NATIVE_TEXT_SEEDS) {
            val candidates = runCatching {
                rootNode.findAccessibilityNodeInfosByText(seed)
            }.getOrNull().orEmpty()

            for (node in candidates) {
                val matched = evaluateGenericTextNode(node, screenWidth, screenHeight, isMiniProgramContext)
                if (matched != null) return matched
            }
        }

        // 2.2 兜底 BFS 遍历：覆盖 contentDescription、倒计时“关闭”以及无文本的广告 SDK 跳过 viewId
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(rootNode to 0)
        var visited = 0
        var sdkViewIdFallback: MatchResult.NodeTarget? = null

        while (queue.isNotEmpty() && visited < MAX_TRAVERSE_NODES) {
            val (node, depth) = queue.removeFirst()
            visited++

            val textMatched = evaluateGenericTextNode(node, screenWidth, screenHeight, isMiniProgramContext)
            if (textMatched != null) return textMatched

            if (sdkViewIdFallback == null) {
                val viewId = node.viewIdResourceName
                if (isGenericAdSdkSkipViewId(viewId)) {
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    val isEditable = isNodeEditable(node)
                    if (!isEditable &&
                        isVisibleOnScreen(node, rect, screenWidth, screenHeight) &&
                        isValidGenericBounds(rect.width(), rect.height(), screenWidth, screenHeight)
                    ) {
                        val shortId = viewId!!.substringAfter(":id/", viewId)
                        sdkViewIdFallback = MatchResult.NodeTarget(
                            node = node,
                            bounds = rect,
                            matchType = RuleMatchType.GENERIC_KEYWORD,
                            ruleName = "通用广告SDK节点",
                            matchedText = extractNodeText(node)?.take(MAX_GENERIC_TEXT_LENGTH) ?: shortId,
                            preferGesture = true
                        )
                    }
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
        return sdkViewIdFallback
    }

    private fun evaluateGenericTextNode(
        node: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int,
        isMiniProgramContext: Boolean
    ): MatchResult.NodeTarget? {
        val text = extractNodeText(node) ?: return null
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!isCenterInsideScreen(rect, screenWidth, screenHeight)) return null

        val isEditable = isNodeEditable(node)
        if (!isValidGenericCandidate(
                rawText = text,
                width = rect.width(),
                height = rect.height(),
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                isVisible = node.isVisibleToUser,
                isEditable = isEditable
            )
        ) {
            return null
        }

        return MatchResult.NodeTarget(
            node = node,
            bounds = rect,
            matchType = RuleMatchType.GENERIC_KEYWORD,
            ruleName = if (isMiniProgramContext) "微信小程序通用规则" else "通用关键词规则",
            matchedText = normalizeText(text),
            preferGesture = isMiniProgramContext || isAdSdkNode(node)
        )
    }

    fun matchesActivityKeywords(
        activityKeywords: List<String>,
        currentWindowClass: String?
    ): Boolean {
        val cleaned = activityKeywords.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return true
        val current = currentWindowClass?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return cleaned.any { keyword -> current.contains(keyword, ignoreCase = true) }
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

        return GENERIC_SKIP_REGEX.matches(normalized) || COUNTDOWN_CLOSE_REGEX.matches(normalized)
    }

    fun isGenericAdSdkSkipViewId(viewIdResourceName: String?): Boolean {
        if (viewIdResourceName.isNullOrBlank()) return false
        val lower = viewIdResourceName.lowercase()
        return GENERIC_AD_SDK_VIEW_ID_TOKENS.any { lower.contains(it) }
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

    private fun isAdSdkNode(node: AccessibilityNodeInfo): Boolean {
        val id = node.viewIdResourceName?.lowercase().orEmpty()
        return id.contains("tt_splash") ||
            id.contains("ksad_") ||
            id.contains("gdt_") ||
            id.contains("anythink_") ||
            id.contains("beizi_") ||
            id.contains("sig_")
    }

    private fun isNodeEditable(node: AccessibilityNodeInfo): Boolean {
        return node.isEditable ||
            node.className?.toString()?.contains("EditText", ignoreCase = true) == true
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
