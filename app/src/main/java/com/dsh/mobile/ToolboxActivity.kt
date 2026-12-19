package com.dsh.mobile

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButtonToggleGroup
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ToolboxActivity : AppCompatActivity() {

    private lateinit var container: android.widget.FrameLayout
    private lateinit var toggle: MaterialButtonToggleGroup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_toolbox)
        container = findViewById(R.id.container)
        toggle = findViewById(R.id.toggle)
        findViewById<ImageView>(R.id.btn_back).setOnClickListener { finish() }

        toggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            when (checkedId) {
                R.id.btn_calc -> showCalc()
                R.id.btn_money -> showMoney()
                else -> showTodo()
            }
        }
        toggle.check(R.id.btn_calc)
        showCalc()
    }

    private fun padding(v: View): View = v

    private fun wrap(scrollChild: View): View {
        val sv = ScrollView(this).apply { isFillViewport = true }
        sv.addView(scrollChild)
        return sv
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------------- 计算器 ----------------
    private fun showCalc() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(20))
        }
        val expr = EditText(this).apply {
            hint = "输入表达式，如 (120+80)*0.8"
            textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT
            background = getDrawable(R.drawable.input_bg)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val result = TextView(this).apply {
            text = "= "
            textSize = 30f
            setTextColor(0xFF4EE3C1.toInt())
            setPadding(0, dp(18), 0, dp(8))
        }
        val hintTv = TextView(this).apply {
            text = "支持 + - * / ( ) 与小数，结果保留可读精度"
            textSize = 12f
            setTextColor(0xFF8A92A6.toInt())
        }
        box.addView(expr)
        box.addView(result)
        box.addView(hintTv)

        val btn = com.google.android.material.button.MaterialButton(this).apply {
            text = "计算"
            setOnClickListener {
                try {
                    val v = Calc.eval(expr.text.toString())
                    result.text = "= " + Calc.fmt(v)
                } catch (e: Throwable) {
                    result.text = "× " + (e.message ?: "表达式有问题")
                }
            }
        }
        box.addView(btn, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(16) })

        container.removeAllViews()
        container.addView(wrap(box))
    }

    // ---------------- 记账 ----------------
    private fun showMoney() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(20))
        }
        val total = TextView(this).apply {
            textSize = 26f
            setTextColor(0xFF8B6CFF.toInt())
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val data = expenses()

        fun render() {
            list.removeAllViews()
            var sum = 0.0
            data.forEach { (amt, note, time) ->
                sum += amt
                list.addView(TextView(this).apply {
                    text = "¥ " + Calc.fmt(amt) + "   " + note + "\n" + time
                    textSize = 14f
                    setTextColor(0xFFF3F5FA.toInt())
                    setPadding(0, dp(9), 0, dp(9))
                })
            }
            total.text = "共 " + data.size + " 笔 · 合计 ¥ " + Calc.fmt(sum)
        }
        render()

        val add = com.google.android.material.button.MaterialButton(this).apply {
            text = "记一笔"
            setOnClickListener {
                val input = LinearLayout(this@ToolboxActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(10), dp(20), 0)
                }
                val amt = EditText(this@ToolboxActivity).apply {
                    hint = "金额"
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                }
                val note = EditText(this@ToolboxActivity).apply { hint = "备注（如：奶茶）" }
                input.addView(amt)
                input.addView(note)
                AlertDialog.Builder(this@ToolboxActivity)
                    .setTitle("记一笔")
                    .setView(input)
                    .setPositiveButton("保存") { _, _ ->
                        val a = amt.text.toString().toDoubleOrNull() ?: 0.0
                        val n = note.text.toString().ifBlank { "未备注" }
                        saveExpense(a, n)
                        val nd = expenses()
                        data.clear()
                        data.addAll(nd)
                        render()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
        box.addView(total)
        box.addView(add, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(12) })
        box.addView(list)

        container.removeAllViews()
        container.addView(wrap(box))
    }

    private data class Expense(val amount: Double, val note: String, val time: String)

    private fun expenses(): MutableList<Expense> {
        val out = mutableListOf<Expense>()
        try {
            val arr = JSONArray(Prefs.expensesJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Expense(o.optDouble("a"), o.optString("n"), o.optString("t")))
            }
        } catch (_: Throwable) { }
        return out
    }

    private fun saveExpense(amount: Double, note: String) {
        val list = expenses()
        list.add(
            Expense(
                amount, note,
                SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())
            )
        )
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply { put("a", it.amount); put("n", it.note); put("t", it.time) })
        }
        Prefs.expensesJson = arr.toString()
    }

    // ---------------- 待办 ----------------
    private fun showTodo() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(20))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val data = todos()

        fun render() {
            list.removeAllViews()
            if (data.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "还没有待办，点下面加一条"
                    textSize = 13f
                    setTextColor(0xFF8A92A6.toInt())
                    setPadding(0, dp(16), 0, 0)
                })
            }
            data.forEach { (text, done) ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(6), 0, dp(6))
                }
                val cb = CheckBox(this).apply {
                    isChecked = done
                    setOnCheckedChangeListener { _, checked ->
                        toggleTodo(text, checked)
                    }
                }
                val tv = TextView(this).apply {
                    this.text = text
                    textSize = 15f
                    setTextColor(if (done) 0xFF5C6478.toInt() else 0xFFF3F5FA.toInt())
                }
                row.addView(cb)
                row.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
                list.addView(row)
            }
        }
        render()

        val add = com.google.android.material.button.MaterialButton(this).apply {
            text = "加一条"
            setOnClickListener {
                val et = EditText(this@ToolboxActivity).apply { hint = "要做的事" }
                AlertDialog.Builder(this@ToolboxActivity)
                    .setTitle("新增待办")
                    .setView(et)
                    .setPositiveButton("保存") { _, _ ->
                        val t = et.text.toString().trim()
                        if (t.isNotEmpty()) {
                            addTodo(t)
                            val nd = todos()
                            data.clear()
                            data.addAll(nd)
                            render()
                        }
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
        box.addView(add, LinearLayout.LayoutParams(-1, dp(46)))
        box.addView(list)

        container.removeAllViews()
        container.addView(wrap(box))
    }

    private data class Todo(val text: String, val done: Boolean)

    private fun todos(): MutableList<Todo> {
        val out = mutableListOf<Todo>()
        try {
            val arr = JSONArray(Prefs.todosJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Todo(o.optString("t"), o.optBoolean("d")))
            }
        } catch (_: Throwable) { }
        return out
    }

    private fun addTodo(text: String) {
        val list = todos()
        list.add(Todo(text, false))
        persistTodos(list)
    }

    private fun toggleTodo(text: String, done: Boolean) {
        val list = todos()
        val idx = list.indexOfFirst { it.text == text }
        if (idx >= 0) list[idx] = Todo(text, done)
        persistTodos(list)
    }

    private fun persistTodos(list: List<Todo>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().apply { put("t", it.text); put("d", it.done) }) }
        Prefs.todosJson = arr.toString()
    }
}

