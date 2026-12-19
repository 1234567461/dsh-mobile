package com.dsh.mobile

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.dsh.mobile.ui.GlassCard
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import kotlin.math.roundToInt

class DashboardFragment : Fragment() {

    private val handler = Handler(Looper.getMainLooper())
    private val startedAt = SystemClock.elapsedRealtime()

    private lateinit var tvUptime: TextView
    private lateinit var tvCpu: TextView
    private lateinit var tvMem: TextView
    private lateinit var tvQueue: TextView
    private lateinit var tvEngineStatus: TextView
    private lateinit var tvGlassHint: TextView
    private lateinit var tvPetState: TextView
    private lateinit var tvLogLine: TextView
    private lateinit var switchGlass: MaterialSwitch
    private lateinit var qualityGroup: MaterialButtonToggleGroup
    private lateinit var modeGroup: MaterialButtonToggleGroup

    private var cpuLastTotal = 0L
    private var cpuLastIdle = 0L
    private var cpuPercent = -1

    private val ticker = object : Runnable {
        override fun run() {
            refreshMetrics()
            handler.postDelayed(this, 1200)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_dashboard, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        tvUptime = view.findViewById(R.id.tv_uptime)
        tvCpu = view.findViewById(R.id.tv_cpu)
        tvMem = view.findViewById(R.id.tv_mem)
        tvQueue = view.findViewById(R.id.tv_queue)
        tvEngineStatus = view.findViewById(R.id.tv_engine_status)
        tvGlassHint = view.findViewById(R.id.tv_glass_hint)
        tvPetState = view.findViewById(R.id.tv_pet_state)
        tvLogLine = view.findViewById(R.id.tv_log_line)
        switchGlass = view.findViewById(R.id.switch_glass)
        qualityGroup = view.findViewById(R.id.toggle_quality)
        modeGroup = view.findViewById(R.id.toggle_mode)

        view.findViewById<TextView>(R.id.tv_head_badge).text =
            "v" + (requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName ?: "1.0.0")

        bindQuick(view)
        bindMode()
        bindQuality()
        bindGlass()
        bindSwitches(view)
        refreshMetrics()
    }

    private fun bindQuick(root: View) {
        root.findViewById<View>(R.id.quick_new).setOnClickListener {
            startActivity(android.content.Intent(requireContext(), ChatActivity::class.java))
        }
        root.findViewById<View>(R.id.quick_pet).setOnClickListener {
            (activity as? MainActivity)?.switchTo("pet")
        }
        root.findViewById<View>(R.id.quick_approval).setOnClickListener {
            startActivity(android.content.Intent(requireContext(), ChatActivity::class.java).apply {
                putExtra("seed", "有一条待确认的操作：是否允许 Agent 在当前项目运行 npm install？")
            })
        }
        root.findViewById<View>(R.id.quick_log).setOnClickListener {
            startActivity(android.content.Intent(requireContext(), ChatActivity::class.java).apply {
                putExtra("seed", "把刚才的运行日志贴出来并总结失败原因")
            })
        }
    }

    private fun bindMode() {
        val id = when (Prefs.engineMode) {
            Prefs.MODE_REMOTE -> R.id.btn_remote
            Prefs.MODE_DIRECT -> R.id.btn_direct
            else -> R.id.btn_local
        }
        modeGroup.check(id)
        modeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            Prefs.engineMode = when (checkedId) {
                R.id.btn_remote -> Prefs.MODE_REMOTE
                R.id.btn_direct -> Prefs.MODE_DIRECT
                else -> Prefs.MODE_LOCAL
            }
            updateEngineLine()
        }
        updateEngineLine()
    }

    private fun updateEngineLine() {
        tvEngineStatus.text = when (Prefs.engineMode) {
            Prefs.MODE_REMOTE -> "远程模式 · " + Prefs.host + ":" + Prefs.port
            Prefs.MODE_DIRECT -> "直连模式 · " + Prefs.model
            else -> "本地模式 · proot/Ubuntu 运行时"
        }
    }

