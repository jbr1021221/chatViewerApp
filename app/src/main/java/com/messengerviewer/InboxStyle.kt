package com.messengerviewer

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat

internal class InboxStyle(
    private val context: Context,
    private val whatsapp: Boolean,
    private val instagramArchive: Boolean = false
) {
    val instagram = instagramArchive || ChatStylePreference.read(context) == ChatStylePreference.INSTAGRAM
    private val wa = whatsapp && !instagram
    private fun color(messenger: Int, whatsapp: Int, instagramColor: Int) =
        context.getColor(if (instagram) instagramColor else if (wa) whatsapp else messenger)

    val surface = color(R.color.chat_msg_surface, R.color.inbox_whatsapp_surface, R.color.chat_ig_surface)
    val text = color(R.color.chat_msg_on_surface, R.color.chat_on_bubble_in, R.color.chat_ig_on_surface)
    val muted = color(R.color.chat_msg_on_surface_muted, R.color.chat_timestamp, R.color.chat_ig_on_surface_muted)
    val accent = color(R.color.inbox_messenger_action, R.color.inbox_whatsapp_action, R.color.inbox_instagram_action)
    val headerText = if (wa) context.getColor(R.color.chat_on_header) else text
    private val header = color(R.color.chat_msg_header, R.color.chat_header, R.color.chat_ig_surface)
    private val field = color(R.color.chat_msg_input_pill, R.color.chat_msg_input_pill, R.color.chat_ig_bubble_in)

    fun title(archived: Boolean) = when {
        archived && instagram -> R.string.inbox_archived
        archived -> R.string.inbox_archived_short
        wa -> R.string.chat_style_whatsapp
        instagram -> R.string.inbox_messages
        else -> R.string.inbox_chats
    }

    fun apply(activity: Activity, toolbar: Toolbar, input: EditText) {
        toolbar.setTitleTextAppearance(context, R.style.ChatHeaderTitle)
        toolbar.setTitleTextColor(headerText)
        toolbar.setSubtitleTextAppearance(context, R.style.ChatHeaderSubtitle)
        toolbar.setSubtitleTextColor(muted)
        toolbar.subtitle = if (instagram) context.getString(
            when {
                instagramArchive -> R.string.chat_style_instagram
                whatsapp -> R.string.chat_style_whatsapp
                else -> R.string.chat_style_messenger
            }
        ) else null
        toolbar.setBackgroundColor(header)
        toolbar.navigationIcon?.mutate()?.setTint(headerText)
        toolbar.overflowIcon = context.getDrawable(R.drawable.chat_more)?.mutate()?.apply { setTint(headerText) }
        activity.window.statusBarColor = header
        WindowCompat.getInsetsController(activity.window, toolbar).isAppearanceLightStatusBars =
            ColorUtils.calculateLuminance(header) > 0.5
        input.backgroundTintList = ColorStateList.valueOf(field)
        input.setTextColor(text)
        input.setHintTextColor(muted)
        input.compoundDrawableTintList = ColorStateList.valueOf(muted)
    }

    private val avatarColors = intArrayOf(0xff00796b.toInt(), 0xff7041be.toInt(),
        0xff2467bb.toInt(), 0xffbe466e.toInt(), 0xff446173.toInt(), 0xff9c5624.toInt())

    fun row(view: View, avatar: TextView, name: TextView, preview: TextView, time: TextView, count: Int) {
        view.setBackgroundColor(surface)
        name.setTextColor(text)
        name.textSize = if (instagram) 15f else 17f
        preview.setTextColor(muted)
        time.setTextColor(muted)
        if (!whatsapp && !instagram) {
            avatar.text = null
            avatar.setBackgroundResource(R.drawable.messenger_default_avatar)
        } else {
            val seed = name.text.toString().hashCode()
            avatar.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(avatarColors[Math.floorMod(seed, avatarColors.size)])
            }
        }
        val total = if (count >= 0) context.resources.getQuantityString(R.plurals.archived_message_count, count, count)
            else null
        view.contentDescription = listOfNotNull(name.text, preview.text, time.text, total)
            .filter { it.isNotEmpty() }.joinToString(", ")
    }

    private val archiveIcon = context.getDrawable(R.drawable.inbox_archive)?.mutate()
    private val density = context.resources.displayMetrics.density
    private val swipePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.resources.getDimension(R.dimen.inbox_swipe_label)
        textAlign = Paint.Align.CENTER
    }

    fun drawSwipe(canvas: Canvas, row: View, dx: Float, archived: Boolean) {
        if (dx == 0f) return
        val left = if (dx > 0) row.left.toFloat() else row.right + dx
        val right = if (dx > 0) row.left + dx else row.right.toFloat()
        val center = (row.top + row.bottom) / 2f
        canvas.save()
        canvas.clipRect(left, row.top.toFloat(), right, row.bottom.toFloat())
        canvas.drawColor(context.getColor(if (instagram) R.color.chat_ig_grad_end else R.color.inbox_messenger_action))
        swipePaint.color = if (instagram || ColorUtils.calculateLuminance(accent) < 0.4) Color.WHITE else Color.BLACK
        val label = context.getString(if (archived) R.string.inbox_unarchive else R.string.inbox_archive)
        val inset = maxOf(48 * density, swipePaint.measureText(label) / 2 + 8 * density)
        val x = if (dx > 0) left + inset else right - inset
        val radius = (10 * density).toInt()
        canvas.save()
        canvas.translate(x, center - 10 * density)
        if (archived) canvas.rotate(180f)
        archiveIcon?.apply {
            setTint(swipePaint.color)
            setBounds(-radius, -radius, radius, radius)
            draw(canvas)
        }
        canvas.restore()
        canvas.drawText(label, x, center + 12 * density -
            (swipePaint.ascent() + swipePaint.descent()) / 2, swipePaint)
        canvas.restore()
    }
}
