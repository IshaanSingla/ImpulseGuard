package io.github.ishaansingla.impulseguard.service

import android.content.Context
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ishaansingla.impulseguard.model.ColorRole
import io.github.ishaansingla.impulseguard.model.OverlayDecision
import io.github.ishaansingla.impulseguard.permissions.PermissionsHelper
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Drives the real WindowManager overlay — the same window the monitoring service draws. */
@RunWith(AndroidJUnit4::class)
class OverlayControllerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun decision(appId: String) = OverlayDecision(
        appId = appId, appName = "Zomato", initial = "Z", colorRole = ColorRole.ACCENT, sessionId = 1,
        opensToday = 3, opensThisMonth = 14, spentThisMonth = 6200, lastImpulse = null, pattern = "mostly after 10pm",
        limitWarning = null,
    )

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    @Before fun grantOverlayPermission() {
        instrumentation.uiAutomation
            .executeShellCommand("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
            .close()
        // appops applies asynchronously
        repeat(50) { if (PermissionsHelper.hasOverlayPermission(context)) return; Thread.sleep(100) }
    }

    @After fun cleanUp() = onMain { OverlayController.dismiss() }

    @Test fun showThenDismiss() {
        assertTrue(PermissionsHelper.hasOverlayPermission(context))
        onMain {
            OverlayController.show(context, decision("z"), streakCurrentRun = 4)
            assertEquals("z", OverlayController.showingFor)
            OverlayController.dismiss()
            assertNull(OverlayController.showingFor)
        }
    }

    @Test fun showingAgainReplacesRatherThanStacks() {
        onMain {
            OverlayController.show(context, decision("z"), 0)
            OverlayController.show(context, decision("s"), 0)
            assertEquals("s", OverlayController.showingFor)
            OverlayController.dismiss()
            assertNull(OverlayController.showingFor)
        }
    }

    @Test fun dismissWithNothingShowingIsSafe() {
        onMain {
            OverlayController.dismiss()
            OverlayController.dismiss()
            assertNull(OverlayController.showingFor)
        }
    }

    @Test fun rapidShowDismissCyclesLeakNothing() {
        onMain {
            repeat(30) { i ->
                OverlayController.show(context, decision("app$i"), i % 10)
                if (i % 3 == 0) OverlayController.dismiss()
            }
            OverlayController.dismiss()
            assertNull(OverlayController.showingFor)
        }
    }

    @Test fun offMainThreadIsRejectedLoudly() {
        assertThrows(IllegalStateException::class.java) { OverlayController.dismiss() }
    }

    @Test fun backKeyDismisses() {
        val backs = AtomicInteger()
        onMain {
            val layout = BackDismissFrameLayout(context) { backs.incrementAndGet() }
            assertTrue(layout.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
            assertEquals("acts on release, not press", 0, backs.get())
            assertTrue(layout.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
            assertEquals(1, backs.get())
            // other keys pass through untouched
            layout.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP))
            assertEquals(1, backs.get())
        }
    }
}
