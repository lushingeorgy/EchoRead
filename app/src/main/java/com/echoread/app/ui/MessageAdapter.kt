package com.echoread.app.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.echoread.app.R
import com.echoread.app.data.StoredMessage
import com.echoread.app.databinding.ItemMessageBinding
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

class MessageAdapter(
    private val onClick: (StoredMessage, View) -> Unit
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
        val ctx = b.root.context

        b.tvSender.text = ctx.getString(R.string.message_sender_line, m.sender, m.appName)
        b.tvText.text = m.text
        b.tvTime.text = timeFormat.format(Date(m.ts * 1000))

        val letter = m.appName.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        b.avatar.text = letter
        b.avatar.backgroundTintList =
            ColorStateList.valueOf(avatarColor(m.app))

        b.unreadDot.visibility = if (m.read) View.GONE else View.VISIBLE
        b.root.alpha = if (m.read) 0.62f else 1.0f

        b.root.setOnClickListener { onClick(m, b.root) }
        b.root.setOnLongClickListener {
            onClick(m, b.root)
            true
        }
    }

    companion object {
        // Stable per-package accent colors for the avatar.
        private val palette = intArrayOf(
            0xFF0F9D58.toInt(), 0xFFDB4437.toInt(), 0xFFF4B400.toInt(),
            0xFF4285F4.toInt(), 0xFF26A69A.toInt(), 0xFF7E57C2.toInt(),
            0xFFEC407A.toInt(), 0xFF8D6E63.toInt(), 0xFF5C6BC0.toInt(),
            0xFF00ACC1.toInt()
        )

        fun avatarColor(pkg: String): Int {
            var h = 7
            for (c in pkg) h = 31 * h + c.code
            return palette[abs(h) % palette.size]
        }
    }
}