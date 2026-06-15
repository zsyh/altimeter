package com.zsyhh.altimeter

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.zsyhh.altimeter.databinding.ActivityMainBinding

/**
 * 应用主界面：顶部工具栏 + 底部三个标签（气压高度 / GPS 高度 / 指南针）。
 * 通过替换 Fragment 实现页面切换，标签切换时各页面会按正常生命周期注册/注销传感器。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_barometer -> switchTo(BarometerFragment(), R.string.tab_barometer)
                R.id.nav_gps -> switchTo(GpsFragment(), R.string.tab_gps)
                R.id.nav_compass -> switchTo(CompassFragment(), R.string.tab_compass)
                else -> return@setOnItemSelectedListener false
            }
            true
        }

        if (savedInstanceState == null) {
            // 首次进入默认显示气压高度页
            switchTo(BarometerFragment(), R.string.tab_barometer)
        } else {
            // 旋转等配置变更后，FragmentManager 会自动恢复 Fragment，这里只需恢复标题
            supportActionBar?.setTitle(titleFor(binding.bottomNav.selectedItemId))
        }

        maybeStartBgLocation()
    }

    /**
     * 若后台持续定位为开且已授权定位，则在 App 启动时(前台)拉起前台服务。
     * 这样应用更新 / 重启后重新打开 App 即可恢复后台定位
     * （安卓 12+ 不允许在后台或开机时自动启动「位置」类前台服务）。
     */
    private fun maybeStartBgLocation() {
        if (!Prefs.isBgLocationEnabled(this)) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            ContextCompat.startForegroundService(
                this, Intent(this, LocationService::class.java)
            )
        }
    }

    private fun switchTo(fragment: Fragment, @StringRes titleRes: Int) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
        supportActionBar?.setTitle(titleRes)
    }

    @StringRes
    private fun titleFor(itemId: Int): Int = when (itemId) {
        R.id.nav_gps -> R.string.tab_gps
        R.id.nav_compass -> R.string.tab_compass
        else -> R.string.tab_barometer
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        // 工具栏背景为主色，将设置图标染白以保证对比度
        val item = menu.findItem(R.id.action_settings)
        val icon = item?.icon?.mutate()
        icon?.setTint(Color.WHITE)
        item?.icon = icon
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_settings -> {
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }
        else -> super.onOptionsItemSelected(item)
    }
}
