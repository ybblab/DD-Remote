<!-- SPDX-FileCopyrightText: 2026 ybblab -->
<!-- SPDX-License-Identifier: Apache-2.0 -->

# Build from source

[简体中文](../zh-CN/build.md) · [Back to README](../../README.md)

Run these commands from the repository root. The Go modules specify the toolchain version in their `go.mod` files. The build copies the shared pages and assets from `controller/web/` and `design/`.

| Target | Requirements | Build command |
| --- | --- | --- |
| Android Host | JDK 17, Android SDK 35, NDK 28.2.13676358, CMake 3.22.1, Go | `scripts/build-tsnet.sh`, then `host/android/gradlew -p host/android :app:assembleDebug` |
| Android Controller | JDK 17, Android SDK 35, NDK 28.2.13676358, Go | `scripts/build-android-controller.sh debug` |
| macOS Controller | macOS, Xcode tools, Go | `scripts/build-macos.sh` |
| iOS Simulator Controller | macOS, Xcode, iOS Simulator SDK, Go | `scripts/build-ios.sh simulator` |
| iOS device Controller | macOS, Xcode, iOS SDK, Go | [Sign and install on a device](ios-install.md#sign-and-install-with-xcode-on-a-mac) |
| Windows Controller | Go, .NET 10 SDK | `scripts/build-windows.sh x64` |
| Linux Controller | Linux, Go, a C compiler, pkg-config, GTK 3 and WebKitGTK 4.1 development packages | `scripts/build-linux.sh` |

The Android builds use the Gradle Wrapper. Set `ANDROID_HOME` or point the project's local `local.properties` at the installed SDK. Android APKs are under the corresponding module's `app/build/outputs/apk/`. Other local controller builds are under `build/`.

New Android Host and Controller APKs include `arm64-v8a` and `x86_64`. Android systems that only run 32-bit apps cannot install or upgrade to these APKs.

```sh
(cd controller/core && go vet ./...)
```

### Experimental Android 12 Host

Regular builds still require Android 13. To try Android 12 or 12L (API 31 or 32), build both the embedded Tailscale helper and the Host in the same environment.

```sh
(
  export DDREMOTE_ANDROID12=1
  scripts/build-tsnet.sh
  host/android/gradlew -p host/android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
)
```

Keep the phone awake and unlocked on Android 12. The virtual display shares the phone's power group, and Android cannot target input events to a UID. See the [security limitations](../../SECURITY.md#android-12) before use. To switch back, rerun both commands in the Host row above with `DDREMOTE_ANDROID12` unset.

GitHub Actions packages official distributions from the public release tag with `scripts/dist.sh`. Get the packages and checksums from [GitHub Releases](https://github.com/ybblab/DD-Remote/releases). The iOS IPA requires [self-signing](ios-install.md).

### Updating the desktop controller manually

The self-signed macOS `0.2.0` app requires a manual update. If the macOS or Windows controller cannot verify an update's publisher in the app, download the installer for your platform from [GitHub Releases](https://github.com/ybblab/DD-Remote/releases) and check it against `SHA256SUMS` from the same release. Quit DD-Remote. On macOS, open the DMG and drag the app into Applications to replace the old copy. On Windows, run the downloaded installer to upgrade in place.
