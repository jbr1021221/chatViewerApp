package com.messengerviewer

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.ChatComposerBinding
import com.messengerviewer.databinding.IncludeChatSearchResultsBinding
import com.messengerviewer.unified.ChatPlatform
import kotlin.math.roundToInt

/** Visual treatment only. The host fragment owns the query and its results. */
internal class ChatChrome(private val context: Context, private val skin: ChatPlatform) {
    private val wa = skin == ChatPlatform.WHATSAPP
    private val ig = skin == ChatPlatform.INSTAGRAM
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
    private fun tone(whatsapp: Int, messenger: Int, instagram: Int) =
        context.getColor(if (wa) whatsapp else if (ig) instagram else messenger)

    val surface = tone(R.color.chat_wallpaper, R.color.chat_msg_surface, R.color.chat_ig_surface)
    val header = tone(R.color.chat_header, R.color.chat_msg_header, R.color.chat_ig_surface)
    val title = tone(R.color.chat_on_header, R.color.chat_msg_on_surface, R.color.chat_ig_on_surface)
    val subtitle = tone(R.color.chat_header_sub, R.color.chat_msg_on_surface_muted, R.color.chat_ig_on_surface_muted)
    val accent = tone(R.color.chat_mic_action, R.color.chat_msg_accent, R.color.chat_ig_accent)
    val panel = tone(R.color.chat_input_bar, R.color.chat_msg_input_pill, R.color.chat_ig_bubble_in)
    val text = tone(R.color.chat_on_input_bar, R.color.chat_msg_on_surface, R.color.chat_ig_on_surface)
    private val muted = tone(R.color.chat_input_icon, R.color.chat_msg_on_surface_muted, R.color.chat_ig_on_surface_muted)
    private val action = if (wa || ig) title else accent

    fun toolbar(activity: Activity, bar: Toolbar) {
        bar.setBackgroundColor(header)
        bar.navigationIcon?.mutate()?.setTint(action)
        bar.setTitleMarginStart(dp(8))
        bar.setTitleTextAppearance(context, R.style.ChatHeaderTitle)
        bar.setSubtitleTextAppearance(context, R.style.ChatHeaderSubtitle)
        bar.setTitleTextColor(title)
        bar.setSubtitleTextColor(subtitle)
        bar.overflowIcon = context.getDrawable(if (wa || ig) R.drawable.chat_more else R.drawable.chat_info)
            ?.mutate()?.apply { setTint(action) }
        activity.window.statusBarColor = header
        WindowCompat.getInsetsController(activity.window, bar).isAppearanceLightStatusBars =
            ColorUtils.calculateLuminance(header) > 0.5
    }

    fun avatar(name: String): Drawable {
        if (skin == ChatPlatform.MESSENGER) {
            return requireNotNull(context.getDrawable(R.drawable.messenger_default_avatar))
        }
        val size = context.resources.getDimensionPixelSize(R.dimen.chat_avatar)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val center = size / 2f
        paint.color = accent
        canvas.drawCircle(center, center, center, paint)
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = size * 0.43f
        val initial = name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
        canvas.drawText(initial, center, center - (paint.ascent() + paint.descent()) / 2f, paint)
        return BitmapDrawable(context.resources, bitmap)
    }

    fun addCallDecorations(menu: Menu) {
        val icons = if (wa) listOf(R.drawable.chat_video, R.drawable.chat_call)
            else listOf(R.drawable.chat_call, R.drawable.chat_video)
        for (icon in icons) {
            menu.add(R.id.chatDecorations, icon, 0, "").apply {
                setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                actionView = decoration(icon, action, 38)
                isEnabled = false
            }
        }
    }

    private fun decoration(icon: Int, tint: Int, width: Int = 34) = ImageView(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(width), dp(38))
        setImageResource(icon)
        setColorFilter(tint)
        scaleType = ImageView.ScaleType.FIT_CENTER
        val inset = dp((width - 22) / 2)
        setPadding(inset, dp(8), inset, dp(8))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun wallpaper(list: RecyclerView) {
        val fill = GradientDrawable().apply { setColor(surface) }
        val tile = if (wa) context.getDrawable(R.drawable.ic_archive_doodles)?.mutate() else null
        list.background = if (tile == null) fill else {
            val bitmap = Bitmap.createBitmap(tile.intrinsicWidth, tile.intrinsicHeight, Bitmap.Config.ARGB_8888)
            tile.setBounds(0, 0, bitmap.width, bitmap.height)
            tile.setTint(context.getColor(R.color.chat_wallpaper_doodle))
            tile.draw(Canvas(bitmap))
            LayerDrawable(arrayOf(fill, BitmapDrawable(context.resources, bitmap).apply {
                setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            }))
        }
    }

