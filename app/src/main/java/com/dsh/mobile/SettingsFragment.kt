package com.dsh.mobile

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsFragment : Fragment() {

    private lateinit var tvRuntimeState: TextView
    private lateinit var tvLog: TextView
    private lateinit var btnPrepare: MaterialButton
    private lateinit var btnBootstrap: MaterialButton

    private val logBuffer = StringBuilder()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_settings, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        tvRuntimeState = view.findViewById(R.id.tv_runtime_state)
        tvLog = view.findViewById(R.id.tv_runtime_log)
        btnPrepare = view.findViewById(R.id.btn_prepare)
        btnBootstrap = view.findViewById(R.id.btn_bootstrap)

        val etBase = view.findViewById<TextInputEditText>(R.id.et_base_url)
        val etKey = view.findViewById<TextInputEditText>(R.id.et_api_key)
        val etModel = view.findViewById<TextInputEditText>(R.id.et_model)
        val etHost = view.findViewById<TextInputEditText>(R.id.et_host)
        val etPort = view.findViewById<TextInputEditText>(R.id.et_port)
        val etPair = view.findViewById<TextInputEditText>(R.id.et_pair)

        etBase.setText(Prefs.baseUrl)
        etKey.setText(Prefs.apiKey)
        etModel.setText(Prefs.model)
        etHost.setText(Prefs.host)
        etPort.setText(Prefs.port)
        etPair.setText(Prefs.pairCode)

        view.findViewById<View>(R.id.btn_save).setOnClickListener {
            Prefs.baseUrl = etBase.text?.toString()?.trim().orEmpty()
            Prefs.apiKey = etKey.text?.toString()?.trim().orEmpty()
            Prefs.model = etModel.text?.toString()?.trim().orEmpty()
            Prefs.host = etHost.text?.toString()?.trim().orEmpty()
            Prefs.port = etPort.text?.toString()?.trim().orEmpty()
            Prefs.pairCode = etPair.text?.toString()?.trim().orEmpty()
            appendLog("√ 配置已保存")
        }

        btnPrepare.text = "打开初始化向导"
        btnPrepare.setOnClickListener {
            startActivity(android.content.Intent(requireContext(), SetupWizardActivity::class.java))
        }

        btnBootstrap.text = "重装 / 修复环境"
        btnBootstrap.setOnClickListener {
            val msg = if (Prefs.rootfsReady) {
                "当前：" + Prefs.distroLabel + "（" + LocalRuntime.rootfsSizeMb() + " MB）\n" +
                    "重装会清空现有环境，已装的 dsh 与插件会一起没掉。"
            } else {
                "还没装本地环境，进向导一步步选就行。"
            }
            androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle("重装环境")
                .setPositiveButton("进向导") { _, _ ->
                    Prefs.wizardSkipped = false
                    startActivity(android.content.Intent(requireContext(), SetupWizardActivity::class.java))
                }
                .setNegativeButton("取消", null)
                .show()
        }

        refreshRuntime()
        appendLog("运行时就绪检查：" + LocalRuntime.statusText())
    }

    private fun ui(block: () -> Unit) {
        activity?.runOnUiThread { if (isAdded) block() }
    }

    private fun postLog(line: String) = ui { appendLog(line) }

    private fun appendLog(line: String) {
        logBuffer.append("[").append(fmt.format(Date())).append("] ").append(line).append("\n")
        if (logBuffer.length > 4000) logBuffer.delete(0, logBuffer.length - 4000)
        tvLog.text = logBuffer.toString()
    }

    private fun refreshRuntime() {
        val mounts = runCatching { Mounts.enabled(requireContext()) }.getOrDefault(emptyList())
        tvRuntimeState.text = buildString {
            append(LocalRuntime.statusText())
            if (Prefs.rootfsReady) {
                append("\n占用 ").append(LocalRuntime.rootfsSizeMb()).append(" MB")
            }
            append("\n挂载 ").append(if (mounts.isEmpty()) "无" else mounts.joinToString("、") { it.label })
        }
    }
}