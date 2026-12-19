package com.dsh.mobile

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class ChatActivity : AppCompatActivity() {

    private lateinit var rv: RecyclerView
    private lateinit var adapter: ChatAdapter
    private lateinit var input: EditText
    private lateinit var session: Session
    /** 每次发问 +1；跳过时再 +1，旧线程回来就认不出来，直接被丢掉 */
    private var reqToken = 0
    private var pendingText = "正在处理…"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat)

        val id = intent.getStringExtra("session_id")
        session = SessionStore.sessions.firstOrNull { it.id == id }
            ?: SessionStore.sessions.firstOrNull()
            ?: SessionStore.create("新会话")

        findViewById<ImageView>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tv_title).text = session.title
        findViewById<TextView>(R.id.tv_sub).text =
            if (Prefs.engineMode == Prefs.MODE_REMOTE) "remote · " + Prefs.host else "local · " + Prefs.model
        findViewById<TextView>(R.id.tv_mode).text = when (Prefs.engineMode) {
            Prefs.MODE_REMOTE -> "远程"
            Prefs.MODE_DIRECT -> "直连"
            else -> "本地"
        }

        rv = findViewById(R.id.rv_chat)
        input = findViewById(R.id.et_input)
        val lm = LinearLayoutManager(this).apply { stackFromEnd = true }
        rv.layoutManager = lm
        adapter = ChatAdapter(SessionStore.messages(session.id))
        rv.adapter = adapter

        findViewById<View>(R.id.btn_send).setOnClickListener { send() }
        findViewById<View>(R.id.btn_more).setOnClickListener { showMenu() }

        intent.getStringExtra("seed")?.let { input.setText(it) }
        scrollToEnd()
    }

    private fun scrollToEnd() {
        if (adapter.itemCount > 0) rv.scrollToPosition(adapter.itemCount - 1)
    }

    private fun send() {
        val text = input.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        input.setText("")

        val list = SessionStore.messages(session.id)
        list.add(ChatMsg(true, text))
        adapter.notifyItemInserted(list.size - 1)
        scrollToEnd()
        SessionStore.touch(session.id, text, "running")
        PetBus.setState(PetStateLite.THINK)

        if (SessionStore.sessions.firstOrNull { it.id == session.id }?.title == "新会话") {
            session.title = text.take(16)
            findViewById<TextView>(R.id.tv_title).text = session.title
        }

        val placeholder = ChatMsg(false, "正在处理…", pending = true)
        list.add(placeholder)
        adapter.notifyItemInserted(list.size - 1)
        scrollToEnd()

        val idx = list.size - 1
        val my = ++reqToken
        Thread {
            // 本地模式跑 dsh headless 时，把「正在调用工具 xxx」实时显示在占位气泡里
            val reply = ReplyEngine.answer(text, session.id) { stage ->
                runOnUiThread {
                    if (my != reqToken || isFinishing || isDestroyed) return@runOnUiThread
                    list[idx].text = stage
                    adapter.notifyItemChanged(idx)
                    scrollToEnd()
                }
            }
            runOnUiThread {
                if (my != reqToken || isFinishing || isDestroyed) return@runOnUiThread
                list[idx].text = reply
                list[idx].pending = false
                adapter.notifyItemChanged(idx)
                scrollToEnd()
                SessionStore.touch(session.id, reply.take(40), "done")
                PetBus.setState(PetStateLite.HAPPY)
            }
        }.start()
    }

    private fun showMenu() {
        val items = arrayOf("跳过当前请求", "清空本会话消息", "删除本会话")
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(session.title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> skipPending()
                    1 -> androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("清空消息")
                        .setMessage("本会话里的全部消息会被清掉，会话本身保留。")
                        .setPositiveButton("清空") { _, _ ->
                            reqToken++
                            SessionStore.clear(session.id)
                            adapter.notifyDataSetChanged()
                            toast("消息已清空")
                        }
                        .setNegativeButton("取消", null)
                        .show()
                    else -> {
                        androidx.appcompat.app.AlertDialog.Builder(this)
                            .setTitle("删除会话")
                            .setMessage("会话和消息会一起删掉，无法恢复。")
                            .setPositiveButton("删除") { _, _ ->
                                reqToken++
                                SessionStore.remove(session.id)
                                finish()
                            }
                            .setNegativeButton("取消", null)
                            .show()
                    }
                }
            }
            .show()
    }

    private fun skipPending() {
        val list = SessionStore.messages(session.id)
        val i = list.indexOfLast { it.pending }
        if (i < 0) {
            toast("现在没有在跑的请求")
            return
        }
        reqToken++
        list[i].pending = false
        list[i].text = "已跳过（这条回复回来后会被丢弃）"
        adapter.notifyItemChanged(i)
        SessionStore.touch(session.id, "已跳过", "done")
        PetBus.setState(PetStateLite.IDLE)
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        PetBus.setState(PetStateLite.IDLE)
    }
}

class ChatAdapter(private val data: List<ChatMsg>) : RecyclerView.Adapter<ChatAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val role: TextView = v.findViewById(R.id.tv_role)
        val bubble: TextView = v.findViewById(R.id.tv_bubble)
        val row: View = v
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(LayoutInflater.from(parent.context).inflate(R.layout.item_msg, parent, false))
    }

    override fun getItemCount() = data.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val m = data[position]
        val ctx = holder.itemView.context
        // 占位气泡在请求进行中会被进度文案（正在调用工具 xxx）实时替换，不能再固定写死「正在处理…」
        holder.bubble.text = m.text
        val lp = holder.bubble.layoutParams as ViewGroup.MarginLayoutParams
        if (m.fromUser) {
            holder.role.text = "你 · " + SessionStore.timeText(m.time)
            holder.role.gravity = android.view.Gravity.END
            holder.bubble.setBackgroundResource(R.drawable.bubble_user)
            holder.bubble.setTextColor(0xFFF3F5FA.toInt())
            lp.marginStart = (70 * ctx.resources.displayMetrics.density).toInt()
            lp.marginEnd = 0
            (holder.itemView as android.widget.LinearLayout).gravity = android.view.Gravity.END
        } else {
            holder.role.text = "agent · " + SessionStore.timeText(m.time)
            holder.role.gravity = android.view.Gravity.START
            holder.bubble.setBackgroundResource(R.drawable.bubble_agent)
            holder.bubble.setTextColor(if (m.pending) 0xFF8A92A6.toInt() else 0xFFF3F5FA.toInt())
            lp.marginEnd = (56 * ctx.resources.displayMetrics.density).toInt()
            lp.marginStart = 0
            (holder.itemView as android.widget.LinearLayout).gravity = android.view.Gravity.START
        }
        holder.bubble.layoutParams = lp
    }
}
