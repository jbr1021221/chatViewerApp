package com.messengerviewer.instagram

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.format.DateUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.messengerviewer.BuildConfig
import com.messengerviewer.Message
import com.messengerviewer.R
import kotlin.math.abs

/**
 * Plays shared posts and reels from Instagram's public embed pages, inside the app.
 * Swipe up or down (or use the arrows) to move through every reel shared in the chat.
 * Only builds made with -PonlineReels open it; the others keep opening Instagram.
 */
class ReelPlayerActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var links: Array<String>
    private lateinit var senders: Array<String>
    private lateinit var times: LongArray
    private var index = 0
    private var fullScreen: View? = null
    private var fullScreenCallback: WebChromeClient.CustomViewCallback? = null
    private var wasSigningIn = false
    private var lastMove = 0L
    private lateinit var title: TextView
    private lateinit var info: TextView
    private lateinit var previous: ImageButton
    private lateinit var next: ImageButton

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val allLinks = intent.getStringArrayExtra(EXTRA_LINKS).orEmpty()
        val allSenders = intent.getStringArrayExtra(EXTRA_SENDERS).orEmpty()
        val allTimes = intent.getLongArrayExtra(EXTRA_TIMES) ?: LongArray(0)
        val kept = allLinks.indices.filter { InstagramEmbed.embedUrl(allLinks[it]) != null }
        links = kept.map { allLinks[it] }.toTypedArray()
        senders = kept.map { allSenders.getOrNull(it).orEmpty() }.toTypedArray()
        times = kept.map { allTimes.getOrNull(it) ?: 0L }.toLongArray()
        if (!BuildConfig.ONLINE_REELS || links.isEmpty()) {
            allLinks.firstOrNull()?.let(::openInstagramArchiveLink)
            finish()
            return
        }
        index = (savedInstanceState?.getInt(STATE_INDEX) ?: intent.getIntExtra(EXTRA_START, 0))
            .coerceIn(0, links.lastIndex)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = false

        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(56)
        }
        val close = ImageButton(this).apply {
            setImageResource(R.drawable.chat_close)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = getString(R.string.instagram_reel_player_close)
            setOnClickListener { finish() }
        }
        title = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            maxLines = 1
        }
        val open = MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            setText(R.string.instagram_reel_open)
            setTextColor(Color.WHITE)
            setOnClickListener { openInstagramArchiveLink(links[index]) }
        }
        bar.addView(close, LinearLayout.LayoutParams(px(48), px(48)))
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(open)
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
        }
        val signInNote = TextView(this).apply {
            setText(R.string.instagram_reel_sign_in_note)
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(38, 38, 38))
            textSize = 14f
            setPadding(px(16), px(10), px(16), px(10))
            isVisible = false
        }
        web = WebView(this).apply { setBackgroundColor(Color.BLACK) }
        val stage = FrameLayout(this)
        stage.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Who shared it and when, plus the position, over the bottom of the player.
        info = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(px(12), px(6), px(12), px(6))
            background = GradientDrawable().apply {
                cornerRadius = 16 * dp
                setColor(Color.argb(170, 0, 0, 0))
            }
            maxLines = 2
        }
        stage.addView(info, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START).apply { setMargins(px(12), 0, px(72), px(12)) })
        fun arrow(icon: Int, description: Int, step: Int) = ImageButton(this).apply {
            setImageResource(icon)
            setColorFilter(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(170, 0, 0, 0))
            }
            contentDescription = getString(description)
            setOnClickListener { move(step) }
        }
        previous = arrow(R.drawable.ic_archive_previous, R.string.instagram_reel_previous, -1)
        next = arrow(R.drawable.ic_archive_next, R.string.instagram_reel_next, 1)
        val arrows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(previous, LinearLayout.LayoutParams(px(44), px(44)).apply { bottomMargin = px(10) })
            addView(next, LinearLayout.LayoutParams(px(44), px(44)))
        }
        stage.addView(arrows, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, px(12), px(12)) })

        column.addView(bar)
        column.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(4)))
        column.addView(signInNote)
        column.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(column)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(column) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        // A quick vertical swipe changes reel once the page itself cannot scroll further that way.
        val swipes = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (signInNote.isVisible || abs(vy) < 900 * dp || abs(vy) < abs(vx) * 2) return false
                val start = e1 ?: return false
                val dy = e2.y - start.y
                if (abs(dy) < 60 * dp) return false
                return when {
                    dy < 0 && !web.canScrollVertically(1) -> move(1)
                    dy > 0 && !web.canScrollVertically(-1) -> move(-1)
                    else -> false
                }
            }
        })
        web.setOnTouchListener { _, event -> swipes.onTouchEvent(event); false }

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (InstagramEmbed.isAllowedHost(request.url.host) && request.url.scheme == "https") return false
                // A link to another site: hand it to its app instead of loading it here.
                if (request.isForMainFrame && request.hasGesture()) openInstagramArchiveLink(request.url.toString())
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.isVisible = true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.isVisible = false
                val path = url?.let(android.net.Uri::parse)?.path.orEmpty()
                val signingIn = InstagramEmbed.isSignInPath(path)
                signInNote.isVisible = signingIn
                info.isVisible = !signingIn
                arrows.isVisible = !signingIn && links.size > 1
                when {
                    signingIn -> wasSigningIn = true
                    // Signed in: Instagram lands on its home page, so go back to the reel.
                    wasSigningIn && !path.contains("/embed") -> {
                        wasSigningIn = false
                        CookieManager.getInstance().flush()
                        show(index)
                    }
                }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullScreen != null) {
                    callback.onCustomViewHidden()
                    return
                }
                fullScreen = view
                fullScreenCallback = callback
                root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                column.isVisible = false
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }

            override fun onHideCustomView() {
                val view = fullScreen ?: return
                root.removeView(view)
                fullScreen = null
                fullScreenCallback?.onCustomViewHidden()
                fullScreenCallback = null
                column.isVisible = true
                WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fullScreen != null) web.webChromeClient?.onHideCustomView() else finish()
            }
        })
        show(index)
    }

    /** Moves [step] reels on; returns false at either end. */
    private fun move(step: Int): Boolean {
        val target = index + step
        if (target !in links.indices) return false
        // One swipe can reach the detector more than once; take only the first.
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastMove < 500) return true
        lastMove = now
        web.animate().alpha(0f).setDuration(120).withEndAction {
            show(target)
            web.animate().alpha(1f).setDuration(180).start()
        }.start()
        return true
    }

    private fun show(position: Int) {
        index = position
        val link = links[index]
        title.text = getString(if (InstagramEmbed.isPost(link)) R.string.instagram_post_title else R.string.instagram_reel_title)
        val parts = mutableListOf(getString(R.string.instagram_reel_player_position, index + 1, links.size))
        senders.getOrNull(index)?.takeIf(String::isNotBlank)?.let { parts += getString(R.string.instagram_reel_sender, it) }
        times.getOrNull(index)?.takeIf { it > 0 }?.let {
            parts += DateUtils.formatDateTime(this, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)
        }
        info.text = parts.joinToString(" · ")
        previous.isEnabled = index > 0
        previous.alpha = if (index > 0) 1f else 0.35f
        next.isEnabled = index < links.lastIndex
        next.alpha = if (index < links.lastIndex) 1f else 0.35f
        web.loadUrl(requireNotNull(InstagramEmbed.embedUrl(link)))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_INDEX, index)
    }

    override fun onPause() {
        if (::web.isInitialized) web.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) web.onResume()
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            web.stopLoading()
            web.destroy()
        }
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_LINKS = "links"
        private const val EXTRA_SENDERS = "senders"
        private const val EXTRA_TIMES = "times"
        private const val EXTRA_START = "start"
        private const val STATE_INDEX = "index"

        /** True when this build plays [link] in the app instead of opening Instagram. */
        fun canPlay(link: String?): Boolean = BuildConfig.ONLINE_REELS && InstagramEmbed.embedUrl(link) != null

        /**
         * Plays [start] in the app, with the other playable shares in [all] one swipe away.
         * Falls back to opening the link in Instagram when this build cannot play it.
         */
        fun open(context: Context, start: Message, all: List<Message>) {
            val link = start.shareLink ?: return
            if (!canPlay(link)) {
                context.openInstagramArchiveLink(link)
                return
            }
            val playable = all.filter { canPlay(it.shareLink) }.ifEmpty { listOf(start) }
            val startIndex = playable.indexOfFirst { it === start }.takeIf { it >= 0 }
                ?: playable.indexOfFirst { it.shareLink == link && it.effectiveTimestamp == start.effectiveTimestamp }
                    .coerceAtLeast(0)
            context.startActivity(Intent(context, ReelPlayerActivity::class.java)
                .putExtra(EXTRA_LINKS, playable.map { it.shareLink.orEmpty() }.toTypedArray())
                .putExtra(EXTRA_SENDERS, playable.map { it.effectiveSenderName }.toTypedArray())
                .putExtra(EXTRA_TIMES, playable.map { it.effectiveTimestamp }.toLongArray())
                .putExtra(EXTRA_START, startIndex))
        }
    }
}
