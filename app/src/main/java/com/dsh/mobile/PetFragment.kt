package com.dsh.mobile

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.dsh.mobile.ui.PetState
import com.dsh.mobile.ui.PetView
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider

class PetFragment : Fragment() {

    private lateinit var preview: PetView
    private lateinit var status: TextView
    private lateinit var toggle: MaterialButton

    private data class Action(val label: String, val state: PetState)

    private val actions = listOf(
        Action("待机", PetState.IDLE),
        Action("思考", PetState.THINK),
        Action("执行", PetState.WORK),
        Action("睡觉", PetState.SLEEP),
        Action("开心", PetState.HAPPY),
        Action("出错", PetState.ERROR)
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_pet, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        preview = view.findViewById(R.id.pet_preview)
        status = view.findViewById(R.id.tv_pet_status)
        toggle = view.findViewById(R.id.btn_toggle_pet)

        preview.state = PetState.IDLE

        toggle.setOnClickListener { toggleService() }
        view.findViewById<View>(R.id.btn_grant).setOnClickListener { requestOverlay() }

        buildActions(view)
        bindSliders(view)
        refreshState()
    }

    private fun buildActions(root: View) {
        val row = root.findViewById<LinearLayout>(R.id.action_row)
        val dp = resources.displayMetrics.density
        actions.forEachIndexed { i, a ->
            val tv = TextView(requireContext()).apply {
                text = a.label
                textSize = 13f
                setTextColor(0xFFF3F5FA.toInt())
                background = resources.getDrawable(R.drawable.pill, null)
                setPadding((16 * dp).toInt(), (9 * dp).toInt(), (16 * dp).toInt(), (9 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                    marginEnd = (8 * dp).toInt()
                }
                setOnClickListener {
                    preview.state = a.state
                }
            }
            row.addView(tv)
        }
    }

    private fun bindSliders(root: View) {
        val gravity = root.findViewById<Slider>(R.id.slider_gravity)
        val bounce = root.findViewById<Slider>(R.id.slider_bounce)
        val size = root.findViewById<Slider>(R.id.slider_size)
        val alpha = root.findViewById<Slider>(R.id.slider_alpha)

        gravity.value = Prefs.gravity.toFloat().coerceIn(0f, 100f)
        bounce.value = Prefs.bounce.toFloat().coerceIn(0f, 100f)
        size.value = Prefs.petSize.toFloat().coerceIn(60f, 180f)
        alpha.value = Prefs.petAlpha.toFloat().coerceIn(30f, 100f)

        gravity.addOnChangeListener { _, v, _ -> Prefs.gravity = v.toInt() }
        bounce.addOnChangeListener { _, v, _ -> Prefs.bounce = v.toInt() }
        size.addOnChangeListener { _, v, _ ->
            Prefs.petSize = v.toInt()
            preview.requestLayout()
        }
        alpha.addOnChangeListener { _, v, _ -> Prefs.petAlpha = v.toInt() }
    }

    private fun canOverlay(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(requireContext()) else true

    private fun requestOverlay() {
        if (canOverlay()) {
            Toast.makeText(requireContext(), "悬浮窗权限已授予", Toast.LENGTH_SHORT).show()
            return
        }
        val i = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:" + requireContext().packageName)
        )
        startActivity(i)
    }

    private fun toggleService() {
        if (Prefs.petRunning) {
            requireContext().stopService(Intent(requireContext(), PetService::class.java))
            Prefs.petRunning = false
            refreshState()
            return
        }
        if (!canOverlay()) {
            Toast.makeText(requireContext(), "先授予「显示在其他应用上层」权限", Toast.LENGTH_SHORT).show()
            requestOverlay()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            requireContext().checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 42)
        }
        startPetService()
    }

    private fun startPetService() {
        val i = Intent(requireContext(), PetService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            requireContext().startForegroundService(i)
        } else {
            requireContext().startService(i)
        }
        Prefs.petRunning = true
        status.postDelayed({ refreshState() }, 400)
    }

    fun refreshState() {
        if (!::status.isInitialized) return
        status.text = if (Prefs.petRunning) getString(R.string.pet_overlay_on) else getString(R.string.pet_overlay_off)
        toggle.text = if (Prefs.petRunning) getString(R.string.pet_stop) else getString(R.string.pet_start)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (::preview.isInitialized) {
            if (hidden) preview.setAnimating(false) else preview.setAnimating(true)
        }
        if (!hidden) refreshState()
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }
}