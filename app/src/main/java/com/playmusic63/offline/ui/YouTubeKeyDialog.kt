package com.playmusic63.offline.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.playmusic63.offline.data.SecureKeyStore

/**
 * Dialog for securely entering, replacing, or removing the user's own
 * YouTube Data API v3 key (stored encrypted in Android Keystore via [SecureKeyStore]).
 */
object YouTubeKeyDialog {

    private const val CONSOLE_URL = "https://console.cloud.google.com/apis/library/youtube.googleapis.com"

    fun show(activity: Activity, onUpdated: (() -> Unit)? = null) {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val hasKey = SecureKeyStore.hasYouTubeApiKey(activity)
        val existingMasked = if (hasKey) {
            val k = SecureKeyStore.getYouTubeApiKey(activity).orEmpty()
            if (k.length > 8) "${k.take(4)}••••••••${k.takeLast(4)}" else "••••••••"
        } else null

        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(4))
        }

        wrap.addView(TextView(activity).apply {
            text = "Paste your own free Google Cloud YouTube Data API v3 key to search and play videos inside PLAY using YouTube's official embedded player.\n\n" +
                "Quick setup:\n" +
                "1. Open Google Cloud Console → enable YouTube Data API v3\n" +
                "2. Credentials → Create Credentials → API Key\n" +
                "3. Paste it below (encrypted with Android Keystore on this device only)"
            textSize = 12.5f
            setTextColor(Color.parseColor("#D0D0DA"))
            setPadding(0, 0, 0, dp(10))
        })

        if (existingMasked != null) {
            wrap.addView(TextView(activity).apply {
                text = "Current key: $existingMasked"
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ResponsiveUi.LIVE_GREEN)
                setPadding(0, 0, 0, dp(8))
            })
        }

        val input = EditText(activity).apply {
            hint = if (hasKey) "Paste new API key to replace" else "AIza..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#90909E"))
            background = ResponsiveUi.roundedBg(
                Color.parseColor("#1D1D26"),
                dp(10).toFloat(),
                Color.parseColor("#33FFFFFF"),
                1
            )
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        wrap.addView(input)

        val getBtn = TextView(activity).apply {
            text = "Open Google Cloud Console →"
            textSize = 12.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#60A5FA"))
            setPadding(0, dp(12), 0, dp(4))
            setOnClickListener {
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CONSOLE_URL)))
                }.onFailure {
                    Toast.makeText(activity, "Could not open browser", Toast.LENGTH_SHORT).show()
                }
            }
        }
        wrap.addView(getBtn)

        val builder = AlertDialog.Builder(activity)
            .setTitle("YouTube Data API v3 Key")
            .setView(wrap)
            .setPositiveButton("Save Key") { _, _ ->
                val entered = input.text?.toString()?.trim().orEmpty()
                if (entered.isEmpty()) {
                    Toast.makeText(activity, "No key entered", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val ok = SecureKeyStore.saveYouTubeApiKey(activity, entered)
                Toast.makeText(
                    activity,
                    if (ok) "API key encrypted & saved on device" else "Could not access Android Keystore",
                    Toast.LENGTH_SHORT
                ).show()
                onUpdated?.invoke()
            }
            .setNegativeButton("Cancel", null)

        if (hasKey) {
            builder.setNeutralButton("Remove Key") { _, _ ->
                SecureKeyStore.clearYouTubeApiKey(activity)
                Toast.makeText(activity, "YouTube API key removed", Toast.LENGTH_SHORT).show()
                onUpdated?.invoke()
            }
        }

        builder.show()
    }
}
