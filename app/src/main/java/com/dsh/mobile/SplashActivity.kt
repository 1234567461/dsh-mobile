package com.dsh.mobile

import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.dsh.mobile.ui.SplashView

/**
 * 启动页：先把「>_」写出来，再淡入品牌名，然后才进主界面。
 * 时长控制在 1.7s 左右 —— 够看清动画，又不至于让人等。
 */
class SplashActivity : AppCompatActivity() {

    private var navigated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.splash)

        val splash = findViewById<SplashView>(R.id.splash)
        val brand = findViewById<View>(R.id.brand_block)
        val version = findViewById<TextView>(R.id.tv_version)
        version.text = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull()?.let { "v$it" } ?: ""

        brand.postDelayed({
            ObjectAnimator.ofFloat(brand, View.ALPHA, 0f, 1f).apply {
                duration = 460
                interpolator = DecelerateInterpolator()
                start()
            }
            brand.translationY = 14f
            brand.animate().translationY(0f).setDuration(520)
                .setInterpolator(DecelerateInterpolator()).start()
        }, 760)

        version.postDelayed({
            ObjectAnimator.ofFloat(version, View.ALPHA, 0f, 1f).apply {
                duration = 500
                start()
            }
        }, 1150)

        splash.onFinished = { go() }

        // 动画被系统跳过（例如无障碍里关了动画）时的兜底
        splash.postDelayed({
            if (!isFinishing) go()
        }, 2600)
    }

    private fun go() {
        if (navigated || isFinishing) return
        navigated = true
        val target = if (!Prefs.setupDone && !Prefs.wizardSkipped) {
            Intent(this, SetupWizardActivity::class.java)
        } else {
            Intent(this, MainActivity::class.java)
        }
        startActivity(target)
        // 淡出，别硬切
        overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
        finish()
    }
}
