package com.dsh.mobile

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.dsh.mobile.ui.PetState
import com.dsh.mobile.ui.PetView
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch

class ThemeActivity : AppCompatActivity() {

    private val accents = listOf(
        "薄荷" to 0xFF4EE3C1.toInt(),
        "紫罗兰" to 0xFF8B6CFF.toInt(),
        "琥珀" to 0xFFFFC46B.toInt(),
        "樱粉" to 0xFFFF8FA3.toInt(),
        "海蓝" to 0xFF62C7FF.toInt()
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_theme)

        findViewById<ImageView>(R.id.btn_back).setOnClickListener { finish() }

        val row = findViewById<LinearLayout>(R.id.accent_row)
        accents.forEachIndexed { i, (name, color) ->
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(
                        if (Prefs.themeAccent == i) (3 * resources.displayMetrics.density).toInt() else 0,
                        0xFFFFFFFF.toInt()
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    (36 * resources.displayMetrics.density).toInt(),
                    (36 * resources.displayMetrics.density).toInt()
                ).apply { marginEnd = (12 * resources.displayMetrics.density).toInt() }
                setOnClickListener {
                    Prefs.themeAccent = i
                    recreateRow(row)
                }
            }
            row.addView(dot)
        }

        val label = TextView(this).apply {
            text = accents.getOrNull(Prefs.themeAccent)?.first ?: ""
            textSize = 12f
            setTextColor(0xFF8A92A6.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(label)

        val label2 = TextView(this).apply {
            text = accents.getOrNull(Prefs.themeAccent)?.first ?: ""
            textSize = 12f
            setTextColor(0xFF8A92A6.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(label2)

        val toggle = findViewById<MaterialButtonToggleGroup>(R.id.toggle_quality)
        toggle.check(
            when (Prefs.quality) {
                Prefs.QUALITY_SMOOTH -> R.id.btn_smooth
                Prefs.QUALITY_ULTRA -> R.id.btn_ultra
                else -> R.id.btn_std
            }
        )
        toggle.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            Prefs.quality = when (id) {
                R.id.btn_smooth -> Prefs.QUALITY_SMOOTH
                R.id.btn_ultra -> Prefs.QUALITY_ULTRA
                else -> Prefs.QUALITY_STD
            }
            applyQuality()
        }

        val swGlass = findViewById<MaterialSwitch>(R.id.switch_glass)
        swGlass.isChecked = Prefs.glassEnabled
        swGlass.setOnCheckedChangeListener { _, checked ->
            if (checked && !Prefs.glassEnabled) {
                GlassGate.confirm(this) { ok ->
                    if (ok) {
                        Prefs.glassEnabled = true
                        applyGlass()
                    } else {
                        swGlass.isChecked = false
                    }
                }
            } else if (!checked && Prefs.glassEnabled) {
                Prefs.glassEnabled = false
                applyGlass()
            }
        }

        val preview = findViewById<PetView>(R.id.preview)
        preview.state = PetState.IDLE
        preview.speedScale = if (Prefs.powerGuard) 0.75f else 1f
        preview.setOnClickListener {
            preview.state = PetState.HAPPY
            preview.postDelayed({ preview.state = PetState.IDLE }, 1200)
        }
        applyQuality()
    }

    private fun recreateRow(row: LinearLayout) {
        row.removeAllViews()
        accents.forEachIndexed { i, (name, color) ->
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(
                        if (Prefs.themeAccent == i) (3 * resources.displayMetrics.density).toInt() else 0,
                        0xFFFFFFFF.toInt()
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    (36 * resources.displayMetrics.density).toInt(),
                    (36 * resources.displayMetrics.density).toInt()
                ).apply { marginEnd = (12 * resources.displayMetrics.density).toInt() }
                setOnClickListener {
                    Prefs.themeAccent = i
                    recreateRow(row)
                }
            }
            row.addView(dot)
        }
        row.addView(TextView(this).apply {
            text = accents.getOrNull(Prefs.themeAccent)?.first ?: ""
            textSize = 12f
            setTextColor(0xFF8A92A6.toInt())
            gravity = Gravity.CENTER_VERTICAL
        })
    }

    private fun applyQuality() {
        val preview = findViewById<PetView>(R.id.preview)
        preview.speedScale = when (Prefs.quality) {
            Prefs.QUALITY_SMOOTH -> 0.6f
            Prefs.QUALITY_ULTRA -> 1f
            else -> 0.85f
        }
    }

    private fun applyGlass() {
        val root = window.decorView
        walk(root)
    }

    private fun walk(v: View) {
        if (v is com.dsh.mobile.ui.GlassCard) v.setGlass(Prefs.glassEnabled)
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
    }
}