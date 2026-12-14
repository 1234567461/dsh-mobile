package com.dsh.mobile.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import kotlin.math.min
import kotlin.math.sin

/**
 * 启动页的「>_」标识动画：描边书写 + 光标闪烁 + 呼吸光晕。
 * 全部用 Canvas 画，不依赖任何图片和第三方动画库，冷启动也不会掉帧。
 */
class SplashView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** 动画总时长（毫秒），到点后回调 onFinished */
    var totalMs: Long = 1650L

    var onFinished: (() -> Unit)? = null

    private val chevron = Path()
    private val caret = Path()
    private val measure = PathMeasure()
    private val seg = Path()

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
        strokeCap = Paint.Cap.ROUND
    }
    private val bgLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x14FFFFFF
        strokeCap = Paint.Cap.ROUND
    }

    private var startAt = 0L
    private var running = false
    private var done = false

    private val cb = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            if (startAt == 0L) startAt = System.nanoTime() / 1_000_000
            invalidate()
            val elapsed = System.nanoTime() / 1_000_000 - startAt
            if (!done && elapsed >= totalMs) {
                done = true
                onFinished?.invoke()
            }
            if (elapsed < totalMs + 400) {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        startAt = System.nanoTime() / 1_000_000
        Choreographer.getInstance().postFrameCallback(cb)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(cb)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 单调时钟，和 startAt 同一时间基准
        val time = if (startAt == 0L) 0f
        else ((System.nanoTime() / 1_000_000 - startAt).toFloat()).coerceAtLeast(0f)

        val cx = w / 2f
        val cy = h / 2f - h * 0.04f
        val unit = min(w, h) / 108f * 1.55f

        val appear = (time / 320f).coerceIn(0f, 1f)
        val ease = appear * appear * (3f - 2f * appear)

        // 呼吸光晕
        val pulse = 0.92f + 0.08f * sin(time / 700f)
        glowPaint.shader = RadialGradient(
            cx, cy, 74f * unit * pulse,
            intArrayOf(0x334EE3C1, 0x1A8B6CFF, 0x00000000),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, 74f * unit * pulse, glowPaint)

        // 外圈弧：缓慢自转
        ringPaint.color = 0x2E7DD3FC
        ringPaint.strokeWidth = 1.2f * unit
        val rotate = time / 12f
        canvas.save()
        canvas.rotate(rotate, cx, cy)
        canvas.drawArc(
            cx - 58f * unit, cy - 58f * unit,
            cx + 58f * unit, cy + 58f * unit,
            20f, 130f, false, ringPaint
        )
        canvas.drawArc(
            cx - 58f * unit, cy - 58f * unit,
            cx + 58f * unit, cy + 58f * unit,
            200f, 90f, false, ringPaint
        )
        canvas.restore()

        // 整体入场：0.92 → 1.0 轻微放大
        val scale = 0.92f + 0.08f * ease
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        canvas.translate(-40f * unit, -34f * unit)

        // chevron 描边书写（180ms → 780ms）
        chevron.reset()
        chevron.moveTo(0f, 0f)
        chevron.lineTo(22f * unit, 17f * unit)
        chevron.lineTo(0f, 34f * unit)
        measure.setPath(chevron, false)
        val pChev = ((time - 180f) / 600f).coerceIn(0f, 1f)
        val pe = pChev * pChev * (3f - 2f * pChev)

        strokePaint.strokeWidth = 8.5f * unit
        strokePaint.color = 0xFF5FE8CF.toInt()
        strokePaint.alpha = (255 * ease).toInt().coerceIn(0, 255)
        if (pe > 0f) {
            seg.reset()
            measure.getSegment(0f, measure.length * pe, seg, true)
            canvas.drawPath(seg, strokePaint)
        }

        // 光标横条：700ms 后写出，之后 520ms 一个周期闪
        val pCaret = ((time - 700f) / 200f).coerceIn(0f, 1f)
        if (pCaret > 0f) {
            caret.reset()
            caret.moveTo(29f * unit, 34f * unit)
            caret.lineTo(38f * unit, 34f * unit)
            measure.setPath(caret, false)
            seg.reset()
            measure.getSegment(0f, measure.length * pCaret, seg, true)
            val blink = if (time > 900f) {
                val phase = ((time - 900f) % 520f) / 520f
                // 前 60% 亮，后 40% 灭，带一点渐变过渡
                when {
                    phase < 0.55f -> 1f
                    phase < 0.65f -> (1f - (phase - 0.55f) / 0.1f)
                    phase < 0.9f -> 0f
                    else -> (phase - 0.9f) / 0.1f
                }
            } else 1f
            strokePaint.color = 0xFF8EE9FF.toInt()
            strokePaint.alpha = (255 * ease * blink).toInt().coerceIn(0, 255)
            canvas.drawPath(seg, strokePaint)
        }

        canvas.restore()

        // 底部一条极细的进度线，跟着 totalMs 走
        val prog = (time / totalMs).coerceIn(0f, 1f)
        val lineY = h - h * 0.16f
        val half = w * 0.14f
        val stroke = 2f * unit
        glowPaint.shader = LinearGradient(
            cx - half, lineY, cx + half, lineY,
            intArrayOf(0x004EE3C1, 0xFF4EE3C1.toInt(), 0x008B6CFF),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        bgLinePaint.strokeWidth = stroke
        canvas.drawLine(cx - half, lineY, cx + half, lineY, bgLinePaint)
        strokePaint.strokeWidth = stroke
        canvas.drawLine(cx - half, lineY, cx - half + 2 * half * prog, lineY, glowPaint)
    }
}
