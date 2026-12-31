package com.example.mimiwidget

import android.app.Activity
import android.app.ActivityManager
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
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private var runMockSpeedTest = false
    private lateinit var serviceStatus: TextView
    private lateinit var sizeLabel: TextView
    private lateinit var sizeSeekBar: SeekBar
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var updateStatus: TextView
    private lateinit var checkUpdatesButton: Button
    private lateinit var openReleaseButton: Button
    private var selectedSizeDp = OverlayMascotService.DEFAULT_SIZE_DP
    private var selectedTheme = CharacterTheme.DARK
    private var releasePageUrl: String? = null
    private var updateCheckGeneration = 0
    private val installedVersionName by lazy {
        @Suppress("DEPRECATION")
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            packageManager.getPackageInfo(packageName, 0)
        }
        packageInfo.versionName ?: getString(R.string.control_version_unknown)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runMockSpeedTest = intent.getBooleanExtra(EXTRA_RUN_MOCK_SPEED_TEST, false)
        selectedSizeDp = settingsPreferences().getInt(
            OverlayMascotService.KEY_SIZE_DP,
            OverlayMascotService.DEFAULT_SIZE_DP
        ).coerceIn(OverlayMascotService.MIN_SIZE_DP, OverlayMascotService.MAX_SIZE_DP)
        selectedTheme = CharacterTheme.fromPreference(this)
        setContentView(createControlPanel())
        updateServiceStatus()
        checkForUpdates()
        if (runMockSpeedTest) continueStartup()
    }

    override fun onResume() {
        super.onResume()
        if (::serviceStatus.isInitialized) {
            updateServiceStatus()
            if (
                isOverlayServiceRunning() &&
                settingsPreferences().getBoolean(
                    OverlayMascotService.KEY_BOOT_AUTOSTART_ACTIVE,
                    false
                )
            ) {
                sendServiceCommand(OverlayMascotService.ACTION_ENABLE_LOCATION_TRACKING)
            }
        }
    }

    private fun createControlPanel(): View {
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
        }
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val panelWidth = minOf(dp(640), resources.displayMetrics.widthPixels - dp(48))
            .coerceAtLeast(dp(280))
        outer.addView(
            panel,
            LinearLayout.LayoutParams(panelWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        scrollView.addView(
            outer,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        panel.addView(textView(R.string.control_panel_title, 28f, true))
        panel.addView(textView(R.string.control_panel_description, 16f, false).apply {
            setPadding(0, dp(8), 0, dp(20))
        })

        serviceStatus = textView(R.string.control_service_stopped, 18f, true)
        serviceStatus.setPadding(0, 0, 0, dp(16))
        panel.addView(serviceStatus)

        val serviceButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        startButton = Button(this).apply {
            setText(R.string.control_start)
            setOnClickListener {
                runMockSpeedTest = false
                continueStartup()
            }
        }
        stopButton = Button(this).apply {
            setText(R.string.control_stop)
            setOnClickListener { stopMascotOverlay() }
        }
        serviceButtons.addView(
            startButton,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        )
        serviceButtons.addView(
            stopButton,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
            }
        )
        panel.addView(serviceButtons)

        panel.addView(textView(R.string.control_autostart_title, 20f, true).apply {
            setPadding(0, dp(24), 0, dp(4))
        })
        panel.addView(CheckBox(this).apply {
            setText(R.string.control_autostart)
            isChecked = settingsPreferences().getBoolean(
                OverlayMascotService.KEY_AUTO_START,
                false
            )
            setOnCheckedChangeListener { _, isChecked ->
                settingsPreferences().edit()
                    .putBoolean(OverlayMascotService.KEY_AUTO_START, isChecked)
                    .apply()
            }
        })
        panel.addView(textView(R.string.control_autostart_description, 14f, false).apply {
            setPadding(dp(4), 0, dp(4), 0)
        })

        panel.addView(textView(R.string.control_size_title, 20f, true).apply {
            setPadding(0, dp(28), 0, dp(4))
        })
        sizeLabel = textView(R.string.control_size_value, 16f, false)
        panel.addView(sizeLabel)
        sizeSeekBar = SeekBar(this).apply {
            max = OverlayMascotService.MAX_SIZE_DP - OverlayMascotService.MIN_SIZE_DP
            progress = selectedSizeDp - OverlayMascotService.MIN_SIZE_DP
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    selectedSizeDp = OverlayMascotService.MIN_SIZE_DP + progress
                    updateSizeLabel()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    saveMascotSize()
                }
            })
        }
        panel.addView(sizeSeekBar)

        panel.addView(textView(R.string.control_theme_title, 20f, true).apply {
            setPadding(0, dp(24), 0, dp(4))
        })
        val themeOptions = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }
        val darkThemeButton = RadioButton(this).apply {
            id = View.generateViewId()
            setText(R.string.control_theme_dark)
        }
        val lightThemeButton = RadioButton(this).apply {
            id = View.generateViewId()
            setText(R.string.control_theme_light)
        }
        val automaticThemeButton = RadioButton(this).apply {
            id = View.generateViewId()
            setText(R.string.control_theme_automatic)
        }
        themeOptions.addView(darkThemeButton)
        themeOptions.addView(lightThemeButton)
        themeOptions.addView(automaticThemeButton)
        themeOptions.check(
            when (selectedTheme) {
                CharacterTheme.DARK -> darkThemeButton.id
                CharacterTheme.LIGHT -> lightThemeButton.id
                CharacterTheme.AUTO -> automaticThemeButton.id
            }
        )
        themeOptions.setOnCheckedChangeListener { _, checkedId ->
            val theme = when (checkedId) {
                darkThemeButton.id -> CharacterTheme.DARK
                lightThemeButton.id -> CharacterTheme.LIGHT
                automaticThemeButton.id -> CharacterTheme.AUTO
                else -> return@setOnCheckedChangeListener
            }
            if (theme != selectedTheme) saveCharacterTheme(theme)
        }
        panel.addView(themeOptions)

        panel.addView(textView(R.string.control_position_title, 20f, true).apply {
            setPadding(0, dp(24), 0, dp(4))
        })
        panel.addView(textView(R.string.control_position_description, 16f, false))
        panel.addView(Button(this).apply {
            setText(R.string.control_reset_position)
            setOnClickListener { resetMascotPosition() }
        }.apply {
            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            params.topMargin = dp(8)
            layoutParams = params
        })

        panel.addView(textView(R.string.control_updates_title, 20f, true).apply {
            setPadding(0, dp(28), 0, dp(4))
        })
        panel.addView(textView(R.string.control_app_version, 16f, false).apply {
            text = getString(R.string.control_app_version, installedVersionName)
        })
        updateStatus = textView(R.string.control_update_available, 16f, false).apply {
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
        }
        panel.addView(updateStatus)
        checkUpdatesButton = Button(this).apply {
            setText(R.string.control_check_updates)
            setOnClickListener { checkForUpdates() }
        }
        panel.addView(checkUpdatesButton)
        openReleaseButton = Button(this).apply {
            setText(R.string.control_open_release)
            visibility = View.GONE
            setOnClickListener {
                releasePageUrl?.let { url ->
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }
        }
        panel.addView(openReleaseButton)

        updateSizeLabel()
        return scrollView
    }

    private fun checkForUpdates() {
        val requestGeneration = ++updateCheckGeneration
        releasePageUrl = null
        updateStatus.visibility = View.GONE
        openReleaseButton.visibility = View.GONE
        checkUpdatesButton.isEnabled = false

        UPDATE_EXECUTOR.execute {
            val result = runCatching {
                GitHubReleaseChecker.check(installedVersionName)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || requestGeneration != updateCheckGeneration) {
                    return@runOnUiThread
                }
                checkUpdatesButton.isEnabled = true
                result.onSuccess { update ->
                    if (update.isNewer) {
                        updateStatus.text = getString(
                            R.string.control_update_available,
                            update.latestVersion
                        )
                        updateStatus.visibility = View.VISIBLE
                        releasePageUrl = update.releasePageUrl
                        openReleaseButton.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun textView(textRes: Int, textSize: Float, bold: Boolean) =
        TextView(this).apply {
            setText(textRes)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, textSize)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun settingsPreferences() =
        getSharedPreferences(OverlayMascotService.SETTINGS_PREFS, MODE_PRIVATE)

    private fun updateSizeLabel() {
        sizeLabel.setText(
            getString(R.string.control_size_value, selectedSizeDp)
        )
    }

    private fun saveMascotSize() {
        settingsPreferences().edit()
            .putInt(OverlayMascotService.KEY_SIZE_DP, selectedSizeDp)
            .apply()
        if (isOverlayServiceRunning()) {
            sendServiceCommand(OverlayMascotService.ACTION_SET_SIZE) {
                putExtra(OverlayMascotService.EXTRA_SIZE_DP, selectedSizeDp)
            }
        }
    }

    private fun saveCharacterTheme(theme: CharacterTheme) {
        selectedTheme = theme
        settingsPreferences().edit()
            .putString(CharacterTheme.KEY, theme.preferenceValue)
            .apply()
        if (isOverlayServiceRunning()) {
            sendServiceCommand(OverlayMascotService.ACTION_SET_THEME) {
                putExtra(OverlayMascotService.EXTRA_THEME_VALUE, theme.preferenceValue)
            }
        }
        MimiWidgetProvider.refreshWidgets(this)
    }

    private fun resetMascotPosition() {
        settingsPreferences().edit()
            .remove(OverlayMascotService.KEY_POSITION_X_FRACTION)
            .remove(OverlayMascotService.KEY_POSITION_Y_FRACTION)
            .apply()
        if (isOverlayServiceRunning()) {
            sendServiceCommand(OverlayMascotService.ACTION_RESET_POSITION)
        }
        Toast.makeText(this, R.string.control_position_reset, Toast.LENGTH_SHORT).show()
    }

    @Suppress("DEPRECATION")
    private fun isOverlayServiceRunning(): Boolean =
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager)
            .getRunningServices(Int.MAX_VALUE)
            .any { it.service.className == OverlayMascotService::class.java.name }

    private fun updateServiceStatus() {
        val running = isOverlayServiceRunning()
        serviceStatus.setText(
            if (running) R.string.control_service_running else R.string.control_service_stopped
        )
        startButton.isEnabled = !running
        stopButton.isEnabled = running
    }

    private fun stopMascotOverlay() {
        sendServiceCommand(OverlayMascotService.ACTION_STOP)
        serviceStatus.setText(R.string.control_service_stopped)
        startButton.isEnabled = true
        stopButton.isEnabled = false
    }

    private fun sendServiceCommand(
        action: String,
        configure: Intent.() -> Unit = {}
    ) {
        val intent = Intent(this, OverlayMascotService::class.java)
            .setAction(action)
            .apply(configure)
        if (action == OverlayMascotService.ACTION_STOP || isOverlayServiceRunning()) {
            startService(intent)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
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
        serviceStatus.setText(R.string.control_service_running)
        startButton.isEnabled = false
        stopButton.isEnabled = true
    }

    companion object {
        private val UPDATE_EXECUTOR = Executors.newSingleThreadExecutor()
        private const val LOCATION_PERMISSION_REQUEST = 1000
        private const val OVERLAY_PERMISSION_REQUEST = 1001
        private const val USAGE_ACCESS_REQUEST = 1002
        private const val LOCATION_SETTINGS_REQUEST = 1003
        const val EXTRA_RUN_MOCK_SPEED_TEST = "com.example.mimiwidget.extra.RUN_MOCK_SPEED_TEST"
    }
}
