package com.messengerviewer

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import androidx.cardview.widget.CardView
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

class StatsDialogFragment : DialogFragment() {

    private val viewModel: ConversationViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        return inflater.inflate(R.layout.fragment_stats, container, false)
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val rootLayout = view.findViewById<LinearLayout>(R.id.rootLayout)
        val headerLayout = view.findViewById<LinearLayout>(R.id.headerLayout)
        val btnClose = view.findViewById<ImageButton>(R.id.btnClose)
        val layoutSenders = view.findViewById<LinearLayout>(R.id.layoutSenders)
        
        val tvTotalMessages = view.findViewById<TextView>(R.id.tvTotalMessages)
        val tvDateRange = view.findViewById<TextView>(R.id.tvDateRange)
        val tvDuration = view.findViewById<TextView>(R.id.tvDuration)
        
        // Theming
        val theme = ThemeHelper.getTheme(requireContext())
        rootLayout.setBackgroundColor(ThemeHelper.bg(theme))
        headerLayout.setBackgroundColor(ThemeHelper.toolbarBg(theme))
        
        val cardList = listOf(R.id.cardTotal, R.id.cardSenders, R.id.cardTimeline)
        for (id in cardList) {
            view.findViewById<CardView>(id).setCardBackgroundColor(ThemeHelper.surface(theme))
        }

        val textPrimaryColor = ThemeHelper.textPrimary(theme)
        val textSecondaryColor = ThemeHelper.textSecondary(theme)

        tvTotalMessages.setTextColor(textPrimaryColor)
        view.findViewById<TextView>(R.id.tvTotalMessagesLabel).setTextColor(textSecondaryColor)
        view.findViewById<TextView>(R.id.tvSendersTitle).setTextColor(textPrimaryColor)
        view.findViewById<TextView>(R.id.tvTimelineTitle).setTextColor(textPrimaryColor)
        tvDateRange.setTextColor(textSecondaryColor)
        tvDuration.setTextColor(textPrimaryColor)

        btnClose.setOnClickListener { dismiss() }

        // Compute stats
        val allMsgs = viewModel.allMessages.value ?: emptyList()
        if (allMsgs.isEmpty()) return

        tvTotalMessages.text = String.format("%,d", allMsgs.size)

        val zone = ZoneId.systemDefault()
        val days = allMsgs.asSequence().map { it.effectiveTimestamp }.filter { it > 0 }
            .map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            .groupingBy { it }.eachCount()
        val first = days.keys.minOrNull()
        val last = days.keys.maxOrNull()
        val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        if (first != null && last != null) {
            tvDateRange.text = getString(R.string.archive_insights_date_range, first.format(dateFormat), last.format(dateFormat))
            val span = ChronoUnit.DAYS.between(first, last) + 1
            val busiest = days.maxByOrNull { it.value }?.key
            tvDuration.text = getString(
                R.string.archive_insights_activity, span, days.size, busiest?.format(dateFormat).orEmpty(),
                days.values.sum().toDouble() / days.size
            )
        }
        val title = view.findViewById<TextView>(R.id.insightsConversation)
        val hidden = requireContext().getSharedPreferences("settings", 0)
            .getBoolean("hide_participant_name", false)
        val conversation = viewModel.conversation.value
        val thread = conversation?.title?.ifBlank { conversation.threadName }.orEmpty()
        title.text = if (hidden || thread.isBlank()) getString(R.string.archive_conversation) else thread

        // Sender Breakdown
        val senderCounts = allMsgs.groupingBy { it.effectiveSenderName }.eachCount()
        val total = allMsgs.size.toFloat()

        senderCounts.entries.sortedByDescending { it.value }.forEachIndexed { index, entry ->
            val p = (entry.value / total) * 100f
            
            // Generate a color for this sender's bar
            val colorChoices = intArrayOf(
                ThemeHelper.primary(theme),
                ThemeHelper.primaryLight(theme),
                ThemeHelper.tabIndicator(theme),
                Color.parseColor("#10B981"), // Emerald
                Color.parseColor("#F59E0B")  // Amber
            )
            val barColor = colorChoices[index % colorChoices.size]

            val v = LayoutInflater.from(context).inflate(R.layout.item_stat_sender, layoutSenders, false)
            v.findViewById<TextView>(R.id.tvName).apply {
                text = entry.key
                setTextColor(textPrimaryColor)
            }
            v.findViewById<TextView>(R.id.tvPercent).apply {
                text = String.format(Locale.getDefault(), "%.1f%%", p)
                setTextColor(textSecondaryColor)
            }
            v.findViewById<TextView>(R.id.tvCount).apply {
                text = String.format("%,d", entry.value)
                setTextColor(textSecondaryColor)
            }
            val bar = v.findViewById<View>(R.id.colorBar)
            val bg = GradientDrawable().apply {
                setColor(barColor)
                cornerRadius = resources.getDimension(R.dimen.stitch_radius_sm)
            }
            bar.background = bg

            // Set weight for the bar to represent percentage
            val params = bar.layoutParams as LinearLayout.LayoutParams
            params.weight = Math.max(0.01f, p / 100f)
            bar.layoutParams = params
            
            val emptyBar = v.findViewById<View>(R.id.emptyBar)
            val emptyParams = emptyBar.layoutParams as LinearLayout.LayoutParams
            emptyParams.weight = 1f - params.weight
            emptyBar.layoutParams = emptyParams

            layoutSenders.addView(v)
        }
    }
}
