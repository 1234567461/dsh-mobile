package com.dsh.mobile

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment

class ToolsFragment : Fragment() {

    private data class Entry(
        val icon: Int,
        val title: String,
        val sub: String,
        val tint: Int,
        val open: () -> Unit
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_tools, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val list = { cls: Class<*> -> { startActivity(Intent(ctx, cls)) } }

        val runtime = listOf(
            Entry(R.drawable.ic_play, "初始化向导", "一步步选发行版、镜像、组件与挂载", 0xFF4EE3C1.toInt()) {
                startActivity(Intent(ctx, SetupWizardActivity::class.java))
            },
            Entry(R.drawable.ic_file, "挂载管理", "决定 Linux 里能看到手机哪些目录", 0xFF62C7FF.toInt()) {
                startActivity(Intent(ctx, SetupWizardActivity::class.java).putExtra(SetupWizardActivity.EXTRA_START_STEP, 3))
            },
            Entry(R.drawable.ic_terminal, "终端", "宿主机 shell / Linux proot 双通道", 0xFF4EE3C1.toInt(), list(TerminalActivity::class.java)),
            Entry(R.drawable.ic_file, "文件", "工作区、共享区与 rootfs 浏览", 0xFF8B6CFF.toInt(), list(FilesActivity::class.java)),
            Entry(R.drawable.ic_plugin, "插件市场", "9 个精选插件 · 可装到本机", 0xFFFFC46B.toInt()) {
                startActivity(Intent(ctx, SimpleListActivity::class.java).putExtra(SimpleListActivity.EXTRA_MODE, SimpleListActivity.MODE_PLUGINS))
            },
            Entry(R.drawable.ic_health, "健康自检", "架构 / 运行时 / 权限一次看清", 0xFF62C7FF.toInt()) {
                startActivity(Intent(ctx, SimpleListActivity::class.java).putExtra(SimpleListActivity.EXTRA_MODE, SimpleListActivity.MODE_HEALTH))
            }
        )

        val agent = listOf(
            Entry(R.drawable.ic_chat, "模型供应商", "DeepSeek / OpenAI / 国产大模型预设", 0xFF4EE3C1.toInt()) {
                startActivity(Intent(ctx, SimpleListActivity::class.java).putExtra(SimpleListActivity.EXTRA_MODE, SimpleListActivity.MODE_PROVIDERS))
            },
            Entry(R.drawable.ic_shield, "审批中心", "动手前先过你这一关", 0xFFFFC46B.toInt()) {
                startActivity(Intent(ctx, SimpleListActivity::class.java).putExtra(SimpleListActivity.EXTRA_MODE, SimpleListActivity.MODE_APPROVALS))
            },
            Entry(R.drawable.ic_clock, "定时任务", "按间隔自动跑并推送摘要", 0xFF8B6CFF.toInt()) {
                startActivity(Intent(ctx, SimpleListActivity::class.java).putExtra(SimpleListActivity.EXTRA_MODE, SimpleListActivity.MODE_TASKS))
            },
            Entry(R.drawable.ic_brain, "记忆库", "长期偏好自动注入上下文", 0xFF62C7FF.toInt()) {
                startActivity(Intent(ctx, SimpleListActivity::class.java).putExtra(SimpleListActivity.EXTRA_MODE, SimpleListActivity.MODE_MEMORY))
            },
            Entry(R.drawable.ic_phone, "手机操控", "无障碍读屏与点按，敏感页自动拦截", 0xFFFF6B81.toInt(), list(PhoneControlActivity::class.java)),
            Entry(R.drawable.ic_add, "工作流", "把多步任务串成一条技能", 0xFF4EE3C1.toInt(), list(WorkflowActivity::class.java))
        )

        val misc = listOf(
            Entry(R.drawable.ic_toolbox, "工具箱", "计算器 / 记账 / 待办，都在本地", 0xFF4EE3C1.toInt(), list(ToolboxActivity::class.java)),
            Entry(R.drawable.ic_palette, "外观工作室", "主题色、画质档位、液态玻璃", 0xFF8B6CFF.toInt(), list(ThemeActivity::class.java))
        )

        view.findViewById<LinearLayout>(R.id.grid_runtime).let { addGrid(it, runtime) }
        view.findViewById<LinearLayout>(R.id.grid_agent).let { addGrid(it, agent) }
        view.findViewById<LinearLayout>(R.id.grid_misc).let { addGrid(it, misc) }
    }

    private fun addGrid(container: LinearLayout, items: List<Entry>) {
        val dp = resources.displayMetrics.density
        items.chunked(2).forEach { pair ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = (10 * dp).toInt() }
            }
            pair.forEachIndexed { idx, e ->
                val card = buildCard(e)
                val lp = LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (idx == 1) marginStart = (10 * dp).toInt()
                }
                card.layoutParams = lp
                row.addView(card)
            }
            if (pair.size == 1) {
                val spacer = View(requireContext()).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = (10 * dp).toInt() }
                }
                row.addView(spacer)
            }
            container.addView(row)
        }
    }

    private fun buildCard(e: Entry): View {
        val ctx = requireContext()
        val dp = resources.displayMetrics.density
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = ctx.getDrawable(R.drawable.card_inner)
            setPadding((14 * dp).toInt(), (14 * dp).toInt(), (14 * dp).toInt(), (14 * dp).toInt())
            isClickable = true
            setOnClickListener { e.open() }
        }
        val icon = ImageView(ctx).apply {
            setImageResource(e.icon)
            setColorFilter(e.tint)
            layoutParams = LinearLayout.LayoutParams((20 * dp).toInt(), (20 * dp).toInt())
        }
        card.addView(icon)
        card.addView(TextView(ctx).apply {
            text = e.title
            textSize = 15f
            setTextColor(0xFFF3F5FA.toInt())
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, (10 * dp).toInt(), 0, (3 * dp).toInt())
        })
        card.addView(TextView(ctx).apply {
            text = e.sub
            textSize = 11f
            setTextColor(0xFF8A92A6.toInt())
            maxLines = 2
        })
        return card
    }
}
