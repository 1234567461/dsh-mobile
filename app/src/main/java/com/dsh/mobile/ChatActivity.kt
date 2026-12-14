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
        Thread {
            val reply = ReplyEngine.answer(text)
            runOnUiThread {
                list[idx].text = reply
                list[idx].pending = false
                adapter.notifyItemChanged(idx)
                scrollToEnd()
                SessionStore.touch(session.id, reply.take(40), "done")
                PetBus.setState(PetStateLite.HAPPY)
            }
        }.start()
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
        holder.bubble.text = if (m.pending) "正在处理…" else m.text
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
