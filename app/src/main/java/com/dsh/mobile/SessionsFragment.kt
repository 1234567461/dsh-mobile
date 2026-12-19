package com.dsh.mobile

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class SessionsFragment : Fragment() {

    private lateinit var rv: RecyclerView
    private lateinit var adapter: SessionAdapter

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_sessions, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        rv = view.findViewById(R.id.rv_sessions)
        rv.layoutManager = LinearLayoutManager(requireContext())
        adapter = SessionAdapter(SessionStore.sessions, { s ->
            startActivity(Intent(requireContext(), ChatActivity::class.java).apply {
                putExtra("session_id", s.id)
            })
        }, { s ->
            androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle("删除会话")
                .setMessage("「" + s.title + "」和里面的消息都会被删掉，无法恢复。")
                .setPositiveButton("删除") { _, _ ->
                    SessionStore.remove(s.id)
                    adapter.notifyDataSetChanged()
                }
                .setNegativeButton("取消", null)
                .show()
        })
        rv.adapter = adapter

        view.findViewById<View>(R.id.btn_new).setOnClickListener {
            val s = SessionStore.create("新会话")
            adapter.notifyItemInserted(0)
            rv.scrollToPosition(0)
            startActivity(Intent(requireContext(), ChatActivity::class.java).apply {
                putExtra("session_id", s.id)
            })
        }
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) adapter.notifyDataSetChanged()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && ::adapter.isInitialized) adapter.notifyDataSetChanged()
    }
}

class SessionAdapter(
    private val data: List<Session>,
    private val onClick: (Session) -> Unit,
    private val onLongClick: (Session) -> Unit = {}
) : RecyclerView.Adapter<SessionAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.tv_title)
        val preview: TextView = v.findViewById(R.id.tv_preview)
        val state: TextView = v.findViewById(R.id.tv_state)
        val meta: TextView = v.findViewById(R.id.tv_meta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_session, parent, false)
        return VH(v)
    }

    override fun getItemCount() = data.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val s = data[position]
        holder.title.text = s.title
        holder.preview.text = s.preview
        holder.meta.text = s.meta
        holder.state.text = s.state
        when (s.state) {
            "running" -> {
                holder.state.setTextColor(0xFF4EE3C1.toInt())
                holder.state.setBackgroundResource(R.drawable.badge_mint)
            }
            "done" -> {
                holder.state.setTextColor(0xFF8A92A6.toInt())
                holder.state.setBackgroundResource(R.drawable.pill)
            }
            else -> {
                holder.state.setTextColor(0xFFFFC46B.toInt())
                holder.state.setBackgroundResource(R.drawable.badge_amber)
            }
        }
        holder.itemView.setOnClickListener { onClick(s) }
        holder.itemView.setOnLongClickListener { onLongClick(s); true }
    }
}