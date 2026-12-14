package com.dsh.mobile

import android.app.ProgressDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import org.json.JSONArray
import org.json.JSONObject

/**
 * 工作流：把多步指令串成一条「技能」，一键从头跑到尾。
 * 相当于 DSH Go 的技能回放，但步骤与顺序完全由用户自己写，跑完能看到每步结果。
 */
class WorkflowActivity : AppCompatActivity() {

    private lateinit var adapter: FlowAdapter
    private val flows = mutableListOf<Flow>()

    data class Flow(val name: String, val steps: List<String>)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list_page)

        findViewById<ImageView>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tv_sub).text = "多步任务一键跑完"
        findViewById<TextView>(R.id.tv_path).text = "长按删除 · 点按运行"

        val rv = findViewById<RecyclerView>(R.id.rv)
        rv.layoutManager = LinearLayoutManager(this)
        adapter = FlowAdapter(flows)
        rv.adapter = adapter

        findViewById<MaterialButton>(R.id.btn_action).apply {
            text = "新增"
            setOnClickListener { editFlow(null) }
        }

        load()
    }

    private fun load() {
        flows.clear()
        flows.addAll(readFlows())
        adapter.notifyDataSetChanged()
    }

    private fun readFlows(): List<Flow> {
        val out = mutableListOf<Flow>()
        try {
            val arr = JSONArray(Prefs.flowsJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val steps = mutableListOf<String>()
                val sa = o.optJSONArray("steps") ?: JSONArray()
                for (j in 0 until sa.length()) steps.add(sa.getString(j))
                out.add(Flow(o.optString("name"), steps))
            }
        } catch (_: Throwable) { }
        if (out.isEmpty()) {
            out.add(
                Flow(
                    "每日开工检查",
                    listOf("列出当前工作区里昨天修改过的文件", "给出今天最该先做的三件事")
                )
            )
            out.add(
                Flow(
                    "发布前自检",
                    listOf("检查签名与 ABI 配置是否一致", "生成一段可以直接贴到 Release 的更新说明")
                )
            )
        }
        return out
    }

    private fun persist(list: List<Flow>) {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(JSONObject().apply {
                put("name", f.name)
                put("steps", JSONArray().apply { f.steps.forEach { put(it) } })
            })
        }
        Prefs.flowsJson = arr.toString()
    }

    private fun editFlow(src: Flow?) {
        val nameEt = android.widget.EditText(this).apply {
            hint = "工作流名称"
            setText(src?.name ?: "")
        }
        val stepsEt = android.widget.EditText(this).apply {
            hint = "每一步一行"
            minLines = 4
            setText(src?.steps?.joinToString("\n") ?: "")
            gravity = android.view.Gravity.TOP
        }
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(40, 20, 40, 0)
        }
        box.addView(nameEt)
        box.addView(stepsEt)

        AlertDialog.Builder(this)
            .setTitle(if (src == null) "新增工作流" else "编辑工作流")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val name = nameEt.text.toString().trim().ifBlank { "未命名" }
                val steps = stepsEt.text.toString().split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                if (steps.isEmpty()) {
                    Toast.makeText(this, "至少要一步", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val list = readFlows().filterNot { it.name == (src?.name ?: name) }.toMutableList()
                list.add(Flow(name, steps))
                persist(list)
                load()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun run(f: Flow) {
        val dlg = ProgressDialog(this).apply {
            setMessage("准备中…")
            setCancelable(true)
            show()
        }
        Thread {
            val results = StringBuilder()
            f.steps.forEachIndexed { i, step ->
                runOnUiThread { dlg.setMessage("第 " + (i + 1) + "/" + f.steps.size + " 步：" + step.take(20)) }
                PetBus.setState(PetStateLite.WORK)
                val r = ReplyEngine.answer(step)
                results.append("【第 ").append(i + 1).append(" 步】").append(step).append("\n")
                    .append(r).append("\n\n")
            }
            PetBus.setState(PetStateLite.HAPPY)
            runOnUiThread {
                dlg.dismiss()
                AlertDialog.Builder(this)
                    .setTitle(f.name)
                    .setMessage(results.toString().take(8000))
                    .setPositiveButton("关闭", null)
                    .show()
            }
        }.start()
    }

    private inner class FlowAdapter(val data: List<Flow>) : RecyclerView.Adapter<FlowAdapter.VH>() {

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.tv_row_title)
            val sub: TextView = v.findViewById(R.id.tv_row_sub)
            val badge: TextView = v.findViewById(R.id.tv_row_badge)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_row, parent, false))

        override fun getItemCount() = data.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val f = data[position]
            holder.title.text = f.name
            holder.sub.text = f.steps.joinToString(" → ").take(120)
            holder.badge.visibility = View.VISIBLE
            holder.badge.text = f.steps.size.toString() + " 步"
            holder.itemView.setOnClickListener { run(f) }
            holder.itemView.setOnLongClickListener {
                AlertDialog.Builder(this@WorkflowActivity)
                    .setTitle(f.name)
                    .setItems(arrayOf("编辑", "删除")) { _, which ->
                        if (which == 0) editFlow(f) else {
                            persist(readFlows().filterNot { it.name == f.name })
                            load()
                        }
                    }.show()
                true
            }
        }
    }
}
