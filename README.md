<!-- SPDX-FileCopyrightText: 2026 ybblab -->
<!-- SPDX-License-Identifier: Apache-2.0 -->

<div align="center">

<img src="design/logo-mark.svg" alt="DD远程" width="84" />

# DD远程


随时随地，在电脑、平板或另一部手机上使用 Android 手机里的应用。<br />
无需 Root · 不占 VPN · 没有服务器

[下载](https://github.com/ybblab/DD-Remote/releases) · [官网](https://dd-remote.ybblab.com)

[![License](https://img.shields.io/badge/license-Apache--2.0-2563EB?style=flat-square)](LICENSE)
![Host](https://img.shields.io/badge/host-Android_13%2B-22A06B?style=flat-square)
![Controller](https://img.shields.io/badge/controller-macOS_%C2%B7_Windows_%C2%B7_Linux_%C2%B7_Android_%C2%B7_iOS-16181D?style=flat-square)

**简体中文** · [English](docs/readme/README.en.md) · [日本語](docs/readme/README.ja.md) · [한국어](docs/readme/README.ko.md) · [Español](docs/readme/README.es.md) · [Deutsch](docs/readme/README.de.md) · [Français](docs/readme/README.fr.md) · [हिन्दी](docs/readme/README.hi.md) · [Bahasa Indonesia](docs/readme/README.id.md) · [Português (Brasil)](docs/readme/README.pt-BR.md) · [Русский](docs/readme/README.ru.md)

<br />

<img src="assets/images/host-home.zh.png" width="250" alt="Android 被控端" />&nbsp;&nbsp;&nbsp;&nbsp;<img src="assets/images/controller-home.zh.png" width="250" alt="控制端里的虚拟桌面" />

</div>

## 特性

- **锁屏远程**：应用运行在独立虚拟屏幕，实体屏幕不亮、不外放
- **免 Root**：无线调试、网络调试、Shizuku、Root 任选其一
- **只开允许的应用**：未勾选的应用不传画面，也不接受点击
- **就近直连**：同一 Wi‑Fi 局域网直连，跨网 WebRTC 点对点，加密中转兜底
- **零服务器**：内置 Tailscale，无需另装、不占 VPN，也没有 DD远程账号
- **五端一致**：macOS、Windows、Linux、Android、iOS 共用一套界面

## 工作原理

<p align="center"><img src="assets/images/how-it-works.zh.svg" width="880" alt="控制端与 Android 端之间的操作路线和画面路线" /></p>

<p align="center"><img src="assets/images/network-paths.zh.svg" width="880" alt="同一 Wi‑Fi 直连、远程点对点直连、加密中转保底三条线路" /></p>

被控端以 Android shell 身份运行引擎，创建虚拟屏幕、硬件编码画面并注入输入。Tailscale 只负责让两端找到彼此，画面在设备之间直接加密传输。详见[架构说明](docs/zh-CN/remote.md)。

## 安全

- 配对需核对安全校验码、输入一次性配对码，并通过访问密码
- 密码连续输错 5 次，自动移除该控制端
- 远程期间手机常驻通知，一键断开；关掉通知即停止远程
- 连接与敏感权限记录加密保存在手机本机，不可删改

漏洞请按 [SECURITY.md](SECURITY.md) 私下报告。

## 开始

1. 从 [Releases](https://github.com/ybblab/DD-Remote/releases) 下载 Host 和 Controller。被控设备装 `Host`（Android 13+），操作设备装 `Controller`。新版 Android APK 需要 64 位 Android 系统。
2. 按[官网指南](https://dd-remote.ybblab.com/download/)完成授权与配对（iOS 需[自签安装](docs/zh-CN/ios-install.md)）

## 构建

```sh
scripts/build-tsnet.sh                                    # 内置 Tailscale
host/android/gradlew -p host/android :app:assembleDebug   # Android 被控端
scripts/build-macos.sh                                    # macOS 控制端
```

其他平台与测试见[源码构建](docs/zh-CN/build.md)。

```
host/android/       被控端：应用、引擎、虚拟桌面、内置 Tailscale
controller/web/     所有控制端共用的控制页面
controller/core/    共用 Go 核心
controller/*/       各平台窗口外壳
design/             标志与共用样式
```

## 参与

欢迎 Issue 和 PR，开始前请读[贡献指南](CONTRIBUTING.md)。版本变化见[更新日志](docs/zh-CN/CHANGELOG.md)。

## 许可证

[Apache-2.0](LICENSE) · [第三方声明](NOTICE)

Tailscale 是 Tailscale Inc. 的商标，本项目与其无关联。
