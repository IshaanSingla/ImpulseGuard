package io.github.ishaansingla.impulseguard.permissions

import android.content.Context
import android.os.ParcelFileDescriptor
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Every permission check must reflect the real OS grant — flipped here through the shell. */
@RunWith(AndroidJUnit4::class)
class PermissionsHelperTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val pkg = context.packageName
    private val listener = "$pkg/$pkg.service.PaymentNotificationListener"

    /** Blocks until the command finishes: closing the pipe straight away can race it under load. */
    private fun shell(cmd: String) {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    private fun eventually(expected: Boolean, check: () -> Boolean) {
        repeat(50) { if (check() == expected) return; Thread.sleep(100) }
        if (expected) assertTrue("never became granted", check()) else assertFalse("never became revoked", check())
    }

    @After fun restore() {
        shell("appops set $pkg android:get_usage_stats allow")
        shell("appops set $pkg SYSTEM_ALERT_WINDOW allow")
        shell("cmd notification allow_listener $listener")
    }

    @Test fun usageAccessTracksTheRealGrant() {
        shell("appops set $pkg android:get_usage_stats allow")
        eventually(true) { PermissionsHelper.hasUsageAccess(context) }
        shell("appops set $pkg android:get_usage_stats ignore")
        eventually(false) { PermissionsHelper.hasUsageAccess(context) }
    }

    @Test fun overlayTracksTheRealGrant() {
        shell("appops set $pkg SYSTEM_ALERT_WINDOW allow")
        eventually(true) { PermissionsHelper.hasOverlayPermission(context) }
        shell("appops set $pkg SYSTEM_ALERT_WINDOW deny")
        eventually(false) { PermissionsHelper.hasOverlayPermission(context) }
    }

    @Test fun notificationListenerTracksTheRealGrant() {
        shell("cmd notification allow_listener $listener")
        eventually(true) { PermissionsHelper.hasNotificationListenerAccess(context) }
        shell("cmd notification disallow_listener $listener")
        eventually(false) { PermissionsHelper.hasNotificationListenerAccess(context) }
    }

    @Test fun everyPermissionScreenHasALaunchableCandidate() {
        val pm = context.packageManager
        fun resolvable(i: Intent) = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY) != null
        assertTrue(PermissionsHelper.usageAccessIntents(context).any(::resolvable))
        assertTrue(PermissionsHelper.overlayIntents(context).any(::resolvable))
        assertTrue(PermissionsHelper.notificationListenerIntents(context).any(::resolvable))
    }
}
