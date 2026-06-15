package com.zsyhh.altimeter

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.zsyhh.altimeter.databinding.ActivitySettingsBinding
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 设置页：
 *  - 修正海压（QNH）：把气压换算成海拔高度，默认 1013.25 hPa；可联网按当前位置校准；
 *  - GPS 定位开关：A-GPS 融合加速、后台持续定位。
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    // 联网校准用：当前定位
    private var fusedClient: FusedLocationProviderClient? = null
    private var useFused = false
    private val bgExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private val locationPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (granted && binding.bgSwitch.isChecked) {
                enableBgService()
            } else if (!granted) {
                binding.bgSwitch.isChecked = false
                Toast.makeText(this, R.string.need_location_permission, Toast.LENGTH_SHORT).show()
            }
        }

    private val calibratePermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (granted) {
                startCalibration()
            } else {
                Toast.makeText(this, R.string.need_location_permission, Toast.LENGTH_SHORT).show()
            }
        }

    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 不影响服务运行 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.qnhInput.setText(formatQnh(Prefs.getQnh(this)))
        binding.qnhInputLayout.helperText = getString(
            R.string.qnh_range_hint,
            Prefs.MIN_QNH.toInt(),
            Prefs.MAX_QNH.toInt()
        )

        binding.btnSave.setOnClickListener { save() }
        binding.btnReset.setOnClickListener {
            binding.qnhInput.setText(formatQnh(Prefs.DEFAULT_QNH))
            binding.qnhInputLayout.error = null
        }

        setupCalibration()
        setupSmoothing()
        setupGpsSwitches()
    }

    // ---- 垂直速度平滑：回归窗口滑块（拖动即时保存，回到对应页面 onResume 生效）----

    private fun setupSmoothing() {
        val baro = binding.baroWindowSlider
        baro.valueFrom = Prefs.MIN_BARO_WINDOW
        baro.valueTo = Prefs.MAX_BARO_WINDOW
        baro.value = Prefs.getBaroWindow(this)
        baro.setLabelFormatter { getString(R.string.window_slider_value, it) }
        binding.baroWindowLabel.text = getString(R.string.baro_window_label, baro.value)
        baro.addOnChangeListener { _, value, _ ->
            Prefs.setBaroWindow(this, value)
            binding.baroWindowLabel.text = getString(R.string.baro_window_label, value)
        }

        val gps = binding.gpsWindowSlider
        gps.valueFrom = Prefs.MIN_GPS_WINDOW
        gps.valueTo = Prefs.MAX_GPS_WINDOW
        gps.value = Prefs.getGpsWindow(this)
        gps.setLabelFormatter { getString(R.string.window_slider_value, it) }
        binding.gpsWindowLabel.text = getString(R.string.gps_window_label, gps.value)
        gps.addOnChangeListener { _, value, _ ->
            Prefs.setGpsWindow(this, value)
            binding.gpsWindowLabel.text = getString(R.string.gps_window_label, value)
        }
    }

    // ---- 联网校准修正海压 ----

    private fun setupCalibration() {
        useFused = GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(this) == ConnectionResult.SUCCESS
        if (useFused) {
            fusedClient = LocationServices.getFusedLocationProviderClient(this)
        }
        binding.btnCalibrate.setOnClickListener { startCalibration() }
    }

    private fun startCalibration() {
        if (!hasLocationPermission()) {
            calibratePermLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            return
        }
        setCalibrating(true)
        requestLocation { location ->
            if (location == null) {
                setCalibrating(false)
                Toast.makeText(this, R.string.calibrate_fail_location, Toast.LENGTH_LONG).show()
                return@requestLocation
            }
            bgExecutor.execute {
                val result = runCatching {
                    QnhCalibration.fetchSeaLevelPressureHpa(location.latitude, location.longitude)
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    setCalibrating(false)
                    val qnh = result.getOrNull()
                    when {
                        qnh == null ->
                            Toast.makeText(this, R.string.calibrate_fail_network, Toast.LENGTH_LONG)
                                .show()
                        qnh < Prefs.MIN_QNH || qnh > Prefs.MAX_QNH ->
                            Toast.makeText(this, R.string.calibrate_fail_data, Toast.LENGTH_LONG)
                                .show()
                        else -> {
                            binding.qnhInput.setText(formatQnh(qnh))
                            binding.qnhInputLayout.error = null
                            Prefs.setQnh(this, qnh)
                            Toast.makeText(
                                this,
                                getString(R.string.calibrate_success, qnh),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission") // 调用前已 hasLocationPermission() 校验，并 try/catch SecurityException
    private fun requestLocation(callback: (Location?) -> Unit) {
        try {
            val fc = fusedClient
            if (useFused && fc != null) {
                // 先用最近一次定位（秒回）；没有再请求一次当前定位
                fc.lastLocation.addOnSuccessListener { last ->
                    if (last != null) {
                        callback(last)
                    } else {
                        fc.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                            .addOnSuccessListener { callback(it) }
                            .addOnFailureListener { callback(null) }
                    }
                }.addOnFailureListener { callback(null) }
            } else {
                val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                val loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                callback(loc)
            }
        } catch (e: SecurityException) {
            callback(null)
        }
    }

    private fun setCalibrating(active: Boolean) {
        binding.btnCalibrate.isEnabled = !active
        binding.btnCalibrate.setText(if (active) R.string.calibrating else R.string.btn_calibrate)
    }

    private fun setupGpsSwitches() {
        // 先设初值再挂监听，避免初始化误触发
        binding.agpsSwitch.isChecked = Prefs.isAgpsEnabled(this)
        binding.agpsSwitch.setOnCheckedChangeListener { _, checked ->
            Prefs.setAgpsEnabled(this, checked)
            // 若后台服务正在运行，重启以应用新的 A-GPS 模式
            if (Prefs.isBgLocationEnabled(this)) {
                stopService(Intent(this, LocationService::class.java))
                ContextCompat.startForegroundService(
                    this, Intent(this, LocationService::class.java)
                )
            }
        }

        binding.bgSwitch.isChecked = Prefs.isBgLocationEnabled(this)
        binding.bgSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                if (!hasLocationPermission()) {
                    locationPermLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                    return@setOnCheckedChangeListener // 授权回调里再启用
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        this, Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                enableBgService()
            } else {
                Prefs.setBgLocationEnabled(this, false)
                stopService(Intent(this, LocationService::class.java))
            }
        }
    }

    private fun enableBgService() {
        Prefs.setBgLocationEnabled(this, true)
        ContextCompat.startForegroundService(this, Intent(this, LocationService::class.java))
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun save() {
        val text = binding.qnhInput.text?.toString()?.trim().orEmpty()
        val value = text.toFloatOrNull()
        if (value == null) {
            binding.qnhInputLayout.error = getString(R.string.qnh_invalid)
            return
        }
        if (value < Prefs.MIN_QNH || value > Prefs.MAX_QNH) {
            binding.qnhInputLayout.error = getString(
                R.string.qnh_out_of_range,
                Prefs.MIN_QNH.toInt(),
                Prefs.MAX_QNH.toInt()
            )
            return
        }
        binding.qnhInputLayout.error = null
        Prefs.setQnh(this, value)
        Toast.makeText(this, R.string.settings_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun formatQnh(value: Float): String = String.format("%.2f", value)

    override fun onDestroy() {
        super.onDestroy()
        bgExecutor.shutdownNow()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
