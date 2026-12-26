package com.echoread.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.echoread.app.R
import com.echoread.app.data.StoredMessage
import com.echoread.app.databinding.ItemMessageBinding
import java.text.DateFormat
import java.util.Date

/**
 * Read-only message history rows (spec §5.6/§9.1): tapping the row — or its
 * replay button — replays from that message onward. No read/unread badge:
 * the spec has no unread concept (§7); read state lives only in local
 * storage and is not shown (design/main-hub.md).
 */
class MessageAdapter(
    private val onReplay: (StoredMessage) -> Unit
) : RecyclerView.Adapter<MessageAdapter.VH>() {

    class VH(val binding: ItemMessageBinding) : RecyclerView.ViewHolder(binding.root)

    private val items = ArrayList<StoredMessage>()
    private val timeFormat = DateFormat.getTimeInstance(DateFormat.SHORT)

    fun submit(list: List<StoredMessage>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val inflater = LayoutInflater.from(parent.context)
        return VH(ItemMessageBinding.inflate(inflater, parent, false))
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val m = items[position]
        val b = holder.binding

        b.tvSender.text = b.root.context.getString(
            R.string.message_sender_line,
            m.sender.ifEmpty { m.appName },
            timeFormat.format(Date(m.ts * 1000))
        )
        b.tvText.text = m.text

        b.root.setOnClickListener { onReplay(m) }
        b.ibReplay.setOnClickListener { onReplay(m) }
    }
}
