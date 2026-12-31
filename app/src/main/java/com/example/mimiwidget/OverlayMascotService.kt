package com.example.mimiwidget

import android.Manifest
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.roundToInt

class OverlayMascotService : Service() {
    private var windowManager: WindowManager? = null
    private var mascotView: FloatingMascotView? = null
    private var windowLayoutParams: WindowManager.LayoutParams? = null
    private var mascotSizeDp = DEFAULT_SIZE_DP
    private var mascotSizePx = 0
    private var characterTheme = CharacterTheme.DARK
    private var surpriseLevel = 0f
    private var lastSpeedKmh: Float? = null
    private var lastSpeedSampleAt = 0L
    private var previousLocation: Location? = null
    private var locationManager: LocationManager? = null
    private var locationListener: LocationListener? = null
    private var mockSpeedTestRunning = false
    private val handler = Handler(Looper.getMainLooper())
    private val mockTasks = mutableListOf<Runnable>()
    private var homePackageName: String? = null
    private var foregroundPackageName: String? = null
    private var lastUsageQueryAt = 0L
    private val homeVisibilityCheck = object : Runnable {
        override fun run() {
            updateHomeVisibility()
            handler.postDelayed(this, HOME_VISIBILITY_CHECK_INTERVAL_MILLIS)
        }
    }
    private val restorePositionAfterConfigurationChange = Runnable {
        restoreSavedPosition()
    }
    private val systemThemeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_CONFIGURATION_CHANGED) {
                handler.removeCallbacks(restorePositionAfterConfigurationChange)
                handler.postDelayed(
                    restorePositionAfterConfigurationChange,
                    CONFIGURATION_POSITION_RESTORE_DELAY_MILLIS
                )
            }
            if (characterTheme == CharacterTheme.AUTO) {
                mascotView?.setTheme(characterTheme)
                MimiWidgetProvider.refreshWidgets(this@OverlayMascotService)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        characterTheme = CharacterTheme.fromPreference(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
            addAction(ACTION_UI_MODE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(systemThemeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(systemThemeReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val preferences = getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE)
        if (intent?.action == ACTION_STOP) {
            preferences.edit().remove(KEY_BOOT_AUTOSTART_ACTIVE).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.getBooleanExtra(EXTRA_STARTED_FROM_BOOT, false) == true) {
            preferences.edit().putBoolean(KEY_BOOT_AUTOSTART_ACTIVE, true).apply()
        } else if (
            intent != null &&
            (intent.action == null || intent.action == ACTION_ENABLE_LOCATION_TRACKING)
        ) {
            preferences.edit().remove(KEY_BOOT_AUTOSTART_ACTIVE).apply()
        }
        val startedFromBoot = preferences.getBoolean(KEY_BOOT_AUTOSTART_ACTIVE, false)
        if (intent?.action == ACTION_SET_SURPRISE_LEVEL) {
            surpriseLevel = intent.getFloatExtra(EXTRA_SURPRISE_LEVEL, 0f).coerceIn(0f, 1f)
        }
        if (intent?.action == ACTION_SET_SIZE) {
            updateMascotSize(
                intent.getIntExtra(EXTRA_SIZE_DP, DEFAULT_SIZE_DP)
                    .coerceIn(MIN_SIZE_DP, MAX_SIZE_DP)
            )
        }
        if (intent?.action == ACTION_RESET_POSITION) {
            resetMascotPosition()
        }
        if (intent?.action == ACTION_SET_THEME) {
            characterTheme = CharacterTheme.fromPreferenceValue(
                intent.getStringExtra(EXTRA_THEME_VALUE)
            )
            getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE).edit()
                .putString(CharacterTheme.KEY, characterTheme.preferenceValue)
                .apply()
            mascotView?.setTheme(characterTheme)
        }
        if (intent?.action == ACTION_SET_SPEED_SAMPLE) {
            cancelMockSpeedTest()
            intent.getFloatExtra(EXTRA_SPEED_KMH, 0f).coerceAtLeast(0f).let(::applySpeedSample)
        }
        if (intent?.action == ACTION_RUN_MOCK_SPEED_TEST) {
            runMockSpeedTest()
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val serviceTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                if (hasFineLocationPermission() && !startedFromBoot) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    0
                }
            startForeground(NOTIFICATION_ID, notification, serviceTypes)
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            hasFineLocationPermission() &&
            !startedFromBoot
        ) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        showMascot()
        mascotView?.setSurpriseLevel(surpriseLevel)
        startHomeVisibilityMonitoring()
        if (!mockSpeedTestRunning && !startedFromBoot) startLocationTracking()
        return START_STICKY
    }

    private fun hasFineLocationPermission() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun startLocationTracking() {
        if (locationListener != null || !hasFineLocationPermission()) return

        val manager = getSystemService(LOCATION_SERVICE) as LocationManager
        val provider = LocationManager.GPS_PROVIDER
        if (provider !in manager.allProviders ||
            !runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        ) return

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                handleLocation(location)
            }

            override fun onProviderEnabled(provider: String) = Unit

            override fun onProviderDisabled(provider: String) {
                previousLocation = null
                lastSpeedKmh = null
                lastSpeedSampleAt = 0L
                surpriseLevel = 0f
                mascotView?.setSurpriseLevel(0f)
            }

            @Deprecated("Deprecated in Android")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        locationManager = manager
        locationListener = listener
        try {
            manager.requestLocationUpdates(
                provider,
                LOCATION_INTERVAL_MILLIS,
                0f,
                listener,
                Looper.getMainLooper()
            )
        } catch (_: SecurityException) {
            locationListener = null
            locationManager = null
        }
    }

    private fun handleLocation(location: Location) {
        if (location.hasAccuracy() && location.accuracy > MAX_LOCATION_ACCURACY_METERS) return

        val previous = previousLocation
        val speedMetersPerSecond = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasSpeed() -> location.speed
            previous != null -> {
                val elapsedSeconds =
                    (location.elapsedRealtimeNanos - previous.elapsedRealtimeNanos) / 1_000_000_000f
                if (elapsedSeconds in MIN_LOCATION_INTERVAL_SECONDS..MAX_LOCATION_INTERVAL_SECONDS) {
                    previous.distanceTo(location) / elapsedSeconds
                } else {
                    null
                }
            }
            else -> null
        }
        previousLocation = Location(location)

        if (speedMetersPerSecond != null && speedMetersPerSecond.isFinite()) {
            applySpeedSample(speedMetersPerSecond.coerceAtLeast(0f) * METERS_PER_SECOND_TO_KMH)
        }
    }

    private fun stopLocationTracking() {
        val manager = locationManager
        val listener = locationListener
        if (manager != null && listener != null) {
            runCatching { manager.removeUpdates(listener) }
        }
        locationManager = null
        locationListener = null
        previousLocation = null
    }

    private fun applySpeedSample(speedKmh: Float) {
        val now = SystemClock.elapsedRealtime()
        val previousSpeed = lastSpeedKmh
        val elapsedSeconds = (now - lastSpeedSampleAt) / 1_000f
        val acceleration = if (previousSpeed != null && elapsedSeconds > 0f) {
            ((speedKmh - previousSpeed) / 3.6f) / elapsedSeconds
        } else {
            0f
        }

        lastSpeedKmh = speedKmh
        lastSpeedSampleAt = now
        surpriseLevel = accelerationToSurprise(acceleration)
        mascotView?.setSurpriseLevel(surpriseLevel)
    }

    private fun runMockSpeedTest() {
        cancelMockSpeedTest()
        mockSpeedTestRunning = true
        stopLocationTracking()
        lastSpeedKmh = null
        lastSpeedSampleAt = 0L
        previousLocation = null

        val samples = listOf(
            0L to 0f,
            1_000L to 0f,
            2_000L to 5f,
            3_000L to 15f,
            4_000L to 30f,
            5_000L to 40f,
            7_000L to 40f,
            8_000L to 20f,
            9_000L to 0f
        )
        samples.forEachIndexed { index, (delay, speedKmh) ->
            val task = Runnable {
                applySpeedSample(speedKmh)
                if (index == samples.lastIndex) finishMockSpeedTest()
            }
            mockTasks += task
            handler.postDelayed(task, delay)
        }
    }

    private fun finishMockSpeedTest() {
        mockTasks.clear()
        mockSpeedTestRunning = false
        lastSpeedKmh = null
        lastSpeedSampleAt = 0L
        surpriseLevel = 0f
        mascotView?.setSurpriseLevel(0f)
        startLocationTracking()
    }

    private fun cancelMockSpeedTest() {
        mockTasks.forEach { handler.removeCallbacks(it) }
        mockTasks.clear()
        mockSpeedTestRunning = false
    }

    private fun accelerationToSurprise(accelerationMetersPerSecondSquared: Float): Float {
        val positiveAcceleration = accelerationMetersPerSecondSquared.coerceAtLeast(0f)
        return (
            (positiveAcceleration - SHARP_ACCELERATION_THRESHOLD_MPS2) /
                (MAX_SURPRISE_ACCELERATION_MPS2 - SHARP_ACCELERATION_THRESHOLD_MPS2)
            ).coerceIn(0f, 1f)
    }

    private fun showMascot() {
        if (mascotView != null) return

        val density = resources.displayMetrics.density
        val preferences = getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE)
        characterTheme = CharacterTheme.fromPreference(this)
        mascotSizeDp = preferences.getInt(KEY_SIZE_DP, DEFAULT_SIZE_DP)
            .coerceIn(MIN_SIZE_DP, MAX_SIZE_DP)
        mascotSizePx = (mascotSizeDp * density).roundToInt()
        val size = mascotSizePx
        val maxX = (resources.displayMetrics.widthPixels - size).coerceAtLeast(0)
        val maxY = (resources.displayMetrics.heightPixels - size).coerceAtLeast(0)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            size,
            size,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (if (preferences.contains(KEY_POSITION_X_FRACTION)) {
                (maxX * preferences.getFloat(KEY_POSITION_X_FRACTION, 1f)).roundToInt()
            } else {
                defaultPositionX(maxX, density)
            }).coerceIn(0, maxX)
            y = (if (preferences.contains(KEY_POSITION_Y_FRACTION)) {
                (maxY * preferences.getFloat(KEY_POSITION_Y_FRACTION, 0f)).roundToInt()
            } else {
                defaultPositionY(maxY, density)
            }).coerceIn(0, maxY)
        }

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        windowLayoutParams = params
        mascotView = FloatingMascotView(
            this,
            moveWindow = { x, y ->
                mascotView?.let { view ->
                    runCatching {
                        windowLayoutParams?.apply {
                            this.x = x
                            this.y = y
                            windowManager?.updateViewLayout(view, this)
                        }
                    }
                }
            },
            persistWindowPosition = ::saveMascotPosition,
            closeMascot = { stopSelf() },
            initialTheme = characterTheme
        ).also { view ->
            view.visibility = View.GONE
            view.setWindowLayoutParams(params)
            windowManager?.addView(view, params)
        }
    }

    private fun updateMascotSize(sizeDp: Int) {
        mascotSizeDp = sizeDp.coerceIn(MIN_SIZE_DP, MAX_SIZE_DP)
        getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE).edit()
            .putInt(KEY_SIZE_DP, mascotSizeDp)
            .apply()

        val params = windowLayoutParams ?: return
        val density = resources.displayMetrics.density
        val oldMaxX = (resources.displayMetrics.widthPixels - params.width).coerceAtLeast(0)
        val oldMaxY = (resources.displayMetrics.heightPixels - params.height).coerceAtLeast(0)
        val xFraction = if (oldMaxX == 0) 1f else params.x.toFloat() / oldMaxX
        val yFraction = if (oldMaxY == 0) 0f else params.y.toFloat() / oldMaxY
        mascotSizePx = (mascotSizeDp * density).roundToInt()
        val maxX = (resources.displayMetrics.widthPixels - mascotSizePx).coerceAtLeast(0)
        val maxY = (resources.displayMetrics.heightPixels - mascotSizePx).coerceAtLeast(0)
        params.width = mascotSizePx
        params.height = mascotSizePx
        params.x = (maxX * xFraction).roundToInt().coerceIn(0, maxX)
        params.y = (maxY * yFraction).roundToInt().coerceIn(0, maxY)
        mascotView?.let { view ->
            runCatching { windowManager?.updateViewLayout(view, params) }
        }
    }

    private fun resetMascotPosition() {
        getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE).edit()
            .remove(KEY_POSITION_X_FRACTION)
            .remove(KEY_POSITION_Y_FRACTION)
            .apply()

        val params = windowLayoutParams ?: return
        val density = resources.displayMetrics.density
        val maxX = (resources.displayMetrics.widthPixels - params.width).coerceAtLeast(0)
        val maxY = (resources.displayMetrics.heightPixels - params.height).coerceAtLeast(0)
        params.x = defaultPositionX(maxX, density)
        params.y = defaultPositionY(maxY, density)
        mascotView?.let { view ->
            runCatching { windowManager?.updateViewLayout(view, params) }
        }
    }

    private fun restoreSavedPosition() {
        val params = windowLayoutParams ?: return
        val preferences = getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE)
        val density = resources.displayMetrics.density
        val maxX = (resources.displayMetrics.widthPixels - params.width).coerceAtLeast(0)
        val maxY = (resources.displayMetrics.heightPixels - params.height).coerceAtLeast(0)
        val x = (if (preferences.contains(KEY_POSITION_X_FRACTION)) {
            (maxX * preferences.getFloat(KEY_POSITION_X_FRACTION, 1f)).roundToInt()
        } else {
            defaultPositionX(maxX, density)
        }).coerceIn(0, maxX)
        val y = (if (preferences.contains(KEY_POSITION_Y_FRACTION)) {
            (maxY * preferences.getFloat(KEY_POSITION_Y_FRACTION, 0f)).roundToInt()
        } else {
            defaultPositionY(maxY, density)
        }).coerceIn(0, maxY)
        params.x = x
        params.y = y
        mascotView?.let { view ->
            runCatching { windowManager?.updateViewLayout(view, params) }
        }
    }

    private fun setMascotVisible(visible: Boolean) {
        val view = mascotView ?: return
        if (visible && view.visibility != View.VISIBLE) {
            restoreSavedPosition()
        }
        view.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun defaultPositionX(maxX: Int, density: Float) =
        (maxX - 24f * density).roundToInt().coerceIn(0, maxX)

    private fun defaultPositionY(maxY: Int, density: Float) =
        (120f * density).roundToInt().coerceIn(0, maxY)

    private fun saveMascotPosition(x: Int, y: Int) {
        val maxX = (resources.displayMetrics.widthPixels - mascotSizePx).coerceAtLeast(1)
        val maxY = (resources.displayMetrics.heightPixels - mascotSizePx).coerceAtLeast(1)
        getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE).edit()
            .putFloat(KEY_POSITION_X_FRACTION, (x.toFloat() / maxX).coerceIn(0f, 1f))
            .putFloat(KEY_POSITION_Y_FRACTION, (y.toFloat() / maxY).coerceIn(0f, 1f))
            .apply()
    }

    private fun startHomeVisibilityMonitoring() {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        homePackageName = packageManager
            .resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo
            ?.packageName
        foregroundPackageName = null
        lastUsageQueryAt = System.currentTimeMillis() - INITIAL_USAGE_LOOKBACK_MILLIS
        handler.removeCallbacks(homeVisibilityCheck)
        homeVisibilityCheck.run()
    }

    private fun updateHomeVisibility() {
        val appOps = getSystemService(AppOpsManager::class.java)
        val hasUsageAccess = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        ) == AppOpsManager.MODE_ALLOWED
        val homePackage = homePackageName
        if (!hasUsageAccess || homePackage == null) {
            setMascotVisible(false)
            return
        }

        val now = System.currentTimeMillis()
        val queryStart = (lastUsageQueryAt - USAGE_QUERY_OVERLAP_MILLIS).coerceAtLeast(0L)
        try {
            val events = getSystemService(UsageStatsManager::class.java)
                .queryEvents(queryStart, now)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    foregroundPackageName = event.packageName
                }
            }
            lastUsageQueryAt = now
            setMascotVisible(foregroundPackageName == homePackage)
        } catch (_: SecurityException) {
            setMascotVisible(false)
        }
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.overlay_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.overlay_channel_description)
                    setShowBadge(false)
                }
            )
        }

        val stopIntent = Intent(this, OverlayMascotService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val testIntent = Intent(this, OverlayMascotService::class.java)
            .setAction(ACTION_RUN_MOCK_SPEED_TEST)
        val testPendingIntent = PendingIntent.getService(
            this,
            2,
            testIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return builder
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(getString(R.string.overlay_notification_text))
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_play,
                    getString(R.string.overlay_mock_test_action),
                    testPendingIntent
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    getString(R.string.overlay_stop_action),
                    stopPendingIntent
                ).build()
            )
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(homeVisibilityCheck)
        handler.removeCallbacks(restorePositionAfterConfigurationChange)
        cancelMockSpeedTest()
        stopLocationTracking()
        unregisterReceiver(systemThemeReceiver)
        mascotView?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        mascotView = null
        windowLayoutParams = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.example.mimiwidget.action.STOP_OVERLAY"
        const val ACTION_SET_SURPRISE_LEVEL = "com.example.mimiwidget.action.SET_SURPRISE_LEVEL"
        const val EXTRA_SURPRISE_LEVEL = "surprise_level"
        const val ACTION_SET_SPEED_SAMPLE = "com.example.mimiwidget.action.SET_SPEED_SAMPLE"
        const val EXTRA_SPEED_KMH = "speed_kmh"
        const val ACTION_RUN_MOCK_SPEED_TEST = "com.example.mimiwidget.action.RUN_MOCK_SPEED_TEST"
        const val ACTION_SET_SIZE = "com.example.mimiwidget.action.SET_SIZE"
        const val EXTRA_SIZE_DP = "size_dp"
        const val ACTION_RESET_POSITION = "com.example.mimiwidget.action.RESET_POSITION"
        const val ACTION_SET_THEME = "com.example.mimiwidget.action.SET_THEME"
        const val EXTRA_THEME_VALUE = "theme_value"
        const val ACTION_ENABLE_LOCATION_TRACKING =
            "com.example.mimiwidget.action.ENABLE_LOCATION_TRACKING"
        const val EXTRA_STARTED_FROM_BOOT = "com.example.mimiwidget.extra.STARTED_FROM_BOOT"
        private const val ACTION_UI_MODE_CHANGED = "android.intent.action.UI_MODE_CHANGED"
        const val SETTINGS_PREFS = "mascot_settings"
        const val KEY_SIZE_DP = "size_dp"
        const val KEY_AUTO_START = "auto_start"
        const val KEY_BOOT_AUTOSTART_ACTIVE = "boot_autostart_active"
        const val KEY_POSITION_X_FRACTION = "position_x_fraction"
        const val KEY_POSITION_Y_FRACTION = "position_y_fraction"
        const val DEFAULT_SIZE_DP = 300
        const val MIN_SIZE_DP = 160
        const val MAX_SIZE_DP = 320
        private const val CHANNEL_ID = "mimi_overlay"
        private const val NOTIFICATION_ID = 42
        private const val HOME_VISIBILITY_CHECK_INTERVAL_MILLIS = 750L
        private const val CONFIGURATION_POSITION_RESTORE_DELAY_MILLIS = 350L
        private const val INITIAL_USAGE_LOOKBACK_MILLIS = 24 * 60 * 60 * 1_000L
        private const val USAGE_QUERY_OVERLAP_MILLIS = 2_000L
        private const val LOCATION_INTERVAL_MILLIS = 1_000L
        private const val MAX_LOCATION_ACCURACY_METERS = 35f
        private const val MIN_LOCATION_INTERVAL_SECONDS = 0.25f
        private const val MAX_LOCATION_INTERVAL_SECONDS = 10f
        private const val METERS_PER_SECOND_TO_KMH = 3.6f
        private const val SHARP_ACCELERATION_THRESHOLD_MPS2 = 0.5f
        private const val MAX_SURPRISE_ACCELERATION_MPS2 = 2.5f
    }
}
