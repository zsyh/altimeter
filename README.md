# 高度表 (Altimeter)

一个纯原生 Android 应用，包含三个页面：

| 页面 | 功能 |
| --- | --- |
| **气压高度** | 仅使用手机内置气压传感器，显示实时气压（hPa）并按修正海压换算出海拔高度（米）。 |
| **GPS 高度** | 使用系统 `LocationManager`（不依赖 Google Play 服务），显示经度、纬度、GPS 高度、精度等。 |
| **指南针** | 优先用旋转矢量传感器，缺失时回退到加速度计 + 磁力计，显示磁北方向。 |

气压高度页配套一个**设置页面**，可输入“修正海压（QNH）”，默认 `1013.25 hPa`（国际标准大气）。

- 包名 / applicationId：`com.zsyhh.altimeter`
- 语言：Kotlin　|　UI：View + ViewBinding + Material 3
- minSdk 24　/　targetSdk 34　/　compileSdk 34

## 构建

本仓库已包含 Gradle Wrapper，推荐两种方式：

**方式一：Android Studio（最简单）**
1. 用 Android Studio（Koala/2024.1 或更新版本，自带 JDK 17）打开本目录。
2. 等待 Gradle Sync 完成后，直接运行到真机。

**方式二：命令行**
需要本机有 JDK 17 与 Android SDK（platform-34、build-tools），并在 `local.properties` 指定 SDK 路径：
```
sdk.dir=/path/to/Android/Sdk
```
然后：
```bash
./gradlew assembleDebug        # 生成 app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug         # 连接真机后安装
```

## 技术说明 / 注意事项

- **请用真机测试**：模拟器通常没有气压计和磁力计，气压高度页与指南针页只能在真机上正常工作（应用会对缺少传感器的情况做降级提示）。
- **海拔换算公式**：使用 `SensorManager.getAltitude(qnh, pressure)`，即
  `h = 44330 × (1 − (p / p0)^(1/5.255))`。`p0` 为设置中的修正海压。
- **默认海压取 1013.25 hPa**：这是国际标准大气（ISA）的精确值，也是 `SensorManager.PRESSURE_STANDARD_ATMOSPHERE`。如果你希望默认就是整数 `1013`，改 `Prefs.DEFAULT_QNH` 即可；运行时也能在设置页随时修改为当地机场/气象台发布的海压以提高准确度。
- **GPS 高度是椭球高（WGS-84）**，与“海拔（平均海平面 MSL）”可能相差数十米，这是 GPS 原始高度的固有特性。
- **指南针显示磁北**（非真北），并已按屏幕方向做坐标系重映射，横竖屏均可用；使用时请远离金属与强磁场。
- 定位权限为运行时申请；未授权时 GPS 页面会显示“授予定位权限”按钮。
