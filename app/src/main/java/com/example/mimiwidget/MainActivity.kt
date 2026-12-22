package com.example.mimiwidget

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.Settings

class MainActivity : Activity() {
    private var runMockSpeedTest = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runMockSpeedTest = intent.getBooleanExtra(EXTRA_RUN_MOCK_SPEED_TEST, false)
        continueStartup()
    }

    private fun continueStartup() {
        if (!Settings.canDrawOverlays(this)) {
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivityForResult(permissionIntent, OVERLAY_PERMISSION_REQUEST)
            return
        }
        if (!hasLocationPermission()) {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                LOCATION_PERMISSION_REQUEST
            )
            return
        }
        startMascotOverlay()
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
            finish()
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
