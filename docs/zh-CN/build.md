<!-- SPDX-FileCopyrightText: 2026 ybblab -->
<!-- SPDX-License-Identifier: Apache-2.0 -->

# 从源码构建

[English](../en/build.md) · [返回 README](../../README.md)

所有命令均从仓库根目录运行。各 Go 模块的 `go.mod` 指定 Go 工具链版本。构建会将共用界面和资源从 `controller/web/`、`design/` 复制到相应应用。

| 目标 | 环境 | 构建命令 |
| --- | --- | --- |
| Android 被控端 | JDK 17、Android SDK 35、NDK 28.2.13676358、CMake 3.22.1、Go | `scripts/build-tsnet.sh`，再运行 `host/android/gradlew -p host/android :app:assembleDebug` |
| Android 控制端 | JDK 17、Android SDK 35、NDK 28.2.13676358、Go | `scripts/build-android-controller.sh debug` |
| macOS 控制端 | macOS、Xcode 工具、Go | `scripts/build-macos.sh` |
| iOS 模拟器控制端 | macOS、Xcode、iOS Simulator SDK、Go | `scripts/build-ios.sh simulator` |
| iOS 真机控制端 | macOS、Xcode、iOS SDK、Go | [真机签名与安装](ios-install.md#用-mac-的-xcode-签名并安装) |
| Windows 控制端 | Go、.NET 10 SDK | `scripts/build-windows.sh x64` |
| Linux 控制端 | Linux、Go、C 编译器、pkg-config、GTK 3 和 WebKitGTK 4.1 开发包 | `scripts/build-linux.sh` |

Android 构建使用 Gradle Wrapper。请配置 `ANDROID_HOME`，或在 Android 工程中使用本机的 `local.properties` 指向 SDK。安卓 APK 位于对应模块的 `app/build/outputs/apk/`，其他本地控制端产物位于 `build/`。

新版 Android 被控端和控制端 APK 提供 `arm64-v8a` 和 `x86_64`。仅支持 32 位应用的 Android 系统无法安装或升级到这些 APK。

```sh
(cd controller/core && go vet ./...)
```

### 试验性 Android 12 被控端

默认构建仍要求 Android 13。要试用 Android 12 或 12L（API 31、32），请在同一环境下编译内置 Tailscale 和被控端。

```sh
(
  export DDREMOTE_ANDROID12=1
  scripts/build-tsnet.sh
  host/android/gradlew -p host/android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
)
```

Android 12 上请保持手机亮屏并解锁。虚拟屏与手机共用电源组，系统也不支持按目标 UID 分发输入事件。使用前请阅读[安全限制](../../SECURITY.md#android-12)。切回默认构建时，请在未设置 `DDREMOTE_ANDROID12` 的环境下重新执行上表中的两条构建命令。

GitHub Actions 根据公开版本标签运行 `scripts/dist.sh`，生成正式安装包。安装包和校验值从 [GitHub Releases](https://github.com/ybblab/DD-Remote/releases) 下载。iOS IPA 需要[自签](ios-install.md)。

### 手动更新桌面控制端

macOS `0.2.0` 自签版需要手动更新。如果 macOS 或 Windows 控制端无法在应用内验证安装包的发布者，请从 [GitHub Releases](https://github.com/ybblab/DD-Remote/releases) 下载对应系统的安装包，并用同一版本的 `SHA256SUMS` 核对文件。关闭 DD远程 后，macOS 用户可打开 DMG 并将应用拖入「应用程序」替换旧版，Windows 用户可运行下载的安装程序覆盖安装。
