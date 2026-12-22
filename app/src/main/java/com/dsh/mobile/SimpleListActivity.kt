package com.dsh.mobile

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.StatFs
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 一个页面承载六个「列表型」功能：供应商 / 审批 / 定时任务 / 记忆 / 插件 / 健康自检。
 * 复用同一套卡片行，保持视觉一致，避免为每个小模块写一套 Activity。
 */
class SimpleListActivity : AppCompatActivity() {

    private lateinit var rv: RecyclerView
    private lateinit var adapter: RowAdapter
    private lateinit var fab: ExtendedFloatingActionButton
    private lateinit var tvTitle: TextView
    private lateinit var tvSub: TextView

    private var mode: String = MODE_PROVIDERS
    private val rows = mutableListOf<Row>()

    data class Row(
        val title: String,
        val sub: String,
        val badge: String = "",
        val badgeColor: Int = 0xFF4EE3C1.toInt(),
        val onClick: () -> Unit = {},
        val onLongClick: (() -> Unit)? = null
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_list)
        mode = intent.getStringExtra(MODE_PLUGINS)?.let { it } ?: intent.getStringExtra("mode") ?: MODE_PROVIDERS

        tvTitle = findViewById(R.id.tv_title)
        tvSub = findViewById(R.id.tv_sub)
        fab = findViewById(R.id.fab)
        rv = findViewById(R.id.rv)
        rv.layoutManager = LinearLayoutManager(this)
        adapter = RowAdapter(rows)
        rv.adapter = adapter

        findViewById<ImageView>(R.id.btn_back).setOnClickListener { finish() }

