package com.messengerviewer.instagram

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.Toolbar
import com.messengerviewer.R
import kotlin.math.roundToInt

internal fun Context.archiveDp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

internal fun archivePill(color: Int, radius: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius.toFloat()
}

internal fun Context.archiveIcon(icon: Int, color: Int? = null) = ImageView(this).apply {
    setImageResource(icon)
    color?.let(::setColorFilter)
    scaleType = ImageView.ScaleType.FIT_CENTER
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

internal class InstagramArchiveHeader(context: Context, private val inbox: Boolean, ink: Int, muted: Int) :
    LinearLayout(context) {
    private val titleView = TextView(context).apply {
        textSize = if (inbox) 22f else 16f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(ink)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val subtitleView = TextView(context).apply {
        textSize = 14f
        setTextColor(muted)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val avatar = context.archiveIcon(R.drawable.ic_instagram_archive_person)
    private val chevron = context.archiveIcon(R.drawable.ic_instagram_archive_chevron, ink)
    val anchor = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        orientation = HORIZONTAL
        isFocusable = true
        val ripple = android.util.TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        if (ripple.resourceId != 0) setBackgroundResource(ripple.resourceId)
        minimumHeight = context.archiveDp(48)
    }

    init {
        gravity = Gravity.CENTER_VERTICAL
        orientation = HORIZONTAL
        if (inbox) {
            setPaddingRelative(context.archiveDp(16), 0, context.archiveDp(14), 0)
            chevron.rotation = 90f
        }
        if (!inbox) anchor.addView(avatar, LayoutParams(context.archiveDp(40), context.archiveDp(40)).apply {
            marginEnd = context.archiveDp(10)
        })
        val titleLine = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(titleView, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { weight = 1f })
            addView(chevron, LayoutParams(context.archiveDp(16), context.archiveDp(16)).apply {
                marginStart = context.archiveDp(4)
            })
        }
        val labels = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(titleLine, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(subtitleView, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        anchor.addView(labels, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        if (inbox) {
            val slot = android.widget.FrameLayout(context)
            slot.addView(anchor, android.widget.FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT, Gravity.START))
            addView(slot, LayoutParams(0, MATCH_PARENT, 1f))
            addView(context.archiveIcon(R.drawable.ic_instagram_archive_compose, ink),
                LayoutParams(context.archiveDp(25), context.archiveDp(25)))
        } else {
            addView(anchor, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
    }

    fun show(toolbar: Toolbar, title: CharSequence, subtitle: CharSequence?, open: (View) -> Unit) {
        if (parent == null) toolbar.addView(this, Toolbar.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        visibility = View.VISIBLE
        toolbar.title = null
        toolbar.subtitle = null
        toolbar.logo = null
        titleView.text = title
        subtitleView.text = subtitle
        subtitleView.visibility = if (subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        val hint = context.getString(if (inbox) R.string.instagram_account_menu else R.string.instagram_details_menu)
        anchor.contentDescription = listOfNotNull(title, subtitle, hint).joinToString(", ")
        anchor.setOnClickListener(open)
    }
}

internal fun Context.openInstagramArchiveLink(url: String) {
    val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    fun start(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
    if (!start(Intent(view).setPackage("com.instagram.android")) && !start(view)) {
        Toast.makeText(this, R.string.instagram_reel_open_failed, Toast.LENGTH_SHORT).show()
    }
}
