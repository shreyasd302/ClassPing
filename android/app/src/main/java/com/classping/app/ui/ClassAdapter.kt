package com.classping.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.classping.app.R
import com.classping.app.data.ClassItem

class ClassAdapter(
    private var items: List<ClassItem> = emptyList()
) : RecyclerView.Adapter<ClassAdapter.ClassViewHolder>() {

    fun updateList(newItems: List<ClassItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ClassViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_class, parent, false)
        return ClassViewHolder(view)
    }

    override fun onBindViewHolder(holder: ClassViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    class ClassViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvCourseCode: TextView = itemView.findViewById(R.id.tvCourseCode)
        private val tvRoomBadge: TextView = itemView.findViewById(R.id.tvRoomBadge)
        private val tvTime: TextView = itemView.findViewById(R.id.tvTime)
        private val tvBlock: TextView = itemView.findViewById(R.id.tvBlock)

        fun bind(item: ClassItem) {
            val title = if (item.group.isNotBlank()) {
                "${item.courseCode} (${item.group})"
            } else {
                item.courseCode
            }
            tvCourseCode.text = title
            tvRoomBadge.text = if (item.room.isNotBlank()) "📍 Room ${item.room}" else "📍 Room TBA"
            tvTime.text = "🕒 ${item.start} – ${item.end} IST"
            tvBlock.text = item.block
        }
    }
}
