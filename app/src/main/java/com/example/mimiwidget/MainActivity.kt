package com.example.mimiwidget

import android.app.Activity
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
        if (!hasLocationPermission()) {
            try {
                requestPermissions(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    LOCATION_PERMISSION_REQUEST
                )
            } catch (_: ActivityNotFoundException) {
                // GPS is optional; custom head-unit permission controllers may be unavailable.
                startMascotOverlay()
            } catch (_: SecurityException) {
                // GPS is optional; custom head-unit permission controllers may be unavailable.
                startMascotOverlay()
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
        if (requestCode != OVERLAY_PERMISSION_REQUEST) return
        if (Settings.canDrawOverlays(this)) {
            continueStartup()
        } else {
            showOverlayPermissionHelp()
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
        const val EXTRA_RUN_MOCK_SPEED_TEST = "com.example.mimiwidget.extra.RUN_MOCK_SPEED_TEST"
    }
}