    fun empty(view: TextView) {
        view.setTextColor(text)
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(0, R.drawable.chat_empty, 0, 0)
        view.compoundDrawableTintList = ColorStateList.valueOf(muted)
        view.compoundDrawablePadding = dp(12)
        view.setPadding(dp(20), dp(16), dp(20), dp(16))
        if (wa) view.background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(panel) }
    }

    fun composer(
        activity: Activity,
        bar: ChatComposerBinding,
        searchResults: IncludeChatSearchResultsBinding,
        results: ChatSearchResults
    ) = with(bar) {
        searchResults.root.setBackgroundColor(panel)
        root.setBackgroundColor(surface)
        inputPill.backgroundTintList = ColorStateList.valueOf(panel)
        searchInput.setTextColor(text)
        searchInput.setHintTextColor(muted)
        if (ig) searchInput.setHint(R.string.chat_instagram_hint)
        val circle = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent) }
        when (skin) {
            ChatPlatform.WHATSAPP -> {
                insideStart.addView(decoration(R.drawable.chat_smile, muted))
                insideEnd.addView(decoration(R.drawable.chat_clip, muted))
                insideEnd.addView(decoration(R.drawable.chat_camera, muted))
                endAction.background = circle
            }
            ChatPlatform.MESSENGER -> {
                leading.addView(decoration(R.drawable.chat_plus, accent))
                leading.addView(decoration(R.drawable.chat_camera, accent))
                leading.addView(decoration(R.drawable.chat_gallery, accent))
                leading.addView(decoration(R.drawable.ic_archive_mic, accent))
                insideEnd.addView(decoration(R.drawable.chat_smile, accent))
            }
            ChatPlatform.INSTAGRAM -> {
                insideStart.addView(decoration(R.drawable.chat_camera, Color.WHITE, 38).apply { background = circle })
                insideEnd.addView(decoration(R.drawable.ic_archive_mic, text))
                insideEnd.addView(decoration(R.drawable.chat_gallery, text))
                insideEnd.addView(decoration(R.drawable.chat_sticker, text))
            }
        }
        searchResults.searchMatchCount.setTextColor(text)
        searchResults.searchMatchCount.setPaddingRelative(dp(16), 0, dp(8), 0)
        listOf(searchResults.searchPreviousMatch, searchResults.searchNextMatch, searchResults.searchClose)
            .forEach { it.setColorFilter(if (ig) text else accent) }
        val controller = WindowCompat.getInsetsController(activity.window, searchInput)
        fun finishSearch() {
            controller.hide(WindowInsetsCompat.Type.ime())
            searchInput.clearFocus()
        }
        searchResults.searchClose.setOnClickListener {
            searchInput.text.clear()
            finishSearch()
        }
        // Search is live. Confirming the query navigates to its first result.
        fun submit() {
            results.first()
            finishSearch()
        }
        searchInput.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { submit(); true } else false
        }
        endAction.setOnClickListener { submit() }
        fun update(typing: Boolean) {
            endAction.isVisible = !ig || typing
            endAction.isEnabled = typing
            endAction.isClickable = typing
            endAction.isFocusable = typing
            endAction.importantForAccessibility = if (typing) View.IMPORTANT_FOR_ACCESSIBILITY_YES
                else View.IMPORTANT_FOR_ACCESSIBILITY_NO
            endAction.contentDescription = if (typing) context.getString(R.string.search_archived_messages) else null
            endAction.setImageResource(when {
                typing -> R.drawable.chat_send
                wa -> R.drawable.ic_archive_mic
                else -> R.drawable.chat_like
            })
            endAction.setColorFilter(if (wa) Color.WHITE else accent)
            leading.isVisible = !typing
            // Keep room for the hint on compact screens.
            if (leading.childCount > 0) leading.getChildAt(1).isVisible =
                context.resources.configuration.screenWidthDp >= 360
            insideEnd.isVisible = !typing
        }
        update(searchInput.text.isNotBlank())
        searchInput.doAfterTextChanged { update(!it.isNullOrBlank()) }
    }
}
