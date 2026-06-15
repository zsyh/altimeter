# scripts/ — 本机构建与分发脚本

工程的命令行构建/分发辅助脚本。**机器相关的绝对路径**（JDK/SDK/Gradle 位置、代理端口）
全部集中在 `local.env`（已 gitignore）；脚本本身可移植，工程路径由脚本自身位置推导。

> 这些脚本是给「命令行从零编译」用的。用 Android Studio 打开本工程则不需要它们，
> Studio 自带 JDK/Gradle，只需 `local.properties` 指向 SDK。

## 文件
| 文件 | 作用 | 是否提交 |
|---|---|---|
| `local.env.example` | 机器路径模板 | ✅ |
| `local.env` | 本机实际路径（私有） | ❌ gitignore |
| `build.sh` | 编译 APK：`build.sh [debug\|release\|both]` | ✅ |
| `serve-apk.py` | HTTP 提供 APK 下载：`serve-apk.py [DIR] [PORT]` | ✅ |
| `bridge.py` | HTTP→SOCKS5h 代理桥（被墙仓库远程 DNS 下载） | ✅ |
| `setup-toolchain.sh` | 一次性安装 JDK/SDK/Gradle | ✅ |

## 用法
```bash
cp scripts/local.env.example scripts/local.env   # 首次：填好本机路径
scripts/build.sh both                            # 编 debug+release（按需自动起代理桥）
scripts/serve-apk.py app/build/outputs/apk 8002  # 0.0.0.0:8002 提供下载
```

## 说明
- **依赖下载走代理**：本机仓库被墙，`build.sh` 在 `BRIDGE_PORT` 非空且端口未监听时会自动起
  `bridge.py`（把域名交 SOCKS5 远程解析，绕过 DNS 污染），构建结束自动关闭。真正的代理开关
  写在 `$GRADLE_USER_HOME/gradle.properties` 的 `systemProp.https.proxyHost`。
- **release 签名**：凭据在工程根 `keystore.properties`（gitignore），keystore 文件本体放在工程外。
- 不需要代理的环境：把 `local.env` 里 `BRIDGE_PORT` 留空即可。
