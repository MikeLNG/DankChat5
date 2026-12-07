package com.flxrs.dankchat.main.dual

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import android.widget.CheckBox
import com.flxrs.dankchat.R
import com.flxrs.dankchat.chat.ChatFragment
import com.flxrs.dankchat.data.UserName
import com.flxrs.dankchat.data.toUserName
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Experimental (DankChat Dual): two streams at once, each with its own chat underneath.
 *
 * A full-screen layer over the main screen (forced landscape, system bars hidden): left half is
 * Stream 1 (a native player, [DualPlayer], on top, 16:9) with its normal DankChat chat underneath, right
 * half is Stream 2 the same way. The chats are ordinary [ChatFragment]s hosted by MainFragment,
 * so user highlights, highlight groups and the other highlight types apply. No message box.
 * Back closes it. Everything under the layer is hidden so only the two chats are drawn.
 */
class DualStream(private val host: Fragment, private val root: () -> ViewGroup?, private val hidden: () -> List<View>) {

    var channels: Pair<UserName, UserName>? = null
        private set
    private var overlay: View? = null
    private val players = mutableListOf<DualPlayer>()
    private var hiddenViews: List<View> = emptyList()

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = close()
    }

    val isOpen get() = channels != null

    /** Call at the end of the host's onViewCreated: re-opens after a rotation, registers Back. */
    fun onViewCreated(savedInstanceState: Bundle?) {
        host.requireActivity().onBackPressedDispatcher.addCallback(host.viewLifecycleOwner, backCallback)
        // In the background the players stop; back in front they reconnect at live.
        host.viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = players.forEach { it.stop() }
            override fun onStart(owner: LifecycleOwner) = players.forEach { it.start() }
        })
        val first = savedInstanceState?.getString(STATE_FIRST)?.toUserName()
        val second = savedInstanceState?.getString(STATE_SECOND)?.toUserName()
        if (first != null && second != null) open(first, second)
    }

    fun onSaveInstanceState(outState: Bundle) {
        channels?.let {
            outState.putString(STATE_FIRST, it.first.value)
            outState.putString(STATE_SECOND, it.second.value)
        }
    }

    /** The host's view goes away (rotation, navigation): drop the players, keep [channels]. */
    fun onDestroyView() {
        players.forEach { it.release() }
        players.clear()
        overlay = null
        hiddenViews = emptyList()
    }

    /** Asks which two of the open channels to watch (in the order they're ticked). */
    fun pick(channelList: List<UserName>, onPicked: (UserName, UserName) -> Unit) {
        val context = host.requireContext()
        if (channelList.size < 2) {
            Toast.makeText(context, "Open at least two channels first", Toast.LENGTH_SHORT).show()
            return
        }
        val order = mutableListOf<Int>()
        val drawing = CheckBox(context).apply {
            text = "Alternative video drawing (for testing)"
            isChecked = DualSettings.alternativeDrawing(context)
            setOnCheckedChangeListener { _, checked -> DualSettings.setAlternativeDrawing(context, checked) }
            val pad = (20 * context.resources.displayMetrics.density).toInt()
            setPadding(pad / 2, 0, 0, 0)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle("Dual Stream: pick two channels")
            .setView(FrameLayout(context).apply {
                val pad = (20 * context.resources.displayMetrics.density).toInt()
                setPadding(pad, 0, pad, 0)
                addView(drawing)
            })
            .setNeutralButton("Proxies…") { _, _ -> DualSettings.showProxyEditor(context) }
            .setMultiChoiceItems(channelList.map { it.value }.toTypedArray(), BooleanArray(channelList.size)) { _, which, checked ->
                if (checked) order += which else order -= which
            }
            .setPositiveButton("Watch") { _, _ ->
                if (order.size != 2) {
                    Toast.makeText(context, "Pick exactly two channels (first ticked = Stream 1)", Toast.LENGTH_SHORT).show()
                } else {
                    onPicked(channelList[order[0]], channelList[order[1]])
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun open(first: UserName, second: UserName) {
        val parent = root() ?: return
        val activity = host.requireActivity()
        channels = first to second
        backCallback.isEnabled = true
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        // Nothing underneath is drawn (alpha 0 is skipped), so only the two chats update.
        hiddenViews = hidden()
        hiddenViews.forEach { it.alpha = 0f }

        overlay?.let { parent.removeView(it) }
        val context = parent.context
        val dp = context.resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            id = R.id.dual_overlay
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.BLACK)
            isClickable = true // touches don't reach the main screen underneath
            elevation = 64 * dp
        }
        row.addView(column(context, first, R.id.dual_chat_1), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        row.addView(View(context).apply { setBackgroundColor(0xFF303030.toInt()) }, LinearLayout.LayoutParams((2 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT))
        row.addView(column(context, second, R.id.dual_chat_2), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        parent.addView(row, ConstraintLayout.LayoutParams(0, 0).apply {
            topToTop = ConstraintLayout.LayoutParams.PARENT_ID
            bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
        })
        overlay = row

        // The chats: ordinary DankChat chats, children of the main screen. After a rotation the
        // restored ones come back into the same containers by themselves.
        val manager = host.childFragmentManager
        if (!manager.isStateSaved) {
            val transaction = manager.beginTransaction()
            listOf(R.id.dual_chat_1 to first, R.id.dual_chat_2 to second).forEach { (id, channel) ->
                if (manager.findFragmentById(id) == null) transaction.replace(id, ChatFragment.newInstance(channel))
            }
            transaction.commit()
        }
    }

    /** One side: the player on top (16:9, full width) and the chat underneath. */
    private fun column(context: Context, channel: UserName, chatId: Int): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val player = DualPlayer(context, channel.value, host.viewLifecycleOwner.lifecycleScope, DualSettings.alternativeDrawing(context))
        players += player
        val frame = Ratio16x9(context).apply { setBackgroundColor(Color.BLACK) }
        frame.addView(player.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        column.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(FrameLayout(context).apply {
            id = chatId
            setBackgroundColor(MaterialColors.getColor(context, android.R.attr.colorBackground, Color.BLACK))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return column
    }

    fun close() {
        val activity = host.activity ?: return
        channels = null
        backCallback.isEnabled = false
        val manager = host.childFragmentManager
        if (!manager.isStateSaved) {
            val transaction = manager.beginTransaction()
            listOf(R.id.dual_chat_1, R.id.dual_chat_2).forEach { id -> manager.findFragmentById(id)?.let { transaction.remove(it) } }
            transaction.commitNow()
        }
        players.forEach { it.release() }
        players.clear()
        overlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        overlay = null
        hiddenViews.forEach { it.alpha = 1f }
        hiddenViews = emptyList()
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).show(WindowInsetsCompat.Type.systemBars())
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    /** Full width, height = width * 9 / 16. */
    private class Ratio16x9(context: Context) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val height = width * 9 / 16
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        }
    }

    companion object {
        private const val STATE_FIRST = "dual_stream_first"
        private const val STATE_SECOND = "dual_stream_second"
    }
}
