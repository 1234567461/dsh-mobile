package com.dsh.mobile

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainActivity : AppCompatActivity() {

    private lateinit var nav: BottomNavigationView

    private val tags = listOf("dash", "sessions", "tools", "pet", "settings")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        nav = findViewById(R.id.nav)

        if (savedInstanceState == null) {
            // 注意：这次 add 尚未 commit，此时用 findFragmentByTag 取不到任何 Fragment（会返回 null）。
            // 必须先持有实例引用再 hide，否则首启必崩。
            val initial = listOf<Pair<String, Fragment>>(
                "dash" to DashboardFragment(),
                "sessions" to SessionsFragment(),
                "tools" to ToolsFragment(),
                "pet" to PetFragment(),
                "settings" to SettingsFragment()
            )
            supportFragmentManager.beginTransaction().apply {
                initial.forEachIndexed { index, (tag, fragment) ->
                    add(R.id.container, fragment, tag)
                    if (index > 0) hide(fragment)
                }
            }.commitNow()
        }

        nav.setOnItemSelectedListener { item ->
            val target = when (item.itemId) {
                R.id.tab_home -> "dash"
                R.id.tab_sessions -> "sessions"
                R.id.tab_tools -> "tools"
                R.id.tab_pet -> "pet"
                else -> "settings"
            }
            switchTo(target)
            true
        }
        nav.selectedItemId = R.id.tab_home
    }

    fun switchTo(tag: String) {
        val tx = supportFragmentManager.beginTransaction()
        tags.forEach { t ->
            val f: Fragment? = supportFragmentManager.findFragmentByTag(t)
            if (f != null) {
                if (t == tag) tx.show(f) else tx.hide(f)
            }
        }
        tx.commitAllowingStateLoss()
        val id = when (tag) {
            "dash" -> R.id.tab_home
            "sessions" -> R.id.tab_sessions
            "tools" -> R.id.tab_tools
            "pet" -> R.id.tab_pet
            else -> R.id.tab_settings
        }
        if (nav.selectedItemId != id) nav.selectedItemId = id
    }

    override fun onResume() {
        super.onResume()
        // 从悬浮窗返回时刷新一下桌宠状态
        supportFragmentManager.findFragmentByTag("pet")?.let { (it as? PetFragment)?.refreshState() }
    }
}
