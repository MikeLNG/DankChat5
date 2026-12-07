package com.flxrs.dankchat.main.dual

import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Experimental (DankChat Dual): Dual Stream settings, kept in their own small preferences file.
 *
 * Custom proxies work like Xtra's "Use custom proxies": each is a playlist URL with `$channel`
 * where the channel name goes. They're tried in order; when one fails (an HTTP error or a time
 * out), the next is tried, and when all have failed the stream is played straight from Twitch.
 */
object DualSettings {

    private const val FILE = "dual_stream"
    private const val KEY_USE_PROXIES = "use_custom_proxies"
    private const val KEY_PROXIES = "custom_proxies"
    private const val KEY_TEXTURE = "alternative_video_drawing"
    private const val KEY_QUALITY = "default_quality"

    /** Xtra's default custom proxies (a leading # = switched off). */
    val DEFAULT_PROXIES = listOf(
        "eu.luminous.dev/live/\$channel",
        "eu2.luminous.dev/live/\$channel",
        "eu3.luminous.dev/live/\$channel",
        "as.luminous.dev/live/\$channel",
        "lb-eu.cdn-perfprod.com/live/\$channel",
        "lb-eu2.cdn-perfprod.com/live/\$channel",
        "lb-eu3.cdn-perfprod.com/live/\$channel",
        "lb-eu4.cdn-perfprod.com/live/\$channel",
        "lb-eu5.cdn-perfprod.com/live/\$channel",
        "#lb-na.cdn-perfprod.com/live/\$channel",
        "#lb-sa.cdn-perfprod.com/live/\$channel",
        "#lb-as.cdn-perfprod.com/live/\$channel",
    )

    val QUALITIES = listOf("Source", "1080p", "720p", "480p", "360p", "160p")
    const val DEFAULT_QUALITY = "720p"

    fun targetHeight(quality: String): Int = when (quality) {
        "1080p" -> 1080
        "720p" -> 720
        "480p" -> 480
        "360p" -> 360
        "160p" -> 160
        else -> Int.MAX_VALUE
    }

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun useProxies(context: Context) = prefs(context).getBoolean(KEY_USE_PROXIES, true)

    /** Every proxy line, including switched-off ones (leading #). */
    fun proxyLines(context: Context): List<String> =
        prefs(context).getString(KEY_PROXIES, null)?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() } ?: DEFAULT_PROXIES

    /** The proxies to try, in order (switched on, not blank). */
    fun activeProxies(context: Context): List<String> =
        if (!useProxies(context)) emptyList() else proxyLines(context).filterNot { it.startsWith("#") }

    fun alternativeDrawing(context: Context) = prefs(context).getBoolean(KEY_TEXTURE, false)
    fun setAlternativeDrawing(context: Context, on: Boolean) = prefs(context).edit { putBoolean(KEY_TEXTURE, on) }

    fun quality(context: Context) = prefs(context).getString(KEY_QUALITY, DEFAULT_QUALITY)?.takeIf { it in QUALITIES } ?: DEFAULT_QUALITY
    fun setQuality(context: Context, quality: String) = prefs(context).edit { putString(KEY_QUALITY, quality) }

    /** The proxy editor: on / off, and the list (one per line, # = off), with a reset. */
    fun showProxyEditor(context: Context) {
        val dp = context.resources.displayMetrics.density
        val pad = (20 * dp).toInt()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * dp).toInt(), pad, 0)
        }
        val use = CheckBox(context).apply {
            text = "Use custom proxies"
            isChecked = useProxies(context)
        }
        column.addView(use)
        column.addView(TextView(context).apply {
            text = "One per line, tried in order. \$channel = the channel name. Start a line with # to switch it off. If all fail, the stream plays straight from Twitch."
            textSize = 12f
            alpha = 0.7f
        })
        val edit = EditText(context).apply {
            setText(proxyLines(context).joinToString("\n"))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = false
            minLines = 6
            gravity = Gravity.TOP or Gravity.START
            textSize = 13f
        }
        column.addView(edit, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        MaterialAlertDialogBuilder(context)
            .setTitle("Custom proxies")
            .setView(column)
            .setPositiveButton("Save") { _, _ ->
                prefs(context).edit {
                    putBoolean(KEY_USE_PROXIES, use.isChecked)
                    putString(KEY_PROXIES, edit.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n"))
                }
            }
            .setNeutralButton("Reset to Xtra's list") { _, _ ->
                prefs(context).edit {
                    putBoolean(KEY_USE_PROXIES, use.isChecked)
                    remove(KEY_PROXIES)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
