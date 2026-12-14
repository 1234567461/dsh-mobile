package com.dsh.mobile

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * 启动页：纯现成控件 + 系统属性动画。
 * 之前那版用 Canvas 手绘「>_」，在部分 ROM 上压根没渲染出来，所以这里改成
 * ImageView 淡入放大 + Material 自带的转圈进度，交给系统去画，稳。
 */
class SplashActivity : AppCompatActivity() {

    private var navigated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.splash)

        val logo = findViewById<ImageView>(R.id.iv_logo)
        val brand = findViewById<TextView>(R.id.tv_brand)
        val sub = findViewById<TextView>(R.id.tv_sub)
        val bar = findViewById<View>(R.id.progress)
        val version = findViewById<TextView>(R.id.tv_version)

        version.text = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull()?.let { "v$it" } ?: ""

        // 图标：从 0.88 放大到 1，同时淡入
        logo.scaleX = 0.88f
        logo.scaleY = 0.88f
        logo.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(520L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()

        brand.translationY = 16f
        brand.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(320L)
            .setDuration(420L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        sub.animate()
            .alpha(1f)
            .setStartDelay(520L)
            .setDuration(380L)
            .start()

        bar.animate()
            .alpha(1f)
            .setStartDelay(640L)
            .setDuration(300L)
            .start()

        version.animate()
            .alpha(1f)
            .setStartDelay(900L)
            .setDuration(300L)
            .start()

        // 主计时器 1.65s；下面再挂一个更长的兜底，防止动画被系统整体关掉
        logo.postDelayed({ go() }, 1650L)
        logo.postDelayed({ if (!isFinishing) go() }, 2600L)
    }

    private fun go() {
        if (navigated || isFinishing || isDestroyed) return
        navigated = true
        val target = if (!Prefs.setupDone && !Prefs.wizardSkipped) {
            Intent(this, SetupWizardActivity::class.java)
        } else {
            Intent(this, MainActivity::class.java)
        }
        startActivity(target)
        overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
        finish()
    }
}
