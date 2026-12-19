package com.dsh.mobile.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.dsh.mobile.Prefs
import com.dsh.mobile.R

/**
 * 卡片容器：默认是“玻璃质感”的深色卡面；
 * 打开液态玻璃后才启用流动高光、折射描边等更重的合成效果。
 */
class GlassCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : FrameLayout(context, attrs, defStyle) {

    private val radius = 22f * resources.displayMetrics.density

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * resources.displayMetrics.density
    }
    private val innerLightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * resources.displayMetrics.density
    }

    private val rect = RectF()
    private var phase = 0f
    private var animator: ValueAnimator? = null
    private var lastInvalidate = 0L

    private var glass: Boolean = Prefs.glassEnabled

    init {
        setWillNotDraw(false)
        clipToPadding = false
        rimPaint.color = 0x1FFFFFFF
        innerLightPaint.color = 0x0DFFFFFF
        fillPaint.isDither = true
        syncAnimation()
    }

    fun setGlass(enabled: Boolean) {
        if (glass == enabled) return
        glass = enabled
        syncAnimation()
        invalidate()
    }

    private fun syncAnimation() {
        // 低配机（核心 ≤ 4）直接不跑流动高光：每张卡每帧 invalidate 会把主线程吃干净
        if (Prefs.lowPower) {
            animator?.pause()
            phase = 0f
            return
        }
        if (glass) {
            if (animator == null) {
                animator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 4600L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        phase = it.animatedValue as Float
                        // 高光不需要 60fps，50ms 一次足够，省下来的预算给真正要滑动的列表
                        val now = System.currentTimeMillis()
                        if (now - lastInvalidate >= 50) {
                            lastInvalidate = now
                            invalidate()
                        }
                    }
                    start()
                }
            } else animator?.resume()
        } else {
            animator?.pause()
            phase = 0f
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
        animator = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncAnimation()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF1A1E29.toInt(), 0xFF101319.toInt(), 0xFF0C0F15.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val r = radius
        canvas.drawRoundRect(rect, r, r, fillPaint)

        if (glass) {
            // 流动高光：一条宽度约 35% 的斜向亮带，随 phase 从左扫到右
            val w = width.toFloat()
            val h = height.toFloat()
            val bandW = w * 0.42f
            val cx = -bandW + (w + bandW * 2f) * phase
            val sheen = LinearGradient(
                cx - bandW, 0f, cx + bandW, h * 0.9f,
                intArrayOf(0x00FFFFFF, 0x14FFFFFF, 0x22FFFFFF, 0x14FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.32f, 0.5f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
            sheenPaint.shader = sheen
            canvas.drawRoundRect(rect, r, r, sheenPaint)

            // 顶部折射亮边 + 内层柔光边
            val topGlow = LinearGradient(
                0f, 0f, 0f, h * 0.5f,
                intArrayOf(0x33FFFFFF, 0x00FFFFFF),
                null, Shader.TileMode.CLAMP
            )
            rimPaint.shader = topGlow
            canvas.drawRoundRect(
                RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f), r, r, rimPaint
            )
            rimPaint.shader = null
            canvas.drawRoundRect(RectF(1.5f, 1.5f, w - 1.5f, h - 1.5f), r, r, innerLightPaint)
        } else {
            canvas.drawRoundRect(rect, r, r, rimPaint)
        }

        // 左侧一条极淡的纵向渐隐，让卡片更像一整块玻璃而不是纯色块
        val accent = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            intArrayOf(0x334EE3C1, 0x008B6CFF),
            null, Shader.TileMode.CLAMP
        )
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = accent
            strokeWidth = 2f * resources.displayMetrics.density
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(r * 0.35f, r * 1.1f, r * 0.35f, height - r * 1.1f, accentPaint)
    }
}