package com.zsyhh.altimeter

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.view.LayoutInflater
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.zsyhh.altimeter.databinding.FragmentCompassBinding
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 指南针页：优先使用旋转矢量传感器（TYPE_ROTATION_VECTOR）；
 * 若设备不支持，则回退到加速度计 + 磁力计组合计算方位角。
 * 显示的是磁北方向。
 */
class CompassFragment : Fragment(), SensorEventListener, LocationListener {

    private var _binding: FragmentCompassBinding? = null
    private val binding get() = _binding!!

    private var sensorManager: SensorManager? = null
    private var rotationVectorSensor: Sensor? = null
    private var accelerometer: Sensor? = null
    private var magnetometer: Sensor? = null
    private var useRotationVector = false

    // GPS 速度方向角（航向）：仅在已授权定位时读取，用于在盘面叠加航向箭头
    private var locationManager: LocationManager? = null
    private var fusedClient: FusedLocationProviderClient? = null
    private var useFused = false

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { applyCourse(it) }
        }
    }

    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    // 加速度计 + 磁力计回退方案所需缓存
    private var gravity: FloatArray? = null
    private var geomagnetic: FloatArray? = null

    // 圆周量平滑：分别平滑 sin/cos，避免 359°→0° 的跳变
    private var sinSmooth = 0f
    private var cosSmooth = 0f
    private var hasSmooth = false
    private val alpha = 0.15f

    private val directions = arrayOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCompassBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val sm = requireContext().getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager = sm
        rotationVectorSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        accelerometer = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetometer = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        useRotationVector = rotationVectorSensor != null

        locationManager =
            requireContext().getSystemService(Context.LOCATION_SERVICE) as LocationManager
        useFused = GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(requireContext()) == ConnectionResult.SUCCESS
        if (useFused) {
            fusedClient = LocationServices.getFusedLocationProviderClient(requireContext())
        }
    }

    override fun onResume() {
        super.onResume()
        hasSmooth = false
        val sm = sensorManager ?: return
        when {
            useRotationVector -> {
                sm.registerListener(this, rotationVectorSensor, SensorManager.SENSOR_DELAY_GAME)
                binding.compassHint.text = getString(R.string.compass_hint)
            }
            accelerometer != null && magnetometer != null -> {
                sm.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
                sm.registerListener(this, magnetometer, SensorManager.SENSOR_DELAY_GAME)
                binding.compassHint.text = getString(R.string.compass_hint)
            }
            else -> {
                binding.headingValue.text = getString(R.string.value_dash)
                binding.directionValue.text = ""
                binding.compassHint.text = getString(R.string.no_compass)
            }
        }
        startCourseUpdates()
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
        stopCourseUpdates()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (_binding == null) return

        var matrixReady = false
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            matrixReady = true
        } else {
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> gravity = event.values.clone()
                Sensor.TYPE_MAGNETIC_FIELD -> geomagnetic = event.values.clone()
            }
            val g = gravity
            val m = geomagnetic
            if (g != null && m != null) {
                matrixReady = SensorManager.getRotationMatrix(rotationMatrix, null, g, m)
            }
        }
        if (!matrixReady) return

        // 根据屏幕当前方向重映射坐标系，使横竖屏都正确
        val (axisX, axisY) = when (displayRotation()) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedMatrix)
        SensorManager.getOrientation(remappedMatrix, orientation)

        val azimuthRad = orientation[0]

        // 平滑
        val s = sin(azimuthRad)
        val c = cos(azimuthRad)
        if (!hasSmooth) {
            sinSmooth = s
            cosSmooth = c
            hasSmooth = true
        } else {
            sinSmooth += alpha * (s - sinSmooth)
            cosSmooth += alpha * (c - cosSmooth)
        }

        var azimuth = Math.toDegrees(atan2(sinSmooth, cosSmooth).toDouble()).toFloat()
        azimuth = (azimuth + 360f) % 360f

        binding.compass.azimuth = azimuth
        binding.headingValue.text = getString(R.string.heading_format, azimuth.roundToInt() % 360)
        binding.directionValue.text = directions[(((azimuth + 22.5f) / 45f).toInt()) % 8]
    }

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int =
        requireActivity().windowManager.defaultDisplay?.rotation ?: Surface.ROTATION_0

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // 不需要处理
    }

    // ---- GPS 航向（仅在已授权定位时读取，不主动申请权限）----

    @SuppressLint("MissingPermission") // 已用 hasLocationPermission() 校验，并 try/catch SecurityException
    private fun startCourseUpdates() {
        if (!hasLocationPermission()) return
        val lm = locationManager ?: return
        try {
            val fc = fusedClient
            if (Prefs.isAgpsEnabled(requireContext()) && useFused && fc != null) {
                val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                    .setMinUpdateIntervalMillis(1000L)
                    .build()
                fc.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
            } else {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper()
                )
            }
        } catch (e: SecurityException) {
            // 无权限则不显示航向
        }
    }

    private fun stopCourseUpdates() {
        fusedClient?.removeLocationUpdates(fusedCallback)
        locationManager?.removeUpdates(this)
        _binding?.let {
            it.compass.courseBearing = null
            it.courseValue.visibility = View.GONE
        }
    }

    private fun applyCourse(location: Location) {
        if (_binding == null) return
        if (location.hasBearing()) {
            // GPS 航向是真北基准；罗盘盘面是磁北基准，用磁偏角校正后再画到盘面
            val declination = GeomagneticField(
                location.latitude.toFloat(),
                location.longitude.toFloat(),
                location.altitude.toFloat(),
                System.currentTimeMillis()
            ).declination
            val trueBearing = location.bearing
            binding.compass.courseBearing = (trueBearing - declination + 360f) % 360f
            val deg = trueBearing.roundToInt() % 360
            val dir = directions[(((trueBearing + 22.5f) / 45f).toInt()) % 8]
            binding.courseValue.text = getString(R.string.course_format, deg, dir)
            binding.courseValue.visibility = View.VISIBLE
        } else {
            binding.compass.courseBearing = null
            binding.courseValue.visibility = View.GONE
        }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            requireContext(), Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                requireContext(), Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

    override fun onLocationChanged(location: Location) = applyCourse(location)
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    @Deprecated("Deprecated in API 29, 旧设备仍会回调")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
}
