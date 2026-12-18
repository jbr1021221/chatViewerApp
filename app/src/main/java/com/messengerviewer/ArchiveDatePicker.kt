package com.messengerviewer

import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.GridLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.messengerviewer.databinding.DialogArchiveDateBinding
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

internal fun showArchiveDatePicker(context: Context, timestamps: List<Long>, onJump: (Long) -> Unit) {
    val zone = ZoneId.systemDefault()
    val counts = timestamps.asSequence().filter { it > 0 }
        .map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        .groupingBy { it }.eachCount()
    val oldest = counts.keys.minOrNull() ?: return
    val latest = counts.keys.maxOrNull() ?: return
    val locale = Locale.getDefault()
    val firstWeekday = WeekFields.of(locale).firstDayOfWeek
    val monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy", locale)
    val dayFormat = DateTimeFormatter.ofPattern("d MMM", locale)
    var selected = latest
    var month = YearMonth.from(latest)

    val binding = DialogArchiveDateBinding.inflate(LayoutInflater.from(context))
    val dialog = BottomSheetDialog(context)
    dialog.setContentView(binding.root)
    binding.closeCalendar.setOnClickListener { dialog.dismiss() }

    fun gridParams() = GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
        GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
        width = 0
    }

    fun render() {
        binding.calendarMonth.text = month.format(monthFormat)
        binding.previousMonth.isEnabled = month.isAfter(YearMonth.from(oldest))
        binding.nextMonth.isEnabled = month.isBefore(YearMonth.from(latest))
        binding.calendarGrid.removeAllViews()
        for (index in 0 until 7) {
            val weekday = DayOfWeek.of((firstWeekday.value - 1 + index) % 7 + 1)
            binding.calendarGrid.addView(TextView(context).apply {
                text = weekday.getDisplayName(TextStyle.NARROW_STANDALONE, locale)
                gravity = Gravity.CENTER
                setTextAppearance(R.style.TextAppearance_Stitch_LabelSm)
                setTextColor(ContextCompat.getColor(context, R.color.stitch_on_surface_variant))
            }, gridParams())
        }

        val start = month.atDay(1)
        val initialBlanks = (start.dayOfWeek.value - firstWeekday.value + 7) % 7
        repeat(initialBlanks) { binding.calendarGrid.addView(View(context), gridParams()) }
        val peak = (1..month.lengthOfMonth()).maxOf { counts[month.atDay(it)] ?: 0 }.coerceAtLeast(1)
        for (number in 1..month.lengthOfMonth()) {
            val date = month.atDay(number)
            val count = counts[date] ?: 0
            val cell = LayoutInflater.from(context).inflate(R.layout.item_calendar_day, binding.calendarGrid, false)
            val button = cell.findViewById<TextView>(R.id.dayNumber)
            val dot = cell.findViewById<View>(R.id.dayActivity)
            button.text = number.toString()
            cell.isEnabled = !date.isBefore(oldest) && !date.isAfter(latest)
            cell.isSelected = date == selected
            button.setTextColor(context.getColor(if (cell.isSelected) R.color.chat_msg_surface else R.color.chat_msg_on_surface))
            dot.backgroundTintList = android.content.res.ColorStateList.valueOf(context.getColor(
                if (cell.isSelected) R.color.chat_msg_surface else R.color.inbox_messenger_action))
            button.alpha = if (cell.isEnabled) 1f else 0.38f
            cell.contentDescription = context.getString(
                R.string.calendar_day_accessibility, date.format(dayFormat),
                context.resources.getQuantityString(R.plurals.archived_message_count, count, count)
            )
            dot.isVisible = count > 0
            val size = ((3 + 4f * count / peak) * context.resources.displayMetrics.density).toInt()
            dot.layoutParams = dot.layoutParams.apply { width = size; height = size }
            cell.setOnClickListener {
                selected = date
                render()
            }
            binding.calendarGrid.addView(cell, gridParams())
        }

        val count = counts[selected] ?: 0
        val label = selected.format(dayFormat)
        binding.selectedDaySummary.text = context.getString(
            R.string.calendar_day_accessibility, label,
            context.resources.getQuantityString(R.plurals.archived_message_count, count, count)
        )
        binding.jumpToSelectedDay.text = context.getString(R.string.calendar_jump_on, label)
    }

    binding.previousMonth.setOnClickListener {
        month = month.minusMonths(1)
        selected = month.atEndOfMonth()
        render()
    }
    binding.nextMonth.setOnClickListener {
        month = month.plusMonths(1)
        selected = month.atDay(1)
        render()
    }
    binding.jumpToSelectedDay.setOnClickListener {
        dialog.dismiss()
        onJump(selected.atStartOfDay(zone).toInstant().toEpochMilli())
    }
    render()
    dialog.show()
}
