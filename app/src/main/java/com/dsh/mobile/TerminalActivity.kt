package com.dsh.mobile

import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

/**
 * 双通道终端：
 *  - 宿主机：/system/bin/sh（toybox），无需任何准备就能用，适合查系统信息
 *  - Ubuntu：proot 进 rootfs，装好 Node 后可直接跑 dsh CLI
 */
class TerminalActivity : AppCompatActivity() {

    private lateinit var tvOut: TextView
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var btnShell: MaterialButton
    private lateinit var tvHint: TextView

    private var ubuntuMode = false
    private val buffer = StringBuilder()
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_terminal)

        tvOut = findViewById(R.id.tv_out)
        scroll = findViewById(R.id.scroll)
        input = findViewById(R.id.et_cmd)
        btnShell = findViewById(R.id.btn_shell)
        tvHint = findViewById(R.id.tv_shell_hint)

        findViewById<ImageView>(R.id.btn_back).setOnClickListener { finish() }

        btnShell.setOnClickListener {
            ubuntuMode = !ubuntuMode
            updateShellLabel()
        }
        updateShellLabel()

        findViewById<ImageButton>(R.id.btn_run).setOnClickListener { runCurrent() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                runCurrent()
                true
            } else false
        }

        intent.getStringExtra("prefill")?.let {
            input.setText(it)
            if (Prefs.rootfsReady) {
                ubuntuMode = true
                updateShellLabel()
            }
        }
        print("DSH Terminal · " + android.os.Build.MODEL + " · ABI " + android.os.Build.SUPPORTED_ABIS.joinToString())
        print("提示：先 `pwd` 或 `ls` 试试；要进 Ubuntu 点右上角切换。")
    }

    private fun updateShellLabel() {
        btnShell.text = if (ubuntuMode) "切换到宿主机" else "切换到 Ubuntu"
        tvHint.text = if (ubuntuMode) {
            if (Prefs.rootfsReady) "Ubuntu 24.04 · proot" else "Ubuntu 未准备（去设置里点准备）"
        } else "宿主机 toybox · /system/bin/sh"
    }

    private fun runCurrent() {
        val cmd = input.text?.toString()?.trim().orEmpty()
        if (cmd.isEmpty() || busy) return
        input.setText("")
        print("$ " + cmd)
        busy = true
        if (ubuntuMode) {
            if (!Prefs.rootfsReady) {
                print("× rootfs 还没准备好：设置 → 本地运行时 → 准备 Ubuntu 环境")
                busy = false
                return
            }
            Thread {
                val code = LocalRuntime.exec(cmd, onLog = { line -> ui { print(line) } })
                ui { busy = false; print("[exit " + code + "]\n") }
            }.start()
        } else {
            Thread {
                try {
                    val pb = ProcessBuilder("/system/bin/sh", "-c", cmd)
                    pb.redirectErrorStream(true)
                    val p = pb.start()
                    p.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line -> ui { print(line) } }
                    }
                    val code = p.waitFor()
                    ui { print("[exit " + code + "]") }
                } catch (e: Throwable) {
                    ui { print("× " + (e.message ?: e.javaClass.simpleName)) }
                }
                ui { busy = false }
            }.start()
        }
    }

    private fun ui(block: () -> Unit) = runOnUiThread { block() }

    private fun print(line: String) {
        buffer.append(line).append("\n")
        if (buffer.length > 60000) buffer.delete(0, buffer.length - 60000)
        tvOut.text = buffer.toString()
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }
}