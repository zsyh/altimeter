package com.zsyhh.altimeter

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.zsyhh.altimeter.databinding.FragmentBarometerBinding

/**
 * 气压高度页：仅使用手机内置气压传感器（TYPE_PRESSURE）。
 * 显示实时气压（hPa），并依据设置中的“修正海压（QNH）”把气压换算成海拔高度（米）。
 */
class BarometerFragment : Fragment(), SensorEventListener {

    private var _binding: FragmentBarometerBinding? = null
    private val binding get() = _binding!!

    private var sensorManager: SensorManager? = null
    private var pressureSensor: Sensor? = null

    private var qnh = Prefs.DEFAULT_QNH

    // 气压读数较抖动，使用指数低通滤波平滑显示，alpha 越小越平滑
    private var smoothedPressure = Float.NaN
    private val alpha = 0.15f

    // 垂直速度：每约 1 秒用高度变化量计算一次变化率，再做轻度平滑，抑制气压抖动
    private var rateWindowTs = 0L
    private var rateWindowAlt = 0f
    private var verticalSpeed = 0f
    private var vsInitialized = false
    private val vsAlpha = 0.4f

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBarometerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sensorManager = requireContext().getSystemService(Context.SENSOR_SERVICE) as SensorManager
        pressureSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE)

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(requireContext(), SettingsActivity::class.java))
        }
        binding.btnPressureTable.setOnClickListener {
            startActivity(Intent(requireContext(), PressureTableActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        // 每次回到页面时重新读取最新的 QNH 设置
        qnh = Prefs.getQnh(requireContext())
        binding.qnhValue.text = getString(R.string.qnh_format, qnh)

        val sensor = pressureSensor
        if (sensor == null) {
            // 设备没有气压传感器
            binding.altitudeValue.text = getString(R.string.value_dash)
            binding.pressureValue.text = getString(R.string.no_barometer)
            binding.vspeedValue.text = getString(R.string.value_dash)
            binding.hint.text = getString(R.string.no_barometer_hint)
        } else {
            smoothedPressure = Float.NaN
            // 重置垂直速度计算状态
            rateWindowTs = 0L
            vsInitialized = false
            binding.vspeedValue.text = getString(R.string.value_dash)
            binding.hint.text = getString(R.string.barometer_hint)
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_PRESSURE) return
        if (_binding == null) return

        val pressure = event.values[0] // 单位 hPa（毫巴）
        smoothedPressure = if (smoothedPressure.isNaN()) {
            pressure
        } else {
            smoothedPressure + alpha * (pressure - smoothedPressure)
        }

        // 使用标准气压公式：h = 44330 * (1 - (p/p0)^(1/5.255))
        val altitude = SensorManager.getAltitude(qnh, smoothedPressure)

        binding.pressureValue.text = getString(R.string.pressure_format, smoothedPressure)
        binding.altitudeValue.text = getString(R.string.altitude_format, altitude)

        // 垂直速度：每满约 1 秒用该窗口的高度变化量算一次速率
        val ts = event.timestamp // 纳秒（自启动）
        if (rateWindowTs == 0L) {
            rateWindowTs = ts
            rateWindowAlt = altitude
        } else {
            val dt = (ts - rateWindowTs) / 1_000_000_000f
            if (dt >= 1.0f) {
                val rate = (altitude - rateWindowAlt) / dt
                verticalSpeed =
                    if (vsInitialized) verticalSpeed + vsAlpha * (rate - verticalSpeed) else rate
                vsInitialized = true
                rateWindowTs = ts
                rateWindowAlt = altitude
                binding.vspeedValue.text = getString(R.string.vspeed_format, verticalSpeed)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // 不需要处理
    }
}
