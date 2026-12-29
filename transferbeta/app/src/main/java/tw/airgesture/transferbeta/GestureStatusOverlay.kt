package tw.airgesture.transferbeta

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import tw.airgesture.transferbeta.core.HandHint
import tw.airgesture.transferbeta.core.FloatingControlRouter
import tw.airgesture.transferbeta.core.GestureActionCue
import tw.airgesture.transferbeta.core.GestureActionCuePolicy

/** Animated air-grab over any app: a hand absorbs or releases a document.
 * No continuously looping animation; waiting uses a 1-second countdown only. */
class GestureStatusOverlay(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var handBadge: TextView? = null
    private var handBadgeHide: Runnable? = null
    private var previousHandHint = HandHint.NONE
    // Allocated only on an accepted command; no permanent redraw or timer.
    private var actionBadge: TextView? = null
    private var actionBadgeHide: Runnable? = null

    /** An acknowledgement of an accepted Android command, NOT task completion.
     * Does not block or delay the actual swipe, tap, or media-key event. */
    fun showControlAction(command: FloatingControlRouter.Command) {
        GestureActionCuePolicy.forControl(command)?.let(::showActionCue)
    }

    fun showPointerClick() = showActionCue(GestureActionCuePolicy.forPointerDwell())

    private fun showActionCue(cue: GestureActionCue) {
        if (!Settings.canDrawOverlays(context)) return
        main.post {
            dismissAction()
            try {
                val density = context.resources.displayMetrics.density
                fun dp(n: Int) = (n * density + .5f).toInt()
                val view = TextView(context).apply {
                    gravity = Gravity.CENTER
                    textSize = 17f
                    setTextColor(Color.WHITE)
                    text = cue.glyph + "  " + cue.label
                    setPadding(dp(20), dp(10), dp(20), dp(10))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(22).toFloat()
                        setColor(0xf11b3044.toInt())
                        setStroke(dp(1), 0xff60d5ed.toInt())
                    }
                    alpha = 0f
                    scaleX = .88f
                    scaleY = .88f
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = dp(128)
                }
                wm.addView(view, params)
                actionBadge = view
                view.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(110L).start()
                val hide = Runnable {
                    if (actionBadge === view) {
                        view.animate().alpha(0f).setDuration(140L)
                            .withEndAction {
                                if (actionBadge === view) dismissAction()
                            }.start()
                    }
                }
                actionBadgeHide = hide
                main.postDelayed(hide, 310L)
            } catch (_: Exception) {
                dismissAction()
            }
        }
    }

    fun dismissAction() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { dismissAction() }
            return
        }
        actionBadgeHide?.let { main.removeCallbacks(it) }
        actionBadgeHide = null
        val existing = actionBadge
        actionBadge = null
        existing?.animate()?.cancel()
        if (existing != null) try { wm.removeView(existing) } catch (_: Exception) {}
    }

    /**
     * Camera feedback is not a transfer success. The badge sits below the main
     * status banner and expires unless actual camera observations keep it alive.
     */
    fun showHandFeedback(hint: HandHint) {
        if (!Settings.canDrawOverlays(context)) return
        main.post {
            handBadgeHide?.let { main.removeCallbacks(it) }
            handBadgeHide = null
            if (hint == HandHint.NONE) {
                dismissHand()
                return@post
            }
            val label = when (hint) {
                HandHint.HAND_SEEN -> "◉ 已偵測到手"
                HandHint.OPEN_PALM -> "✋ 掌心朝前，可起滑"
                HandHint.OPEN_PALM_NOT_READY -> "✋ 張掌已辨識，未確認掌心"
                HandHint.CLOSED_FIST -> "✊ 握拳已辨識"
                HandHint.NONE -> return@post
            }
            val current = handBadge ?: try {
                val density = context.resources.displayMetrics.density
                fun dp(n: Int) = (n * density).toInt()
                val view = TextView(context).apply {
                    gravity = Gravity.CENTER
                    textSize = 14f
                    setTextColor(Color.WHITE)
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(19).toFloat()
                        setColor(0xee122539.toInt())
                        setStroke(dp(1), 0xff3d91c9.toInt())
                    }
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.RIGHT
                    x = dp(8) // Align all 3 recognition badges to the far right.
                    y = dp(186)
                }
                wm.addView(view, params)
                handBadge = view
                view.alpha = 0f
                view.animate().alpha(1f).setDuration(180).start()
                view
            } catch (_: Exception) { return@post }
            current.text = label
            // Do not replay a flash on every camera frame.
            previousHandHint = hint
            val hide = Runnable { dismissHand() }
            handBadgeHide = hide
            main.postDelayed(hide, 1900L)
        }
    }

    fun dismissHand() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { dismissHand() }
            return
        }
        handBadgeHide?.let { main.removeCallbacks(it) }
        handBadgeHide = null
        val existing = handBadge
        handBadge = null
        previousHandHint = HandHint.NONE
        if (existing != null) try { wm.removeView(existing) } catch (_: Exception) {}
    }

}
