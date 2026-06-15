package com.zsyhh.altimeter

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.zsyhh.altimeter.databinding.ActivityPressureTableBinding

/**
 * 气压高度对照表：拖动滑块在 0–20000 m 之间取值，
 * 实时显示该高度对应的国际标准大气（ISA）标准气压。
 *
 * 采用 ISA 分层模型，保证全程（含同温层）准确：
 *  - 对流层（0–11 km）：温度按 6.5 ℃/km 递减，气压按幂律下降；
 *  - 同温层下部（11–20 km）：温度恒为 216.65 K，气压按指数下降。
 */
class PressureTableActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPressureTableBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPressureTableBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        // 滑块气泡显示整数高度（米）
        binding.altitudeSlider.setLabelFormatter { value ->
            getString(R.string.pt_slider_label, value.toInt())
        }
        binding.altitudeSlider.addOnChangeListener { _, value, _ ->
            updateReadout(value.toDouble())
        }
        updateReadout(binding.altitudeSlider.value.toDouble())
    }

    private fun updateReadout(altitudeM: Double) {
        val h = altitudeM.coerceIn(0.0, 20000.0)
        binding.altitudeValue.text = h.toInt().toString()
        binding.pressureValue.text =
            getString(R.string.pt_pressure_value, standardPressureHpa(h))
    }

    /** 给定海拔（米）返回 ISA 标准气压（hPa）。 */
    private fun standardPressureHpa(altitudeM: Double): Double {
        val p0 = 1013.25        // 海平面标准气压 hPa
        val t0 = 288.15         // 海平面标准温度 K
        val l = 0.0065          // 对流层温度递减率 K/m
        val g = 9.80665         // 重力加速度 m/s^2
        val m = 0.0289644       // 干空气摩尔质量 kg/mol
        val r = 8.3144598       // 通用气体常数 J/(mol·K)
        val h1 = 11000.0        // 对流层顶高度 m
        val expo = g * m / (r * l)               // ≈ 5.2559
        return if (altitudeM <= h1) {
            p0 * Math.pow(1.0 - l * altitudeM / t0, expo)
        } else {
            val t11 = t0 - l * h1                // 同温层温度 216.65 K
            val p11 = p0 * Math.pow(1.0 - l * h1 / t0, expo)
            p11 * Math.exp(-g * m * (altitudeM - h1) / (r * t11))
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
