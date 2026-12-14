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

        btnPrepare.setOnClickListener {
            btnPrepare.isEnabled = false
            Thread {
                val ok = LocalRuntime.installProot(::postLog) && LocalRuntime.prepareRootfs(::postLog)
                ui {
                    btnPrepare.isEnabled = true
                    refreshRuntime()
                    appendLog(if (ok) "√ 环境准备完成" else "× 环境准备失败，看上面的日志")
                }
            }.start()
        }

        btnBootstrap.setOnClickListener {
            if (!Prefs.rootfsReady) {
                appendLog("× 先点「准备 Ubuntu 环境」")
                return@setOnClickListener
            }
            btnBootstrap.isEnabled = false
            Thread {
                LocalRuntime.bootstrap(::postLog)
                ui {
                    btnBootstrap.isEnabled = true
                    refreshRuntime()
                }
            }.start()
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
        tvRuntimeState.text = LocalRuntime.statusText()
    }
}
