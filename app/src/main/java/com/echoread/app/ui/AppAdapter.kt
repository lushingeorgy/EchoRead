package com.echoread.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.echoread.app.R
import com.echoread.app.databinding.ItemAppHeaderBinding
import com.echoread.app.databinding.ItemAppSettingBinding

class AppAdapter(
    rows: List<Row>,
    private val onChanged: (Set<String>) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    /** A switchable app row. `installed == false` means the app is not on the
     *  device; the row is still shown (and toggleable) but marked as such. */
    data class AppEntry(
        val label: String,
        val pkg: String,
        var checked: Boolean,
        val installed: Boolean = true
    )

    /** A non-interactive group title row (e.g. "Recommended"). */
    data class Header(val title: String)

    sealed class Row {
        data class H(val header: Header) : Row()
        data class A(val app: AppEntry) : Row()
    }

    class AppVH(val binding: ItemAppSettingBinding) :
        RecyclerView.ViewHolder(binding.root)

    class HeaderVH(val binding: ItemAppHeaderBinding) :
        RecyclerView.ViewHolder(binding.root)

    private val items = rows.toMutableList()

    override fun getItemViewType(position: Int): Int =
        if (items[position] is Row.H) TYPE_HEADER else TYPE_APP

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderVH(ItemAppHeaderBinding.inflate(inflater, parent, false))
        } else {
            AppVH(ItemAppSettingBinding.inflate(inflater, parent, false))
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = items[position]) {
            is Row.H -> (holder as HeaderVH).binding.tvTitle.text = row.header.title
            is Row.A -> bindApp(holder as AppVH, row.app)
        }
    }

    private fun bindApp(holder: AppVH, e: AppEntry) {
        val b = holder.binding
        val ctx = b.root.context
        b.tvLabel.text = e.label
        b.tvPackage.text = if (e.installed) {
            e.pkg
        } else {
            ctx.getString(R.string.app_not_installed_format, e.pkg)
        }
        b.checkbox.setOnCheckedChangeListener(null)
        b.checkbox.isChecked = e.checked
        b.checkbox.setOnCheckedChangeListener { _, isChecked ->
            if (e.checked != isChecked) {
                e.checked = isChecked
                onChanged(currentSet())
            }
        }
        b.root.setOnClickListener { b.checkbox.toggle() }
    }

    private fun currentSet(): Set<String> =
        items.filterIsInstance<Row.A>()
            .filter { it.app.checked }
            .map { it.app.pkg }
            .toSet()

    companion object {
        private const val TYPE_APP = 0
        private const val TYPE_HEADER = 1
    }
}
