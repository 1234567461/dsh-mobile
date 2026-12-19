package com.dsh.mobile.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import com.dsh.mobile.Prefs
import com.dsh.mobile.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class PetState { IDLE, THINK, WORK, SLEEP, HAPPY, ERROR }

/**
 * 纯 Canvas 绘制的桌宠「鲸鱼娘」。
 * 不依赖任何图片资源与网络，所有动作都是本地矢量动画，因此 32/64 位机型表现一致。
 */
class PetView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var state: PetState = PetState.IDLE
        set(value) {
            if (field == value) return
            field = value
            stateStart = now()
            invalidate()
        }

    /** 0.5 = 半速（省电），1 = 正常 */
    var speedScale: Float = 1f

    /** 是否绘制气泡（悬浮窗里关掉更干净） */
    var showBubble: Boolean = true

    private val density = resources.displayMetrics.density

    /** 鲸鱼娘立绘（drawable-nodpi/pet_whale.png）；加载失败就回退到纯矢量绘制 */
    private val art: Bitmap? by lazy {
        runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.pet_whale, BitmapFactory.Options().apply {
                inScaled = false
            })
        }.getOrNull()
    }

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B2233.toInt() }
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val blushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FF8FA3 }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEAF3FF.toInt()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val path = Path()
    private val rectF = RectF()

    private var stateStart = 0L
    private var running = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            invalidate()
            // 不追满帧：低配 20fps、普通 30fps。桌宠是常驻的，60fps 纯属烧电拖机
            val delay = if (Prefs.lowPower) 50L else 33L
            Choreographer.getInstance().postFrameCallbackDelayed(this, delay)
        }
    }

    private fun now() = System.currentTimeMillis()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    fun start() {
        if (running) return
        // 不可见时不注册帧回调：页面被 hide 掉以后还每帧 invalidate，
        // 五个页面叠起来就会把主线程拖住，手感就是「卡死」。
        if (!isShown || windowVisibility != VISIBLE) return
        running = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) start() else stop()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) start() else stop()
    }

    /** 让外部（例如悬浮窗）在锁屏/后台时暂停动画 */
    fun setAnimating(on: Boolean) {
        if (on) start() else stop()
    }

    private fun t() = (now() - stateStart) / 1000f * speedScale

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 有立绘就画立绘：呼吸缩放 + 上下轻浮，看着像真的在喘气
        art?.let { a ->
            val tx = t()
            val bob = sin(tx * if (state == PetState.SLEEP) 0.9f else 1.8f) * h * 0.012f
            val breath = 1f + 0.015f * sin(tx * 2.2f)
            val side = minOf(w / a.width, h / a.height) * breath
            val dw = a.width * side
            val dh = a.height * side
            val dx = (w - dw) / 2f
            val dy = (h - dh) / 2f + bob
            canvas.save()
            if (state == PetState.ERROR) canvas.rotate(4f, w / 2f, h / 2f)
            canvas.drawBitmap(a, null, RectF(dx, dy, dx + dw, dy + dh), bodyPaint)
            canvas.restore()
            return
        }

        val box = minOf(w, h)
        val s = box / 220f
        val ox = (w - box) / 2f
        val oy = (h - box) / 2f
        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(s, s)

        val time = t()
        val bob = if (state == PetState.SLEEP) sin(time * 1.2f) * 1.6f else sin(time * 2.1f) * 3.2f

        drawGlow(canvas, time)
        canvas.save()
        canvas.translate(0f, bob)
        drawTail(canvas, time)
        drawBody(canvas, time)
        drawHead(canvas, time)
        canvas.restore()

        drawEmote(canvas, time, bob)

        canvas.restore()
    }

    private fun drawGlow(canvas: Canvas, time: Float) {
        val pulse = 0.9f + 0.1f * sin(time * 1.7f)
        glowPaint.shader = RadialGradient(
            110f, 130f, 88f * pulse,
            intArrayOf(0x3D4EE3C1, 0x1A8B6CFF, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(110f, 130f, 88f * pulse, glowPaint)
    }

    private fun drawTail(canvas: Canvas, time: Float) {
        val sway = sin(time * 1.9f) * 4f
        path.reset()
        path.moveTo(96f, 168f)
        path.cubicTo(76f, 176f, 58f, 172f, 46f, 158f + sway)
        path.cubicTo(60f, 156f + sway, 66f, 148f, 66f, 138f)
        path.cubicTo(78f, 148f, 88f, 158f, 96f, 168f)
        hairPaint.shader = LinearGradient(
            46f, 138f, 96f, 176f,
            intArrayOf(0xFF4EE3C1.toInt(), 0xFF3FB8B0.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(path, hairPaint)
        hairPaint.shader = null
    }

    private fun drawBody(canvas: Canvas, time: Float) {
        val breathe = 1f + 0.012f * sin(time * 2.1f)
        canvas.save()
        canvas.scale(breathe, 1f, 110f, 180f)

        // 连帽卫衣主体
        path.reset()
        path.moveTo(110f, 104f)
        path.cubicTo(140f, 104f, 156f, 126f, 158f, 156f)
        path.cubicTo(159f, 176f, 150f, 186f, 110f, 186f)
        path.cubicTo(70f, 186f, 61f, 176f, 62f, 156f)
        path.cubicTo(64f, 126f, 80f, 104f, 110f, 104f)
        path.close()
        bodyPaint.shader = LinearGradient(
            62f, 104f, 158f, 186f,
            intArrayOf(0xFFF7FAFF.toInt(), 0xFFD9E4F5.toInt(), 0xFFBFD5EE.toInt()),
            floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawPath(path, bodyPaint)
        bodyPaint.shader = null

        // 卫衣上的鲸鱼徽标
        linePaint.shader = LinearGradient(
            92f, 146f, 128f, 146f,
            intArrayOf(0xFF4EE3C1.toInt(), 0xFF8B6CFF.toInt()), null, Shader.TileMode.CLAMP
        )
        linePaint.strokeWidth = 3f
        canvas.drawArc(RectF(94f, 140f, 126f, 162f), 200f, 140f, false, linePaint)
        linePaint.shader = null

        // 两侧小鳍（手）
        facePaint.color = 0xFFCFE0F4.toInt()
        rectF.set(56f, 132f, 74f, 156f)
        canvas.drawOval(rectF, facePaint)
        rectF.set(146f, 132f, 164f, 156f)
        canvas.drawOval(rectF, facePaint)

        canvas.restore()
    }

    private fun drawHead(canvas: Canvas, time: Float) {
        // 头发底
        hairPaint.shader = LinearGradient(
            68f, 40f, 152f, 130f,
            intArrayOf(0xFF26305C.toInt(), 0xFF3B2F80.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(110f, 84f, 45f, hairPaint)
        hairPaint.shader = null

        // 脸
        facePaint.color = 0xFFFFE9E2.toInt()
        rectF.set(80f, 62f, 140f, 122f)
        canvas.drawOval(rectF, facePaint)

        // 刘海
        path.reset()
        path.moveTo(67f, 78f)
        path.cubicTo(72f, 44f, 96f, 32f, 112f, 34f)
        path.cubicTo(136f, 34f, 152f, 50f, 152f, 76f)
        path.cubicTo(144f, 62f, 134f, 58f, 126f, 62f)
        path.cubicTo(118f, 48f, 100f, 50f, 94f, 66f)
        path.cubicTo(86f, 58f, 74f, 64f, 67f, 78f)
        path.close()
        hairPaint.shader = LinearGradient(
            67f, 34f, 152f, 80f,
            intArrayOf(0xFF33406F.toInt(), 0xFF2A2A66.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(path, hairPaint)
        hairPaint.shader = null

        // 两侧长发
        facePaint.color = 0xFF26305C.toInt()
        rectF.set(60f, 74f, 84f, 128f)
        canvas.drawOval(rectF, facePaint)
        rectF.set(136f, 74f, 160f, 128f)
        canvas.drawOval(rectF, facePaint)

        // 头部鲸尾装饰
        path.reset()
        path.moveTo(148f, 46f)
        path.cubicTo(160f, 38f, 170f, 40f, 176f, 32f)
        path.cubicTo(174f, 44f, 168f, 50f, 158f, 52f)
        path.cubicTo(154f, 54f, 150f, 52f, 148f, 46f)
        path.close()
        hairPaint.shader = LinearGradient(
            148f, 32f, 176f, 54f,
            intArrayOf(0xFF4EE3C1.toInt(), 0xFF62C7FF.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(path, hairPaint)
        hairPaint.shader = null

        drawEyes(canvas, time)
        drawMouth(canvas, time)
    }

    private fun drawEyes(canvas: Canvas, time: Float) {
        // 眨眼：每 ~3.6s 眨一次
        val cycle = 3.6f
        val local = (time % cycle)
        val blinking = local < 0.16f
        val blinkK = if (blinking) abs(cos(local / 0.16f * Math.PI)).toFloat().coerceIn(0f, 1f) else 1f

        val closedHappy = state == PetState.HAPPY
        val closedSleep = state == PetState.SLEEP

        listOf(97f, 123f).forEach { x ->
            if (closedSleep) {
                linePaint.color = inkPaint.color
                linePaint.strokeWidth = 3f
                canvas.drawArc(RectF(x - 9f, 92f, x + 9f, 106f), 200f, 140f, false, linePaint)
            } else if (closedHappy) {
                linePaint.color = inkPaint.color
                linePaint.strokeWidth = 3.4f
                canvas.drawArc(RectF(x - 9f, 90f, x + 9f, 104f), 180f, 180f, false, linePaint)
            } else {
                rectF.set(x - 7.5f, 94f - 9f * blinkK, x + 7.5f, 94f + 9f * blinkK)
                inkPaint.alpha = 255
                canvas.drawOval(rectF, inkPaint)
                if (blinkK > 0.55f) {
                    whitePaint.alpha = 235
                    canvas.drawCircle(x - 2.6f, 90.5f, 2.6f, whitePaint)
                    whitePaint.alpha = 140
                    canvas.drawCircle(x + 2.4f, 97f, 1.5f, whitePaint)
                }
            }
        }
        whitePaint.alpha = 255

        // 思考时眼睛上移 + 眉毛
        if (state == PetState.THINK) {
            inkPaint.alpha = 90
            canvas.drawCircle(84f, 106f, 7.5f, blushPaint)
            canvas.drawCircle(136f, 106f, 7.5f, blushPaint)
            inkPaint.alpha = 255
        }
        if (state == PetState.ERROR) {
            linePaint.color = 0xFFFF6B81.toInt()
            linePaint.strokeWidth = 3f
            canvas.drawLine(86f, 80f, 102f, 85f, linePaint)
            canvas.drawLine(134f, 80f, 118f, 85f, linePaint)
        } else {
            canvas.drawCircle(84f, 108f, 7f, blushPaint)
            canvas.drawCircle(136f, 108f, 7f, blushPaint)
        }
    }

    private fun drawMouth(canvas: Canvas, time: Float) {
        linePaint.color = 0xFFB4546B.toInt()
        linePaint.strokeWidth = 2.6f
        when (state) {
            PetState.HAPPY -> {
                path.reset()
                path.moveTo(103f, 110f)
                path.cubicTo(107f, 118f, 113f, 118f, 117f, 110f)
                canvas.drawPath(path, linePaint)
            }
            PetState.ERROR -> {
                rectF.set(104f, 110f, 116f, 118f)
                canvas.drawArc(rectF, 0f, 180f, false, linePaint)
            }
            PetState.SLEEP -> {
                linePaint.strokeWidth = 2.2f
                canvas.drawCircle(110f, 112f, 3.4f, linePaint)
            }
            else -> {
                path.reset()
                path.moveTo(104f, 111f)
                path.quadTo(110f, 116f, 116f, 111f)
                canvas.drawPath(path, linePaint)
            }
        }
    }

    private fun drawEmote(canvas: Canvas, time: Float, bob: Float) {
        if (!showBubble) return
        when (state) {
            PetState.THINK -> drawBubble(canvas, "…", 30f + bob, time)
            PetState.WORK -> {
                drawBubble(canvas, "运行中", 26f + bob, time)
                // 头顶旋转的三颗小点
                for (i in 0 until 3) {
                    val a = time * 2.6f + i * (Math.PI * 2 / 3).toFloat()
                    val x = 168f + cos(a) * 9f
                    val y = 66f + sin(a) * 9f
                    whitePaint.color = 0xFF4EE3C1.toInt()
                    whitePaint.alpha = 120 + (i * 40)
                    canvas.drawCircle(x, y, 2.6f, whitePaint)
                }
                whitePaint.alpha = 255
                whitePaint.color = Color.WHITE
            }
            PetState.SLEEP -> {
                for (i in 0 until 2) {
                    val k = ((time * 0.6f + i * 0.5f) % 1f)
                    bubbleTextPaint.apply {
                        textSize = 16f + k * 8f
                        alpha = ((1f - k) * 200).toInt().coerceIn(0, 255)
                        color = 0xFFB9C7E6.toInt()
                    }
                    canvas.drawText("Z", 146f + k * 20f, 56f - k * 34f + bob, bubbleTextPaint)
                }
                bubbleTextPaint.alpha = 255
                bubbleTextPaint.color = 0xFFEAF3FF.toInt()
            }
            PetState.HAPPY -> {
                // 闪光
                val k = (time * 1.8f) % 1f
                glowPaint.shader = RadialGradient(
                    166f, 52f, 12f + k * 10f,
                    intArrayOf(0xAAFFE08A.toInt(), 0x00FFE08A),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(166f, 52f, 12f + k * 10f, glowPaint)
            }
            PetState.ERROR -> drawBubble(canvas, "!", 26f + bob, time, 0xFFFF6B81.toInt())
            else -> {}
        }
    }

    private fun drawBubble(canvas: Canvas, text: String, y: Float, time: Float, tint: Int = 0xFF4EE3C1.toInt()) {
        val float = sin(time * 2.4f) * 2.5f
        val cx = 158f
        val cy = y + float + 8f
        bubblePaint.color = 0xF20E1420.toInt()
        rectF.set(cx - 26f, cy - 15f, cx + 26f, cy + 15f)
        canvas.drawRoundRect(rectF, 15f, 15f, bubblePaint)
        linePaint.color = tint
        linePaint.strokeWidth = 1.6f
        linePaint.alpha = 150
        canvas.drawRoundRect(rectF, 15f, 15f, linePaint)
        linePaint.alpha = 255

        // 小尾巴
        path.reset()
        path.moveTo(cx - 10f, cy + 13f)
        path.lineTo(cx - 4f, cy + 22f)
        path.lineTo(cx + 2f, cy + 13f)
        canvas.drawPath(path, bubblePaint)

        bubbleTextPaint.textSize = 15f
        bubbleTextPaint.color = tint
        canvas.drawText(text, cx, cy + 5.4f, bubbleTextPaint)
        bubbleTextPaint.color = 0xFFEAF3FF.toInt()
    }
}