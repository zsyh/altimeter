package com.zsyhh.altimeter

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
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
import com.zsyhh.altimeter.databinding.FragmentGpsBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * GPS 高度页：显示经纬度与 GPS 高度。
 * 设备有 Google Play 服务时使用「融合定位 + A-GPS」(秒级定位、含高度)；
 * 否则回退到系统 LocationManager。卫星数/信号始终用框架层 GnssStatus 显示。
 */
class GpsFragment : Fragment(), LocationListener {

    private var _binding: FragmentGpsBinding? = null
    private val binding get() = _binding!!

    private var locationManager: LocationManager? = null
    private var fusedClient: FusedLocationProviderClient? = null
    private var useFused = false
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    // GPS 垂直速度：用滑动窗口最小二乘回归斜率估计（窗口长度从设置页读取 + 轻度 EMA）。
    // GPS 高度噪声大，默认窗口比气压页更长。每次 startUpdates 按当前设置重建。
    private var vsEstimator = RateEstimator(windowSeconds = 10.0, outputAlpha = 0.5f)

    // MSL（海拔/正高）高度：GPS 原生高度是 WGS-84 椭球高 h，海拔 H = h − N（大地水准面差距）。
    // API 34+ 直接用 Location.getMslAltitudeMeters()；更旧设备从 NMEA GGA 句子取 N 推算。
    private var geoidSeparation = 0f          // N：GGA 字段11，= h − H
    private var hasGeoidSeparation = false
    private val nmeaListener = OnNmeaMessageListener { message, _ -> parseGeoidSeparation(message) }

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { showLocation(it) }
        }
    }

    // 卫星状态回调：统计「用于定位/可见」卫星数与最强信号，并据此显示搜星/定位状态
    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            if (_binding == null) return
            val total = status.satelliteCount
            var used = 0
            var maxCn0 = 0f
            for (i in 0 until total) {
                if (status.usedInFix(i)) used++
                val cn0 = status.getCn0DbHz(i)
                if (cn0 > maxCn0) maxCn0 = cn0
            }
            binding.satValue.text = getString(R.string.sat_format, used, total)
            binding.signalValue.text = getString(R.string.signal_format, maxCn0)
            binding.status.text = when {
                used >= 4 -> getString(R.string.gps_fixed_3d)   // 4 颗以上才有可靠 3D 高度
                used >= 1 -> getString(R.string.gps_fixed_2d)
                total > 0 -> getString(R.string.gps_searching, total)
                else -> getString(R.string.gps_no_signal)
            }
        }
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (granted) {
                startUpdates()
            } else {
                showPermissionPrompt()
            }
        }

    // 速度方向角（航迹）转 8 方位
    private val bearingDirections = arrayOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentGpsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        locationManager =
            requireContext().getSystemService(Context.LOCATION_SERVICE) as LocationManager
        // 检测 Google Play 服务是否可用，决定走融合定位还是回退到 LocationManager
        useFused = GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(requireContext()) == ConnectionResult.SUCCESS
        if (useFused) {
            fusedClient = LocationServices.getFusedLocationProviderClient(requireContext())
        }
        binding.btnGrant.setOnClickListener { requestPermission() }
    }

    override fun onResume() {
        super.onResume()
        if (hasLocationPermission()) {
            startUpdates()
        } else {
            showPermissionPrompt()
        }
    }

    override fun onPause() {
        super.onPause()
        stopUpdates()
    }

    private fun stopUpdates() {
        fusedClient?.removeLocationUpdates(fusedCallback)
        locationManager?.removeUpdates(this)
        locationManager?.unregisterGnssStatusCallback(gnssCallback)
        locationManager?.removeNmeaListener(nmeaListener)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            requireContext(), Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                requireContext(), Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

    private fun requestPermission() {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    private fun showPermissionPrompt() {
        if (_binding == null) return
        binding.permissionGroup.visibility = View.VISIBLE
        binding.dataGroup.visibility = View.GONE
    }

    @SuppressLint("MissingPermission") // 调用前已用 hasLocationPermission() 校验，并 try/catch SecurityException
    private fun startUpdates() {
        if (_binding == null || !hasLocationPermission()) return
        val lm = locationManager ?: return

        binding.permissionGroup.visibility = View.GONE
        binding.dataGroup.visibility = View.VISIBLE
        binding.status.text = getString(R.string.gps_waiting)

        // 按设置页当前的回归窗口重建估计器（即清空历史样本）
        vsEstimator = RateEstimator(
            windowSeconds = Prefs.getGpsWindow(requireContext()).toDouble(),
            outputAlpha = 0.5f
        )
        hasGeoidSeparation = false   // 重置大地水准面差距，等新的 NMEA 句子

        val agps = Prefs.isAgpsEnabled(requireContext())
        // 定位方式：融合(A-GPS) / 系统GNSS(开A-GPS但无Play服务) / 裸GPS(关A-GPS)
        binding.providerValue.text = when {
            agps && useFused -> getString(R.string.method_fused)
            agps -> getString(R.string.method_legacy)
            else -> getString(R.string.method_bare)
        }

        try {
            val fc = fusedClient
            if (agps && useFused && fc != null) {
                // 融合定位 + A-GPS：高精度、约 1 秒一次
                val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                    .setMinUpdateIntervalMillis(1000L)
                    .build()
                fc.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
                fc.lastLocation.addOnSuccessListener { loc -> loc?.let { showLocation(it) } }
            } else {
                // 系统 LocationManager：GPS_PROVIDER 始终用；
                // 仅在开启 A-GPS 时附带网络定位（关闭=强制裸 GPS，只用卫星）
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
                    lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { showLocation(it) }
                } else {
                    binding.status.text = getString(R.string.gps_disabled)
                }
                if (agps && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 0f, this)
                }
            }
            // 卫星状态(框架层，所有模式都用它显示卫星数与信号)
            lm.registerGnssStatusCallback(gnssCallback, null)
            // NMEA：在 API<34 的设备上从 GGA 句子取大地水准面差距 N，推算 MSL/海拔高度
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                lm.addNmeaListener(requireContext().mainExecutor, nmeaListener)
            } else {
                @Suppress("DEPRECATION")
                lm.addNmeaListener(nmeaListener)
            }
        } catch (e: SecurityException) {
            showPermissionPrompt()
        }
    }

    /** 统一的定位结果展示（融合与回退两条路径共用） */
    private fun showLocation(location: Location) {
        if (_binding == null) return

        binding.latValue.text = getString(R.string.coord_format, location.latitude)
        binding.lonValue.text = getString(R.string.coord_format, location.longitude)

        if (location.hasAccuracy()) {
            binding.accuracyValue.text = getString(R.string.accuracy_format, location.accuracy)
        } else {
            binding.accuracyValue.text = getString(R.string.value_dash)
        }

        // 垂直精度（API 26+ 才有）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasVerticalAccuracy()) {
            binding.vaccValue.text =
                getString(R.string.accuracy_format, location.verticalAccuracyMeters)
        } else {
            binding.vaccValue.text = getString(R.string.value_dash)
        }

        // 水平速度（地面速度），m/s 转 km/h
        if (location.hasSpeed()) {
            binding.hspeedValue.text = getString(R.string.hspeed_format, location.speed * 3.6f)
        } else {
            binding.hspeedValue.text = getString(R.string.value_dash)
        }

        // 速度方向角（航迹）：移动方向，度数 + 8 方位
        if (location.hasBearing()) {
            val deg = location.bearing.roundToInt() % 360
            val dir = bearingDirections[(((location.bearing + 22.5f) / 45f).toInt()) % 8]
            binding.bearingValue.text = getString(R.string.bearing_format, deg, dir)
        } else {
            binding.bearingValue.text = getString(R.string.value_dash)
        }

        binding.timeValue.text = timeFormat.format(Date(location.time))
        // 定位来源：本次定位的底层 provider
        binding.sourceValue.text = when (location.provider) {
            LocationManager.GPS_PROVIDER -> getString(R.string.source_gps)
            LocationManager.NETWORK_PROVIDER -> getString(R.string.source_network)
            "fused" -> getString(R.string.source_fused)
            else -> location.provider ?: getString(R.string.value_dash)
        }
        // 状态文案由卫星回调(gnssCallback)按搜星/定位质量统一维护，这里不覆盖

        // 高度与垂直速度只取「含高度」的定位（GPS 3D 定位）。
        // 没有高度的定位（如纯网络/2D）直接跳过，避免把已得到的高度清成 "--"。
        if (location.hasAltitude()) {
            binding.altValue.text = getString(R.string.altitude_format, location.altitude.toFloat())

            // MSL/海拔高度：优先用原生 API（34+，与本次定位配对）；否则用 NMEA 取得的 N 推算 h − N
            val msl: Float? = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    location.hasMslAltitude() -> location.mslAltitudeMeters.toFloat()
                hasGeoidSeparation -> (location.altitude - geoidSeparation).toFloat()
                else -> null
            }
            binding.mslAltValue.text =
                if (msl != null) getString(R.string.altitude_format, msl)
                else getString(R.string.value_dash)

            val vs = vsEstimator.update(
                location.elapsedRealtimeNanos / 1_000_000_000.0,
                location.altitude
            )
            if (!vs.isNaN()) {
                binding.vspeedValue.text = getString(R.string.vspeed_format, vs)
            }
        }
    }

    /**
     * 从 NMEA GGA 句子解析大地水准面差距 N（字段11）：h(WGS-84 椭球高) = H(MSL/海拔) + N。
     * 缓存后供没有原生 MSL API（API<34）的设备用 h − N 推算海拔。在主线程回调。
     */
    private fun parseGeoidSeparation(message: String?) {
        if (message == null) return
        val body = message.substringBefore('*')   // 去掉 *校验和
        val type = body.substringBefore(',')       // 形如 $GPGGA / $GNGGA / $GLGGA
        if (!type.endsWith("GGA")) return
        val fields = body.split(',')
        if (fields.size < 12) return
        val n = fields[11].toFloatOrNull() ?: return   // 字段11：大地水准面差距（米）
        geoidSeparation = n
        hasGeoidSeparation = true
    }

    // ---- LocationListener（仅回退路径使用）----

    override fun onLocationChanged(location: Location) = showLocation(location)

    override fun onProviderEnabled(provider: String) {
        if (_binding != null && provider == LocationManager.GPS_PROVIDER) {
            binding.status.text = getString(R.string.gps_waiting)
        }
    }

    override fun onProviderDisabled(provider: String) {
        if (_binding != null && provider == LocationManager.GPS_PROVIDER) {
            binding.status.text = getString(R.string.gps_disabled)
        }
    }

    @Deprecated("Deprecated in API 29, 旧设备仍会回调")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
        // 不需要处理
    }
}
