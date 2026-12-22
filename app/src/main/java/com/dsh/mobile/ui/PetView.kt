package com.dsh.mobile.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import com.dsh.mobile.Prefs
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

enum class PetState { IDLE, THINK, WORK, SLEEP, HAPPY, ERROR }

/**
 * 纯 Canvas 绘制的关节可动桌宠「鲸鱼娘」。
 * 不依赖任何位图与网络：头发、尾巴、兜帽鳍、双臂（肩+肘两段）、双腿、表情都由代码按状态实时摆姿势，
 * 所以每个状态都有真正的肢体动作，而不只是整张图缩放/歪一下。
 * 坐标系固定 220×220，按 View 尺寸等比缩放，32/64 位机型表现一致。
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

    /** 是否绘制气泡/表情符号 */
    var showBubble: Boolean = true

    private val density = resources.displayMetrics.density
    private var stateStart = System.currentTimeMillis()
    private var running = false

    // ---- 画笔 ---------------------------------------------------------------
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        typeface = Typeface.DEFAULT_BOLD
    }
    private val path = Path()
    private val rect = RectF()

    // ---- 渐变（坐标都在 220×220 逻辑空间里，只建一次，避免每帧 new Shader）----
    private val hairShader = LinearGradient(
        0f, 26f, 0f, 196f,
        intArrayOf(0xFF1C2853.toInt(), 0xFF2B4079.toInt(), 0xFF3F6AA8.toInt(), 0xFF7FD3F2.toInt()),
        floatArrayOf(0f, 0.55f, 0.86f, 1f), Shader.TileMode.CLAMP
    )
    private val hairFrontShader = LinearGradient(
        0f, 36f, 0f, 152f,
        intArrayOf(0xFF24325F.toInt(), 0xFF31508F.toInt(), 0xFF4E86C6.toInt()),
        floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP
    )
    private val tailShader = LinearGradient(
        0f, 8f, 68f, -54f,
        intArrayOf(0xFF2C5C93.toInt(), 0xFF4FA9D8.toInt(), 0xFF8FE8F4.toInt()),
        floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
    )
    private val skinShader = LinearGradient(
        0f, 46f, 0f, 114f,
        intArrayOf(0xFFFFF0E8.toInt(), 0xFFFFDCCF.toInt()), null, Shader.TileMode.CLAMP
    )
    private val hoodieShader = LinearGradient(
        0f, 100f, 0f, 162f,
        intArrayOf(0xFFFBFDFF.toInt(), 0xFFEAF2FD.toInt(), 0xFFC9DCF3.toInt()),
        floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
    )
    private val hoodShader = LinearGradient(
        0f, 14f, 0f, 62f,
        intArrayOf(0xFFF4FAFF.toInt(), 0xFFCFE3F8.toInt(), 0xFF9CC4E6.toInt()),
        floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP
    )
    private val skirtShader = LinearGradient(
        0f, 146f, 0f, 176f,
        intArrayOf(0xFF2A3E70.toInt(), 0xFF16224A.toInt()), null, Shader.TileMode.CLAMP
    )
    private val finShader = LinearGradient(
        0f, 0f, 30f, 20f,
        intArrayOf(0xFF8FE9F4.toInt(), 0xFF3F8FD6.toInt()), null, Shader.TileMode.CLAMP
    )
    private val irisShader = RadialGradient(
        0f, -3f, 11f,
        intArrayOf(0xFF1B4E96.toInt(), 0xFF2F9BD8.toInt(), 0xFF8CF4E8.toInt()),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
    )

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            invalidate()
            // 桌宠常驻，不追满帧：低配 20fps、普通 30fps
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
        if (!isShown || windowVisibility != VISIBLE) return
        running = true
        stateStart = now()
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

    // ---- 一个状态的姿态参数 ---------------------------------------------------
    private class Pose {
        var bob = 0f
        var air = 0f
        var sx = 1f
        var sy = 1f
        var dx = 0f
        var lean = 0f
        var headTilt = 0f
        var tailSway = 0f
        var hairSway = 0f
        var finFlap = 0f
        /** 左臂：绕肩顺时针角度（正=向外抬），肘部弯角 */
        var aL = 20f
        var eL = 12f
        /** 右臂：绕肩顺时针角度（负=向外抬） */
        var aR = -20f
        var eR = 12f
        var legL = 2f
        var legR = -2f
        var eyeMode = 0 // 0 睁眼 1 睡眠闭眼 2 开心眯眼 3 出错 X
        var mouthMode = 0 // 0 微笑 1 开心张嘴 2 出错 3 睡着 4 思考 5 执行
        var look = 0f
        var blink = 1f
        var noseBubble = 0f
    }

    private fun poseFor(st: PetState, time: Float): Pose {
        val p = Pose()
        // 眨眼：每 3.4s 眨一次
        val cyc = time % 3.4f
        if (cyc < 0.14f) p.blink = abs(cos(cyc / 0.14f * Math.PI)).toFloat()
        when (st) {
            PetState.IDLE -> {
                val s = sin(time * 2f)
                p.bob = s * 2.2f
                p.sy = 1f + 0.012f * s
                p.sx = 1f - 0.006f * s
                p.headTilt = 2.2f * sin(time * 0.9f)
                p.tailSway = 16f * sin(time * 1.8f)
                p.hairSway = 3f * sin(time * 1.6f)
                p.finFlap = 4f * sin(time * 1.4f + 0.4f)
                p.aL = 20f + 5f * sin(time * 2f)
                p.aR = -20f - 5f * sin(time * 2f)
            }
            PetState.THINK -> {
                p.bob = sin(time * 1.2f) * 1.6f
                p.sy = 1f + 0.01f * sin(time * 1.2f)
                p.headTilt = -5f + 2.2f * sin(time * 1.5f)
                p.tailSway = 8f * sin(time)
                p.hairSway = 1.5f * sin(time)
                p.finFlap = -3f + 2f * sin(time * 1.1f)
                p.aL = 20f
                p.aR = 64f + 3f * sin(time * 1.6f) // 手托下巴
                p.eR = 76f
                p.legL = 2f; p.legR = -3f
                p.mouthMode = 4
                p.look = -1.6f
            }
            PetState.WORK -> {
                p.bob = -abs(sin(time * 5f)) * 2.4f + 1f
                p.sy = 1f + 0.012f * sin(time * 10f)
                p.sx = 1f - 0.008f * sin(time * 10f)
                p.headTilt = 2f * sin(time * 7f)
                p.tailSway = 20f * sin(time * 4f)
                p.hairSway = 4f * sin(time * 5f)
                p.finFlap = 5f * sin(time * 4f)
                // 两只手交替敲键盘
                p.aL = 62f + 16f * sin(time * 11f)
                p.eL = 34f + 10f * sin(time * 11f)
                p.aR = -62f + 16f * sin(time * 11f + Math.PI.toFloat())
                p.eR = 34f + 10f * sin(time * 11f + Math.PI.toFloat())
                p.mouthMode = 5
            }
            PetState.SLEEP -> {
                val s = sin(time * 0.9f)
                p.bob = s * 2f
                p.sy = 1f + 0.028f * s // 慢呼吸
                p.sx = 1f - 0.01f * s
                p.headTilt = -7f + 2.5f * sin(time * 0.55f)
                p.tailSway = 5f * sin(time * 0.8f)
                p.hairSway = 1.5f * sin(time * 0.7f)
                p.finFlap = -5f + 2f * sin(time * 0.8f)
                p.aL = 4f; p.aR = -4f; p.eL = 4f; p.eR = 4f
                p.legL = 0f; p.legR = 0f
                p.eyeMode = 1
                p.mouthMode = 3
                p.noseBubble = 2f + 2.4f * (0.5f + 0.5f * sin(time * 1.8f))
            }
            PetState.HAPPY -> {
                val h = abs(sin(time * 4.4f))
                p.air = h * 15f
                p.sy = 1f - 0.025f * cos(time * 8.8f)
                p.sx = 1f + 0.02f * cos(time * 8.8f)
                p.headTilt = 3.5f * sin(time * 8.8f)
                p.tailSway = 24f * sin(time * 7f)
                p.hairSway = 7f * sin(time * 8.8f)
                p.finFlap = 8f * sin(time * 8.8f)
                // 双手举高挥舞 + 双腿小跳
                p.aL = 148f + 18f * sin(time * 11f)
                p.aR = -148f + 18f * sin(time * 11f + 1.2f)
                p.eL = 18f; p.eR = 18f
                p.legL = 10f + 7f * sin(time * 8.8f)
                p.legR = -10f + 7f * sin(time * 8.8f)
                p.eyeMode = 2
                p.mouthMode = 1
            }
            PetState.ERROR -> {
                // 明显的左右抖动 + 手臂乱挥 + 腿发抖，而不是只整体歪 4°
                p.dx = sin(time * 42f) * 4.2f
                p.lean = sin(time * 36f) * 2.4f
                p.bob = sin(time * 30f) * 1.2f
                p.sy = 1f + 0.02f * sin(time * 36f)
                p.sx = 1f - 0.015f * sin(time * 36f)
                p.headTilt = 5f * sin(time * 30f + 0.6f)
                p.tailSway = 26f * sin(time * 22f)
                p.hairSway = 8f * sin(time * 24f)
                p.finFlap = 9f * sin(time * 26f)
                p.aL = 128f + 42f * sin(time * 18f)
                p.aR = -128f + 42f * sin(time * 18f + 1.4f)
                p.eL = 30f + 16f * sin(time * 18f)
                p.eR = 30f + 16f * sin(time * 18f + 1.4f)
                p.legL = 7f * sin(time * 30f)
                p.legR = -7f * sin(time * 30f + 0.8f)
                p.eyeMode = 3
                p.mouthMode = 2
            }
        }
        return p
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val box = minOf(w, h)
        val s = box / 220f
        val ox = (w - box) / 2f
        val oy = (h - box) / 2f
        val time = t()
        val p = poseFor(state, time)

        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(s, s)

        // 地面阴影（跳得越高越小越淡）
        val shadowRx = 34f * max(0.45f, 1f - p.air / 60f)
        fill.shader = null
        fill.color = Color.BLACK
        fill.alpha = (0.30f * max(0.3f, 1f - p.air / 40f) * 255).toInt()
        canvas.drawOval(110f - shadowRx, 208f - 6.2f, 110f + shadowRx, 208f + 6.2f, fill)
        fill.alpha = 255

        // 身体整体：位移 / 前倾 / 以脚底为轴的挤压拉伸
        canvas.save()
        canvas.translate(p.dx, p.air + p.bob)
        canvas.rotate(p.lean, 110f, 190f)
        canvas.translate(110f, 206f)
        canvas.scale(p.sx, p.sy)
        canvas.translate(-110f, -206f)

        drawTail(canvas, p.tailSway)
        drawHairBack(canvas, p.hairSway * 0.5f)
        drawLeg(canvas, 98f, -1, p.legL)
        drawLeg(canvas, 122f, 1, p.legR)
        drawSkirt(canvas)
        drawTorso(canvas)
        drawHead(canvas, p, time)
        // 手臂画在头部之后：举手/托腮时不会被脸和头发挡住
        drawArm(canvas, 87f, p.aL, p.eL)
        drawArm(canvas, 133f, p.aR, p.eR)

        canvas.restore()

        if (showBubble) drawEmote(canvas, state, time)

        canvas.restore()
    }

    // ---- 身体部件 -----------------------------------------------------------

    private fun drawTail(canvas: Canvas, sway: Float) {
        canvas.save()
        canvas.translate(140f, 166f)
        canvas.rotate(sway)
        path.reset()
        path.moveTo(0f, 0f)
        path.cubicTo(16f, -4f, 30f, -12f, 38f, -26f)
        path.cubicTo(44f, -38f, 50f, -48f, 60f, -54f)
        path.cubicTo(54f, -42f, 56f, -32f, 62f, -22f)
        path.cubicTo(56f, -24f, 50f, -22f, 46f, -18f)
        path.cubicTo(58f, -18f, 66f, -10f, 68f, 0f)
        path.cubicTo(58f, -4f, 50f, -2f, 42f, 2f)
        path.cubicTo(28f, 8f, 14f, 10f, 0f, 8f)
        path.close()
        fill.shader = tailShader
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.color = 0xFF2A5F97.toInt(); stroke.strokeWidth = 1f
        canvas.drawPath(path, stroke)
        path.reset()
        path.moveTo(8f, -2f)
        path.cubicTo(22f, -6f, 34f, -16f, 44f, -30f)
        stroke.color = 0xFFBFF4FB.toInt(); stroke.strokeWidth = 1.6f; stroke.alpha = 179
        canvas.drawPath(path, stroke)
        stroke.alpha = 255
        fill.shader = null; fill.color = 0xFF1B4E96.toInt()
        canvas.drawCircle(62f, -46f, 1.8f, fill)
        canvas.restore()
    }

    private fun drawHairBack(canvas: Canvas, sway: Float) {
        canvas.save()
        canvas.translate(110f, 40f)
        canvas.rotate(sway)
        canvas.translate(-110f, -40f)
        path.reset()
        path.moveTo(110f, 26f)
        path.cubicTo(66f, 26f, 48f, 58f, 50f, 100f)
        path.cubicTo(51f, 132f, 44f, 160f, 30f, 186f)
        path.cubicTo(52f, 186f, 66f, 170f, 72f, 148f)
        path.cubicTo(74f, 166f, 68f, 184f, 56f, 196f)
        path.cubicTo(80f, 192f, 92f, 176f, 96f, 156f)
        path.lineTo(124f, 156f)
        path.cubicTo(128f, 176f, 140f, 192f, 164f, 196f)
        path.cubicTo(152f, 184f, 146f, 166f, 148f, 148f)
        path.cubicTo(154f, 170f, 168f, 186f, 190f, 186f)
        path.cubicTo(176f, 160f, 169f, 132f, 170f, 100f)
        path.cubicTo(172f, 58f, 154f, 26f, 110f, 26f)
        path.close()
        fill.shader = hairShader
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.color = 0xFF5C8FC9.toInt(); stroke.strokeWidth = 2.2f; stroke.alpha = 128
        path.reset(); path.moveTo(62f, 96f); path.cubicTo(62f, 132f, 58f, 160f, 46f, 180f); canvas.drawPath(path, stroke)
        path.reset(); path.moveTo(158f, 96f); path.cubicTo(158f, 132f, 162f, 160f, 174f, 180f); canvas.drawPath(path, stroke)
        stroke.alpha = 255
        canvas.restore()
    }

    private fun line(canvas: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Int) {
        stroke.shader = null
        stroke.color = color
        stroke.strokeWidth = width
        canvas.drawLine(x0, y0, x1, y1, stroke)
    }

    private fun drawLeg(canvas: Canvas, hipX: Float, side: Int, rot: Float) {
        canvas.save()
        canvas.translate(hipX, 164f)
        canvas.rotate(rot)
        // 大腿
        line(canvas, 0f, 0f, 0f, 16f, 9.5f, 0xFFFFE9DE.toInt())
        line(canvas, 0f, 0f, 0f, 16f, 8.4f, 0xFFFFF3EC.toInt())
        // 白袜 + 袜口蓝条
        line(canvas, 0f, 14f, 0f, 33f, 9.4f, 0xFFDCE8F7.toInt())
        line(canvas, 0f, 14f, 0f, 33f, 8.2f, 0xFFFFFFFF.toInt())
        line(canvas, -4.2f, 16f, 4.2f, 16f, 1.8f, 0xFF5B8FD0.toInt())
        line(canvas, -4.0f, 19.5f, 4.0f, 19.5f, 1.2f, 0xFFA9C4E8.toInt())
        // 鞋
        val sx = side.toFloat()
        path.reset()
        path.moveTo(-5f, 32f)
        path.quadTo(-6f, 38f, 0f, 39f)
        path.quadTo(7f * sx, 41f, 9f * sx, 36f)
        path.quadTo(10f * sx, 32f, 5f * sx, 31f)
        path.lineTo(-5f, 31f)
        path.close()
        fill.shader = null; fill.color = 0xFF22315F.toInt()
        canvas.drawPath(path, fill)
        stroke.color = 0xFF16224A.toInt(); stroke.strokeWidth = 0.8f
        canvas.drawPath(path, stroke)
        path.reset()
        path.moveTo(-5f, 37f)
        path.quadTo(0f, 40.5f, 8f * sx, 37.5f)
        stroke.color = 0xFFF4F8FF.toInt(); stroke.strokeWidth = 2f
        canvas.drawPath(path, stroke)
        fill.color = 0xFF8FE9F4.toInt()
        canvas.drawCircle(2f * sx, 34f, 1.2f, fill)
        canvas.restore()
    }

    private fun drawSkirt(canvas: Canvas) {
        path.reset()
        path.moveTo(88f, 146f)
        path.lineTo(132f, 146f)
        path.lineTo(142f, 170f)
        path.quadTo(110f, 176f, 78f, 170f)
        path.close()
        fill.shader = skirtShader
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.color = 0xFF41588F.toInt(); stroke.strokeWidth = 1.6f; stroke.alpha = 204
        canvas.drawLine(96f, 147f, 92f, 170f, stroke)
        canvas.drawLine(110f, 147f, 110f, 173f, stroke)
        canvas.drawLine(124f, 147f, 128f, 170f, stroke)
        stroke.alpha = 230
        stroke.color = 0xFF9FD3F5.toInt(); stroke.strokeWidth = 2f
        path.reset()
        path.moveTo(80f, 168f)
        path.quadTo(110f, 175f, 140f, 168f)
        canvas.drawPath(path, stroke)
        stroke.alpha = 255
    }

    private fun drawTorso(canvas: Canvas) {
        path.reset()
        path.moveTo(86f, 106f)
        path.cubicTo(80f, 120f, 78f, 138f, 80f, 156f)
        path.cubicTo(84f, 162f, 136f, 162f, 140f, 156f)
        path.cubicTo(142f, 138f, 140f, 120f, 134f, 106f)
        path.cubicTo(122f, 100f, 98f, 100f, 86f, 106f)
        path.close()
        fill.shader = hoodieShader
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.color = 0xFFA9C2DF.toInt(); stroke.strokeWidth = 1f
        canvas.drawPath(path, stroke)
        // 连帽领口
        path.reset()
        path.moveTo(88f, 106f)
        path.cubicTo(94f, 116f, 126f, 116f, 132f, 106f)
        path.cubicTo(126f, 112f, 94f, 112f, 88f, 106f)
        path.close()
        fill.color = 0xFFD5E5F7.toInt()
        canvas.drawPath(path, fill)
        // 抽绳
        line(canvas, 100f, 110f, 98f, 126f, 1.8f, 0xFF7FA6D0.toInt())
        line(canvas, 120f, 110f, 122f, 126f, 1.8f, 0xFF7FA6D0.toInt())
        fill.color = 0xFF4EE3C1.toInt()
        canvas.drawCircle(98f, 127f, 1.8f, fill)
        canvas.drawCircle(122f, 127f, 1.8f, fill)
        // 胸前鲸鱼波浪徽标
        stroke.shader = null
        stroke.color = 0xFF3C8FD0.toInt(); stroke.strokeWidth = 2.4f
        path.reset(); path.moveTo(96f, 136f)
        path.quadTo(104f, 128f, 112f, 136f)
        path.quadTo(120f, 144f, 128f, 136f)
        canvas.drawPath(path, stroke)
        stroke.color = 0xFF4EE3C1.toInt(); stroke.strokeWidth = 2f
        path.reset(); path.moveTo(100f, 144f)
        path.quadTo(110f, 138f, 120f, 144f)
        canvas.drawPath(path, stroke)
        stroke.color = 0xFF9FBBDD.toInt(); stroke.strokeWidth = 1.4f
        path.reset(); path.moveTo(92f, 148f)
        path.quadTo(110f, 154f, 128f, 148f)
        canvas.drawPath(path, stroke)
    }

    /** 两段式手臂：肩部旋转 rot，前臂再绕肘弯 elbow；0° = 自然下垂 */
    private fun drawArm(canvas: Canvas, shoulderX: Float, rot: Float, elbow: Float) {
        canvas.save()
        canvas.translate(shoulderX, 112f)
        canvas.rotate(rot)
        // 上臂
        line(canvas, 0f, 0f, 0f, 17f, 11.2f, 0xFF9DBBE0.toInt())
        stroke.shader = hoodieShader
        stroke.strokeWidth = 8.8f
        canvas.drawLine(0f, 0f, 0f, 17f, stroke)
        stroke.shader = null
        // 前臂
        canvas.save()
        canvas.translate(0f, 17f)
        canvas.rotate(elbow)
        line(canvas, 0f, 0f, 0f, 15f, 10.2f, 0xFF9DBBE0.toInt())
        stroke.shader = hoodieShader
        stroke.strokeWidth = 8f
        canvas.drawLine(0f, 0f, 0f, 15f, stroke)
        stroke.shader = null
        line(canvas, -4.6f, 12.5f, 4.6f, 12.5f, 1.6f, 0xFF8FB7E0.toInt())
        // 手
        fill.shader = skinShader
        canvas.drawCircle(0f, 17f, 4.6f, fill)
        fill.shader = null
        stroke.color = 0xFFE8B9A8.toInt(); stroke.strokeWidth = 0.7f
        canvas.drawCircle(0f, 17f, 4.6f, stroke)
        canvas.restore()
        canvas.restore()
    }

    // ---- 头部 ---------------------------------------------------------------

    private fun drawHead(canvas: Canvas, p: Pose, time: Float) {
        canvas.save()
        canvas.rotate(p.headTilt, 110f, 108f)

        // 脸
        path.reset()
        path.moveTo(110f, 48f)
        path.cubicTo(86f, 48f, 74f, 64f, 75f, 84f)
        path.cubicTo(76f, 102f, 90f, 114f, 110f, 114f)
        path.cubicTo(130f, 114f, 144f, 102f, 145f, 84f)
        path.cubicTo(146f, 64f, 134f, 48f, 110f, 48f)
        path.close()
        fill.shader = skinShader
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.color = 0xFFE9BBA9.toInt(); stroke.strokeWidth = 0.8f
        canvas.drawPath(path, stroke)

        // 腮红（出错时褪色）
        fill.shader = null
        fill.color = 0xFFFF9FB5.toInt()
        fill.alpha = if (p.eyeMode == 3) 64 else 128
        canvas.drawOval(84f - 6.4f, 98f - 3.4f, 84f + 6.4f, 98f + 3.4f, fill)
        canvas.drawOval(136f - 6.4f, 98f - 3.4f, 136f + 6.4f, 98f + 3.4f, fill)
        fill.alpha = 255

        // 眼睛
        drawEye(canvas, 93f, 88f, p)
        drawEye(canvas, 127f, 88f, p)

        // 眉毛
        stroke.shader = null
        stroke.color = 0xFF24325F.toInt(); stroke.strokeWidth = 1.8f
        if (p.eyeMode == 3) {
            stroke.color = 0xFF1B2233.toInt(); stroke.strokeWidth = 2f
            canvas.drawLine(85f, 73f, 100f, 78f, stroke)
            canvas.drawLine(135f, 73f, 120f, 78f, stroke)
        } else {
            path.reset(); path.moveTo(85f, 74f); path.quadTo(93f, 70f, 101f, 74f); canvas.drawPath(path, stroke)
            path.reset(); path.moveTo(119f, 74f); path.quadTo(127f, 70f, 135f, 74f); canvas.drawPath(path, stroke)
        }

        // 嘴
        drawMouth(canvas, p.mouthMode)

        // 刘海
        path.reset()
        path.moveTo(73f, 82f)
        path.cubicTo(70f, 56f, 88f, 36f, 110f, 36f)
        path.cubicTo(133f, 36f, 151f, 56f, 147f, 82f)
        path.cubicTo(142f, 68f, 134f, 62f, 126f, 70f)
        path.cubicTo(121f, 58f, 111f, 54f, 104f, 66f)
        path.cubicTo(98f, 56f, 88f, 60f, 86f, 72f)
        path.cubicTo(82f, 66f, 77f, 72f, 73f, 82f)
        path.close()
        fill.shader = hairFrontShader
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.color = 0xFF6F9BD6.toInt(); stroke.strokeWidth = 2f; stroke.alpha = 166
        path.reset(); path.moveTo(80f, 58f); path.cubicTo(88f, 46f, 100f, 42f, 110f, 42f); canvas.drawPath(path, stroke)
        stroke.strokeWidth = 1.6f; stroke.alpha = 128
        path.reset(); path.moveTo(120f, 44f); path.cubicTo(130f, 50f, 138f, 58f, 142f, 68f); canvas.drawPath(path, stroke)
        stroke.alpha = 255

        // 两侧鬓发（随摆动）
        canvas.save()
        canvas.rotate(p.hairSway, 78f, 72f)
        path.reset(); path.moveTo(76f, 70f)
        path.cubicTo(66f, 92f, 64f, 120f, 70f, 150f)
        path.cubicTo(74f, 132f, 78f, 112f, 82f, 96f)
        path.close()
        fill.shader = hairFrontShader; canvas.drawPath(path, fill); fill.shader = null
        canvas.restore()
        canvas.save()
        canvas.rotate(-p.hairSway, 142f, 72f)
        path.reset(); path.moveTo(144f, 70f)
        path.cubicTo(154f, 92f, 156f, 120f, 150f, 150f)
        path.cubicTo(146f, 132f, 142f, 112f, 138f, 96f)
        path.close()
        fill.shader = hairFrontShader; canvas.drawPath(path, fill); fill.shader = null
        canvas.restore()

        // 鲸鱼兜帽
        path.reset()
        path.moveTo(66f, 62f)
        path.cubicTo(66f, 30f, 86f, 14f, 110f, 14f)
        path.cubicTo(134f, 14f, 154f, 30f, 154f, 62f)
        path.cubicTo(138f, 50f, 122f, 46f, 110f, 46f)
        path.cubicTo(98f, 46f, 82f, 50f, 66f, 62f)
        path.close()
        fill.shader = hoodShader
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.color = 0xFF3E6FA8.toInt(); stroke.strokeWidth = 1f
        canvas.drawPath(path, stroke)

        drawHoodTail(canvas, p.finFlap * 1.6f)
        drawHoodFin(canvas, -1, p.finFlap)
        drawHoodFin(canvas, 1, p.finFlap)

        // 兜帽上的鲸鱼眼睛
        fill.color = 0xFF22315F.toInt()
        canvas.drawCircle(92f, 30f, 2f, fill)
        canvas.drawCircle(128f, 30f, 2f, fill)
        stroke.color = 0xFF5C8EC4.toInt(); stroke.strokeWidth = 1.6f
        path.reset(); path.moveTo(86f, 24f); path.quadTo(110f, 12f, 134f, 24f); canvas.drawPath(path, stroke)

        // 呆毛
        path.reset()
        path.moveTo(106f, 15f)
        path.cubicTo(102f, 4f, 112f, -1f, 118f, 5f)
        path.cubicTo(112f, 4f, 109f, 8f, 112f, 14f)
        path.close()
        fill.color = 0xFF2E447E.toInt()
        canvas.drawPath(path, fill)

        // 睡着时鼻尖的泡泡
        if (p.noseBubble > 0f) {
            fill.color = 0xFFEAF9FF.toInt(); fill.alpha = 140
            canvas.drawCircle(113f, 103f, p.noseBubble, fill)
            fill.alpha = 255
            stroke.color = 0xFF9FDCF2.toInt(); stroke.strokeWidth = 0.8f
            canvas.drawCircle(113f, 103f, p.noseBubble, stroke)
        }
        canvas.restore()
    }

    private fun drawEye(canvas: Canvas, cx: Float, cy: Float, p: Pose) {
        when (p.eyeMode) {
            1 -> { // 睡着：向下弯的闭眼
                stroke.shader = null
                stroke.color = 0xFF1B2233.toInt(); stroke.strokeWidth = 2.2f
                path.reset(); path.moveTo(cx - 8f, cy)
                path.quadTo(cx, cy + 6f, cx + 8f, cy)
                canvas.drawPath(path, stroke)
                return
            }
            2 -> { // 开心：向上弯的笑眼
                stroke.shader = null
                stroke.color = 0xFF1B2233.toInt(); stroke.strokeWidth = 2.6f
                path.reset(); path.moveTo(cx - 8f, cy + 2f)
                path.quadTo(cx, cy - 8f, cx + 8f, cy + 2f)
                canvas.drawPath(path, stroke)
                return
            }
            3 -> { // 出错：红色 X 眼
                stroke.shader = null
                stroke.color = 0xFFFF5C7A.toInt(); stroke.strokeWidth = 2.8f
                canvas.drawLine(cx - 6f, cy - 6f, cx + 6f, cy + 6f, stroke)
                canvas.drawLine(cx + 6f, cy - 6f, cx - 6f, cy + 6f, stroke)
                return
            }
        }
        val ry = 10.5f * max(0.08f, p.blink)
        fill.shader = null
        fill.color = Color.WHITE
        canvas.drawOval(cx - 8.2f, cy - ry, cx + 8.2f, cy + ry, fill)
        // 虹膜（径向渐变）
        canvas.save()
        canvas.translate(cx + p.look, cy + 0.6f)
        fill.shader = irisShader
        canvas.drawOval(-7.2f, -(ry - 0.8f), 7.2f, ry - 0.8f, fill)
        fill.shader = null
        fill.color = 0xFF132A4F.toInt()
        val pry = minOf(ry * 0.62f, 4.6f)
        canvas.drawOval(-3.6f, -pry, 3.6f, pry, fill)
        fill.color = Color.WHITE
        canvas.drawCircle(-2.8f, -3.2f, 2.5f, fill)
        fill.alpha = 217
        canvas.drawCircle(2.6f, 3.0f, 1.3f, fill)
        fill.alpha = 255
        canvas.restore()
        // 上睫毛
        stroke.shader = null
        stroke.color = 0xFF1B2233.toInt(); stroke.strokeWidth = 2.4f
        path.reset(); path.moveTo(cx - 8.6f, cy - 2.5f)
        path.quadTo(cx, cy - 10.2f, cx + 8.6f, cy - 2.5f)
        canvas.drawPath(path, stroke)
        // 下眼睑
        stroke.color = 0xFF3C5A92.toInt(); stroke.strokeWidth = 1.1f; stroke.alpha = 191
        path.reset(); path.moveTo(cx - 8.4f, cy + 5.5f)
        path.quadTo(cx, cy + 9.4f, cx + 8.4f, cy + 5.5f)
        canvas.drawPath(path, stroke)
        stroke.alpha = 255
    }

    private fun drawMouth(canvas: Canvas, mode: Int) {
        when (mode) {
            1 -> { // 开心张嘴
                path.reset()
                path.moveTo(101f, 99f); path.quadTo(110f, 103f, 119f, 99f)
                path.quadTo(117f, 111f, 110f, 111f); path.quadTo(103f, 111f, 101f, 99f)
                path.close()
                fill.shader = null; fill.color = 0xFF8E3448.toInt()
                canvas.drawPath(path, fill)
                fill.color = 0xFFFF8FA6.toInt()
                canvas.drawOval(104f, 104.5f, 116f, 110f, fill)
            }
            2 -> { // 出错：波浪嘴
                stroke.color = 0xFF8E3448.toInt(); stroke.strokeWidth = 2.2f
                path.reset(); path.moveTo(101f, 104f)
                path.quadTo(105f, 100f, 110f, 103f); path.quadTo(115f, 106f, 119f, 102f)
                canvas.drawPath(path, stroke)
            }
            3 -> { // 睡着：小圆嘴
                fill.color = 0xFF8E3448.toInt()
                canvas.drawOval(107.4f, 99.8f, 112.6f, 106.2f, fill)
            }
            4 -> { // 思考：小 o
                fill.color = 0xFF8E3448.toInt()
                canvas.drawOval(104.6f, 99.2f, 109.4f, 104.8f, fill)
            }
            5 -> { // 执行：平一点的小弧
                stroke.color = 0xFF8E3448.toInt(); stroke.strokeWidth = 2f
                path.reset(); path.moveTo(103f, 101f); path.quadTo(110f, 106f, 117f, 101f)
                canvas.drawPath(path, stroke)
            }
            else -> {
                stroke.color = 0xFF8E3448.toInt(); stroke.strokeWidth = 2.2f
                path.reset(); path.moveTo(103f, 101f); path.quadTo(110f, 106.5f, 117f, 101f)
                canvas.drawPath(path, stroke)
            }
        }
    }

    private fun drawHoodTail(canvas: Canvas, flap: Float) {
        canvas.save()
        canvas.translate(138f, 26f)
        canvas.rotate(flap)
        path.reset()
        path.moveTo(0f, 0f)
        path.cubicTo(4f, -10f, 12f, -18f, 24f, -22f)
        path.cubicTo(20f, -12f, 22f, -6f, 26f, 0f)
        path.cubicTo(18f, -4f, 14f, -3f, 10f, 0f)
        path.cubicTo(16f, 4f, 20f, 10f, 20f, 18f)
        path.cubicTo(12f, 12f, 4f, 8f, -2f, 6f)
        path.close()
        fill.shader = finShader
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.color = 0xFF2F78BD.toInt(); stroke.strokeWidth = 1f
        canvas.drawPath(path, stroke)
        stroke.color = 0xFFE6FBFF.toInt(); stroke.strokeWidth = 1.6f; stroke.alpha = 217
        path.reset(); path.moveTo(6f, -4f); path.cubicTo(12f, -10f, 17f, -15f, 21f, -19f)
        canvas.drawPath(path, stroke)
        stroke.alpha = 255
        canvas.restore()
    }

    private fun drawHoodFin(canvas: Canvas, side: Int, flap: Float) {
        canvas.save()
        if (side < 0) {
            canvas.translate(70f, 56f)
            canvas.rotate(-flap)
            path.reset()
            path.moveTo(0f, 0f)
            path.cubicTo(-8f, -14f, -22f, -24f, -40f, -26f)
            path.cubicTo(-32f, -12f, -28f, 0f, -24f, 10f)
            path.cubicTo(-14f, 8f, -6f, 4f, 0f, 0f)
            path.close()
            fill.shader = finShader; canvas.drawPath(path, fill); fill.shader = null
            stroke.color = 0xFF2F78BD.toInt(); stroke.strokeWidth = 1f
            canvas.drawPath(path, stroke)
            stroke.color = 0xFFCFF8FD.toInt(); stroke.strokeWidth = 1.5f; stroke.alpha = 204
            path.reset(); path.moveTo(-6f, -4f)
            path.cubicTo(-16f, -12f, -26f, -20f, -34f, -23f)
            canvas.drawPath(path, stroke)
            stroke.alpha = 255
        } else {
            canvas.translate(150f, 56f)
            canvas.rotate(flap)
            path.reset()
            path.moveTo(0f, 0f)
            path.cubicTo(8f, -14f, 22f, -24f, 40f, -26f)
            path.cubicTo(32f, -12f, 28f, 0f, 24f, 10f)
            path.cubicTo(14f, 8f, 6f, 4f, 0f, 0f)
            path.close()
            fill.shader = finShader; canvas.drawPath(path, fill); fill.shader = null
            stroke.color = 0xFF2F78BD.toInt(); stroke.strokeWidth = 1f
            canvas.drawPath(path, stroke)
            stroke.color = 0xFFCFF8FD.toInt(); stroke.strokeWidth = 1.5f; stroke.alpha = 204
            path.reset(); path.moveTo(6f, -4f)
            path.cubicTo(16f, -12f, 26f, -20f, 34f, -23f)
            canvas.drawPath(path, stroke)
            stroke.alpha = 255
        }
        canvas.restore()
    }

    // ---- 气泡 / 情绪符号 -----------------------------------------------------

    private fun drawEmote(canvas: Canvas, st: PetState, time: Float) {
        when (st) {
            PetState.THINK -> {
                val k = time * 2.4f
                fill.shader = null; fill.color = 0xF20E1420.toInt()
                canvas.drawRoundRect(136f, 22f, 188f, 52f, 15f, 15f, fill)
                stroke.shader = null; stroke.color = 0xFF4EE3C1.toInt(); stroke.strokeWidth = 1.4f
                canvas.drawRoundRect(136f, 22f, 188f, 52f, 15f, 15f, stroke)
                path.reset(); path.moveTo(146f, 50f); path.lineTo(154f, 60f); path.lineTo(158f, 50f); path.close()
                fill.color = 0xF20E1420.toInt(); canvas.drawPath(path, fill)
                for (i in 0 until 3) {
                    val a = 0.35f + 0.65f * (0.5f + 0.5f * sin(k - i * 0.9f))
                    fill.color = 0xFF4EE3C1.toInt(); fill.alpha = (a * 255).toInt()
                    canvas.drawCircle(151f + i * 11f, 37f, 3f, fill)
                }
                fill.alpha = 255
            }
            PetState.WORK -> {
                fill.shader = null; fill.color = 0xF20E1420.toInt()
                canvas.drawRoundRect(132f, 18f, 198f, 46f, 14f, 14f, fill)
                stroke.color = 0xFF4EE3C1.toInt(); stroke.strokeWidth = 1.4f
                canvas.drawRoundRect(132f, 18f, 198f, 46f, 14f, 14f, stroke)
                textPaint.color = 0xFF4EE3C1.toInt(); textPaint.textSize = 12f
                canvas.drawText("运行中", 165f, 36.5f, textPaint)
                for (i in 0 until 3) {
                    val a = time * 4.5f + i * 2.094f
                    fill.color = 0xFF4EE3C1.toInt(); fill.alpha = (0.45f + 0.3f * i).coerceAtMost(1f).times(255).toInt()
                    canvas.drawCircle(196f + cos(a) * 9f, 20f + sin(a) * 9f, 2.8f, fill)
                }
                fill.alpha = 255
                // 双手敲击时飞出的小星点
                for (i in 0 until 2) {
                    val k = (time * 2.2f + i * 0.5f) % 1f
                    fill.color = 0xFFFFE08A.toInt(); fill.alpha = ((1f - k) * 255).toInt()
                    canvas.drawCircle(110f + (i * 2 - 1) * 26f + sin(k * 6.28f) * 4f, 128f - k * 10f, 3.2f * (1f - k) + 0.6f, fill)
                }
                fill.alpha = 255
            }
            PetState.SLEEP -> {
                for (i in 0 until 3) {
                    val k = (time * 0.42f + i / 3f) % 1f
                    textPaint.textSize = 11f + k * 8f
                    textPaint.color = 0xFFB9C7E6.toInt()
                    textPaint.alpha = ((1f - k) * 255).toInt()
                    canvas.drawText("Z", 150f + k * 26f, 42f - k * 32f, textPaint)
                }
                textPaint.alpha = 255
                // 小月亮
                fill.color = 0xFFFFE08A.toInt(); fill.alpha = ((0.75f + 0.2f * sin(time * 1.5f)) * 255).toInt()
                canvas.save()
                canvas.translate(200f, 30f)
                canvas.rotate(-30f)
                path.reset()
                path.addArc(-9f, -9f, 9f, 9f, 60f, 240f)
                path.close()
                canvas.drawPath(path, fill)
                canvas.restore()
                fill.alpha = 255
            }
            PetState.HAPPY -> {
                // 往上飘的小爱心
                for (i in 0 until 3) {
                    val k = (time * 0.9f + i * 0.33f) % 1f
                    val x = 150f + i * 14f + sin(k * 6.28f + i) * 5f
                    val y = 52f - k * 38f
                    fill.color = 0xFFFF8FA6.toInt(); fill.alpha = ((1f - k) * 255).toInt()
                    path.reset()
                    path.moveTo(x, y + 6f)
                    path.cubicTo(x - 8f, y, x - 3f, y - 4f, x, y)
                    path.cubicTo(x + 3f, y - 4f, x + 8f, y, x, y + 6f)
                    path.close()
                    canvas.drawPath(path, fill)
                }
                fill.alpha = 255
                // 星星点点
                for (i in 0 until 3) {
                    val a = time * 3f + i * 2.1f
                    fill.color = 0xFFFFE08A.toInt()
                    canvas.drawCircle(110f + cos(a) * 72f, 78f + sin(a) * 46f, 2.6f, fill)
                }
            }
            PetState.ERROR -> {
                fill.color = 0xF52A0E15.toInt()
                canvas.drawRoundRect(134f, 18f, 168f, 52f, 12f, 12f, fill)
                stroke.color = 0xFFFF6B81.toInt(); stroke.strokeWidth = 1.6f
                canvas.drawRoundRect(134f, 18f, 168f, 52f, 12f, 12f, stroke)
                textPaint.color = 0xFFFF6B81.toInt(); textPaint.textSize = 22f
                canvas.drawText("!", 151f, 43f, textPaint)
                // 闪雷
                val k = (time * 2.6f) % 1f
                fill.color = 0xFFFFD166.toInt(); fill.alpha = ((1f - k) * 255).toInt()
                path.reset()
                path.moveTo(61f, 30f); path.lineTo(54f, 43f); path.lineTo(60f, 43f)
                path.lineTo(55f, 55f); path.lineTo(68f, 39f); path.lineTo(62f, 39f)
                path.lineTo(67f, 30f); path.close()
                canvas.drawPath(path, fill)
                fill.alpha = 255
                // 汗滴
                fill.color = 0xFF7FD3F2.toInt()
                path.reset()
                path.moveTo(149f, 60f + 8f * sin(time * 9f))
                path.quadTo(146f, 66f, 149f, 69f)
                path.quadTo(153f, 66f, 149f, 60f)
                path.close()
                canvas.drawPath(path, fill)
            }
            else -> {}
        }
    }
}
