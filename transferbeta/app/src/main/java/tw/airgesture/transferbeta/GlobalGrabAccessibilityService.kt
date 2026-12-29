package tw.airgesture.transferbeta

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Point
import android.media.AudioManager
import android.app.KeyguardManager
import android.os.PowerManager
import android.view.KeyEvent
import android.view.WindowManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import tw.airgesture.transferbeta.core.*
import java.lang.ref.WeakReference
import java.util.ArrayDeque

/**
 * Accessibility performs user-directed swipes and taps; no capture or sharing.
 */
class GlobalGrabAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile private var current: WeakReference<GlobalGrabAccessibilityService>? = null
        @Volatile private var target = GestureDispatchGate.Target(null, 0)
        val foregroundPackage: String? get() = target.packageName
        fun foregroundSnapshot() = target
        @Volatile var isConnected = false
            private set
        @Volatile var gameForeground = false
            private set
        @Volatile var lastControlStatus = "尚未連線無障礙服務"
            private set
        private const val YOUTUBE = "com.google.android.youtube"

        // Avoid expensive Accessibility window-root Binder calls on every ML
        // inference. A real-root check still occurs before the media key fires.
        fun isYouTubeForeground(): Boolean = foregroundPackage == YOUTUBE
        fun sendControl(command: FloatingControlRouter.Command, expected: GestureDispatchGate.Target, recognizedAt: Long) {
            val service = current?.get()
            if (service == null) {
                lastControlStatus = "指令未執行：無障礙服務尚未連線"
                return
            }
            service.main.post {
                val connected = current?.get() === service && isConnected
                // The own-app feedback badge and accessibility overlays are not
                // foreground application transitions. Resolve the active APP
                // window; refresh the cache if a real app changed.
                val actual = if (connected) service.activeTargetPackage() else null
                if (connected && actual != null) service.processForegroundWindow(actual)
                val now = SystemClock.uptimeMillis()
                val needsFist = command == FloatingControlRouter.Command.TAP ||
                    command == FloatingControlRouter.Command.REPEAT_TAP ||
                    command == FloatingControlRouter.Command.MEDIA_PLAY_PAUSE
                when (GestureDispatchGate.decide(connected, expected, target, actual,
                        recognizedAt, now, needsFist, GlobalGestureService.fistStillFresh(now))) {
                    GestureDispatchGate.Result.ALLOW -> service.executeControl(command, actual)
                    GestureDispatchGate.Result.SERVICE_DISCONNECTED -> lastControlStatus = "指令未執行：無障礙服務已中斷"
                    GestureDispatchGate.Result.TARGET_UNKNOWN -> lastControlStatus = "指令未執行：未確認前景 App"
                    GestureDispatchGate.Result.TARGET_CHANGED -> lastControlStatus = "前景 App 已變更，請重新做手勢"
                    GestureDispatchGate.Result.EXPIRED -> lastControlStatus = "指令逾時，請重新做手勢"
                    GestureDispatchGate.Result.FIST_LOST -> lastControlStatus = "握拳已鬆開或追蹤中斷"
                }
            }
        }
        fun setPalm(snapshot:PalmPositionTracker.Snapshot?) {
            current?.get()?.let { service -> service.main.post {
                if(current?.get() !== service) return@post
                if(snapshot==null) service.palmOverlay?.hide()
                else {
                    if(service.palmOverlay==null) service.palmOverlay=FloatingPalmOverlay(service)
                    service.palmOverlay?.update(snapshot)
                }
            } }
        }
        fun setCursor(cursor: PointerDwellEngine.Result?) {
            current?.get()?.let { service ->
                service.main.post {
                    if (current?.get() !== service) return@post
                    if (cursor == null) {
                        service.pointerOverlay?.hide()
                    } else {
                        if (service.pointerOverlay == null)
                            service.pointerOverlay = FloatingPointerOverlay(service)
                        val position = service.pointerOverlay?.update(cursor.x, cursor.y,
                            cursor.progress, cursor.click)
                        if (cursor.click && position != null)
                            service.performControlTap(position.first, position.second)
                    }
                }
            }
        }
    }
    private var pointerOverlay: FloatingPointerOverlay? = null
    private var palmOverlay: FloatingPalmOverlay? = null
    private val main = Handler(Looper.getMainLooper())
    private var pendingGameExit: Runnable? = null
    private var tapInFlight = false
    private var inFlightSince = 0L
    private fun busy(): Boolean {
        if (!tapInFlight) return false
        if (SystemClock.uptimeMillis() - inFlightSince > 2000L) {
            tapInFlight = false
            heldTarget = null
            GlobalGestureService.cancelHeldGesture()
            lastControlStatus = "上一指令未收到系統回覆，請重新做手勢"
        } else lastControlStatus = "上一指令執行中"
        return true
    }
    private var heldTarget: String? = null
    override fun onServiceConnected() {
        super.onServiceConnected()
        current = WeakReference(this)
        isConnected = true
        lastControlStatus = "無障礙服務已連線，等待手勢操作"
        activeTargetPackage()?.let { processForegroundWindow(it) }
    }

    /** Only query Android's game category when a foreground window changes. */
    @Suppress("DEPRECATION")
    private fun isGameApplication(pkg: String): Boolean {
        if (GameForegroundPolicy.isGame(pkg)) return true
        return try {
            val info = if (Build.VERSION.SDK_INT >= 33)
                packageManager.getApplicationInfo(pkg,
                    PackageManager.ApplicationInfoFlags.of(0L))
            else packageManager.getApplicationInfo(pkg, 0)
            GameForegroundPolicy.isGame(pkg, info.category,
                info.flags and ApplicationInfo.FLAG_IS_GAME != 0)
        } catch (_: Exception) { false }
    }

    private fun processForegroundWindow(pkg: String) {
        if (pkg.isBlank() || GameForegroundPolicy.isTransientWindow(pkg)) return
        if (foregroundPackage != pkg) {
            heldTarget = null
            GlobalGestureService.cancelHeldGesture()
        }
        if (target.packageName != pkg) target = GestureDispatchGate.Target(pkg, target.revision + 1)
        if (isGameApplication(pkg)) {
            pendingGameExit?.let(main::removeCallbacks)
            pendingGameExit = null
            if (!gameForeground) {
                gameForeground = true
                GlobalGestureService.onGameForegroundChanged(true)
            }
        } else if (gameForeground && pendingGameExit == null) {
            // An app switch can briefly expose launchers, status panels and
            // accessibility overlays. Recheck actual active window before
            // reopening the front camera, avoiding focus-related flapping.
            val exit = Runnable {
                pendingGameExit = null
                val currentPkg = activeTargetPackage() ?: foregroundPackage
                if (!currentPkg.isNullOrBlank() && !isGameApplication(currentPkg)) {
                    gameForeground = false
                    GlobalGestureService.onGameForegroundChanged(false)
                }
            }
            pendingGameExit = exit
            main.postDelayed(exit, 1100L)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Observe only window transitions; never poll other apps' content.
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            // Do NOT use event.packageName: our overlays generate those
            // events too (often immediately after the first successful swipe).
            activeTargetPackage()?.let { processForegroundWindow(it) }
        }
    }
    override fun onInterrupt() {
        heldTarget = null
        GlobalGestureService.cancelHeldGesture()
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Point = Point().also {
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealSize(it)
    }

    private fun activeTargetPackage(): String? {
        return try {
            val all = windows
            // A focused system window (notification shade/lock UI) is not
            // an app underneath it. Never dispatch through such a surface.
            if (all.any { it.isFocused && it.type == AccessibilityWindowInfo.TYPE_SYSTEM &&
                    GameForegroundPolicy.isTransientWindow(it.root?.packageName?.toString()) }) return null
            val app = all.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
                ?: all.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
            val candidate = app?.root?.packageName?.toString()
            if (!candidate.isNullOrBlank()) return candidate.takeUnless(GameForegroundPolicy::isTransientWindow)
            // Some devices omit interactive windows briefly. Only trust a
            // real application root if its window type can still be verified.
            val root = rootInActiveWindow ?: return null
            val window = all.firstOrNull { it.id == root.windowId } ?: root.window
            if (window?.type != AccessibilityWindowInfo.TYPE_APPLICATION) return null
            root.packageName?.toString()?.takeUnless(GameForegroundPolicy::isTransientWindow)
        } catch (_: Exception) { null }
    }

    private fun controlAllowed(active: String? = activeTargetPackage()): Boolean {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        val locked = !power.isInteractive || keyguard.isKeyguardLocked
        val ownSettings = active == packageName && !GestureTestActivity.isVisible
        val inGame = FloatingSettings.pauseInGames(this) &&
            (gameForeground || (active != null && isGameApplication(active)))
        val ok = !locked && !ownSettings && GlobalGestureService.isActive && FloatingSettings.gestureCamera(this) &&
            !inGame && !active.isNullOrBlank()
        if (!ok) lastControlStatus = when {
            locked -> "螢幕未解鎖，已停止操作"
            ownSettings -> "設定首頁禁止誤觸；請進入手勢操作測試區"
            inGame -> "遊戲期間已自動暫停懸浮操作"
            else -> "未能確認目前顯示的 App"
        }
        return ok
    }

    private fun performControlTap(x: Float, y: Float) {
        if (!controlAllowed() || busy()) return
        tapInFlight = true
        inFlightSince = SystemClock.uptimeMillis()
        val stroke = GestureDescription.StrokeDescription(
            Path().apply { moveTo(x, y) }, 0L, 80L
        )
        val sent = dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(),
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    tapInFlight = false
                    GlobalGestureService.noteConfirmedTap()
                    lastControlStatus = "食指停留點擊完成"
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    tapInFlight = false
                    lastControlStatus = "食指停留點擊被系統中斷"
                }
            }, null)
        if (!sent) tapInFlight = false
        lastControlStatus = if (sent) "食指停留點擊已送出"
            else "食指停留點擊被系統拒絕"
        if (sent) GlobalGestureService.showAcceptedPointerTap()
    }

    /**
     * Inspect the current YouTube window only when the user completes a
     * deliberate 2-second fist. The camera stream never walks UI nodes.
     * A generic "Shorts" navigation tab is intentionally NOT a match.
     */
    private fun isShortsPlayerOpen(): Boolean {
        val root = rootInActiveWindow
        if (root?.packageName?.toString() == YOUTUBE && hasShortsPlayerMarker(root))
            return true
        // A non-touchable overlay can sometimes become the active window;
        // inspect the YouTube application root from interactive windows then.
        return try {
            windows.any { info ->
                val node = info.root
                node?.packageName?.toString() == YOUTUBE &&
                    hasShortsPlayerMarker(node)
            }
        } catch (_: Exception) { false }
    }

    private fun hasShortsPlayerMarker(root: AccessibilityNodeInfo): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var checked = 0
        while (queue.isNotEmpty() && checked++ < 220) {
            val node = queue.removeFirst()
            if (YouTubeShortsPolicy.isPlayerResource(node.viewIdResourceName) ||
                YouTubeShortsPolicy.isPlayerClass(node.className?.toString())) return true
            // No continuous text polling or content interpretation. Only
            // non-sensitive UI metadata for the confirmed foreground player.
            for (i in 0 until node.childCount.coerceAtMost(40)) {
                node.getChild(i)?.let(queue::addLast)
            }
        }
        return false
    }

    /** Shorts handles a single screen tap, not the Android media key. */
    private fun dispatchShortsScreenTap() {
        val size = screenSize()
        if (size.x <= 0 || size.y <= 0) return
        val x = YouTubeShortsPolicy.tapX(size.x)
        val y = YouTubeShortsPolicy.tapY(size.y)
        if (busy()) return
        tapInFlight = true
        inFlightSince = SystemClock.uptimeMillis()
        val stroke = GestureDescription.StrokeDescription(
            Path().apply { moveTo(x, y) }, 0L, 75L
        )
        val sent = dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    tapInFlight = false
                    lastControlStatus = "已點按 Shorts 播放畫面（無法確認影片狀態）"
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    tapInFlight = false
                    GlobalGestureService.cancelHeldGesture()
                    lastControlStatus = "Shorts 畫面點按被系統中斷"
                }
            }, null
        )
        if (!sent) { tapInFlight = false; GlobalGestureService.cancelHeldGesture() }
        lastControlStatus = if (sent) "已送出 Shorts 單次畫面點按"
            else "系統拒絕 Shorts 畫面點按"
        if (sent) GlobalGestureService.showAcceptedControlAction(
            FloatingControlRouter.Command.MEDIA_PLAY_PAUSE)
    }

    private fun executeControl(command: FloatingControlRouter.Command, actualForeground: String?) {
        if (!controlAllowed(actualForeground)) return
        // Live window check at the actual dispatch point: the camera's cached
        // foreground app can be outdated by status/share overlays.
        val resolved = ControlTargetPolicy.commandForForeground(command, actualForeground)
        if (resolved == FloatingControlRouter.Command.REPEAT_TAP &&
            (actualForeground == YOUTUBE || (heldTarget != actualForeground &&
                FloatingSettings.singleEnabled(this)))) return
        if (busy()) return
        if (resolved == FloatingControlRouter.Command.TAP) heldTarget = actualForeground
        else if (resolved != FloatingControlRouter.Command.REPEAT_TAP) heldTarget = null
        if (resolved == FloatingControlRouter.Command.MEDIA_PLAY_PAUSE) {
            if (actualForeground != YOUTUBE) {
                lastControlStatus = "YouTube 未在前景，未發送播放鍵"
                return
            }
            val shortsMode = FloatingSettings.youtubeShortsMode(this)
            val isShorts = shortsMode == YouTubeShortsPolicy.AUTO &&
                isShortsPlayerOpen()
            if (YouTubeShortsPolicy.useScreenTap(shortsMode, isShorts)) {
                dispatchShortsScreenTap()
                return
            }
            val audio = getSystemService(AUDIO_SERVICE) as AudioManager
            val now = SystemClock.uptimeMillis()
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            lastControlStatus = "已發送 YouTube 播放／暫停鍵"
            GlobalGestureService.showAcceptedControlAction(resolved)
            return
        }
        val size = screenSize()
        if (size.x < 1 || size.y < 1) return
        val x = size.x * .5f
        val y = size.y * .5f
        val path = Path()
        val duration = when (resolved) {
            FloatingControlRouter.Command.SWIPE_UP -> {
                path.moveTo(x, size.y * (.52f + FloatingSettings.swipeAmount(this) / 2f))
                path.lineTo(x, size.y * (.52f - FloatingSettings.swipeAmount(this) / 2f))
                320L
            }
            FloatingControlRouter.Command.SWIPE_DOWN -> {
                path.moveTo(x, size.y * (.52f - FloatingSettings.swipeAmount(this) / 2f))
                path.lineTo(x, size.y * (.52f + FloatingSettings.swipeAmount(this) / 2f))
                320L
            }
            FloatingControlRouter.Command.SWIPE_BACK -> {
                path.moveTo(size.x * .015f, y)
                path.lineTo(size.x * .60f, y)
                310L
            }
            FloatingControlRouter.Command.SWIPE_LEFT -> {
                // Swipe app content, not the Samsung/Android right-edge Back
                // gesture. Keep a 20% margin instead of starting at 98.5%.
                val horizontal = ControlSwipeGeometry.inAppLeftSwipe(size.x, FloatingSettings.swipeAmount(this) * .60f / .44f)
                path.moveTo(horizontal.startX, y)
                path.lineTo(horizontal.endX, y)
                310L
            }
            FloatingControlRouter.Command.TAP, FloatingControlRouter.Command.REPEAT_TAP -> {
                path.moveTo(x, y)
                80L
            }
            else -> return
        }
        tapInFlight = true
        inFlightSince = SystemClock.uptimeMillis()
        val sent = dispatchGesture(GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(path, 0L, duration)
        ).build(), object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                tapInFlight = false
                if (resolved == FloatingControlRouter.Command.TAP || resolved == FloatingControlRouter.Command.REPEAT_TAP)
                    GlobalGestureService.noteConfirmedTap()
                lastControlStatus = "手勢執行完成：" + resolved.name
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                tapInFlight = false
                heldTarget = null
                GlobalGestureService.cancelHeldGesture()
                lastControlStatus = "手勢被系統中斷：" + resolved.name
            }
        }, null)
        if (!sent) {
            tapInFlight = false
            heldTarget = null
            GlobalGestureService.cancelHeldGesture()
        }
        lastControlStatus = if (sent) "手勢已送出：" + resolved.name
            else "系統拒絕操作：" + resolved.name
        if (sent) GlobalGestureService.showAcceptedControlAction(resolved)
    }

    override fun onDestroy() {
        pendingGameExit?.let(main::removeCallbacks)
        pendingGameExit = null
        pointerOverlay?.hide()
        pointerOverlay = null
        palmOverlay?.hide()
        palmOverlay = null
        if (current?.get() === this) current = null
        isConnected = false
        lastControlStatus = "無障礙服務已中斷"
        target = GestureDispatchGate.Target(null, target.revision + 1)
        super.onDestroy()
    }
}
