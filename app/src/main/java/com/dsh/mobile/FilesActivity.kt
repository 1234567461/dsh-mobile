package com.dsh.mobile

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat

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
    private lateinit var current: File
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
        current = File(filesDir, "host-home")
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
                        val target = roots[which].second
                        runCatching { if (!target.exists()) target.mkdirs() }
                        current = target
                        load()
                    }.show()
            }
        }

        findViewById<TextView>(R.id.tv_sub).text = "工作区 / 共享区 / rootfs"
        load()
    }

    private fun load() {
        val dir = current.absoluteFile
        tvPath.text = dir.absolutePath
        // listFiles() 的契约：IO 错误 / 不可访问返回 null，不抛异常。
        // 有些 ROM 会抛，所以 try 和 null 两种都要接。
        val files = try {
            dir.listFiles()
        } catch (e: Throwable) {
            null
        }
        adapter.data.clear()
        if (files == null) {
            adapter.notifyDataSetChanged()
            Toast.makeText(
                this,
                if (!dir.exists()) "目录不存在：" + dir.absolutePath
                else "列不出这个目录（权限或 SELinux 限制）：" + dir.absolutePath,
                Toast.LENGTH_LONG
            ).show()
            return
        }
        if (!dir.canRead()) {
            // canRead() 只能当快速提示，真兜底是上面的 null 判断
            Toast.makeText(this, "系统报告这个目录不可读，显示的内容可能不全", Toast.LENGTH_SHORT).show()
        }
        if (dir.parentFile != null && dir.absolutePath != filesDir.absolutePath) {
            adapter.data.add(File(dir.parentFile, ".."))
        }
        adapter.data.addAll(files.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })))
        adapter.notifyDataSetChanged()
    }

    /** 跳到系统的「所有文件访问权限」页；老系统走运行时权限 */
    private fun askStoragePermission() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + packageName)
                    )
                )
            } else {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                    1001
                )
            }
        } catch (e: Throwable) {
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
            Toast.makeText(this, "手动去 设置 → 应用 → DSH Mobile → 权限 里开", Toast.LENGTH_LONG).show()
        }
    }

    private fun onFileClick(f: File) {
        try {
            openFile(f)
        } catch (e: Throwable) {
            Toast.makeText(this, "打不开：" + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    private fun openFile(f: File) {
        if (f.name == "..") {
            current = f.absoluteFile
            load()
            return
        }
        if (f.isDirectory) {
            if (!f.exists()) {
                Toast.makeText(this, "目录已经不在了", Toast.LENGTH_SHORT).show()
                return
            }
            current = f
            load()
            return
        }
        val size = f.length()
        if (size > 512 * 1024) {
            Toast.makeText(this, "文件较大（" + size / 1024 + " KB），只在终端里处理", Toast.LENGTH_SHORT).show()
            return
        }
        if (!f.canRead()) {
            AlertDialog.Builder(this)
                .setTitle(f.name)
                .setMessage("没有读取权限。\n\n路径：" + f.absolutePath + "\n\n去系统设置里给这个 App「所有文件访问权限」再试。")
                .setPositiveButton("去设置") { _, _ -> askStoragePermission() }
                .setNegativeButton("关闭", null)
                .show()
            return
        }
        val text = try {
            f.readText()
        } catch (e: Throwable) {
            "读不出来：" + (e.message ?: e.javaClass.simpleName)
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