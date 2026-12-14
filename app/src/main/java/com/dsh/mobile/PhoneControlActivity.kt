package com.dsh.mobile

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class PhoneControlActivity : AppCompatActivity() {

    private lateinit var tvState: TextView
    private lateinit var tvLog: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_phone_control)

        tvState = findViewById(R.id.tv_state)
        tvLog = findViewById(R.id.tv_log)
        findViewById<ImageView>(R.id.btn_back).setOnClickListener { finish() }

        findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_a11y).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_back_act).setOnClickListener {
            log(if (DshA11yService.back()) "已执行：返回" else "失败：无障碍未连接")
        }
        findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_home_act).setOnClickListener {
            log(if (DshA11yService.home()) "已执行：回到主页" else "失败：无障碍未连接")
        }
        findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_recents_act).setOnClickListener {
            log(if (DshA11yService.recents()) "已执行：打开最近任务" else "失败：无障碍未连接")
        }
        findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_dump).setOnClickListener {
            tvLog.text = DshA11yService.dumpScreen()
            PetBus.setState(PetStateLite.WORK)
        }
        findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_ask).setOnClickListener {
            val screen = DshA11yService.dumpScreen()
            if (screen.startsWith("无障碍服务未开启")) {
                Toast.makeText(this, "先开启无障碍服务", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val s = SessionStore.create("这一屏怎么处理")
            SessionStore.messages(s.id).add(ChatMsg(true, "这是我现在的手机界面，帮我看看该点哪里：\n\n" + screen))
            startActivity(Intent(this, ChatActivity::class.java).putExtra("session_id", s.id))
        }
    }

    override fun onResume() {
        super.onResume()
        tvState.text = if (DshA11yService.available()) "无障碍已连接 · 可读屏与点按" else "无障碍未连接 · 去设置里打开 DSH 手机操控"
        tvState.setTextColor(if (DshA11yService.available()) 0xFF4EE3C1.toInt() else 0xFFFFC46B.toInt())
    }

    private fun log(s: String) {
        tvLog.text = s
    }
}
