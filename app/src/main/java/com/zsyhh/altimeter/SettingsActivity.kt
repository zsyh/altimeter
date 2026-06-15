package com.zsyhh.altimeter

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.zsyhh.altimeter.databinding.ActivitySettingsBinding

/**
 * 设置页：
 *  - 修正海压（QNH）：把气压换算成海拔高度，默认 1013.25 hPa；
 *  - GPS 定位开关：A-GPS 融合加速、后台持续定位。
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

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

        setupGpsSwitches()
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

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