    private fun bindQuality() {
        val id = when (Prefs.quality) {
            Prefs.QUALITY_SMOOTH -> R.id.btn_q_smooth
            Prefs.QUALITY_ULTRA -> R.id.btn_q_ultra
            else -> R.id.btn_q_std
        }
        qualityGroup.check(id)
        qualityGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            Prefs.quality = when (checkedId) {
                R.id.btn_q_smooth -> Prefs.QUALITY_SMOOTH
                R.id.btn_q_ultra -> Prefs.QUALITY_ULTRA
                else -> Prefs.QUALITY_STD
            }
            updateGlassHint()
        }
    }

    private fun qualityName(): String = when (Prefs.quality) {
        Prefs.QUALITY_SMOOTH -> "流畅"
        Prefs.QUALITY_ULTRA -> "精致"
        else -> "标准"
    }

    private fun updateGlassHint() {
        tvGlassHint.text = if (Prefs.glassEnabled) {
            "当前：" + qualityName() + "画质 · 液态玻璃已开启（每帧多一层模糊合成）"
        } else {
            "当前：" + qualityName() + "画质 · 玻璃关闭，日常使用已足够"
        }
    }

    private fun bindGlass() {
        switchGlass.isChecked = Prefs.glassEnabled
        updateGlassHint()
        switchGlass.setOnCheckedChangeListener { _, checked ->
            if (checked && !Prefs.glassEnabled) {
                // 先问一遍：画质够不够用、性能够不够，再决定要不要开
                GlassGate.confirm(requireContext()) { ok ->
                    if (ok) {
                        Prefs.glassEnabled = true
                        applyGlassToRoots()
                    } else {
                        switchGlass.isChecked = false
                    }
                    updateGlassHint()
                }
            } else if (!checked && Prefs.glassEnabled) {
                Prefs.glassEnabled = false
                applyGlassToRoots()
                updateGlassHint()
            }
        }
    }

    private fun applyGlassToRoots() {
        val roots = listOfNotNull(view, activity?.window?.decorView)
        roots.forEach { walkGlass(it) }
    }

    private fun walkGlass(v: View) {
        if (v is GlassCard) v.setGlass(Prefs.glassEnabled)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walkGlass(v.getChildAt(i))
        }
    }

    private fun bindSwitches(root: View) {
        bindRow(root, R.id.row_power, "省电护栏", "后台降帧，锁屏停动画", Prefs.powerGuard) { Prefs.powerGuard = it }
        bindRow(root, R.id.row_link, "桌宠状态联动", "思考 / 执行 / 出错时自动换表情", Prefs.petLink) { Prefs.petLink = it }
        bindRow(root, R.id.row_ball, "悬浮球快捷呼叫", "任意界面唤起居中对话", Prefs.floatingBall) { Prefs.floatingBall = it }
        bindRow(root, R.id.row_receipt, "通知回执", "任务完成后推送摘要", Prefs.receipt) { Prefs.receipt = it }
        bindRow(root, R.id.row_offline, "纯离线模式", "不发起任何外网的请求", Prefs.offlineOnly) { Prefs.offlineOnly = it }
    }

    private fun bindRow(root: View, id: Int, title: String, sub: String, initial: Boolean, onChange: (Boolean) -> Unit) {
        val row = root.findViewById<View>(id) ?: return
        row.findViewById<TextView>(R.id.row_title)?.text = title
        row.findViewById<TextView>(R.id.row_sub)?.text = sub
        val sw = row.findViewById<MaterialSwitch>(R.id.row_switch) ?: return
        sw.isChecked = initial
        sw.setOnCheckedChangeListener { _, checked -> onChange(checked) }
    }

    private fun refreshMetrics() {
        val up = (SystemClock.elapsedRealtime() - startedAt) / 1000
        tvUptime.text = String.format("UP %02d:%02d:%02d", up / 3600, (up % 3600) / 60, up % 60)

        sampleCpu()
        tvCpu.text = if (cpuPercent >= 0) "$cpuPercent%" else "—"

        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / 1024 / 1024
        val maxMb = rt.maxMemory() / 1024 / 1024
        tvMem.text = "$usedMb/${maxMb}M"

        tvQueue.text = "0"
        tvPetState.text = if (Prefs.petRunning) "悬浮中" else "未开启"
        tvLogLine.text = if (Prefs.bootstrapDone) "dsh · 已就绪" else "rootfs 待准备"
    }

    private fun sampleCpu() {
        try {
            val line = java.io.File("/proc/stat").readLines().firstOrNull { it.startsWith("cpu ") } ?: return
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 5) return
            val idle = parts[4].toLong()
            var total = 0L
            for (i in 1 until parts.size) total += (parts[i].toLongOrNull() ?: 0L)
            if (cpuLastTotal > 0) {
                val dt = total - cpuLastTotal
                val di = idle - cpuLastIdle
                if (dt > 0) {
                    cpuPercent = (((dt - di).toFloat() / dt) * 100).roundToInt().coerceIn(0, 100)
                }
            }
            cpuLastTotal = total
            cpuLastIdle = idle
        } catch (_: Throwable) {
            // 部分机型屏蔽 /proc/stat，保持 ——
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isHidden) handler.post(ticker)
        if (::switchGlass.isInitialized) {
            switchGlass.isChecked = Prefs.glassEnabled
            updateGlassHint()
            updateEngineLine()
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    /**
     * hide() 不会触发 onPause，页面被切走后计时器要自己停，
     * 否则五个页面叠加起来会一直抢主线程，表现为「点一下界面卡住」。
     */
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        handler.removeCallbacks(ticker)
        if (!hidden) handler.post(ticker)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        handler.removeCallbacks(ticker)
    }
}