        when (mode) {
            MODE_PROVIDERS -> {
                tvTitle.text = "模型供应商"
                tvSub.text = "多供应商预设 · 一键切换"
                fab.visibility = View.VISIBLE
                fab.text = "新增"
                fab.setOnClickListener { editProvider(null) }
            }
            MODE_APPROVALS -> {
                tvTitle.text = "审批中心"
                tvSub.text = "Agent 动手前，先过你这一关"
            }
            MODE_TASKS -> {
                tvTitle.text = "定时任务"
                tvSub.text = "按间隔自动跑，完成推送摘要"
                fab.visibility = View.VISIBLE
                fab.text = "新增任务"
                fab.setOnClickListener { editTask(null) }
            }
            MODE_MEMORY -> {
                tvTitle.text = "记忆库"
                tvSub.text = "长期偏好会自动注入系统提示"
                fab.visibility = View.VISIBLE
                fab.text = "记一条"
                fab.setOnClickListener { editMemory(null) }
            }
            MODE_PLUGINS -> {
                tvTitle.text = "插件市场"
                tvSub.text = "精选 DSH 插件 · 一键装到本机或远程主机"
                fab.visibility = View.VISIBLE
                fab.text = "打开市场"
                fab.setOnClickListener {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Prefs.marketUrl)))
                }
            }
            MODE_HEALTH -> {
                tvTitle.text = "健康自检"
                tvSub.text = "跑一遍就知道哪里没就绪"
                fab.visibility = View.VISIBLE
                fab.text = "重新检测"
                fab.setOnClickListener {
                    refresh()
                    Toast.makeText(this, "已重新检测", Toast.LENGTH_SHORT).show()
                }
            }
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        rows.clear()
        when (mode) {
            MODE_PROVIDERS -> {
                val active = Providers.active().id
                Providers.all().forEach { p ->
                    rows.add(
                        Row(
                            p.name,
                            p.baseUrl + "\n" + p.model + " · " + p.note,
                            if (p.id == active) "使用中" else "",
                            if (p.id == active) 0xFF4EE3C1.toInt() else 0xFF8A92A6.toInt(),
                            onClick = {
                                Providers.activate(p.id)
                                refresh()
                                Toast.makeText(this, "已切换到 " + p.name, Toast.LENGTH_SHORT).show()
                            },
                            onLongClick = {
                                AlertDialog.Builder(this)
                                    .setTitle("编辑或删除")
                                    .setItems(arrayOf("编辑", "删除", "取消")) { _, which ->
                                        when (which) {
                                            0 -> editProvider(p)
                                            1 -> {
                                                Providers.delete(p.id)
                                                refresh()
                                            }
                                            else -> {}
                                        }
                                    }.show()
                            }
                        )
                    )
                }
            }

            MODE_APPROVALS -> {
                val list = Store.approvals()
                if (list.isEmpty()) {
                    rows.add(Row("没有待审批的操作", "Agent 现在不需要你确认任何东西"))
                }
                list.sortedByDescending { it.state == "pending" }.forEach { a ->
                    rows.add(
                        Row(
                            a.title,
                            a.detail + "\n风险：" + when (a.risk) {
                                "high" -> "高"
                                "mid" -> "中"
                                else -> "低"
                            } + " · " + timeText(a.createdAt),
                            when (a.state) {
                                "allowed" -> "已允许"
                                "denied" -> "已拒绍"
                                else -> "待确认"
                            },
                            when (a.state) {
                                "allowed" -> 0xFF4EE3C1.toInt()
                                "denied" -> 0xFFFF6B81.toInt()
                                else -> 0xFFFFC46B.toInt()
                            },
                            onClick = {
                                if (a.state != "pending") return@Row
                                AlertDialog.Builder(this)
                                    .setTitle(a.title)
                                    .setMessage(a.detail)
                                    .setPositiveButton("允许执行") { _, _ ->
                                        a.state = "allowed"
                                        Store.saveApprovals(Store.approvals().map { if (it.id == a.id) a else it })
                                        PetBus.setState(PetStateLite.WORK)
                                        refresh()
                                    }
                                    .setNegativeButton("拒绍") { _, _ ->
                                        a.state = "denied"
                                        Store.saveApprovals(Store.approvals().map { if (it.id == a.id) a else it })
                                        PetBus.setState(PetStateLite.IDLE)
                                        refresh()
                                    }
                                    .show()
                            }
                        )
                    )
                }
            }

            MODE_TASKS -> {
                Store.tasks().forEach { t ->
                    rows.add(
                        Row(
                            t.title,
                            t.prompt + "\n每 " + t.everyMinutes + " 分钟 · 上次 " +
                                if (t.lastRun == 0L) "未运行" else timeText(t.lastRun),
                            if (t.enabled) "运行中" else "已暂停",
                            if (t.enabled) 0xFF4EE3C1.toInt() else 0xFF8A92A6.toInt(),
                            onClick = {
                                val list = Store.tasks()
                                list.firstOrNull { it.id == t.id }?.enabled = !t.enabled
                                Store.saveTasks(list)
                                Scheduler.syncAll(this)
                                refresh()
                            },
                            onLongClick = {
                                AlertDialog.Builder(this)
                                    .setTitle(t.title)
                                    .setItems(arrayOf("编辑", "立即跑一次", "删除")) { _, which ->
                                        when (which) {
                                            0 -> editTask(t)
                                            1 -> {
                                                val i = Intent(this, TaskReceiver::class.java)
                                                    .setAction("com.dsh.mobile.TASK")
                                                    .putExtra("task_id", t.id)
                                                sendBroadcast(i)
                                                Toast.makeText(this, "已触发", Toast.LENGTH_SHORT).show()
                                            }
                                            2 -> {
                                                Store.saveTasks(Store.tasks().filterNot { it.id == t.id })
                                                Scheduler.syncAll(this)
                                                refresh()
                                            }
                                        }
                                    }.show()
                            }
                        )
                    )
                }
            }

            MODE_MEMORY -> {
                Store.memories().forEach { m ->
                    rows.add(
                        Row(
                            m.key,
                            m.value,
                            onClick = { editMemory(m) },
                            onLongClick = {
                                Store.saveMemories(Store.memories().filterNot { it.id == m.id })
                                refresh()
                            }
                        )
                    )
                }
            }

            MODE_PLUGINS -> {
                rows.add(Row("商城地址可自定义", Prefs.marketUrl, "点击修改", onClick = {
                    val et = EditText(this).apply {
                        setText(Prefs.marketUrl)
                        inputType = InputType.TYPE_TEXT_VARIATION_URI
                    }
                    AlertDialog.Builder(this)
                        .setTitle("自定义商城 HTTPS 目录")
                        .setView(et)
                        .setPositiveButton("保存") { _, _ ->
                            Prefs.marketUrl = et.text.toString().trim()
                            refresh()
                        }
                        .setNegativeButton("取消", null)
                        .show()
                }))
                Registry.plugins.forEach { p ->
                    rows.add(
                        Row(
                            p.name,
                            p.desc + "\n" + p.author + " · " + p.category,
                            p.category,
                            when (p.category) {
                                "桌面" -> 0xFF8B6CFF.toInt()
                                "工具" -> 0xFF4EE3C1.toInt()
                                else -> 0xFFFFC46B.toInt()
                            },
                            onClick = {
                                androidx.appcompat.app.AlertDialog.Builder(this)
                                    .setTitle(p.name)
                                    .setMessage(p.desc + "\n\n命令：\n" + p.cmd)
                                    .setPositiveButton("安装到本机") { _, _ -> installPlugin(p) }
                                    .setNeutralButton("复制命令") { _, _ ->
                                        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        cm.setPrimaryClip(android.content.ClipData.newPlainText("cmd", p.cmd))
                                        Toast.makeText(this, "已复制，可贴到远程主机执行", Toast.LENGTH_SHORT).show()
                                    }
                                    .setNegativeButton("关闭", null)
                                    .show()
                            }
                        )
                    )
                }
            }

            MODE_HEALTH -> healthRows()
        }
        adapter.notifyDataSetChanged()
    }

    private fun healthRows() {
        val abi = android.os.Build.SUPPORTED_ABIS.joinToString(", ")
        val is64 = android.os.Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
        rows.add(Row("CPU 架构", abi, if (is64) "64 位" else "32 位", 0xFF4EE3C1.toInt()))
        rows.add(Row("安装兼容性", "本包不含 native 库，32/64 位设备均可安装", "通用", 0xFF4EE3C1.toInt()))
        rows.add(
            Row(
                "本地运行时", LocalRuntime.statusText(),
                if (Prefs.rootfsReady) "就绪" else "未就绪",
                if (Prefs.rootfsReady) 0xFF4EE3C1.toInt() else 0xFFFFC46B.toInt()
            )
        )
        val proot = java.io.File(LocalRuntime.abiDir(), "proot")
        rows.add(
            Row(
                "proot 二进制",
                if (proot.exists()) proot.absolutePath + " · " + (proot.length() / 1024) + " KB" else "未落地，去设置里点「准备 Ubuntu 环境」",
                if (proot.exists()) "存在" else "缺失",
                if (proot.exists()) 0xFF4EE3C1.toInt() else 0xFFFF6B81.toInt()
            )
        )
        rows.add(
            Row(
                "悬浮窗权限",
                if (android.provider.Settings.canDrawOverlays(this)) "已授予，桌宠可显示在其他应用上层" else "未授予",
                if (android.provider.Settings.canDrawOverlays(this)) "可用" else "未授权",
                if (android.provider.Settings.canDrawOverlays(this)) 0xFF4EE3C1.toInt() else 0xFFFFC46B.toInt()
            )
        )
        rows.add(
            Row(
                "无障碍（手机操控）",
                if (DshA11yService.available()) "已连接，可读屏与点按" else "未开启，点击去设置",
                if (DshA11yService.available()) "已连接" else "未开启",
                if (DshA11yService.available()) 0xFF4EE3C1.toInt() else 0xFFFFC46B.toInt(),
                onClick = {
                    startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            )
        )
        rows.add(Row("当前网络", Net.type(), "", 0xFF8A92A6.toInt()))
        val sf = StatFs(filesDir.absolutePath)
        val freeMb = sf.availableBytes / 1024 / 1024
        rows.add(
            Row(
                "可用存储", freeMb.toString() + " MB", if (freeMb > 800) "充足" else "偏紧",
                if (freeMb > 800) 0xFF4EE3C1.toInt() else 0xFFFFC46B.toInt()
            )
        )
        val p = Providers.active()
        rows.add(
            Row(
                "当前模型", p.name + " · " + p.model,
                if (p.apiKey.isNotBlank() || p.kind == "ollama") "已配置" else "缺 Key",
                if (p.apiKey.isNotBlank() || p.kind == "ollama") 0xFF4EE3C1.toInt() else 0xFFFFC46B.toInt(),
                onClick = { startActivity(Intent(this, SimpleListActivity::class.java).putExtra(EXTRA_MODE, MODE_PROVIDERS)) }
            )
        )
        rows.add(Row("累计用量", Prefs.totalTokens.toString() + " tokens · 约 " + (Prefs.totalCostCents / 100.0) + " 元", "", 0xFF8A92A6.toInt()))
    }

    private fun timeText(t: Long): String = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(t))

    /** 真装插件：在 proot 里跑 dsh CLI，输出实时刷到弹窗，随时能停 */
    private fun installPlugin(p: Registry.PluginEntry) {
        if (LocalRuntime.abiTag() == null) {
            Toast.makeText(this, LocalRuntime.archHint(), Toast.LENGTH_LONG).show()
            return
        }
        if (!Prefs.bootstrapDone) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("本机还没有 dsh")
                .setMessage("插件要装在 Linux 环境里的 dsh 上。先去初始化向导把环境装好，回来再点安装。")
                .setPositiveButton("去初始化") { _, _ ->
                    startActivity(Intent(this, SetupWizardActivity::class.java))
                }
                .setNegativeButton("取消", null)
                .show()
            return
        }

        val buffer = StringBuilder()
        val tv = TextView(this).apply {
            textSize = 10f
            setTextColor(0xFF9AA4B8.toInt())
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(36, 24, 36, 12)
            setTextIsSelectable(true)
        }
        val sv = android.widget.ScrollView(this).apply { addView(tv) }
        val ui = android.os.Handler(android.os.Looper.getMainLooper())
        var stopped = false

        fun log(line: String) {
            buffer.append(line).append("\n")
            if (buffer.length > 10000) buffer.delete(0, buffer.length - 10000)
            ui.post {
                tv.text = buffer.toString()
                sv.post { sv.fullScroll(View.FOCUS_DOWN) }
            }
        }

        LocalRuntime.resetCancel()
        RuntimeService.start(this)
        log("→ " + p.cmd)

        val dlg = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("安装 " + p.name)
            .setView(sv)
            .setPositiveButton("后台运行", null)
            .setNeutralButton("停止", null)
            .setCancelable(false)
            .create()

        dlg.setOnShowListener {
            dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (stopped) return@setOnClickListener
                stopped = true
                LocalRuntime.cancel()
                RuntimeService.stop(this)
                log("… 已请求停止")
            }
        }
        dlg.show()

        Thread {
            // DshPlugins.install 先自动补 pnpm、放行 pnpm 构建脚本，再跑 dsh plugin add
            val ok = DshPlugins.install(p.cmd, ::log)
            val cancelled = LocalRuntime.cancelled
            ui.post {
                RuntimeService.finish(this, if (ok) p.name + " 已安装" else "安装未完成")
                log(if (ok) "√ 安装完成" else if (cancelled) "× 已停止" else "× 安装失败，看上面输出")
                dlg.setTitle(
                    (if (ok) "√ 完成 · " else "× 未完成 · ") + p.name
                )
                dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)?.text = "关闭"
                dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL)?.text = "去终端验证"
                dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                    startActivity(Intent(this, TerminalActivity::class.java).apply {
                        putExtra("prefill", "dsh plugin list")
                    })
                }
            }
        }.start()
    }

    // ---------- 编辑弹窗 ----------
    private fun formDialog(title: String, fields: List<Pair<String, String>>, onSave: (List<String>) -> Unit) {
        val dp = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (12 * dp).toInt(), (20 * dp).toInt(), 0)
        }
        val edits = mutableListOf<EditText>()
        fields.forEach { (hint, value) ->
            val et = EditText(this).apply {
                this.hint = hint
                setText(value)
                setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
                textSize = 14f
            }
            box.addView(et)
            edits.add(et)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("保存") { _, _ -> onSave(edits.map { it.text.toString().trim() }) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun editProvider(src: Provider?) {
        val p = src?.copy() ?: Providers.newDraft()
        formDialog(
            if (src == null) "新增供应商" else "编辑供应商",
            listOf(
                "名称" to p.name,
                "Base URL（以 /v1 结尾）" to p.baseUrl,
                "模型名" to p.model,
                "API Key" to p.apiKey,
                "备注" to p.note
            )
        ) { v ->
            p.name = v[0].ifBlank { "未命名" }
            p.baseUrl = v[1]
            p.model = v[2]
            p.apiKey = v[3]
            p.note = v[4]
            Providers.save(p)
            refresh()
        }
    }

    private fun editTask(src: ScheduledTask?) {
        val t = src?.copy() ?: ScheduledTask(Store.newId("t"), "", "", 60, true)
        formDialog(
            if (src == null) "新增定时任务" else "编辑定时任务",
            listOf(
                "任务名" to t.title,
                "要执行的指令" to t.prompt,
                "间隔（分钟，最小 15）" to t.everyMinutes.toString()
            )
        ) { v ->
            t.title = v[0].ifBlank { "未命名任务" }
            t.prompt = v[1]
            t.everyMinutes = v[2].toIntOrNull()?.coerceAtLeast(15) ?: 60
            val list = Store.tasks().filterNot { it.id == t.id }.toMutableList()
            list.add(t)
            Store.saveTasks(list)
            Scheduler.syncAll(this)
            refresh()
        }
    }

    private fun editMemory(src: MemoryItem?) {
        val m = src?.copy() ?: MemoryItem(Store.newId("m"), "", "")
        formDialog(
            if (src == null) "新增记忆" else "编辑记忆",
            listOf("键（例如：常用工作区）" to m.key, "值" to m.value)
        ) { v ->
            m.key = v[0]
            m.value = v[1]
            val list = Store.memories().filterNot { it.id == m.id }.toMutableList()
            list.add(m)
            Store.saveMemories(list)
            refresh()
        }
    }

    // ---------- 适配器 ----------
    private class RowAdapter(private val data: List<Row>) : RecyclerView.Adapter<RowAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.tv_row_title)
            val sub: TextView = v.findViewById(R.id.tv_row_sub)
            val badge: TextView = v.findViewById(R.id.tv_row_badge)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_row, parent, false))

        override fun getItemCount() = data.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val r = data[position]
            holder.title.text = r.title
            holder.sub.text = r.sub
            if (r.badge.isBlank()) {
                holder.badge.visibility = View.GONE
            } else {
                holder.badge.visibility = View.VISIBLE
                holder.badge.text = r.badge
                holder.badge.setTextColor(r.badgeColor)
                holder.badge.background = holder.itemView.resources.getDrawable(R.drawable.badge_mint, null)
            }
            holder.itemView.setOnClickListener { r.onClick() }
            holder.itemView.setOnLongClickListener {
                r.onLongClick?.invoke()
                r.onLongClick != null
            }
        }
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_PROVIDERS = "providers"
        const val MODE_APPROVALS = "approvals"
        const val MODE_TASKS = "tasks"
        const val MODE_MEMORY = "memory"
        const val MODE_PLUGINS = "plugins"
        const val MODE_HEALTH = "health"
    }
}

