<!-- SPDX-FileCopyrightText: 2026 ybblab -->
<!-- SPDX-License-Identifier: Apache-2.0 -->

# Security / 安全

**Report vulnerabilities privately** through the repository's "Report a vulnerability" page. Please do not open
public issues for them. / 请通过仓库的私密漏洞报告提交，不要公开 Issue。

## What DD-Remote is, and what it exposes / 它是什么，会暴露什么

DD-Remote runs a small engine as the Android **shell** user and streams one **virtual display** to a
paired DD-Remote client. Whoever holds a paired controller can operate the apps you allowed on that display.
Be clear about these guarantees and limits:

- **Tailnet and opt-in local access.** The Tailnet service hands HTTPS/WebSocket connections to
  `127.0.0.1:47820` with a per-process, 256-bit bridge secret and the peer address. Before that, the helper asks Tailscale who the
  peer is and passes on only devices signed in as the same user as the phone: other members of a shared tailnet,
  nodes shared in from another tailnet and tagged nodes are closed there and logged as a blocked connection, even
  when the tailnet's access policy lets them reach the port. The optional Local network switch adds a separate TLS listener on the selected Wi-Fi's
  private IPv4 address and accepts peers on its subnet. It defaults off, stops when that Wi-Fi is lost, and
  never enables itself on a different network. Local peers can see the anonymous discovery advertisement and
  reach the TLS handshake while enabled. Discovery addresses are untrusted, and both routes require the same
  app authorization. No port forwarding is configured.
- **Tailcat without signing in / Tailcat 免登录。** A one-time invitation can be scanned or pasted across
  networks. The owner checks that both screens show the same verification code and approves the controller on
  Android. The temporary listener only accepts pairing requests and expires after three minutes. After approval,
  the host allows the controller's public node key and continues to require the app's pairing token and access
  password. Tailcat uses a direct connection when available. A public relay can see connection metadata while
  forwarding end-to-end encrypted traffic, including video and input.

  两端可以跨网扫码或粘贴一次性邀请。安卓机主核对两边显示的校验码后，在被控端确认配对。临时入口仅接受配对请求，三分钟后失效。
  配对通过后，被控端放行该控制端的节点公钥，远程会话仍需要配对令牌和访问密码。Tailcat 优先直连，无法直连时由公共中继转发端到端加密流量。
  中继可以看到连接元数据，画面与输入内容保持加密。
- **Explicit owner switch.** Remote control starts off until you turn on the Home switch (showing live session
  duration). Turning it off tears down the server, virtual display, shell engine, and Tailscale tunnel immediately.
- **Owner-verified first trust & mandatory public-key binding.** Generating a pairing code on the phone requires
  your lock-screen or biometric confirmation; codes are single use, last five minutes, cancel immediately when you
  leave the Add device screen, lock after three wrong tries, and `/api/pair` is rate-limited per remote peer IP.
  Before loading any remote page on first connection, the desktop shell performs a TLS-only handshake and shows a
  12-hex verification code derived from the phone's TLS public key (SPKI SHA-256) so you can confirm it matches
  the phone. Local QR invitations carry the full fingerprint and one-time code. The controller sends the
  code only after TLS verifies that exact fingerprint. The phone strictly rejects any `/api/pair` request whose `expectedKey` is missing or mismatched, and
  every local desktop proxy port requires a per-port `HttpOnly; SameSite=Strict` launch secret cookie.
- **Pairing and access password.** The controller stores a 256-bit pairing token, and the Android device
  stores its SHA-256 hash. A paired controller also needs the access password. Android credential-encrypted
  storage holds a salted PBKDF2-HMAC-SHA256 verifier (600,000 iterations), authenticated with a non-exportable
  Android Keystore key. Grants stay in controller memory and expire after 30 minutes without user activity.
  Failed attempts trigger escalating waits and the fifth consecutive failure revokes the pairing.
- **Full owner visibility.** Every session start/end, route change, opened app, camera/microphone/location use,
  service start/stop (and why), pairing, refusal, unauthorized token probe, wrong password, and physical-screen
  leak detection is recorded in an
  append-only, hardware-keyed HMAC-SHA256 hash-chained log on the phone and surfaced through tiered Android
  notifications (with quick Disconnect and Stop remote actions).
  HTTP fallback is registered in the same session list. Disconnecting from the phone ends that controller's
  unlock grants, so another connection requires the access password again.
- **Cannot run hidden from the phone's owner.** Remote only starts, and only keeps running, while DD-Remote may post
  notifications and its *Remote control session*, *Security alerts* and *Camera, microphone and location use*
  channels are on (the session channel must also show in the status bar). Turning any of them off stops remote
  within seconds and records why in the log. The session notification is posted again if swiped away, and on a
  lock screen that hides notification content it still says that remote is on. Setting DD-Remote up still needs
  the phone unlocked in hand (developer options, a shell path, a biometric-confirmed pairing code).