/** 递归下降表达式求值，避免引入任何第三方依赖 */
object Calc {

    fun eval(src: String): Double {
        val p = Parser(src.replace(" ", ""))
        val v = p.expr()
        if (p.pos != p.s.length) throw IllegalStateException("多余字符：" + p.s.substring(p.pos))
        return v
    }

    fun fmt(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else String.format(Locale.getDefault(), "%.4f", v).trimEnd('0').trimEnd('.')

    private class Parser(val s: String) {
        var pos = 0
        fun expr(): Double {
            var v = term()
            while (pos < s.length && (s[pos] == '+' || s[pos] == '-')) {
                val op = s[pos++]
                val r = term()
                v = if (op == '+') v + r else v - r
            }
            return v
        }

        fun term(): Double {
            var v = factor()
            while (pos < s.length && (s[pos] == '*' || s[pos] == '/')) {
                val op = s[pos++]
                val r = factor()
                if (op == '/' && r == 0.0) throw IllegalStateException("除数不能为 0")
                v = if (op == '*') v * r else v / r
            }
            return v
        }

        fun factor(): Double {
            if (pos < s.length && s[pos] == '(') {
                pos++
                val v = expr()
                if (pos < s.length && s[pos] == ')') pos++ else throw IllegalStateException("括号不匹配")
                return v
            }
            if (pos < s.length && s[pos] == '-') {
                pos++
                return -factor()
            }
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            if (start == pos) throw IllegalStateException("这里需要一个数字")
            return s.substring(start, pos).toDouble()
        }
    }
}