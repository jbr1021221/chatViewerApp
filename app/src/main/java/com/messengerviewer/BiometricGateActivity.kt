package com.messengerviewer

import android.content.Intent
import android.os.Bundle
import android.widget.Button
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
        startActivity(Intent(this, PlatformHomeActivity::class.java))
        finish() // Remove BiometricGateActivity from the back stack
    }

    // ─── UI ─────────────────────────────────────────────────────────────────

    private lateinit var tvError: TextView
    private lateinit var btnRetry: Button

    private fun buildLockScreen() {
        setContentView(R.layout.activity_unlock)
        tvError = findViewById(R.id.unlockError)
        btnRetry = findViewById(R.id.unlockRetry)
        btnRetry.setOnClickListener {
            tvError.visibility = android.view.View.GONE
            btnRetry.visibility = android.view.View.GONE
            showPrompt()
        }
    }

    private fun showError(message: String) {
        runOnUiThread {
            tvError.text = message
            tvError.visibility = android.view.View.VISIBLE
            btnRetry.visibility = android.view.View.VISIBLE
        }
    }


    // Prevent back-press from bypassing the lock
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finishAffinity() // Close the entire app instead of going back
    }
}