/** 精选插件清单：只放可核实的仓库/命令，装与不装由用户决定 */
object Registry {

    data class PluginEntry(
        val name: String,
        val author: String,
        val desc: String,
        val cmd: String,
        val category: String
    )

    val plugins = listOf(
        PluginEntry(
            "鲸鱼娘桌宠 Live2D", "Andersen216",
            "DSH Web 界面里的 Live2D 桌宠，跟着 agent 状态换表情，点一下就能对话。",
            "dsh plugin --profile web add github:Andersen216/dsh-whale-girl-live2d", "桌面"
        ),
        PluginEntry(
            "dsh-pet-live2d", "A8Chann",
            "可拖动、跟随鼠标、按会话状态换动作，右键面板可换装。",
            "dsh plugin --profile web add dsh-pet-live2d", "桌面"
        ),
        PluginEntry(
            "小鲸鱼余额挂件", "MeteorNOX",
            "盯 DeepSeek 账户余额，支持拖拽吸附与数字滚动动画。",
            "dsh plugin --profile web add github:MeteorNOX/DeepSeek-Balance-Whale-Widget", "桌面"
        ),
        PluginEntry(
            "dsh-cost-meter", "Han-1413141",
            "会话与模型成本、token 用量、预算与供应商余额，双语界面。",
            "dsh plugin --profile web add dsh-cost-meter", "工具"
        ),
        PluginEntry(
            "dsh-mobile-plugin", "WNLUO",
            "手机远程操控 DSH：看会话、发消息、点审批、管文件，无需公网 IP。",
            "dsh plugin --profile web add github:WNLUO/dsh-mobile-plugin", "连接"
        ),
        PluginEntry(
            "dsh-visualize", "社区",
            "在对话里生成可交互的可视化卡片。",
            "dsh plugin --profile web add dsh-visualize", "工具"
        ),
        PluginEntry(
            "agent-team-gui", "toolclub",
            "多模型工作流团队：动态规划、DAG、每个 agent 独立模型与工具。",
            "dsh plugin --profile web add dsh-agent-team-gui", "团队"
        ),
        PluginEntry(
            "dsh-android", "ZSeven-W",
            "在对话里构建并操作 Android 模拟器或 USB 真机，全走 adb。",
            "dsh plugin --profile web add dsh-android", "工具"
        ),
        PluginEntry(
            "网页搜索统一层", "社区",
            "把 Tavily、Exa、Firecrawl 归一成 web_search 与 web_fetch。",
            "dsh plugin --profile web add dsh-web-tool-provider", "工具"
        )
    )
}