- **Camera, microphone and location alerts.** The engine observes Android's app-op activity (the
  shell identity holds `WATCH_APPOPS`) and reports each app with a task on its virtual display that starts or stops
  using the camera, microphone or location, whether or not a controller is connected at that moment. The phone
  shows one notification per use, which cannot be swiped away while the use lasts and offers *Close app* and
  *Stop remote*, and the connection log keeps its start, end and the devices connected.
- **Encrypted at rest with hardware-held keys.** The connection log (each line), the list of paired devices and the
  private key DD-Remote uses for Wireless debugging are encrypted with AES-256-GCM. Each store's data key is kept
  only wrapped by a non-exportable AES key inside Android Keystore (StrongBox when present, otherwise the TEE).
  The phone's TLS identity and the HMAC keys sealing the log and the access password are Keystore keys
  themselves. A copy of the app's files (backup, forensic image, root on another device) is unreadable without
  this phone's secure hardware. The embedded Tailscale helper's state (node and machine keys, login) is sealed the
  same way, with its key handed to the helper over stdin.
- **Desktop secrets are sealed too.** The desktop app's pairing tokens and its Tailscale state are encrypted with
  AES-256-GCM under a key kept in the system's credential store: the macOS login Keychain, DPAPI for the Windows
  user, the Secret Service on Linux (an owner-only file only where no Secret Service exists).
- **No log upload to Tailscale.** Both embedded Tailscale nodes run with `TS_NO_LOGS_NO_SUPPORT`, so they never
  send logs to Tailscale's log server. Tailscale's coordination server still learns which devices are in your
  tailnet, as with any Tailscale client.
- **On Android 13 and later the virtual display stays unlocked** while a session runs, so the phone's lock screen does not protect it.
  Only allow apps you are comfortable operating remotely. Banking and password-manager apps often set
  `FLAG_SECURE` and show a black picture, which is by design and not a bug.
- **Cross-network UDP probing.** Sessions over Tailscale automatically include public STUN servers to attempt
  a direct DTLS-encrypted WebRTC UDP path and fall back to Tailscale WireGuard if UDP cannot go direct. STUN
  services receive the network addresses needed for this check.
- **Network debugging warning.** Starting the engine via Network debugging relies on Android's own unencrypted
  ADB port 5555, which other devices on the same Wi-Fi can reach. Prefer Wireless debugging (TLS-paired) or
  Shizuku, and turn ADB port 5555 off immediately if you ever use it temporarily on a trusted network.
- **App allowlist scope.** Choose each app explicitly. DD-Remote checks visible task ownership before forwarding
  video. On Android 13 and later, it directs input to the allowed foreground app's UID on the virtual display.
  See [Android 12](#android-12) for the experimental build's limitations. Removing an app ends
  active sessions. Android governs inter-app navigation and system windows. An allowed app can display data
  obtained from other apps through Android APIs or its own network.
- **Virtual-space playback.** The engine forwards media, game and default playback from allowed apps with tasks
  exclusively on the virtual display to unlocked controllers that request sound. Android routes audio by app UID,
  so the engine excludes shared UIDs and apps with tasks on another display. If Android rejects the scoped audio
  route or the engine cannot confirm task ownership, forwarding stops. Forwarded playback uses a loop-back route
  away from the Android speaker. The engine releases the route when the last unlocked listener leaves.
- **Data kept on the phone.** Global media volume and app notifications are outside remote control. The phone still
  shows its own DD-Remote safety notifications.

### Android 12

The [opt-in Host build](docs/en/build.md#experimental-android-12-host) uses a secondary display in the phone's
power group on Android 12 and 12L. Keep the phone awake and unlocked. For each injected event the engine
checks the display, lock state, allowed foreground package and UID. Android 12 cannot enforce a target UID
during dispatch. If focus changes after the check, another window on that display could receive the event.
Use this build only for attended testing with non-sensitive apps.

Android 12 和 12L 的[试验性被控端](docs/zh-CN/build.md#试验性-android-12-被控端)与手机共用电源组，需要保持亮屏和解锁。
引擎会在注入事件前检查目标屏幕、锁屏状态、前台应用白名单和 UID。系统在分发事件时无法限定目标 UID，
检查后若焦点变化，同一虚拟屏上的其他窗口可能收到该事件。请仅在有人看管时用非敏感应用测试。

Only the latest release receives security fixes. / 只有最新版本会收到安全修复。
