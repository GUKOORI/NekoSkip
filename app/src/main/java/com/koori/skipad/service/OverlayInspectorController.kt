package com.koori.skipad.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * 基于 TYPE_ACCESSIBILITY_OVERLAY 的轻量级双窗口悬浮抓点准星器：
 * - 无需单独申请 SYSTEM_ALERT_WINDOW 悬浮窗权限；
 * - 独立 68dp 十字准星 + 可拖拽控制胶囊，屏幕其余区域完全透传触摸；
 * - 开启抓点器期间，无障碍服务自动暂停自动跳过，方便从容对准硬碴广告按钮。
 */
class OverlayInspectorController(
    private val context: Context,
    private val onCaptureRequested: (screenX: Int, screenY: Int, forceCoordinateOnly: Boolean) -> Unit,
    private val onClosed: () -> Unit
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var crosshairView: CrosshairTargetView? = null
    private var crosshairParams: WindowManager.LayoutParams? = null

    private var panelView: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var statusLabel: TextView? = null

    val isShowing: Boolean
        get() = crosshairView != null && panelView != null

    fun show(screenWidth: Int, screenHeight: Int): Boolean {
        if (isShowing) return true
        return runCatching {
            val targetSizePx = dp(68)
            val initialX = (screenWidth * 0.80f).toInt().coerceAtLeast(0)
            val initialY = (screenHeight * 0.14f).toInt().coerceAtLeast(dp(48))

            val targetParams = createOverlayLayoutParams(
                width = targetSizePx,
                height = targetSizePx,
                x = initialX,
                y = initialY
            )
            val targetView = CrosshairTargetView(context).apply {
                attachDragListener(this, targetParams)
            }

            val controlParams = createOverlayLayoutParams(
                width = WindowManager.LayoutParams.WRAP_CONTENT,
                height = WindowManager.LayoutParams.WRAP_CONTENT,
                x = dp(16),
                y = (screenHeight * 0.72f).toInt().coerceAtLeast(dp(180))
            )
            val controlPanel = buildControlPanel(controlParams)

            windowManager.addView(targetView, targetParams)
            windowManager.addView(controlPanel, controlParams)

            crosshairView = targetView
            crosshairParams = targetParams
            panelView = controlPanel
            panelParams = controlParams
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to show accessibility overlay inspector", err)
            hide(notifyClosed = false)
        }.getOrDefault(false)
    }

    fun updateStatusHint(hint: String) {
        statusLabel?.post {
            statusLabel?.text = hint
        }
    }

    fun hide(notifyClosed: Boolean = true) {
        crosshairView?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
        }
        panelView?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
        }
        crosshairView = null
        crosshairParams = null
        panelView = null
        panelParams = null
        statusLabel = null
        if (notifyClosed) {
            onClosed()
        }
    }

    private fun triggerCapture(forceCoordinateOnly: Boolean) {
        val target = crosshairView ?: return
        val location = IntArray(2)
        target.getLocationOnScreen(location)
        val centerX = location[0] + target.width / 2
        val centerY = location[1] + target.height / 2
        onCaptureRequested(centerX, centerY, forceCoordinateOnly)
    }

    private fun createOverlayLayoutParams(
        width: Int,
        height: Int,
        x: Int,
        y: Int
    ): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }
    }

    private fun buildControlPanel(params: WindowManager.LayoutParams): LinearLayout {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padH = dp(12)
            val padV = dp(10)
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E616211E"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#668CD5C6"))
            }
            elevation = dp(6).toFloat()
        }

        val header = TextView(context).apply {
            text = "🎯 拖动红圈对准按钮 · 已暂停自动跳过"
            setTextColor(Color.parseColor("#E0F2EE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(2), 0, dp(2), dp(8))
            attachDragListener(this, params, root)
        }
        statusLabel = header
        root.addView(header)

        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        buttonRow.addView(
            createChipButton(
                label = "智能抓点",
                bgHex = "#0F6B5E",
                textHex = "#FFFFFF"
            ) {
                triggerCapture(forceCoordinateOnly = false)
            }
        )

        buttonRow.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), 1)
        })

        buttonRow.addView(
            createChipButton(
                label = "纯坐标",
                bgHex = "#33546D",
                textHex = "#FFFFFF"
            ) {
                triggerCapture(forceCoordinateOnly = true)
            }
        )

        buttonRow.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), 1)
        })

        buttonRow.addView(
            createChipButton(
                label = "关闭",
                bgHex = "#5A2A2A",
                textHex = "#FFDAD6"
            ) {
                hide(notifyClosed = true)
            }
        )

        root.addView(buttonRow)
        return root
    }

    private fun createChipButton(
        label: String,
        bgHex: String,
        textHex: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            val padH = dp(12)
            val padV = dp(7)
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(10).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(
        handleView: View,
        params: WindowManager.LayoutParams,
        movedView: View = handleView
    ) {
        var startX = 0
        var startY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        handleView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > 3 || abs(dy) > 3) {
                        moved = true
                    }
                    params.x = startX + dx
                    params.y = startY + dy
                    runCatching { windowManager.updateViewLayout(movedView, params) }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    moved
                }

                else -> false
            }
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    /**
     * 半透明十字瞄准准星：外圈鲜红高亮，中心精准镂空十字点。
     */
    private class CrosshairTargetView(context: Context) : View(context) {

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#33FF3B30")
            style = Paint.Style.FILL
        }

        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EEFF3B30")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }

        private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFFFFFF")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }

        private val centerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFF3B30")
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = (minOf(width, height) / 2f) - 8f

            canvas.drawCircle(cx, cy, radius, fillPaint)
            canvas.drawCircle(cx, cy, radius, ringPaint)

            // 十字准线
            val lineLen = radius * 0.72f
            val gap = 8f
            canvas.drawLine(cx - lineLen, cy, cx - gap, cy, crossPaint)
            canvas.drawLine(cx + gap, cy, cx + lineLen, cy, crossPaint)
            canvas.drawLine(cx, cy - lineLen, cx, cy - gap, crossPaint)
            canvas.drawLine(cx, cy + gap, cx, cy + lineLen, crossPaint)

            // 中心红点
            canvas.drawCircle(cx, cy, 4.5f, centerDotPaint)
        }
    }

    companion object {
        private const val TAG = "OverlayInspector"
    }
}
