package io.github.ishaansingla.impulseguard.util

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.WorkerThread

data class InstalledApp(val name: String, val packageName: String)

/** Launchable apps other than ImpulseGuard itself, sorted by name. Does IPC — call off the main thread. */
@WorkerThread
fun getInstalledLaunchableApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    // ApplicationInfoFlags only exists on API 33+; minSdk is 26.
    val installed: List<ApplicationInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        pm.getInstalledApplications(0)
    }
    return installed
        .filter { it.packageName != context.packageName && pm.getLaunchIntentForPackage(it.packageName) != null }
        .map { InstalledApp(name = pm.getApplicationLabel(it).toString(), packageName = it.packageName) }
        .sortedBy { it.name.lowercase() }
}
