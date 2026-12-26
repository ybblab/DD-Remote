<!-- SPDX-FileCopyrightText: 2026 ybblab -->
<!-- SPDX-License-Identifier: Apache-2.0 -->

# 用 Tailcat 配对 Mac 和 Android 手机

[返回 README](../../README.md) · [连接方式与使用边界](remote.md)

使用 DD远程的 Tailcat 免登录方式，可以在不同网络上的 Mac 和 Android 手机之间配对。先按[下载与安装说明](../../README.md#下载与安装)在手机上安装 **Android 被控端**，在 Mac 上安装 **macOS 控制端**。本文使用 DD远程 0.4.1 的中文界面，以小米 14 Ultra 为例。系统设置和授权弹窗的名称可能因机型而异。

## 1. 在 Android 手机上完成首次设置

已完成设置的手机可以从[第二步](#2-在手机上生成一次性邀请)开始。首次设置前，请让两端接入互联网。使用无线调试授权时，手机本身需连接 Wi‑Fi，Mac 可以接入另一网络。

1. 打开手机上的 DD远程，点「开始设置」，在「授权这台手机」选择「无线调试」。如果无线调试尚未开启，按引导开启开发者选项，再到系统「开发者选项 → 无线调试」开启开关，返回 DD远程继续。小米手机的开发者选项入口和版本号名称可能与其他 Android 手机不同。
2. 选择「通知栏配对」，点「开始配对」。系统询问是否允许通知时，点「允许」或「始终允许」。通知还用于显示远程控制正在运行，并提供停止入口。
3. 在系统「无线调试」中点「输入配对码配对设备」，保持系统弹窗打开。下拉通知栏，展开 DD远程的配对通知，点「输入配对码」，填入系统显示的 **6 位数字**并发送。通知显示「配对成功」后，返回 DD远程点「下一步」。[查看通知栏配对码输入框](#常见情况)。

<details>
<summary>查看首次启动、无线调试和通知栏授权截图</summary>

**图 01 · Android 首次启动和开始设置**\
![Android 首次启动和开始设置](../../assets/images/tailcat-pairing/01-android-welcome.png)

**图 02 · Android 选择无线调试授权**\
![Android 选择无线调试授权](../../assets/images/tailcat-pairing/02-android-authorization.png)

**图 03 · Android 系统无线调试开关**\
![Android 系统无线调试开关](../../assets/images/tailcat-pairing/03-android-wireless-debugging.png)

**图 04 · Android 选择通知栏配对**\
![Android 选择通知栏配对](../../assets/images/tailcat-pairing/04-android-pairing-method.png)

**图 05 · Android 通知栏配对引导**\
![Android 通知栏配对引导](../../assets/images/tailcat-pairing/05-android-notification-guide.png)

**图 06 · Android 系统通知权限提示**\
![Android 系统通知权限提示](../../assets/images/tailcat-pairing/06-android-notification-permission.png)

**图 07 · 开发者选项中的无线调试入口**\
![开发者选项中的无线调试入口](../../assets/images/tailcat-pairing/07-android-open-wireless-debugging.png)

**图 08 · 无线调试中的配对码入口**\
![无线调试中的配对码入口](../../assets/images/tailcat-pairing/08-android-wireless-pair-entry.png)

**图 09 · Android 系统显示六位无线调试配对码的位置**\
![Android 系统显示六位无线调试配对码的位置](../../assets/images/tailcat-pairing/09-android-system-pair-code.png)

**图 10 · 手机通知显示无线调试配对成功**\
![手机通知显示无线调试配对成功](../../assets/images/tailcat-pairing/10-android-pairing-success-notification.png)

**图 11 · 手机已完成授权，可以进入下一步**\
![手机已完成授权，可以进入下一步](../../assets/images/tailcat-pairing/11-android-authorized.png)

</details>

4. 在「选择连接方式」中点「免登录」，打开「开启 Tailcat 跨网」，点「完成」，再点「下一步」。
5. 设置 DD远程的访问密码，按手机提示用指纹或锁屏凭据验证机主身份。后续在 Mac 上用这个访问密码解锁。在「开启安全通知」点「下一步」。到「准备就绪」后，可先在「允许的应用」中打开计算器，返回再点「完成设置」。

<details>
<summary>查看连接方式、访问密码和完成设置截图</summary>

**图 12 · Android 选择免登录连接方式**\
![Android 选择免登录连接方式](../../assets/images/tailcat-pairing/12-android-connection-method.png)

**图 13 · Android 已开启 Tailcat 跨网**\
![Android 已开启 Tailcat 跨网](../../assets/images/tailcat-pairing/13-android-tailcat-enabled.png)

**图 14 · Android 设置 DD 远程访问密码**\
![Android 设置 DD 远程访问密码](../../assets/images/tailcat-pairing/14-android-set-access-password.png)

**图 15 · Android 安全通知步骤**\
![Android 安全通知步骤](../../assets/images/tailcat-pairing/15-android-safety-notifications.png)

**图 16 · 只开放计算器作为远程测试应用**\
![只开放计算器作为远程测试应用](../../assets/images/tailcat-pairing/16-android-allow-calculator.png)

**图 17 · Android 确认已选应用并完成设置**\
![Android 确认已选应用并完成设置](../../assets/images/tailcat-pairing/17-android-finish-setup.png)

</details>

## 2. 在手机上生成一次性邀请

1. 检查 Android 首页显示「远程控制运行中」。点「添加设备 → 使用 Tailcat 免登录」。首次设置结束后如果直接进入「添加设备」，从这里继续。
2. 按手机提示验证机主身份，进入「邀请控制端」，点「生成一次性邀请」。保留邀请页面，并在邀请有效的 **3 分钟内**完成配对。也可以切到「邀请码」标签，复制完整邀请码并通过自己控制的方式传到 Mac。

<details>
<summary>查看被控端运行、添加设备和机主验证后的邀请截图</summary>

**图 18 · Android 首页显示远程控制运行中**\
![Android 首页显示远程控制运行中](../../assets/images/tailcat-pairing/18-android-host-running.png)

**图 19 · Android 添加设备并选择 Tailcat 免登录**\
![Android 添加设备并选择 Tailcat 免登录](../../assets/images/tailcat-pairing/19-android-add-device.png)

**图 20 · Android 生成一次性邀请的入口**\
![Android 生成一次性邀请的入口](../../assets/images/tailcat-pairing/20-android-create-invitation.png)

**图 21 · Android 等待控制端扫码，二维码已遮挡**\
![Android 等待控制端扫码，二维码已遮挡](../../assets/images/tailcat-pairing/21-android-invitation-qr.png)

**图 22 · Android 邀请码标签和复制入口，邀请码已遮挡**\
![Android 邀请码标签和复制入口，邀请码已遮挡](../../assets/images/tailcat-pairing/22-android-invitation-text.png)

</details>

## 3. 在 Mac 发起配对，在手机确认

1. 在 Mac 的 DD远程中点「添加设备 → 使用 Tailcat 免登录」。选择「扫描二维码」。可以用「打开摄像头」扫描手机上的码，或把图片安全地传到 Mac，再选「从图片识别」。用邀请码时，改选「粘贴邀请码」，粘贴完整的长邀请码并点「配对」。
2. Mac 显示「等待 Android 设备确认」时，在手机上核对申请配对的控制端。逐组比对两端显示的**配对校验码**。只有设备与校验码均符合预期时，才在手机上点「一致，允许配对」。意外收到的请求可直接结束配对，再按需要生成新邀请。
3. 配对完成后，手机会显示「控制端已配对」。在 Mac 选择这台手机并连接，输入第一步设置的 DD远程访问密码，点「解锁」。首次解锁后可按需开启「本机验证」，也可以点「暂不开启」。

<details>
<summary>查看 Mac 首页、连接方式和邀请码输入截图</summary>

**图 23 · Mac 我的设备首页**\
![Mac 我的设备首页](../../assets/images/tailcat-pairing/23-mac-empty.png)

**图 24 · Mac 跨网连接菜单中的 Tailcat 选项**\
![Mac 跨网连接菜单中的 Tailcat 选项](../../assets/images/tailcat-pairing/24-mac-connection-method.png)

**图 25 · Mac 扫描二维码或从图片识别**\
![Mac 扫描二维码或从图片识别](../../assets/images/tailcat-pairing/25-mac-qr-import.png)

**图 26 · Mac 粘贴完整邀请码的可选入口**\
![Mac 粘贴完整邀请码的可选入口](../../assets/images/tailcat-pairing/26-mac-paste-option.png)

</details>

**图 27 · Mac 等待 Android 确认，校验码已遮挡**\
![Mac 等待 Android 确认，校验码已遮挡](../../assets/images/tailcat-pairing/27-mac-confirmation.png)

**图 28 · Android 核对校验码并允许配对，校验码已遮挡**\
![Android 核对校验码并允许配对，校验码已遮挡](../../assets/images/tailcat-pairing/28-android-confirmation.png)

**图 29 · Mac 设备列表出现已配对的 Android 手机**\
![Mac 设备列表出现已配对的 Android 手机](../../assets/images/tailcat-pairing/29-mac-paired.png)

**图 30 · Mac 访问密码解锁界面**\
![Mac 访问密码解锁界面](../../assets/images/tailcat-pairing/30-mac-unlock.png)

**图 31 · Mac 首次解锁后的可选本机验证提示**\
![Mac 首次解锁后的可选本机验证提示](../../assets/images/tailcat-pairing/31-mac-local-verification-option.png)

## 4. 验证跨网画面和控制

1. 在两端处于不同网络时，查看 Mac 底部的连接状态。应用可能显示「互联网直连」，也可能显示经 Tailcat 的线路。初次通过中继建立联系后，状态可能随实际使用的线路变化。
2. 等待 Mac 显示手机的虚拟屏幕。如果出现应用桌面引导，可以点「开始使用」。从虚拟桌面打开允许的测试应用。看到计算器画面后，点击 Mac 工具栏的「桌面」，确认手机的虚拟屏幕回到桌面。这样可以同时验证画面传输和远程输入。

<details>
<summary>查看实际线路、虚拟桌面和远程操作截图</summary>

**图 32 · Mac 设置页显示互联网直连**\
![Mac 设置页显示互联网直连](../../assets/images/tailcat-pairing/32-mac-settings-route.png)

**图 33 · Mac 首次进入虚拟桌面时显示允许应用和独立屏幕的引导**\
![Mac 首次进入虚拟桌面时显示允许应用和独立屏幕的引导](../../assets/images/tailcat-pairing/33-mac-virtual-desktop-guide.png)

**图 34 · Mac 显示从 Android 虚拟屏幕传回的计算器画面**\
![Mac 显示从 Android 虚拟屏幕传回的计算器画面](../../assets/images/tailcat-pairing/34-mac-remote-control.png)

**图 35 · Android 首页显示 Mac 正在远程使用**\
![Android 首页显示 Mac 正在远程使用](../../assets/images/tailcat-pairing/35-android-active-session.png)

**图 36 · 从 Mac 点击桌面后，Android 虚拟屏幕回到应用桌面**\
![从 Mac 点击桌面后，Android 虚拟屏幕回到应用桌面](../../assets/images/tailcat-pairing/36-mac-returned-home.png)

</details>

## 常见情况

| 现象 | 处理方式 |
| --- | --- |
| 手机找不到无线调试配对服务 | 确认手机仍连接 Wi‑Fi、无线调试已开启，使用新的 6 位码重试，发出通知回复后等系统配对完成再关闭弹窗。 |
| Mac 提示邀请无效、超时或无法联系手机 | 检查两端能访问互联网。让手机保持在邀请页。邀请过期、被取消或手机切换网络后，从手机生成新邀请。 |
| Mac 和手机的校验码不一致 | 取消这次请求，确认邀请来自目标手机并重新开始。 |
| 显示已配对，仍无法解锁 | 输入 DD远程访问密码。忘记时在手机端通过系统身份验证更改。连续输错可能需要重新配对。 |
| 已解锁，但暂时没有画面 | 检查手机上的「远程控制」是否仍开启、通知许可是否有效、无线调试授权是否正常。手机在恢复虚拟屏幕时，等待恢复提示结束后再试。 |
| 手机已经配对，想停止或撤销访问 | 可从 Android 首页或常驻通知停止远程控制；要取消该 Mac 的配对，可在 Android 首页打开对应设备并移除。 |

<details>
<summary>查看授权重试和邀请过期时的界面</summary>

以下两张通知截图来自无线调试重试，展示通知中「输入配对码」的位置和输入框。

**图 37 · 无线调试配对通知上的输入配对码按钮**\
![无线调试配对通知上的输入配对码按钮](../../assets/images/tailcat-pairing/37-android-pairing-notification.png)

**图 38 · 无线调试通知展开后的配对码输入框**\
![无线调试通知展开后的配对码输入框](../../assets/images/tailcat-pairing/38-android-notification-code-entry.png)

**图 39 · Tailcat 邀请过期后可重新生成**\
![Tailcat 邀请过期后可重新生成](../../assets/images/tailcat-pairing/39-android-expired.png)

</details>

无线调试的 **6 位数字**用于手机系统授权，**Tailcat 长邀请码或二维码**用于发起跨网配对，**配对校验码**用于两端比对，**访问密码**用于连接解锁。截图中的一次性码、可用二维码和地址均已遮挡。
