package io.github.ishaansingla.impulseguard.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.MainThread
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.ishaansingla.impulseguard.model.OverlayDecision
import io.github.ishaansingla.impulseguard.ui.screens.InterceptionOverlayContent
import io.github.ishaansingla.impulseguard.ui.theme.ImpulseGuardTheme

/**
 * Draws the interception pause screen as a [WindowManager] overlay on top of the
 * app the user just opened — requires SYSTEM_ALERT_WINDOW. Never a hard block:
 * both buttons and the system back gesture dismiss it, and it's taken down
 * automatically if the user leaves the app it's about. Main-thread only.
 */
object OverlayController {
    private var root: FrameLayout? = null
    private var owner: OverlayLifecycleOwner? = null
    private var windowManager: WindowManager? = null

    /** Package the visible pause screen is about, or null if none is showing. */
    var showingFor: String? = null
        private set

    @MainThread
    fun show(context: Context, decision: OverlayDecision, streakCurrentRun: Int) {
        checkMainThread()
        dismiss() // never stack two

        val wm = context.getSystemService(WindowManager::class.java)
        val overlayOwner = OverlayLifecycleOwner().apply {
            performRestore()
            handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }
        val compose = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                ImpulseGuardTheme {
                    InterceptionOverlayContent(
                        decision = decision,
                        streakCurrentRun = streakCurrentRun,
                        onContinuePlanned = ::dismiss,
                        onContinueBrowsing = ::dismiss,
                        pauseSeconds = decision.pauseSeconds,
                        onLeave = { leave(context) },
                    )
                }
            }
        }
        // Back means "get me out", never "let me through" — otherwise it skips the pause.
        val container = BackDismissFrameLayout(context, onBack = { leave(context) }).apply {
            // Compose looks these up from the view tree; there's no Activity to inherit them from.
            setViewTreeLifecycleOwner(overlayOwner)
            setViewTreeViewModelStoreOwner(overlayOwner)
            setViewTreeSavedStateRegistryOwner(overlayOwner)
            addView(compose)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        try {
            wm.addView(container, params)
        } catch (_: RuntimeException) {
            // Permission revoked between check and add (BadTokenException / SecurityException).
            overlayOwner.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            return
        }
        overlayOwner.handleLifecycleEvent(Lifecycle.Event.ON_START)
        overlayOwner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        root = container
        owner = overlayOwner
        windowManager = wm
        showingFor = decision.appId
    }

    @MainThread
    fun dismiss() {
        checkMainThread()
        val view = root ?: return
        owner?.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY) // ON_DESTROY also drives PAUSE/STOP
        runCatching { windowManager?.removeViewImmediate(view) }
        root = null
        owner = null
        windowManager = null
        showingFor = null
    }

    /** Dismisses the pause and sends the user to the home screen — the "win" path. */
    @MainThread
    fun leave(context: Context) {
        dismiss()
        val home = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(home) }
    }

    private fun checkMainThread() =
        check(Looper.myLooper() == Looper.getMainLooper()) { "OverlayController must be used on the main thread" }
}

/** Overlay windows have no OnBackPressedDispatcher — handle the key directly so back always escapes. */
@SuppressLint("ViewConstructor")
internal class BackDismissFrameLayout(context: Context, private val onBack: () -> Unit) : FrameLayout(context) {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) onBack()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
