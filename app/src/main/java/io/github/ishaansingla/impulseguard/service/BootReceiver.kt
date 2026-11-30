package io.github.ishaansingla.impulseguard.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.ishaansingla.impulseguard.permissions.PermissionsHelper

/** Restarts monitoring after a reboot or an app update (which kills the running service),
 * provided the user already granted usage access — it never requests anything itself. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in HANDLED) return
        if (!PermissionsHelper.hasUsageAccess(context)) return
        AppMonitorService.start(context.applicationContext)
    }

    private companion object {
        val HANDLED = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)
    }
}
