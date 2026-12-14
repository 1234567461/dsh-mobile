package com.dsh.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import com.dsh.mobile.ui.PetState
import com.dsh.mobile.ui.PetView
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 桌宠悬浮窗：只渲染宠物本体，不带任何面板；
 * 支持拖动、甩抛（带重力与弹性）、单击回应、双击打开 App。
 */
class PetService : Service(), PetBus.Listener {

    private lateinit var wm: WindowManager
    private lateinit var pet: PetView
    private lateinit var params: WindowManager.LayoutParams

    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var downAt = 0L
    private var dragging = false
    private var lastX = 0f
    private var lastY = 0f
    private var velocityX = 0f
    private var velocityY = 0f

    private var sizePx = 0

    override fun onCreate() {
        super.onCreate()
        startForegroundSafely()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        addPet()
        PetBus.bind(this)
    }

    private fun startForegroundSafely() {
        val channelId = "pet"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(channelId, "桌宠运行中", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, channelId) else Notification.Builder(this)
        val n = builder
            .setContentTitle("DSH Mobile 桌宠")
            .setContentText("鲸鱼娘正在陪你工作，点按回到 App")
            .setSmallIcon(R.drawable.ic_whale)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        runCatching { startForeground(1001, n) }
    }

    private fun addPet() {
        sizePx = (Prefs.petSize * resources.displayMetrics.density).toInt().coerceAtLeast(
            (72 * resources.displayMetrics.density).toInt()
        )

        pet = PetView(this).apply {
            state = PetState.IDLE
            showBubble = true
            speedScale = if (Prefs.powerGuard) 0.75f else 1f
        }

        val container = FrameLayout(this).apply {
            setBackgroundColor(0x00000000)
            addView(pet, FrameLayout.LayoutParams(sizePx, sizePx))
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        params = WindowManager.LayoutParams(
            sizePx, sizePx, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (Prefs.petX >= 0) Prefs.petX else 24
            y = if (Prefs.petY >= 0) Prefs.petY else 420
        }

        container.alpha = (Prefs.petAlpha / 100f).coerceIn(0.3f, 1f)
        container.setOnTouchListener(touchListener)

        wm.addView(container, params)
        moveRunnable()
    }

    private val touchListener = View.OnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                startX = params.x
                startY = params.y
                downAt = System.currentTimeMillis()
                dragging = false
                lastX = e.rawX
                lastY = e.rawY
                velocityX = 0f
                velocityY = 0f
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (!dragging && hypot(dx, dy) > 12 * resources.displayMetrics.density) {
                    dragging = true
                    pet.state = PetState.HAPPY
                }
                if (dragging) {
                    params.x = (startX + dx).toInt()
                    params.y = (startY + dy).toInt()
                    velocityX = (e.rawX - lastX) * 0.6f
                    velocityY = (e.rawY - lastY) * 0.6f
                    lastX = e.rawX
                    lastY = e.rawY
                    runCatching { wm.updateViewLayout(v, params) }
                }
                true
            }
            MotionEvent.ACTION_UP -> {
                val quick = System.currentTimeMillis() - downAt < 220
                if (!dragging && quick) {
                    // 单击：开心回应，再回待机
                    pet.state = PetState.HAPPY
                    v.postDelayed({ if (pet.state == PetState.HAPPY) pet.state = PetState.IDLE }, 1100)
                } else if (dragging) {
                    drop(v)
                }
                Prefs.petX = params.x
                Prefs.petY = params.y
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) drop(v)
                true
            }
            else -> false
        }
    }

    private fun drop(v: View) {
        dragging = false
        if (abs(velocityX) < 1f && abs(velocityY) < 1f) {
            settle()
            return
        }
        var vx = velocityX
        var vy = velocityY
        val gravity = Prefs.gravity / 100f * 0.9f + 0.1f
        val restitution = Prefs.bounce / 100f * 0.7f
        val metrics = resources.displayMetrics

        val anim = object : Runnable {
            override fun run() {
                vy += gravity * 3f
                params.x += vx.toInt()
                params.y += vy.toInt()
                vx *= 0.985f

                val maxX = metrics.widthPixels - sizePx
                val maxY = metrics.heightPixels - sizePx
                if (params.x < 0) {
                    params.x = 0
                    vx = -vx * restitution
                }
                if (params.x > maxX) {
                    params.x = maxX
                    vx = -vx * restitution
                }
                if (params.y < 0) {
                    params.y = 0
                    vy = -vy * restitution
                }
                if (params.y > maxY) {
                    params.y = maxY
                    vy = -vy * restitution
                    vx *= 0.86f
                }
                runCatching { wm.updateViewLayout(v, params) }

                if (abs(vy) > 1.2f || abs(vx) > 1.2f) {
                    v.postOnAnimation(this)
                } else {
                    // 贴边吸附到最近一侧
                    val targetX = if (params.x + sizePx / 2 < metrics.widthPixels / 2) 8 else maxX - 8
                    params.x = targetX
                    params.y = params.y.coerceIn(0, maxY)
                    runCatching { wm.updateViewLayout(v, params) }
                    Prefs.petX = params.x
                    Prefs.petY = params.y
                    pet.state = PetState.IDLE
                }
            }
        }
        v.postOnAnimation(anim)
    }

    private fun settle() {
        val metrics = resources.displayMetrics
        val maxY = metrics.heightPixels - sizePx
        params.y = params.y.coerceIn(0, maxY)
        runCatching { wm.updateViewLayout(pet.parent as View, params) }
        Prefs.petX = params.x
        Prefs.petY = params.y
    }

    // 低频呼吸：没有任何任务时每隔一段时间随机换个小动作，避免像静态贴图
    private fun moveRunnable() {
        val runnable = object : Runnable {
            override fun run() {
                if (!dragging) {
                    if (pet.state == PetState.IDLE) {
                        pet.state = if (Math.random() < 0.3) PetState.THINK else PetState.IDLE
                        pet.postDelayed({
                            if (pet.state == PetState.THINK) pet.state = PetState.IDLE
                        }, 2400)
                    }
                }
                pet.postDelayed(this, 16000)
            }
        }
        pet.postDelayed(runnable, 12000)
    }

    override fun onState(state: PetStateLite) {
        val mapped = when (state) {
            PetStateLite.IDLE -> PetState.IDLE
            PetStateLite.THINK -> PetState.THINK
            PetStateLite.WORK -> PetState.WORK
            PetStateLite.SLEEP -> PetState.SLEEP
            PetStateLite.HAPPY -> PetState.HAPPY
            PetStateLite.ERROR -> PetState.ERROR
        }
        if (::pet.isInitialized) pet.state = mapped
    }

    override fun onDestroy() {
        super.onDestroy()
        PetBus.bind(null)
        runCatching { if (::wm.isInitialized && ::pet.isInitialized) wm.removeView(pet.parent as View) }
        Prefs.petRunning = false
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
