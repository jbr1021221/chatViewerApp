package com.messengerviewer

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat

class BiometricGateActivity : AppCompatActivity() {

    // Allowed authenticators: biometrics OR device PIN/pattern/password as fallback
    private val allowedAuthenticators = BIOMETRIC_STRONG or DEVICE_CREDENTIAL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Build the lock screen UI programmatically so it matches the Aurora theme
        buildLockScreen()

        // Immediately try to authenticate on launch
        authenticate()
    }

    // ─── Biometric logic ────────────────────────────────────────────────────

    private fun authenticate() {
        val biometricManager = BiometricManager.from(this)

        when (biometricManager.canAuthenticate(allowedAuthenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> showPrompt()
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                // No biometric / PIN set up — just let the user in
                openApp()
            }
            else -> {
                // Hardware not available — open app without blocking
                openApp()
            }
        }
    }

    private fun showPrompt() {
        val executor = ContextCompat.getMainExecutor(this)

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                openApp()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                // Show error below the icon so user can retry
                showError(errString.toString())
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                showError("Authentication failed. Please try again.")
            }
        }

        val prompt = BiometricPrompt(this, executor, callback)

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock MessengerViewer")
            .setSubtitle("Use biometric or device credential")
            .setAllowedAuthenticators(allowedAuthenticators)
            .build()

        prompt.authenticate(promptInfo)
    }

    private fun openApp() {
        startActivity(Intent(this, ConversationListActivity::class.java))
        finish() // Remove BiometricGateActivity from the back stack
    }

    // ─── UI ─────────────────────────────────────────────────────────────────

    private lateinit var tvError: TextView
    private lateinit var btnRetry: Button

    private fun buildLockScreen() {
        val theme = ThemeHelper.getTheme(this)

        val bgColor  = ThemeHelper.bg(theme)
        val cardColor = ThemeHelper.surface(theme)
        val accent   = ThemeHelper.primary(theme)
        val textMain = ThemeHelper.textPrimary(theme)
        val textSub  = ThemeHelper.textSecondary(theme)

        // Root
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(bgColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Lock icon
        val tvIcon = TextView(this).apply {
            text = "🔐"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 64f)
            gravity = Gravity.CENTER
        }

        // App name
        val tvAppName = TextView(this).apply {
            text = "MessengerViewer"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(textMain)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(12)
            layoutParams = lp
        }

        // Subtitle
        val tvSub = TextView(this).apply {
            text = "Biometric verification required"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(textSub)
            gravity = Gravity.CENTER
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(6)
            layoutParams = lp
        }

        // Error label (hidden by default)
        tvError = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor("#EF4444"))
            gravity = Gravity.CENTER
            visibility = android.view.View.GONE
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(16)
            layoutParams = lp
        }

        // Retry button (hidden by default)
        btnRetry = Button(this).apply {
            text = "Try Again"
            setTextColor(Color.WHITE)
            setBackgroundColor(accent)
            visibility = android.view.View.GONE
            val lp = LinearLayout.LayoutParams(
                dp(160),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(12)
            layoutParams = lp
            setOnClickListener {
                tvError.visibility = android.view.View.GONE
                btnRetry.visibility = android.view.View.GONE
                showPrompt()
            }
        }

        root.addView(tvIcon)
        root.addView(tvAppName)
        root.addView(tvSub)
        root.addView(tvError)
        root.addView(btnRetry)

        setContentView(root)

        // Hide the action bar on this screen
        supportActionBar?.hide()
    }

    private fun showError(message: String) {
        runOnUiThread {
            tvError.text = message
            tvError.visibility = android.view.View.VISIBLE
            btnRetry.visibility = android.view.View.VISIBLE
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    // Prevent back-press from bypassing the lock
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finishAffinity() // Close the entire app instead of going back
    }
}
