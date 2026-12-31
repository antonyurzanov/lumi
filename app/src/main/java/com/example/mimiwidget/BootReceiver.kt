package com.example.mimiwidget

import android.app.AppOpsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        MimiWidgetProvider.scheduleTicks(context)

        val preferences = context.getSharedPreferences(
            OverlayMascotService.SETTINGS_PREFS,
            Context.MODE_PRIVATE
        )
        if (!preferences.getBoolean(OverlayMascotService.KEY_AUTO_START, false)) return
        if (!Settings.canDrawOverlays(context) || !hasUsageAccess(context)) return

        val serviceIntent = Intent(context, OverlayMascotService::class.java)
            .putExtra(OverlayMascotService.EXTRA_STARTED_FROM_BOOT, true)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } catch (_: IllegalStateException) {
            // Android may block background foreground-service starts on some versions.
        } catch (_: SecurityException) {
            // The service stays stopped if the system or device policy denies startup.
        }
    }

    private fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        return appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        ) == AppOpsManager.MODE_ALLOWED
    }
}
