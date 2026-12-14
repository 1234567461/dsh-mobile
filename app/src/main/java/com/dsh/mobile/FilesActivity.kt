package com.dsh.mobile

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
import java.io.File

class FilesActivity : AppCompatActivity() {

    private lateinit var rv: RecyclerView
    private lateinit var tvPath: TextView
    private lateinit var adapter: FileAdapter
    private var current: File = File(filesDir, "host-home")
    private val roots = mutableListOf<Pair<String, File>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list_page)

        findViewById<ImageView>(R.id.btn_back).setOnClickListener { finish() }
        tvPath = findViewById(R.id.tv_path)
        rv = findViewById(R.id.rv)
        rv.layoutManager = LinearLayoutManager(this)
        adapter = FileAdapter(mutableListOf()) { f -> onFileClick(f) }
        rv.adapter = adapter

        // 三个区域：工作区（App 私有）、共享区（host-home，proot 内可见）、rootfs
        if (!current.exists()) current.mkdirs()
        roots.add("工作区" to filesDir)
        roots.add("共享区" to File(filesDir, "host-home"))
        if (Prefs.rootfsReady) roots.add("rootfs" to LocalRuntime.rootfs)

        findViewById<MaterialButton>(R.id.btn_action).apply {
            text = "区域"
            setOnClickListener {
                val names = roots.map { it.first }.toTypedArray()
                AlertDialog.Builder(this@FilesActivity)
                    .setTitle("切换到")
                    .setItems(names) { _, which ->
                        current = roots[which].second
                        current.mkdirs()
                        load()
                    }.show()
            }
        }

        findViewById<TextView>(R.id.tv_sub).text = "工作区 / 共享区 / rootfs"
        load()
    }

    private fun load() {
        tvPath.text = current.absolutePath
        val list = current.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
        adapter.data.clear()
        if (current.parentFile != null && current.absolutePath != filesDir.absolutePath) {
            adapter.data.add(File(current.parentFile, ".."))
        }
        adapter.data.addAll(list)
        adapter.notifyDataSetChanged()
    }

    private fun onFileClick(f: File) {
        if (f.name == "..") {
            current = f.absoluteFile
            load()
            return
        }
        if (f.isDirectory) {
            current = f
            load()
            return
        }
        val size = f.length()
        if (size > 512 * 1024) {
            Toast.makeText(this, "文件较大（" + size / 1024 + " KB），只在终端里处理", Toast.LENGTH_SHORT).show()
            return
        }
        val text = try {
            f.readText()
        } catch (e: Throwable) {
            "读不出来：" + e.message
        }
        AlertDialog.Builder(this)
            .setTitle(f.name)
            .setMessage(text.take(6000))
            .setPositiveButton("关闭", null)
            .setNeutralButton("复制路径") { _, _ ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("path", f.absolutePath))
                Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private class FileAdapter(
        val data: MutableList<File>,
        val onClick: (File) -> Unit
    ) : RecyclerView.Adapter<FileAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.tv_row_title)
            val sub: TextView = v.findViewById(R.id.tv_row_sub)
            val badge: TextView = v.findViewById(R.id.tv_row_badge)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_row, parent, false))

        override fun getItemCount() = data.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val f = data[position]
            holder.title.text = if (f.name == "..") "← 返回上级" else f.name
            holder.sub.text = if (f.isDirectory) "文件夹" else humanSize(f.length())
            holder.badge.visibility = View.GONE
            holder.itemView.setOnClickListener { onClick(f) }
        }

        private fun humanSize(b: Long): String = when {
            b > 1024 * 1024 -> (b / 1024 / 1024).toString() + " MB"
            b > 1024 -> (b / 1024).toString() + " KB"
            else -> b.toString() + " B"
        }
    }
}
