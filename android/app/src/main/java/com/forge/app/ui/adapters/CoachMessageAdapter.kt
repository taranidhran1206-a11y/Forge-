package com.forge.app.ui.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.forge.app.data.model.CoachMessage
import com.forge.app.databinding.ItemCoachMessageBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The Coach session, terminal style: each message is a prompt line (hercules> or you>) over its words.
 * A rule with the date and time marks where each day's session starts.
 */
class CoachMessageAdapter : ListAdapter<CoachMessage, CoachMessageAdapter.ViewHolder>(CoachDiffCallback()) {

    /** The name on your lines: your first name when signed in, else "you". */
    var userPrompt: String = "you>"
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    inner class ViewHolder(private val binding: ItemCoachMessageBinding) : RecyclerView.ViewHolder(binding.root) {

        fun bind(message: CoachMessage, previous: CoachMessage?) {
            val newDay = previous == null || DAY.format(Date(previous.timestamp)) != DAY.format(Date(message.timestamp))
            binding.tvDivider.visibility = if (newDay) View.VISIBLE else View.GONE
            if (newDay) binding.tvDivider.text = "── session ${STAMP.format(Date(message.timestamp)).lowercase(Locale.US)} ──"

            if (message.isUser) {
                binding.llUserMessage.visibility = View.VISIBLE
                binding.llAiMessage.visibility = View.GONE
                binding.tvUserLabel.text = userPrompt
                binding.tvUserText.text = message.text
            } else {
                binding.llAiMessage.visibility = View.VISIBLE
                binding.llUserMessage.visibility = View.GONE
                binding.tvAiText.text = plain(message.text)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemCoachMessageBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position), if (position > 0) getItem(position - 1) else null)
    }

    class CoachDiffCallback : DiffUtil.ItemCallback<CoachMessage>() {
        override fun areItemsTheSame(oldItem: CoachMessage, newItem: CoachMessage): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: CoachMessage, newItem: CoachMessage): Boolean {
            return oldItem == newItem
        }
    }

    companion object {
        private val DAY = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        private val STAMP = SimpleDateFormat("EEE d MMM HH:mm", Locale.US)

        /** Gemini sometimes answers in Markdown; on a terminal that reads as plain text with "-" bullets. */
        fun plain(text: String): String = text
            .replace("**", "")
            .replace("__", "")
            .lines()
            .joinToString("\n") { line ->
                val t = line.trimStart()
                when {
                    t.startsWith("* ") -> line.substring(0, line.length - t.length) + "- " + t.substring(2)
                    t.startsWith("#") -> t.trimStart('#').trimStart()
                    else -> line
                }
            }
            .trim()
    }
}
