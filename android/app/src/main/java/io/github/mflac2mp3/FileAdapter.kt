package io.github.mflac2mp3

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

class FileAdapter(
    private val items: MutableList<EncFile>,
    private val onToggle: (EncFile, Boolean) -> Unit,
) : RecyclerView.Adapter<FileAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val cb: CheckBox = view.findViewById(R.id.cb)
        val name: TextView = view.findViewById(R.id.tvName)
        val meta: TextView = view.findViewById(R.id.tvMeta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_file, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.name.text = item.displayName
        holder.meta.text = buildString {
            append(sizeText(item.size))
            (item.hint ?: item.kindLabel)?.let { append(" · ").append(it) }
            if (item.relPath.isNotEmpty()) append(" · ").append(item.relPath)
        }
        holder.cb.setOnCheckedChangeListener(null)
        holder.cb.isChecked = item.selected
        holder.cb.setOnCheckedChangeListener { _, checked -> onToggle(item, checked) }
        holder.itemView.setOnClickListener {
            val next = !item.selected
            item.selected = next
            holder.cb.isChecked = next
            onToggle(item, next)
        }
    }

    companion object {
        fun sizeText(bytes: Long): String {
            if (bytes <= 0) return "0 B"
            val units = arrayOf("B", "KB", "MB", "GB")
            var v = bytes.toDouble()
            var i = 0
            while (v >= 1024 && i < units.size - 1) {
                v /= 1024; i++
            }
            return String.format(Locale.US, if (i == 0) "%.0f %s" else "%.1f %s", v, units[i])
        }
    }
}

/** 由已解析的文件信息派生的轻量标记。 */
val EncFile.kindLabel: String?
    get() = info?.let {
        if (it.offlineCapable) "可离线" else "需密钥"
    }
