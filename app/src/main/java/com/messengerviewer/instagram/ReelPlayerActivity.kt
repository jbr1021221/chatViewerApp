package com.messengerviewer.instagram

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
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
import com.messengerviewer.R

/**
 * Plays one shared post or reel from Instagram's public embed page, inside the app.
 * Only builds made with -PonlineReels open it; the others keep opening Instagram.
 */
class ReelPlayerActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private var fullScreen: View? = null
    private var wasSigningIn = false
    private var fullScreenCallback: WebChromeClient.CustomViewCallback? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent.getStringExtra(EXTRA_LINK)
        val embed = InstagramEmbed.embedUrl(link)
        if (!BuildConfig.ONLINE_REELS || link == null || embed == null) {
            link?.let(::openInstagramArchiveLink)
            finish()
            return
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = false

        val dp = resources.displayMetrics.density
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (56 * dp).toInt()
        }
        val close = ImageButton(this).apply {
            setImageResource(R.drawable.chat_close)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = getString(R.string.instagram_reel_player_close)
            setOnClickListener { finish() }
        }
        val title = TextView(this).apply {
            text = getString(intent.getIntExtra(EXTRA_TITLE, R.string.instagram_reel_title))
            setTextColor(Color.WHITE)
            textSize = 18f
            maxLines = 1
        }
        val open = MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            setText(R.string.instagram_reel_open)
            setTextColor(Color.WHITE)
            setOnClickListener { openInstagramArchiveLink(link) }
        }
        bar.addView(close, LinearLayout.LayoutParams((48 * dp).toInt(), (48 * dp).toInt()))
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
            setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
            isVisible = false
        }
        web = WebView(this).apply { setBackgroundColor(Color.BLACK) }
        column.addView(bar)
        column.addView(signInNote)
        column.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (4 * dp).toInt()))
        column.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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
                when {
                    signingIn -> wasSigningIn = true
                    // Signed in: Instagram lands on its home page, so go back to the reel.
                    wasSigningIn && !path.contains("/embed") -> {
                        wasSigningIn = false
                        CookieManager.getInstance().flush()
                        view.loadUrl(embed)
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
                when {
                    fullScreen != null -> web.webChromeClient?.onHideCustomView()
                    web.canGoBack() -> web.goBack()
                    else -> finish()
                }
            }
        })
        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) web.loadUrl(embed)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::web.isInitialized) web.saveState(outState)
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
        private const val EXTRA_LINK = "link"
        private const val EXTRA_TITLE = "title"

        /** True when this build plays [link] in the app instead of opening Instagram. */
        fun canPlay(link: String?): Boolean = BuildConfig.ONLINE_REELS && InstagramEmbed.embedUrl(link) != null

        /** Plays [link] in the app when possible, otherwise opens it in Instagram as before. */
        fun open(context: Context, link: String, title: Int = R.string.instagram_reel_title) {
            if (canPlay(link)) {
                context.startActivity(Intent(context, ReelPlayerActivity::class.java)
                    .putExtra(EXTRA_LINK, link).putExtra(EXTRA_TITLE, title))
            } else {
                context.openInstagramArchiveLink(link)
            }
        }
    }
}
