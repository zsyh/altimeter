package com.zsyhh.altimeter

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlin.math.roundToInt

/**
 * 后台持续定位前台服务。开启「后台持续定位」开关后启动，独立于页面生命周期，
 * 锁屏 / 切到别的 App 也持续 GPS，并在通知栏常驻一条带当前海拔/速度的通知。
 * 是否用融合(A-GPS)还是裸 GPS，遵循同一个 A-GPS 开关。
 */
class LocationService : Service(), LocationListener {

    private var lm: LocationManager? = null
    private var fused: FusedLocationProviderClient? = null
    private var useFused = false

    // 海拔/MSL 高度（API34+ 原生 / 更旧设备 NMEA 推算），用于通知里的高度显示
    private val mslTracker = MslTracker()

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { updateNotification(it) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        useFused = GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(this) == ConnectionResult.SUCCESS
        if (useFused) fused = LocationServices.getFusedLocationProviderClient(this)
    }

    @SuppressLint("MissingPermission") // 启动前页面已校验定位权限，并 try/catch SecurityException
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 无论如何先进入前台，满足"启动后须尽快 startForeground"的约束
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(null), type)

        if (intent?.action == ACTION_STOP) {
            Prefs.setBgLocationEnabled(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Prefs.isBgLocationEnabled(this) || !hasLocationPermission()) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val agps = Prefs.isAgpsEnabled(this)
            val f = fused
            if (agps && useFused && f != null) {
                val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                    .setMinUpdateIntervalMillis(1000L)
                    .build()
                f.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
            } else {
                lm?.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper()
                )
                if (agps && lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true) {
                    lm?.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER, 1000L, 0f, this, Looper.getMainLooper()
                    )
                }
            }
            // NMEA：用于 API<34 设备从 GGA 句子取大地水准面差距，把通知里的高度算成 MSL/海拔
            lm?.let { mslTracker.start(it, ContextCompat.getMainExecutor(this)) }
        } catch (e: SecurityException) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        fused?.removeLocationUpdates(fusedCallback)
        lm?.removeUpdates(this)
        lm?.let { mslTracker.stop(it) }
    }

    override fun onLocationChanged(location: Location) = updateNotification(location)
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    @Deprecated("Deprecated in API 29, 旧设备仍会回调")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.bg_notif_title),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun updateNotification(location: Location) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification(location))
    }

    private fun buildNotification(location: Location?): Notification {
        val parts = mutableListOf<String>()
        // 通知里的高度用 MSL/海拔；拿不到 MSL（旧设备且暂无 NMEA）则先不显示高度
        if (location != null && location.hasAltitude()) {
            val msl = mslTracker.mslMeters(location)
            if (msl != null) {
                val mslM = msl.roundToInt()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasVerticalAccuracy()) {
                    parts.add(
                        getString(
                            R.string.notif_altitude_acc, mslM, location.verticalAccuracyMeters.roundToInt()
                        )
                    )
                } else {
                    parts.add(getString(R.string.notif_altitude, mslM))
                }
            }
        }
        if (location != null && location.hasSpeed()) {
            parts.add(getString(R.string.hspeed_format, location.speed * 3.6f))
        }
        val text = if (parts.isEmpty()) {
            getString(R.string.bg_notif_locating)
        } else {
            parts.joinToString(" · ")
        }

        val piFlags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val contentIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), piFlags
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, LocationService::class.java).setAction(ACTION_STOP), piFlags
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_altitude)
            .setContentTitle(getString(R.string.bg_notif_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(contentIntent)
            .addAction(0, getString(R.string.bg_notif_stop), stopIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "bg_location"
        private const val NOTIF_ID = 1001
        const val ACTION_STOP = "com.zsyhh.altimeter.STOP_BG_LOCATION"
    }
}
