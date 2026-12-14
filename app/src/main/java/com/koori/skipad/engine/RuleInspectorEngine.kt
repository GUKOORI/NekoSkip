package com.koori.skipad.engine

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.koori.skipad.data.model.ExactSkipRule
import com.koori.skipad.data.model.RelativePoint
import java.util.ArrayDeque
import kotlin.math.roundToInt

/**
 * 悬浮抓点器专用拾取引擎：
 * 1. 根据准星绝对屏幕坐标 (x, y) 反查最深/面积最小且含有效信息的无障碍节点；
 * 2. 自动构建可直接生效的 ExactSkipRule（优先 viewId/text，无节点或指定纯坐标模式时生成 relativePoint）。
 */
object RuleInspectorEngine {

    private const val MAX_INSPECT_NODES = 800
    private const val MAX_INSPECT_DEPTH = 32
    private const val MAX_CAPTURED_TEXT_LEN = 18

    data class InspectedNodeSnapshot(
        val packageName: String,
        val viewId: String?,
        val text: String?,
        val bounds: Rect
    )

    fun findBestNodeAtPoint(
        candidateRoots: List<Pair<String, AccessibilityNodeInfo>>,
        x: Int,
        y: Int
    ): InspectedNodeSnapshot? {
        var bestSnapshot: InspectedNodeSnapshot? = null
        var bestScore = Long.MAX_VALUE

        for ((rootPkg, rootNode) in candidateRoots) {
            val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
            queue.add(rootNode to 0)
            var visited = 0

            while (queue.isNotEmpty() && visited < MAX_INSPECT_NODES) {
                val (node, depth) = queue.removeFirst()
                visited++

                val rect = Rect()
                node.getBoundsInScreen(rect)
                val containsPoint = rect.width() > 0 && rect.height() > 0 && rect.contains(x, y)
                if (!containsPoint) {
                    // 某些自定义父容器 bounds 可能比子节点小，深度 <= 4 时仍允许往下探索
                    if (depth <= 4) {
                        enqueueChildren(node, depth, queue)
                    }
                    continue
                }

                if (node.isVisibleToUser) {
                    val viewId = node.viewIdResourceName?.trim()?.takeIf { it.isNotEmpty() }
                    val text = extractCleanText(node)
                    val area = rect.width().toLong() * rect.height().toLong()
                    val hasRichSignal = (viewId != null || text != null)

                    // 优先有 viewId / text 的最小控件；其次退化为最小可点击控件
                    val priorityPenalty = when {
                        viewId != null && text != null -> 0L
                        viewId != null -> 1_000_000L
                        text != null -> 2_000_000L
                        node.isClickable -> 50_000_000L
                        else -> 500_000_000L
                    }
                    val score = priorityPenalty + area
                    if (hasRichSignal || node.isClickable) {
                        if (score < bestScore) {
                            bestScore = score
                            val nodePkg = node.packageName?.toString()?.takeIf { it.isNotBlank() }
                                ?: rootPkg
                            bestSnapshot = InspectedNodeSnapshot(
                                packageName = nodePkg,
                                viewId = viewId,
                                text = text,
                                bounds = rect
                            )
                        }
                    }
                }

                if (depth < MAX_INSPECT_DEPTH) {
                    enqueueChildren(node, depth, queue)
                }
            }
        }
        return bestSnapshot
    }

    /**
     * 纯 Kotlin 规则构造器（支持 JVM 单元测试）。
     */
    fun buildCapturedRule(
        packageName: String,
        appName: String,
        viewId: String?,
        text: String?,
        x: Float,
        y: Float,
        screenWidth: Int,
        screenHeight: Int,
        forceCoordinateOnly: Boolean,
        activityKeywords: List<String> = emptyList(),
        timestampMs: Long = System.currentTimeMillis()
    ): ExactSkipRule {
        val safeW = screenWidth.coerceAtLeast(1)
        val safeH = screenHeight.coerceAtLeast(1)
        val xRatio = roundToThreeDecimals((x / safeW.toFloat()).coerceIn(0.005f, 0.995f))
        val yRatio = roundToThreeDecimals((y / safeH.toFloat()).coerceIn(0.005f, 0.995f))

        val cleanViewId = if (forceCoordinateOnly) null else viewId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanText = if (forceCoordinateOnly) {
            null
        } else {
            text?.let { AdRuleMatcher.normalizeText(it) }
                ?.takeIf { it.isNotEmpty() && it.length <= MAX_CAPTURED_TEXT_LEN }
        }
        val cleanActivityKeywords = activityKeywords
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val useCoordinate = forceCoordinateOnly || (cleanViewId == null && cleanText == null)
        val sanitizedPkg = packageName.replace(Regex("""[^a-zA-Z0-9_]"""), "_").take(28)
        val suffix = (timestampMs % 100_000L).toString().padStart(5, '0')
        val modeTag = if (useCoordinate) "坐标抓点" else "节点抓点"

        return ExactSkipRule(
            id = "cap_${sanitizedPkg}_$suffix",
            name = "$appName（$modeTag）",
            packageName = packageName,
            activityKeywords = cleanActivityKeywords,
            viewIds = listOfNotNull(cleanViewId),
            texts = listOfNotNull(cleanText),
            relativePoint = if (useCoordinate) RelativePoint(xRatio, yRatio) else null,
            delayMs = if (useCoordinate) 250L else 0L,
            enabled = true
        )
    }

    fun roundToThreeDecimals(value: Float): Float {
        return (value * 1000f).roundToInt() / 1000f
    }

    private fun enqueueChildren(
        node: AccessibilityNodeInfo,
        depth: Int,
        queue: ArrayDeque<Pair<AccessibilityNodeInfo, Int>>
    ) {
        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            queue.addLast(child to (depth + 1))
        }
    }

    private fun extractCleanText(node: AccessibilityNodeInfo): String? {
        val raw = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        val normalized = AdRuleMatcher.normalizeText(raw)
        return normalized.takeIf { it.isNotEmpty() && it.length <= MAX_CAPTURED_TEXT_LEN }
    }
}
