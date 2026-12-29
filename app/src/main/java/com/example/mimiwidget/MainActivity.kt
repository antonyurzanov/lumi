package com.example.mimiwidget

import android.app.Activity
import android.app.AppOpsManager
import android.app.AlertDialog
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.widget.Toast

class MainActivity : Activity() {
    private var runMockSpeedTest = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runMockSpeedTest = intent.getBooleanExtra(EXTRA_RUN_MOCK_SPEED_TEST, false)
        continueStartup()
    }

    private fun continueStartup() {
        if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission()
            return
        }
        if (!hasUsageAccess()) {
            requestUsageAccess()
            return
        }
        if (!hasLocationPermission()) {
            try {
                requestPermissions(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    LOCATION_PERMISSION_REQUEST
                )
            } catch (_: ActivityNotFoundException) {
                showLocationPermissionHelp()
            } catch (_: SecurityException) {
                showLocationPermissionHelp()
            }
            return
        }
        startMascotOverlay()
    }

    private fun requestOverlayPermission() {
        val permissionIntent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        try {
            startActivityForResult(permissionIntent, OVERLAY_PERMISSION_REQUEST)
        } catch (_: ActivityNotFoundException) {
            showOverlayPermissionHelp()
        } catch (_: SecurityException) {
            showOverlayPermissionHelp()
        }
    }

    private fun showOverlayPermissionHelp() {
        // Android assigns each user a UID range of 100,000.
        val androidUserId = Process.myUid() / 100_000
        val command =
            "adb shell appops set --user $androidUserId $packageName SYSTEM_ALERT_WINDOW allow"
        AlertDialog.Builder(this)
            .setTitle(R.string.overlay_permission_unavailable_title)
            .setMessage(getString(R.string.overlay_permission_unavailable_message, command))
            .setNeutralButton(R.string.overlay_permission_copy_command) { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Lumi ADB command", command))
                Toast.makeText(
                    this,
                    R.string.overlay_permission_command_copied,
                    Toast.LENGTH_LONG
                ).show()
            }
            .setPositiveButton(R.string.overlay_permission_check_again) { _, _ ->
                if (Settings.canDrawOverlays(this)) {
                    continueStartup()
                } else {
                    Toast.makeText(
                        this,
                        R.string.overlay_permission_still_missing,
                        Toast.LENGTH_LONG
                    ).show()
                    showOverlayPermissionHelp()
                }
            }
            .setNegativeButton(R.string.overlay_permission_close) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(AppOpsManager::class.java)
        return appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        ) == AppOpsManager.MODE_ALLOWED
    }

    private fun requestUsageAccess() {
        try {
            startActivityForResult(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                USAGE_ACCESS_REQUEST
            )
        } catch (_: ActivityNotFoundException) {
            showUsageAccessHelp()
        } catch (_: SecurityException) {
            showUsageAccessHelp()
        }
    }

    private fun showUsageAccessHelp() {
        // Android assigns each user a UID range of 100,000.
        val androidUserId = Process.myUid() / 100_000
        val command =
            "adb shell appops set --user $androidUserId $packageName GET_USAGE_STATS allow"
        AlertDialog.Builder(this)
            .setTitle(R.string.usage_access_unavailable_title)
            .setMessage(getString(R.string.usage_access_unavailable_message, command))
            .setNeutralButton(R.string.usage_access_copy_command) { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Lumi ADB command", command))
                Toast.makeText(
                    this,
                    R.string.usage_access_command_copied,
                    Toast.LENGTH_LONG
                ).show()
            }
            .setPositiveButton(R.string.usage_access_open_settings) { _, _ ->
                if (hasUsageAccess()) {
                    continueStartup()
                } else {
                    requestUsageAccess()
                }
            }
            .setNegativeButton(R.string.overlay_permission_close) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun showLocationPermissionHelp() {
        // Android assigns each user a UID range of 100,000.
        val androidUserId = Process.myUid() / 100_000
        val command = listOf(
            "adb shell pm grant --user $androidUserId $packageName android.permission.ACCESS_COARSE_LOCATION",
            "adb shell pm grant --user $androidUserId $packageName android.permission.ACCESS_FINE_LOCATION"
        ).joinToString("\n")

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.location_permission_unavailable_title)
            .setMessage(getString(R.string.location_permission_unavailable_message, command))
            .setNeutralButton(R.string.location_permission_copy_command, null)
            .setPositiveButton(R.string.location_permission_check_again, null)
            .setNegativeButton(R.string.location_permission_continue_without_gps) { _, _ ->
                startMascotOverlay()
            }
            .setOnCancelListener { startMascotOverlay() }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Lumi GPS permission commands", command))
                Toast.makeText(
                    this,
                    R.string.location_permission_command_copied,
                    Toast.LENGTH_LONG
                ).show()
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                dialog.dismiss()
                if (hasLocationPermission()) {
                    startMascotOverlay()
                } else {
                    openLocationSettings()
                }
            }
        }
        dialog.show()
    }

    private fun openLocationSettings() {
        val settingsIntent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        )
        try {
            startActivityForResult(settingsIntent, LOCATION_SETTINGS_REQUEST)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                R.string.location_permission_settings_unavailable,
                Toast.LENGTH_LONG
            ).show()
            startMascotOverlay()
        } catch (_: SecurityException) {
            Toast.makeText(
                this,
                R.string.location_permission_settings_unavailable,
                Toast.LENGTH_LONG
            ).show()
            startMascotOverlay()
        }
    }

    private fun hasLocationPermission() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @Deprecated("Retained for compatibility with Android location permission flow")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != LOCATION_PERMISSION_REQUEST) return
        // Location is optional: the overlay should still work if the user declines GPS access.
        startMascotOverlay()
    }

    @Deprecated("Retained for compatibility with the overlay permission flow")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            OVERLAY_PERMISSION_REQUEST -> {
                if (Settings.canDrawOverlays(this)) {
                    continueStartup()
                } else {
                    showOverlayPermissionHelp()
                }
            }
            USAGE_ACCESS_REQUEST -> {
                if (hasUsageAccess()) {
                    continueStartup()
                } else {
                    showUsageAccessHelp()
                }
            }
            LOCATION_SETTINGS_REQUEST -> startMascotOverlay()
        }
    }

    private fun startMascotOverlay() {
        val serviceIntent = Intent(this, OverlayMascotService::class.java).apply {
            if (runMockSpeedTest) {
                action = OverlayMascotService.ACTION_RUN_MOCK_SPEED_TEST
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
        finish()
    }

    companion object {
        private const val LOCATION_PERMISSION_REQUEST = 1000
        private const val OVERLAY_PERMISSION_REQUEST = 1001
        private const val USAGE_ACCESS_REQUEST = 1002
        private const val LOCATION_SETTINGS_REQUEST = 1003
        const val EXTRA_RUN_MOCK_SPEED_TEST = "com.example.mimiwidget.extra.RUN_MOCK_SPEED_TEST"
    }
}
