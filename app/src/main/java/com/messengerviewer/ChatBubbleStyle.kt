package com.messengerviewer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.text.Layout
import android.text.TextDirectionHeuristics
import android.text.util.Linkify
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.unified.ChatPlatform
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class ChatBubbleStyle(
    private val context: Context,
    private val platform: ChatPlatform,
    private val deletionNotice: Boolean = false,
    private val standaloneInstagram: Boolean = false
) {
    private fun color(id: Int) = ContextCompat.getColor(context, id)
    private fun dimension(id: Int) = context.resources.getDimension(id)

    private val whatsApp = platform == ChatPlatform.WHATSAPP
    private val messenger = platform == ChatPlatform.MESSENGER
    private val radius = dimension(when (platform) {
        ChatPlatform.WHATSAPP -> if (deletionNotice) R.dimen.stitch_radius_wa else R.dimen.chat_wa_bubble_radius
        ChatPlatform.MESSENGER -> R.dimen.stitch_radius_msg
        ChatPlatform.INSTAGRAM -> R.dimen.stitch_radius_ig
    })
    enum class Content { TEXT, VOICE, VISUAL }

    private val pillRadius = dimension(R.dimen.stitch_radius_full)
    private val smallRadius = dimension(R.dimen.stitch_radius_xs)
    private val tailWidth = dimension(R.dimen.stitch_wa_tail_width)
    private val tailHeight = dimension(R.dimen.stitch_space_gutter_md)
    private val visualInset = dimension(R.dimen.stitch_space_gutter_xs).toInt()
    private val white = color(R.color.stitch_pure_white)
    private val received = color(when (platform) {
        ChatPlatform.WHATSAPP -> if (deletionNotice) R.color.chat_deleted_received else R.color.stitch_wa_received
        ChatPlatform.MESSENGER -> R.color.stitch_msg_received
        ChatPlatform.INSTAGRAM -> R.color.stitch_ig_received
    })
    private val receivedText = color(when (platform) {
        ChatPlatform.WHATSAPP -> R.color.stitch_wa_text
        ChatPlatform.MESSENGER -> R.color.stitch_msg_text
        ChatPlatform.INSTAGRAM -> R.color.stitch_ig_text
    })
    private val secondary = color(when (platform) {
        ChatPlatform.WHATSAPP -> R.color.chat_timestamp
        ChatPlatform.MESSENGER -> R.color.chat_msg_on_surface_muted
        ChatPlatform.INSTAGRAM -> R.color.chat_ig_on_surface_muted
    })
    private val whatsappSent = color(R.color.stitch_wa_sent)
    private val whatsappAccent = color(R.color.stitch_wa_green)
    private val linkAccent = color(when (platform) {
        ChatPlatform.WHATSAPP -> R.color.chat_mic_action
        ChatPlatform.MESSENGER -> R.color.chat_msg_accent
        ChatPlatform.INSTAGRAM -> R.color.chat_ig_accent
    })
    private val instagramGradient = if (standaloneInstagram) {
        intArrayOf(0xFF554EE9.toInt(), 0xFF6947EC.toInt(), 0xFF793CEC.toInt())
    } else intArrayOf(
        color(R.color.archive_ig_magenta),
        color(R.color.archive_ig_plum),
        color(R.color.archive_ig_violet),
        color(R.color.archive_ig_indigo)
    )
    private val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())

    val backgroundColor = color(when (platform) {
        ChatPlatform.WHATSAPP -> R.color.stitch_wa_background
        ChatPlatform.MESSENGER -> R.color.stitch_msg_background
        ChatPlatform.INSTAGRAM -> R.color.stitch_ig_background
    })

    fun bubble(
        row: View,
        view: View,
        sent: Boolean,
        stackedAbove: Boolean,
        stackedBelow: Boolean,
        content: Content = Content.TEXT
    ) {
        val bubbleRadius = if (!whatsApp && content == Content.VOICE) pillRadius else radius
        val canStack = !whatsApp && content == Content.TEXT
        val start = if (canStack && stackedAbove) smallRadius else bubbleRadius
        val end = if (canStack && stackedBelow) smallRadius else bubbleRadius
        val radii = if (sent) {
            floatArrayOf(bubbleRadius, bubbleRadius, start, start, end, end, bubbleRadius, bubbleRadius)
        } else {
            floatArrayOf(start, start, bubbleRadius, bubbleRadius, bubbleRadius, bubbleRadius, end, end)
        }
        view.background = when {
            !whatsApp && content == Content.VISUAL -> null
            platform == ChatPlatform.INSTAGRAM && sent && !deletionNotice -> ScrollGradient(row, instagramGradient).apply {
                (row.parent as? RecyclerView)?.let(::update)
            }
            whatsApp && !stackedAbove -> BubbleTail(sent, bubbleFill(sent), tailWidth, tailHeight)
            else -> GradientDrawable().apply { setColor(bubbleFill(sent)) }
        }?.apply { cornerRadii = radii }

        val horizontal = when {
            content == Content.VISUAL -> if (whatsApp) visualInset else 0
            platform == ChatPlatform.INSTAGRAM -> dimension(R.dimen.stitch_space_gutter_lg).toInt()
            else -> dimension(R.dimen.stitch_space_gutter_md).toInt()
        }
        val vertical = when {
            content == Content.VISUAL -> horizontal
            deletionNotice -> dimension(R.dimen.stitch_space_gutter_sm).toInt()
            whatsApp && content == Content.TEXT -> visualInset
            else -> dimension(R.dimen.stitch_space_gutter_sm).toInt()
        }
        view.setPadding(horizontal, vertical, horizontal, vertical)

        val groupSpacing = dimension(if (stackedAbove) R.dimen.stitch_space_gutter_2xs else R.dimen.stitch_space_gutter_sm).toInt()
        if (row.paddingTop != groupSpacing) {
            row.setPadding(row.paddingLeft, groupSpacing, row.paddingRight, row.paddingBottom)
        }
    }

    fun body(view: TextView, sent: Boolean, linkify: Boolean = false, missedCall: Boolean = false) {
        TextViewCompat.setTextAppearance(view, if (whatsApp) R.style.TextAppearance_Stitch_BodyWa
            else R.style.TextAppearance_Archive_Bubble)
        view.setTextColor(if (missedCall) color(R.color.stitch_wa_missed_red) else textColor(sent))
        view.setLinkTextColor(if (!whatsApp && sent && !deletionNotice) white else linkAccent)
        view.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        val maxFraction = if (whatsApp) 0.82f else 0.76f
        view.maxWidth = (context.resources.displayMetrics.widthPixels * maxFraction).toInt() -
            2 * dimension(R.dimen.stitch_space_gutter_md).toInt()
        view.compoundDrawablePadding = dimension(R.dimen.stitch_space_gutter_xs).toInt()
        if (linkify) Linkify.addLinks(view, Linkify.WEB_URLS)
    }

    private val deletionStyle by lazy { ChatBubbleStyle(context, platform, deletionNotice = true, standaloneInstagram = standaloneInstagram) }

    fun forNotice(deleted: Boolean): ChatBubbleStyle = if (deleted) deletionStyle else this

    fun unsentLabel(sent: Boolean): String =
        context.getString(if (sent) R.string.wa_deleted_sent else R.string.wa_deleted_received)

    fun messageNotice(view: TextView, sent: Boolean, deleted: Boolean, missedCall: Boolean) {
        if (deleted) {
            view.setTextColor(noticeTextColor(sent))
            view.showDeletedNotice()
        } else {
            view.setCompoundDrawablesRelativeWithIntrinsicBounds(
                if (missedCall) R.drawable.ic_missed_call else 0, 0, 0, 0
            )
        }
    }

    fun senderAvatar(view: TextView, initial: String, color: Int) {
        if (messenger) {
            view.text = null
            view.setBackgroundResource(R.drawable.messenger_default_avatar)
        } else {
            view.text = initial
            // Unified Chat can reuse the same row for a different platform.
            if (view.background !is GradientDrawable) view.setBackgroundResource(R.drawable.bg_avatar_small)
            (view.background.mutate() as GradientDrawable).setColor(color)
        }
    }

    fun sender(view: TextView, sent: Boolean) {
        TextViewCompat.setTextAppearance(view, R.style.TextAppearance_Stitch_LabelMd)
        view.setTextColor(if (whatsApp) color(R.color.chat_wa_sender) else textColor(sent))
    }

    fun time(
        view: TextView,
        timestamp: Long,
        sent: Boolean,
        onMedia: Boolean = false,
        showDeliveryMark: Boolean = false,
        bareBubble: Boolean = false
    ) {
        TextViewCompat.setTextAppearance(view, R.style.TextAppearance_Stitch_LabelSm)
        val formatted = if (timestamp > 0L) timeFormat.format(Date(timestamp)) else ""
        view.text = when {
            whatsApp && sent && showDeliveryMark && formatted.isNotEmpty() -> "${formatted.lowercase(Locale.getDefault())}  ✓✓"
            whatsApp -> formatted.lowercase(Locale.getDefault())
            else -> formatted
        }
        view.setTextColor(when {
            deletionNotice -> noticeTextColor(sent)
            onMedia || (sent && !whatsApp && !bareBubble) -> white
            else -> secondary
        })
    }

    fun whatsappEditedTime(timestamp: TextView, raw: String?) {
        if (whatsappDisplayText(raw) != raw) {
            timestamp.text = context.getString(R.string.chat_wa_edited_time, timestamp.text)
        }
    }

    fun whatsappTextTime(body: TextView, timestamp: TextView, sender: TextView?, deleted: Boolean) {
        timestamp.background = null
        timestamp.setPadding(0, 0, 0, 0)
        val text = body.text
        val width = Layout.getDesiredWidth(text, body.paint) +
            timestamp.paint.measureText(timestamp.text.toString()) + dimension(R.dimen.stitch_space_gutter_sm)
        val senderWidth = if (sender?.visibility == View.VISIBLE) Layout.getDesiredWidth(sender.text, sender.paint) else 0f
        val inline = timestamp.text.isNotEmpty() && !text.contains('\n') &&
            width <= body.maxWidth && width >= senderWidth &&
            !TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, 0, text.length)
        timestamp.visibility = if (inline || timestamp.text.isEmpty()) View.GONE else View.VISIBLE
        if (inline) {
            timestamp.contentDescription?.let { body.contentDescription = "$text · $it" }
            body.appendInlineTime(timestamp, deleted)
        }
    }

    fun whatsappEmoji(bubble: View, text: TextView, timestamp: TextView) {
        bubble.background = null
        bubble.elevation = 0f
        text.textSize = 48f
        timestamp.visibility = if (timestamp.text.isEmpty()) View.GONE else View.VISIBLE
        timestamp.background = rounded(color(R.color.chat_wa_emoji_time), pillRadius)
        val horizontal = dimension(R.dimen.stitch_space_gutter_sm).toInt()
        val vertical = dimension(R.dimen.stitch_space_gutter_2xs).toInt()
        timestamp.setPadding(horizontal, vertical, horizontal, vertical)
    }

    fun reply(container: View, senderLabel: TextView?, quote: TextView?, sent: Boolean) {
        container.background = rounded(
            if (whatsApp) color(R.color.stitch_wa_quote)
            else if (platform == ChatPlatform.INSTAGRAM) color(R.color.chat_ig_bubble_in)
            else if (sent) 0x33FFFFFF else color(R.color.stitch_surface_container_high),
            smallRadius
        )
        senderLabel?.let {
            if (platform == ChatPlatform.INSTAGRAM) {
                TextViewCompat.setTextAppearance(it, R.style.TextAppearance_Stitch_LabelSm)
                it.setTextColor(secondary)
            } else sender(it, sent)
        }
        quote?.let {
            TextViewCompat.setTextAppearance(it, R.style.TextAppearance_Stitch_BodySm)
            it.setTextColor(if (platform == ChatPlatform.INSTAGRAM) secondary else textColor(sent))
            it.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
    }

    fun reaction(view: TextView) {
        TextViewCompat.setTextAppearance(view, R.style.TextAppearance_Stitch_BodySm)
        view.background = rounded(color(R.color.stitch_surface_container_high), radius)
        view.setTextColor(color(R.color.stitch_on_surface))
        val padding = dimension(R.dimen.stitch_space_gutter_xs).toInt()
        view.setPadding(padding * 2, padding, padding * 2, padding)
    }

    fun floatingDate(view: TextView) {
        separator(view)
        if (whatsApp) return

        // A pill so the date stays readable over the messages scrolling under it.
        view.background = rounded(color(if (messenger) R.color.chat_msg_input_pill else R.color.chat_ig_bubble_in), pillRadius)
        view.setTextColor(color(if (messenger) R.color.chat_msg_on_surface else R.color.chat_ig_on_surface))
        val horizontal = dimension(R.dimen.stitch_space_gutter_md).toInt()
        val vertical = dimension(R.dimen.stitch_space_gutter_xs).toInt()
        view.setPadding(horizontal, vertical, horizontal, vertical)
        view.elevation = dimension(R.dimen.stitch_space_gutter_2xs)
    }

    fun separator(view: TextView, system: Boolean = false, regularWeight: Boolean = messenger && !system) {
        TextViewCompat.setTextAppearance(view, R.style.TextAppearance_Stitch_LabelMd)
        if (!whatsApp) {
            view.textSize = if (messenger) 14f else 13f
            view.setAllCaps(!messenger && !system)
            if (regularWeight) view.typeface = android.graphics.Typeface.DEFAULT
        }
        view.setTextColor(when {
            !whatsApp -> secondary
            system -> color(R.color.chat_on_system_chip)
            else -> color(R.color.chat_on_date_pill)
        })
        view.setBackgroundResource(when {
            !whatsApp -> 0
            system -> R.drawable.chat_system_chip
            else -> R.drawable.chat_date_pill
        })
    }

    fun mediaPreview(view: View, sent: Boolean) {
        view.background = rounded(if (sent && whatsApp) whatsappSent else received, radius)
        view.clipToOutline = true
    }

    fun voice(play: ImageView?, wave: WaveformView?, sent: Boolean) {
        val accent = when {
            whatsApp -> whatsappAccent
            messenger -> color(R.color.stitch_msg_voice_blue)
            else -> color(R.color.stitch_ig_purple)
        }
        play?.imageTintList = ColorStateList.valueOf(if (sent && !whatsApp) white else accent)
        wave?.setWaveColor(if (sent && !whatsApp) white else accent)
    }

    private fun bubbleFill(sent: Boolean): Int = when {
        !sent || (deletionNotice && !whatsApp) -> received
        messenger -> color(R.color.archive_msg_sent)
        else -> whatsappSent
    }

    private fun noticeTextColor(sent: Boolean): Int =
        if (ColorUtils.calculateContrast(secondary, bubbleFill(sent)) >= 4.5) secondary
        else ColorUtils.blendARGB(secondary, receivedText, 0.6f)

    private fun textColor(sent: Boolean) = if (sent && !whatsApp && !deletionNotice) white else receivedText

    private fun rounded(fill: Int, radius: Float) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius
    }

    private class BubbleTail(
        private val sent: Boolean,
        color: Int,
        private val width: Float,
        private val height: Float
    ) : GradientDrawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        private val path = Path()

        init { setColor(color) }

        override fun onBoundsChange(bounds: android.graphics.Rect) {
            super.onBoundsChange(bounds)
            val edge = if (sent) bounds.right.toFloat() else bounds.left.toFloat()
            val outside = edge + if (sent) width else -width
            val inside = edge + if (sent) -width else width
            val top = bounds.top.toFloat()
            path.reset()
            path.moveTo(outside, top)
            path.lineTo(inside, top)
            path.lineTo(inside, top + height)
            path.close()
        }

        override fun draw(canvas: Canvas) {
            canvas.drawPath(path, paint)
            super.draw(canvas)
        }
    }

    private class ScrollGradient(
        private val row: View,
        private val palette: IntArray
    ) : GradientDrawable(Orientation.TOP_BOTTOM, intArrayOf(palette.first(), palette[1])) {
        private var fraction = -1f

        fun update(viewport: RecyclerView) {
            val next = ((row.y + row.height / 2f - viewport.paddingTop) /
                (viewport.height - viewport.paddingTop - viewport.paddingBottom).coerceAtLeast(1)).coerceIn(0f, 1f)
            if (next == fraction) return
            fraction = next
            val halfBubble = row.height.toFloat() / (2 * viewport.height.coerceAtLeast(1))
            colors = intArrayOf(colorAt(fraction - halfBubble), colorAt(fraction + halfBubble))
        }

        private fun colorAt(position: Float): Int {
            val index = position.coerceIn(0f, 1f) * palette.lastIndex
            val start = index.toInt().coerceAtMost(palette.lastIndex - 1)
            return ColorUtils.blendARGB(palette[start], palette[start + 1], index - start)
        }
    }

    companion object {
        private val missedCall = Regex("^(?:(?:you )?missed (?:a )?(?:(?:voice|video|audio) )?call|(?:missed|unanswered) (?:voice|video|audio|group) call)\\b", RegexOption.IGNORE_CASE)

        fun sameGroup(first: Long, second: Long): Boolean =
            kotlin.math.abs(first - second) <= 5 * 60 * 1000L

        fun isMissedCall(text: CharSequence?): Boolean = text != null && missedCall.containsMatchIn(text)

        fun installScrollGradient(viewport: RecyclerView) {
            fun update() {
                for (index in 0 until viewport.childCount) {
                    val row = viewport.getChildAt(index)
                    // Date headers and system rows have no message bubble.
                    val bubble = row.findViewById<View>(R.id.bubbleContainer)
                        ?: row.findViewById<View>(R.id.bubble)
                        ?: continue
                    (bubble.background as? ScrollGradient)?.update(viewport)
                }
            }

            viewport.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = update()
            })
            viewport.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        }
    }
}
