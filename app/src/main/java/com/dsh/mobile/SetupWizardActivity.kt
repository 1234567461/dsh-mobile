package com.dsh.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * 初始化向导：一步一步选，选完才动手。
 *
 * 1 发行版 → 2 镜像 → 3 组件 → 4 文件访问 → 5 确认并执行（带进度、日志、停止）
 * 每一步都写清楚「要下多少、装在哪儿、会改什么」，不做黑箱。
 */
class SetupWizardActivity : AppCompatActivity() {

    private var step = 0
    private val total = 5

    private lateinit var content: LinearLayout
    private lateinit var dots: LinearLayout
    private lateinit var tvTitle: TextView
    private lateinit var tvSub: TextView
    private lateinit var tvSkip: TextView
    private lateinit var btnPrev: MaterialButton
    private lateinit var btnNext: MaterialButton

    private var distroId = "ubuntu2404"
    private var mirrorId = "huawei"
    private var nodeMajor = if (LocalRuntime.abiTag() == "arm64") "24" else "22"
    private var installDsh = true

    private var running = false
    private var finished = false
    private val ui = Handler(Looper.getMainLooper())

    private var logView: TextView? = null
    private var progressView: LinearProgressIndicator? = null
    private val logBuf = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup_wizard)

        content = findViewById(R.id.content)
        dots = findViewById(R.id.dots)
        tvTitle = findViewById(R.id.tv_step_title)
        tvSub = findViewById(R.id.tv_step_sub)
        tvSkip = findViewById(R.id.tv_skip)
        btnPrev = findViewById(R.id.btn_prev)
        btnNext = findViewById(R.id.btn_next)

        distroId = Prefs.distroId
        nodeMajor = Prefs.nodeMajor.let { if (it == "22" || it == "24") it else nodeMajor }
        step = intent.getIntExtra(EXTRA_START_STEP, 0).coerceIn(0, total - 1)
        if (Prefs.mountIds.isBlank()) {
            Prefs.mountIds = Mounts.defaultIds(this).joinToString(",")
        }

        findViewById<ImageView>(R.id.btn_back).setOnClickListener {
            if (running) {
                confirmStopDialog()
            } else if (step == 0) {
                skipAll()
            } else {
                step--
                render()
            }
        }

        tvSkip.setOnClickListener {
            if (running) confirmStopDialog() else skipAll()
        }

        btnPrev.setOnClickListener {
            if (running) return@setOnClickListener
            if (step > 0) {
                step--
                render()
            }
        }

        btnNext.setOnClickListener {
            if (running) {
                confirmStopDialog()
                return@setOnClickListener
            }
            if (step < total - 1) {
                step++
                render()
            } else {
                runSetup()
            }
        }

        render()
    }

    private fun skipAll() {
        AlertDialog.Builder(this)
            .setTitle("先跳过？")
            .setMessage("不装本地 Linux 也能用：远程主机与直连模式照样可用。\n随时可以在「设置 → 初始化向导」里补装。")
            .setPositiveButton("跳过") { _, _ ->
                Prefs.wizardSkipped = true
                goMain()
            }
            .setNegativeButton("继续配置", null)
            .show()
    }

    private fun goMain() {
        startActivity(Intent(this, MainActivity::class.java))
        overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
        finish()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------------- 渲染 ----------------
    private fun render() {
        content.removeAllViews()
        renderDots()
        val titles = arrayOf(
            "选择发行版" to "决定 Linux 的基础系统与软件版本",
            "选择镜像源" to "决定从哪台服务器下载，国内建议用清华",
            "安装组件" to "Node 版本与是否同时装 dsh",
            "文件访问" to "把手机上的哪些目录挂进 Linux",
            "确认并开始" to "核对清单，然后一次性装好"
        )
        tvTitle.text = titles[step].first
        tvSub.text = titles[step].second

        btnPrev.visibility = if (step == 0) View.INVISIBLE else View.VISIBLE
        btnPrev.text = "上一步"
        btnPrev.isEnabled = true
        when (step) {
            total - 1 -> btnNext.text = "开始安装"
            else -> btnNext.text = "下一步"
        }
        tvSkip.visibility = if (step == total - 1) View.GONE else View.VISIBLE

        when (step) {
            0 -> stepDistro()
            1 -> stepMirror()
            2 -> stepComponents()
            3 -> stepMounts()
            else -> stepConfirm()
        }
    }

    private fun renderDots() {
        dots.removeAllViews()
        for (i in 0 until total) {
            val active = i == step
            val passed = i < step
            dots.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(4).toFloat()
                    setColor(
                        when {
                            active -> 0xFF4EE3C1.toInt()
                            passed -> 0x664EE3C1
                            else -> 0x26FFFFFF
                        }
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    if (active) dp(22) else dp(8), dp(3)
                ).apply { marginEnd = dp(5) }
            })
        }
    }

    /** 一张可选卡片：左边标题 + 说明，右边选中标记 */
    private fun optionCard(title: String, sub: String, note: String, selected: Boolean, onPick: () -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(if (selected) 0xFF12241F.toInt() else 0xFF101319.toInt())
                setStroke(dp(1), if (selected) 0xFF4EE3C1.toInt() else 0x1FFFFFFF)
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            setOnClickListener { onPick() }
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(0xFFF3F5FA.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        head.addView(TextView(this).apply {
            text = if (selected) "已选" else ""
            textSize = 11f
            setTextColor(0xFF4EE3C1.toInt())
        })
        box.addView(head)
        box.addView(TextView(this).apply {
            text = sub
            textSize = 12f
            setTextColor(0xFF8A92A6.toInt())
            setPadding(0, dp(6), 0, 0)
        })
        if (note.isNotBlank()) {
            box.addView(TextView(this).apply {
                text = note
                textSize = 11f
                setTextColor(0xFF5C6478.toInt())
                setPadding(0, dp(4), 0, 0)
            })
        }
        box.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        return box
    }

    private fun sectionLabel(t: String) {
        content.addView(TextView(this).apply {
            text = t
            textSize = 13f
            setTextColor(0xFF5C6478.toInt())
            setPadding(0, dp(4), 0, dp(10))
        })
    }

    private fun notice(text: String, warn: Boolean = false) {
        content.addView(TextView(this).apply {
            this.text = text
            textSize = 11f
            setTextColor(if (warn) 0xFFFFC46B.toInt() else 0xFF5C6478.toInt())
            setPadding(dp(2), dp(8), dp(2), 0)
        })
    }

    // ---------------- 各步骤 ----------------
    private fun stepDistro() {
        sectionLabel("基础系统")
        LocalRuntime.distros.forEach { d ->
            content.addView(
                optionCard(
                    d.label,
                    d.note,
                    "镜像：" + LocalRuntime.archiveName(d),
                    d.id == distroId
                ) {
                    distroId = d.id
                    render()
                }
            )
        }
        notice("两个都是 64/32 位自适应：64 位机型拉 arm64，32 位拉 armhf。")
        notice("已装过别的版本时，继续会清空旧环境重装。", warn = true)
    }

    private fun stepMirror() {
        sectionLabel("下载来源")
        LocalRuntime.mirrors.forEach { m ->
            content.addView(
                optionCard(m.label, m.note, "", m.id == mirrorId) {
                    mirrorId = m.id
                    render()
                }
            )
        }
        notice("选中的源失败时会自动回落到其它源重试，不用手动改。")
    }

    private fun stepComponents() {
        sectionLabel("Node.js 版本")
        listOf("22" to "Node 22 · 32 位设备用，配 dsh 0.2.1", "24" to "Node 24 · 64 位设备用，配最新 dsh")
            .forEach { (v, sub) ->
                content.addView(optionCard("Node $v", sub, "", v == nodeMajor) {
                    nodeMajor = v
                    render()
                })
            }

        sectionLabel("同时安装 DSH")
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(0xFF101319.toInt())
                setStroke(dp(1), 0x1FFFFFFF)
            }
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        col.addView(TextView(this).apply {
            text = "安装 dsh CLI"
            textSize = 14f
            setTextColor(0xFFF3F5FA.toInt())
        })
        col.addView(TextView(this).apply {
            text = "npm install -g @deepseek-ai/dsh，装完可直接在终端里跑"
            textSize = 11f
            setTextColor(0xFF8A92A6.toInt())
            setPadding(0, dp(3), 0, 0)
        })
        row.addView(col)
        val sw = MaterialSwitch(this).apply {
            isChecked = installDsh
            setOnCheckedChangeListener { _, checked -> installDsh = checked }
        }
        row.addView(sw)
        content.addView(row)
        notice("网络不稳时可以先不装，之后在设置里补。")
    }

    private fun stepMounts() {
        val granted = Mounts.hasStoragePermission(this)
        if (!granted) {
            content.addView(TextView(this).apply {
                text = "未授予存储权限 —— 不给权限的话，Linux 里看不到手机上的任何文件。\n" +
                    Mounts.permissionHint()
                textSize = 12f
                setTextColor(0xFFFFC46B.toInt())
                setPadding(0, 0, 0, dp(10))
            })
            content.addView(MaterialButton(this).apply {
                text = "去授权"
                setOnClickListener { requestStorage() }
                layoutParams = LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(12) }
            })
        } else {
            content.addView(TextView(this).apply {
                text = "√ 存储权限已授予"
                textSize = 12f
                setTextColor(0xFF4EE3C1.toInt())
                setPadding(0, 0, 0, dp(10))
            })
        }

        sectionLabel("挂载进 Linux 的目录")
        Mounts.available(this).forEach { p ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(0xFF101319.toInt())
                    setStroke(dp(1), 0x14FFFFFF)
                }
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            col.addView(TextView(this).apply {
                text = p.label
                textSize = 14f
                setTextColor(0xFFF3F5FA.toInt())
            })
            col.addView(TextView(this).apply {
                text = p.hostPath + "  →  " + p.guestPath
                textSize = 10f
                setTextColor(0xFF5C6478.toInt())
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(col)
            row.addView(MaterialSwitch(this).apply {
                isChecked = Mounts.isOn(p.id)
                setOnCheckedChangeListener { _, c -> Mounts.toggle(this@SetupWizardActivity, p.id, c) }
            })
            content.addView(row)
        }

        notice("挂载是只读意义上的共享目录，不会复制文件；Linux 里改文件等于直接改手机上的文件。", warn = true)
    }

    private fun stepConfirm() {
        sectionLabel("即将执行")
        val d = LocalRuntime.distros.firstOrNull { it.id == distroId } ?: LocalRuntime.distros[0]
        val m = LocalRuntime.mirrors.firstOrNull { it.id == mirrorId } ?: LocalRuntime.mirrors[0]
        val mounts = Mounts.available(this).filter { Mounts.isOn(it.id) }

        val lines = listOf(
            "发行版" to d.label,
            "镜像源" to m.label + "（失败自动回落）",
            "归档" to LocalRuntime.archiveName(d),
            "Node" to "v$nodeMajor",
            "dsh" to if (installDsh) "安装" else "跳过",
            "挂载" to if (mounts.isEmpty()) "无" else mounts.joinToString("、") { it.label },
            "安装位置" to "App 私有目录（约 250–400 MB）"
        )
        lines.forEach { (k, v) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(2), dp(7), dp(2), dp(7))
            }
            row.addView(TextView(this).apply {
                text = k
                textSize = 12f
                setTextColor(0xFF8A92A6.toInt())
                layoutParams = LinearLayout.LayoutParams(dp(78), -2)
            })
            row.addView(TextView(this).apply {
                text = v
                textSize = 12f
                setTextColor(0xFFF3F5FA.toInt())
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            content.addView(row)
        }

        content.addView(TextView(this).apply {
            text = LocalRuntime.archHint()
            textSize = 11f
            setTextColor(
                if (LocalRuntime.abiTag() == null) 0xFFFF6B81.toInt() else 0xFF5C6478.toInt()
            )
            setPadding(dp(2), dp(12), dp(2), 0)
        })
        content.addView(TextView(this).apply {
            text = "点开始后会挂一条常驻通知，里面随时可以「停止」。"
            textSize = 11f
            setTextColor(0xFF5C6478.toInt())
            setPadding(dp(2), dp(6), dp(2), 0)
        })
    }

    // ---------------- 权限 ----------------
    private fun requestStorage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                        .setData(Uri.parse("package:$packageName"))
                )
            } catch (e: Throwable) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestPermissions(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ), 91
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 91) render()
    }

    override fun onResume() {
        super.onResume()
        if (step == 3 && !running) render()
    }

    // ---------------- 执行 ----------------
    private fun runSetup() {
        if (LocalRuntime.abiTag() == null) {
            Toast.makeText(this, LocalRuntime.archHint(), Toast.LENGTH_LONG).show()
            return
        }
        if (Prefs.rootfsReady && Prefs.distroId != distroId) {
            AlertDialog.Builder(this)
                .setTitle("会清空旧环境")
                .setMessage("当前已装的是 " + Prefs.distroLabel + "，继续将删除它并重装。\n已装的 dsh 与插件也会一起没掉。")
                .setPositiveButton("继续重装") { _, _ -> startInstall() }
                .setNegativeButton("取消", null)
                .show()
            return
        }
        startInstall()
    }

    private fun startInstall() {
        running = true
        LocalRuntime.resetCancel()
        content.removeAllViews()

        tvSkip.visibility = View.GONE
        btnPrev.text = "停止安装"
        btnPrev.visibility = View.VISIBLE
        btnPrev.isEnabled = true
        btnPrev.setOnClickListener { confirmStopDialog() }
        btnNext.text = "安装中…"
        btnNext.isEnabled = false

        content.addView(TextView(this).apply {
            text = "正在安装"
            textSize = 18f
            setTextColor(0xFFF3F5FA.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
        })

        progressView = LinearProgressIndicator(this).apply {
            isIndeterminate = true
            trackCornerRadius = dp(3)
            layoutParams = LinearLayout.LayoutParams(-1, dp(4)).apply {
                topMargin = dp(14)
                bottomMargin = dp(14)
            }
        }
        content.addView(progressView)

        logView = TextView(this).apply {
            text = "准备中…"
            textSize = 10f
            setTextColor(0xFF9AA4B8.toInt())
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setTextIsSelectable(true)
        }
        val sv = ScrollView(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0xFF0A0C12.toInt())
                setStroke(dp(1), 0x14FFFFFF)
            }
            addView(logView)
            layoutParams = LinearLayout.LayoutParams(-1, dp(280))
        }
        content.addView(sv)

        RuntimeService.start(this)

        val plan = LocalRuntime.Plan(distroId, mirrorId, nodeMajor, installDsh)
        Thread {
            var ok = true
            var stage = ""
            try {
                stage = "写入 proot"
                postProg(3, "写入 proot 与依赖库")
                if (!LocalRuntime.installProot(::postLog)) ok = false

                if (ok && !LocalRuntime.cancelled) {
                    stage = "下载 rootfs"
                    ok = LocalRuntime.prepareRootfs(plan, ::postLog) { pct ->
                        postProg(pct, "下载 " + plan.distro.label)
                    }
                }

                if (ok && !LocalRuntime.cancelled) {
                    stage = "安装组件"
                    LocalRuntime.ensureMountDirs()
                    postProg(0, "进入 proot，安装基础工具与 Node")
                    ok = LocalRuntime.bootstrap(plan, ::postLog) { pct, text ->
                        postProg(pct, text)
                    }
                }
            } catch (e: Throwable) {
                postLog("× " + stage + " 出错：" + (e.message ?: e.javaClass.simpleName))
                ok = false
            }

            val wasCancelled = LocalRuntime.cancelled
            if (wasCancelled) ok = false
            ui.post {
                running = false
                if (ok) {
                    Prefs.setupDone = true
                    Prefs.wizardSkipped = false
                    RuntimeService.finish(this, plan.distro.label + " 已就绪")
                    onSuccess(plan)
                } else {
                    RuntimeService.finish(this, if (wasCancelled) "已停止" else "安装未完成")
                    onFail(wasCancelled)
                }
            }
        }.start()
    }

    private fun onSuccess(plan: LocalRuntime.Plan) {
        content.removeAllViews()
        tvTitle.text = "安装完成"
        tvSub.text = plan.distro.label + " 已可用"
        btnPrev.visibility = View.GONE
        btnNext.text = "进入应用"
        btnNext.isEnabled = true
        btnNext.setOnClickListener { goMain() }

        content.addView(TextView(this).apply {
            text = "√"
            textSize = 46f
            setTextColor(0xFF4EE3C1.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(30), 0, dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        content.addView(TextView(this).apply {
            text = plan.distro.label + " 已经装好" + (if (plan.installDsh) "，dsh 也可以直接用了" else "")
            textSize = 14f
            setTextColor(0xFFF3F5FA.toInt())
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        content.addView(TextView(this).apply {
            text = "Node " + plan.nodeMajor + " · 占用 " + LocalRuntime.rootfsSizeMb() + " MB\n" +
                "去「工具 → 终端」可以进 Linux 里敲命令"
            textSize = 12f
            setTextColor(0xFF8A92A6.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
    }

    private fun onFail(cancelled: Boolean) {
        btnPrev.text = "重新配置"
        btnPrev.visibility = View.VISIBLE
        btnPrev.isEnabled = true
        btnPrev.setOnClickListener {
            step = total - 1
            render()
        }
        btnNext.text = "重试"
        btnNext.isEnabled = true
        btnNext.setOnClickListener { startInstall() }
        postLog(if (cancelled) "× 已停止，可以重新开始" else "× 安装失败，看上面日志定位")
    }

    private fun confirmStopDialog() {
        AlertDialog.Builder(this)
            .setTitle("停止安装？")
            .setMessage("会中断下载/安装并回收 proot 进程，已下载的部分会删除。")
            .setPositiveButton("停止") { _, _ ->
                LocalRuntime.cancel()
                RuntimeService.stop(this)
                postLog("… 正在停止")
            }
            .setNegativeButton("继续装", null)
            .show()
    }

    // 日志节流：npm/proot 一秒能吐几十行，逐行 setText 会把弱机 UI 线程堵死
    private val logPending = StringBuilder()
    private var logFlushScheduled = false

    private fun postLog(line: String) {
        synchronized(logPending) { logPending.append(line).append("\n") }
        if (logFlushScheduled) return
        logFlushScheduled = true
        ui.postDelayed({
            logFlushScheduled = false
            val add = synchronized(logPending) {
                val t = logPending.toString()
                logPending.setLength(0)
                t
            }
            if (add.isEmpty()) return@postDelayed
            logBuf.append(add)
            if (logBuf.length > 12000) logBuf.delete(0, logBuf.length - 12000)
            val v = logView ?: return@postDelayed
            v.text = logBuf.toString()
            (v.parent as? ScrollView)?.fullScroll(View.FOCUS_DOWN)
        }, 250)
    }

    private fun postProg(pct: Int, text: String) {
        ui.post {
            progressView?.let {
                if (pct <= 0) {
                    it.isIndeterminate = true
                } else {
                    it.isIndeterminate = false
                    it.setProgressCompat(pct, true)
                }
            }
            RuntimeService.progress(this, text, pct)
        }
    }

    override fun onBackPressed() {
        if (running) {
            confirmStopDialog()
            return
        }
        if (step > 0) {
            step--
            render()
        } else {
            skipAll()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (running) LocalRuntime.cancel()
    }

    companion object {
        const val EXTRA_START_STEP = "start_step"
    }
}
