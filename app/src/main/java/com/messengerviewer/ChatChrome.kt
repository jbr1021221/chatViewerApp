package com.messengerviewer

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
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
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.messengerviewer.databinding.ChatComposerBinding
import com.messengerviewer.databinding.IncludeChatSearchResultsBinding
import com.messengerviewer.unified.ChatPlatform
import java.io.File
import kotlin.math.roundToInt

/** Visual treatment only. The host fragment owns the query and its results. */
internal class ChatChrome(
    private val context: Context,
    val skin: ChatPlatform,
    /** Unified chats in Auto style: a plain black-and-white header and search bar of their own. */
    val neutral: Boolean = false
) {
    private val wa = skin == ChatPlatform.WHATSAPP && !neutral
    private val ig = skin == ChatPlatform.INSTAGRAM && !neutral
    val isWhatsApp = wa
    val isMessenger = skin == ChatPlatform.MESSENGER && !neutral
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
    private fun tone(whatsapp: Int, messenger: Int, instagram: Int) =
        context.getColor(if (wa) whatsapp else if (ig) instagram else messenger)

    val showsSubtitle = wa || ig
    val surface = tone(R.color.chat_wallpaper, R.color.chat_msg_surface, R.color.chat_ig_surface)
    val header = tone(R.color.chat_wa_header_surface, R.color.chat_msg_header, R.color.chat_ig_surface)
    val title = tone(R.color.chat_wa_header_ink, R.color.chat_msg_on_surface, R.color.chat_ig_on_surface)
    val subtitle = tone(R.color.chat_wa_header_muted, R.color.chat_msg_on_surface_muted, R.color.chat_ig_on_surface_muted)
    val accent = if (neutral) context.getColor(R.color.chat_msg_on_surface)
        else tone(R.color.chat_wa_interaction, R.color.archive_msg_controls, R.color.chat_ig_accent)
    val panel = tone(R.color.chat_input_bar, R.color.chat_msg_input_pill, R.color.chat_ig_bubble_in)
    val text = tone(R.color.chat_on_input_bar, R.color.chat_msg_on_surface, R.color.chat_ig_on_surface)
    private val muted = tone(R.color.chat_input_icon, R.color.chat_msg_on_surface_muted, R.color.chat_ig_on_surface_muted)
    private val action = if (wa || ig) title else accent

    fun toolbar(activity: Activity, bar: Toolbar, timeline: Boolean = true) {
        val toolbarAction = if (isMessenger && !timeline) context.getColor(R.color.chat_msg_accent) else action
        bar.setBackgroundColor(header)
        bar.navigationIcon?.mutate()?.setTint(toolbarAction)
        bar.setTitleMarginStart(dp(8))
        bar.setTitleTextAppearance(context, R.style.ChatHeaderTitle)
        bar.setSubtitleTextAppearance(context, R.style.ChatHeaderSubtitle)
        bar.setTitleTextColor(title)
        if (!wa) {
            bar.elevation = if (ig) 0f else dp(1).toFloat()
            bar.setOnClickListener(if (ig) View.OnClickListener { bar.showOverflowMenu() } else null)
        }
        if (wa) {
            bar.elevation = dp(1).toFloat()
            bar.setOnClickListener(null)
        }
        bar.setSubtitleTextColor(subtitle)
        bar.overflowIcon = context.getDrawable(when {
            wa || ig || neutral -> R.drawable.chat_more
            timeline -> R.drawable.archive_msg_info
            else -> R.drawable.chat_info
        })?.mutate()?.apply { setTint(toolbarAction) }
        activity.window.statusBarColor = header
        WindowCompat.getInsetsController(activity.window, bar).isAppearanceLightStatusBars =
            ColorUtils.calculateLuminance(header) > 0.5
    }

    fun avatar(name: String): Drawable {
        if (wa) return requireNotNull(context.getDrawable(R.drawable.chat_wa_avatar))
        val size = context.resources.getDimensionPixelSize(R.dimen.chat_avatar)
        // The toolbar sets the title right against its logo; leave a gap inside the image instead.
        val gap = if (neutral) dp(12) else 0
        val bitmap = Bitmap.createBitmap(size + gap, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val center = size / 2f
        paint.color = accent
        canvas.drawCircle(center, center, center, paint)
        paint.color = if (neutral) surface else Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = size * 0.43f
        val initial = name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
        canvas.drawText(initial, center, center - (paint.ascent() + paint.descent()) / 2f, paint)
        return BitmapDrawable(context.resources, bitmap)
    }

    fun addCallDecorations(menu: Menu) {
        val icons = when {
            wa -> listOf(R.drawable.chat_video, R.drawable.chat_call)
            isMessenger -> listOf(R.drawable.archive_msg_phone, R.drawable.archive_msg_video)
            else -> return
        }
        for (icon in icons) {
            menu.add(R.id.chatDecorations, icon, 0, "").apply {
                setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                actionView = if (isMessenger) decoration(icon, action, 42, 26)
                    else decoration(icon, action, 38)
                isEnabled = false
            }
        }
    }

    private fun decoration(icon: Int, tint: Int, width: Int = 34, size: Int = 22) = ImageView(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(width), dp(38))
        setImageResource(icon)
        setColorFilter(tint)
        scaleType = ImageView.ScaleType.FIT_CENTER
        val inset = dp((width - size) / 2)
        val vertical = dp((38 - size) / 2)
        setPadding(inset, vertical, inset, vertical)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun whatsappWallpaper(list: RecyclerView, photo: ImageView) {
        val file = File(context.filesDir, "chat_wallpaper.jpg")
        val isCustom = wa && file.isFile &&
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("has_custom_wallpaper", false)
        val uri = if (isCustom) Uri.fromFile(file) else null
        val key = uri?.let { "$it:${file.lastModified()}" }
        if (photo.tag != key || (isCustom && photo.drawable == null)) {
            photo.tag = key
            photo.setImageDrawable(null)
            if (uri != null) photo.setImageURI(uri)
        }
        photo.isVisible = isCustom && photo.drawable != null
        if (photo.isVisible) {
            list.setBackgroundColor(Color.TRANSPARENT)
        } else {
            wallpaper(list)
        }
    }

    fun scrollToLatestButton(button: FloatingActionButton) {
        if (!wa) return
        button.rotation = 0f
        button.customSize = dp(44)
        button.setImageResource(R.drawable.chat_wa_double_down)
        button.backgroundTintList = ColorStateList.valueOf(panel)
        button.imageTintList = ColorStateList.valueOf(muted)
        button.compatElevation = dp(3).toFloat()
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
        results: ChatSearchResults,
        instagramDirectBar: Boolean = false
    ) = with(bar) {
        // Instagram direct-message bar: standalone Instagram chats and Unified chats in Instagram chrome.
        val standaloneInstagram = ig && instagramDirectBar
        val igIcons = LinearLayout(context).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            isClickable = true // Decoration only: taps do not reach the pill.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        searchResults.root.setBackgroundColor(panel)
        root.setBackgroundColor(surface)
        inputPill.backgroundTintList = ColorStateList.valueOf(panel)
        searchInput.setTextColor(text)
        searchInput.setHintTextColor(muted)
        if (!wa) {
            searchInput.setHint(R.string.search_archived_messages)
            searchInput.setTextSize(16f)
            searchInput.minHeight = dp(46)
            root.setPaddingRelative(dp(12), dp(8), dp(12), dp(8))
            inputPill.setPaddingRelative(dp(6), 0, dp(8), 0)
        }
        val circle = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (wa) context.getColor(R.color.chat_wa_mic) else accent) }
        if (!neutral) when (skin) {
            ChatPlatform.WHATSAPP -> {
                insideStart.addView(decoration(R.drawable.chat_sticker, muted, 40))
                insideEnd.addView(decoration(R.drawable.chat_clip, muted, 32))
                insideEnd.addView(decoration(R.drawable.chat_camera, muted, 34))
                inputPill.minimumHeight = dp(52)
                inputPill.elevation = dp(2).toFloat()
                searchInput.minHeight = dp(52)
                root.setPaddingRelative(dp(8), dp(7), dp(8), dp(7))
                (endAction.layoutParams as LinearLayout.LayoutParams).apply {
                    width = dp(56)
                    height = dp(56)
                    marginStart = dp(6)
                }.also { endAction.layoutParams = it }
                endAction.setPadding(dp(15), dp(15), dp(15), dp(15))
                endAction.background = circle
                endAction.elevation = dp(2).toFloat()
            }
            ChatPlatform.MESSENGER -> {
                val iconWidth = if (context.resources.configuration.screenWidthDp >= 360) 36 else 30
                listOf(
                    R.drawable.archive_msg_plus,
                    R.drawable.archive_msg_camera,
                    R.drawable.archive_msg_gallery,
                    R.drawable.archive_msg_mic
                ).forEach { leading.addView(decoration(it, accent, iconWidth, 24)) }
                insideEnd.addView(decoration(R.drawable.archive_msg_smile, accent))
                insideEnd.setOnClickListener { /* Decoration only. */ }
                root.setPaddingRelative(dp(8), dp(7), dp(8), dp(7))
            }
            ChatPlatform.INSTAGRAM -> {
                if (standaloneInstagram) {
                    root.setPaddingRelative(dp(9), dp(6), dp(9), dp(8))
                    inputPill.background = GradientDrawable().apply {
                        cornerRadius = dp(27).toFloat()
                        setColor(panel)
                    }
                    inputPill.backgroundTintList = null
                    inputPill.minimumHeight = dp(54)
                    inputPill.setPaddingRelative(dp(7), 0, dp(8), 0)
                    searchInput.minHeight = dp(54)
                    searchInput.setTextSize(17f)
                    searchInput.setPaddingRelative(dp(6), 0, dp(6), 0)
                    insideStart.addView(ImageView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(41), dp(41)).apply { marginEnd = dp(6) }
                        setImageResource(R.drawable.archive_msg_camera)
                        setColorFilter(Color.WHITE)
                        val inset = (dp(41) - dp(25)) / 2 // camera glyph about 21dp, as in the reference
                        setPadding(inset, inset, inset, inset)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(context.getColor(R.color.chat_ig_composer_camera))
                        }
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        isClickable = true // Decoration only.
                    })
                    // Drop the plus first, then the sticker, when the hint would not fit beside them.
                    val icons = listOf(R.drawable.ig_composer_mic, R.drawable.ig_composer_gallery,
                        R.drawable.ig_composer_sticker, R.drawable.ig_composer_plus)
                    val screen = context.resources.configuration.screenWidthDp * context.resources.displayMetrics.density
                    val hint = searchInput.paint.measureText(context.getString(R.string.instagram_archive_message_hint))
                    val room = screen - dp(9 + 9 + 7 + 8 + 41 + 6 + 6 + 6) - hint
                    val fit = (room / dp(42)).toInt().coerceIn(2, icons.size)
                    icons.take(fit).forEach { igIcons.addView(decoration(it, text, 42, 26)) }
                    insideEnd.addView(igIcons)
                    (endAction.parent as ViewGroup).removeView(endAction)
                    insideEnd.addView(endAction, LinearLayout.LayoutParams(dp(36), dp(36)))
                    endAction.setPadding(dp(8), dp(8), dp(8), dp(8))
                    endAction.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0xFF8177E8.toInt())
                    }
                } else {
                    insideStart.addView(decoration(R.drawable.ic_archive_search, accent))
                }
            }
        }
        if (neutral) {
            // A plain search bar: one search icon, and "next match" only while typing.
            insideStart.addView(decoration(R.drawable.ic_archive_search, muted))
            root.setPaddingRelative(dp(10), dp(7), dp(10), dp(8))
        }
        searchResults.searchMatchCount.setTextColor(text)
        searchResults.searchMatchCount.setPaddingRelative(dp(16), 0, dp(8), 0)
        listOf(searchResults.searchPreviousMatch, searchResults.searchNextMatch, searchResults.searchClose)
            .forEach { it.setColorFilter(if (ig) text else accent) }
        val controller = WindowCompat.getInsetsController(activity.window, searchInput)
        (activity as? androidx.activity.ComponentActivity)?.let { SearchFieldBack.install(it, searchInput) }
        if (isMessenger || standaloneInstagram) {
            inputPill.setOnClickListener {
                searchInput.requestFocus()
                controller.show(WindowInsetsCompat.Type.ime())
            }
        }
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
        endAction.setOnClickListener {
            searchResults.searchNextMatch.performClick()
        }
        fun update(typing: Boolean) {
            endAction.isVisible = wa || isMessenger || typing
            endAction.isEnabled = typing
            endAction.isClickable = typing
            endAction.isFocusable = typing
            endAction.importantForAccessibility = if (typing) View.IMPORTANT_FOR_ACCESSIBILITY_YES
                else View.IMPORTANT_FOR_ACCESSIBILITY_NO
            endAction.contentDescription = if (typing) context.getString(R.string.search_next_match) else null
            endAction.setImageResource(when {
                standaloneInstagram -> R.drawable.chat_send
                typing -> if (wa || isMessenger) R.drawable.chat_send else R.drawable.ic_archive_next
                wa -> R.drawable.ic_archive_mic
                else -> R.drawable.chat_like
            })
            endAction.setColorFilter(if (wa || standaloneInstagram) Color.WHITE else accent)
            val searching = searchInput.hasFocus() || typing
            igIcons.isVisible = !searching
            if (standaloneInstagram) searchInput.setHint(
                if (searching) R.string.instagram_archive_search_hint else R.string.instagram_archive_message_hint
            )
            if (wa || isMessenger) searchInput.setHint(
                if (searching) R.string.search_archived_messages else R.string.chat_message_hint
            )
            leading.isVisible = if (isMessenger) {
                !searching || context.resources.configuration.screenWidthDp >= 390
            } else !typing
            // Keep room for the hint on compact screens.
            if (!isMessenger && leading.childCount > 0) leading.getChildAt(1).isVisible =
                context.resources.configuration.screenWidthDp >= 360
            insideEnd.isVisible = when {
                standaloneInstagram -> true
                wa -> !searching || context.resources.configuration.screenWidthDp >= 340
                else -> isMessenger || !typing
            }
        }
        if (wa || isMessenger || standaloneInstagram) searchInput.setOnFocusChangeListener { _, _ ->
            update(searchInput.text.isNotBlank())
        }
        update(searchInput.text.isNotBlank())
        searchInput.doAfterTextChanged { update(!it.isNullOrBlank()) }
    }
}
