// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

'use strict';
(() => {
  const LANG_LABELS = { 'zh-CN': '简体中文', en: 'English' };
  const DICTS = {
    'zh-CN': {
      brand: 'DD远程', connecting: '正在连接', connected: '已连接', disconnected: '连接已断开，正在重连',
      navConnecting: '连接中', navReconnecting: '重连中', navOffline: '已断开',
      pairTitle: '配对这台设备', pairHelp: '在 Android 设备的 DD远程 里点“添加设备”，核对安全校验码后输入 6 位配对码。',
      pairCode: '6 位数字', pairCodeAria: '6 位配对码', pair: '配对', pairing: '配对中…',
      pairWrong: n => `配对码不对，还能试 ${n} 次。`, pairUsedUp: '输错 3 次，这个配对码已作废。请在 Android 设备上点“换一个”。',
      pairExpired: '配对码已过期。请在 Android 设备上点“换一个”。', pairNoCode: 'Android 设备上没有打开的配对码。请先点“添加设备”。',
      pairKeyLabel: '安全校验码', pairKeyHint: '配对前请确认与 Android 设备屏幕显示一致，防止连接被劫持。',
      pairKeyMismatch: 'Android 设备安全校验码不匹配，已阻止配对。请确认连接的是你本人的设备。',
      pinVerifiedNote: '已确认是你的 Android 设备',
      quickTitle: '本机验证', quickEnable: '开启本机验证', quickSkip: '暂不开启', quickOn: '已开启', quickOff: '已关闭',
      quickExplain: '下次连接时，用这台控制端的系统身份验证解锁。指纹和面容信息只留在本机。',
      usePassword: '使用访问密码解锁', systemAction: method => method ? `使用 ${method} 解锁` : '验证并解锁',
      quickFallback: '验证未完成，请重试或使用访问密码。', quickFailed: '未能更改本机验证设置，请重试。',
      lockTitle: '输入访问密码以继续', lockHelp: '访问密码在 Android 设备上设置，也只能在那里更改。', thisPhoneTitle: '这台 Android 设备',
      lockField: '访问密码', unlock: '解锁', unlocking: '解锁中…',
      showPassword: '显示密码', hidePassword: '隐藏密码',
      lockWrong: n => `密码不对。再错 ${n} 次，这台控制端会被移除。`,
      lockWait: (wait, n) => `密码错误，请 ${wait}后再试。再错 ${n} 次，这台控制端会被移除。`,
      waitSec: n => `${n} 秒`, waitMin: n => `${n} 分钟`,
      lockRemoved: '访问密码输错太多次，Android 设备已移除这台控制端。请在 Android 设备上点“添加设备”重新配对。',
      lockFailed: '没能解锁，请检查网络后重试。',
      linkEnded: 'Android 设备端断开了这次连接', linkEndedWhy: '需要时点“重新连接”。', reconnect: '重新连接',
      inUseTitle: n => `${n ? `「${n}」` : '另一台设备'}正在使用这台 Android 设备`, inUseWhy: n => `继续使用后，${n ? `「${n}」` : '另一台设备'}将会下线。同一时间只能有一台设备使用。`,
      takenOverTitle: n => `${n ? `「${n}」` : '另一台设备'}已开始使用这台 Android 设备`, takenOverWhy: '这里已下线。需要时点“在这里使用”，对方将会下线。',
      continueUse: '继续使用', useHere: '在这里使用',
      controlTitle: '独立虚拟屏幕', controlSub: '只运行你允许的应用，不会显示在 Android 设备的屏幕上。',
      forget: '取消配对这台 Android 设备', forgetConfirm: '取消配对', cancel: '取消', forgetAsk: '取消配对这台 Android 设备？这台控制端将清除本地凭据，下次连接需要重新输入配对码。',
      waitingFrame: '正在连接虚拟屏幕…', screenReady: '虚拟屏幕',
      openApp: '打开应用', openHelp: '从允许的应用中选择一个，在虚拟屏幕上打开。', apps: '应用', open: '打开应用', controls: '文字',
      back: '返回', home: '桌面', recents: '多任务', fullscreen: '全屏', keyboard: '键盘', screenInput: '投屏输入',
      tasks: '任务管理', done: '关闭面板', tasksLoading: '正在读取虚拟屏幕的任务…', tasksEmpty: '虚拟屏幕没有打开的应用。',
      tasksFailed: '暂时无法读取任务。', taskClose: '关闭', taskCloseLabel: n => `关闭 ${n}`, taskOpenLabel: n => `切换到 ${n}`, taskOpenFailed: '没能切换到这个应用，请重试。', taskCloseFailed: '应用没能关闭，请重试。',
      tasksClear: '清理全部', tasksClearing: '正在清理应用…', tasksClearFailed: '部分应用未能关闭，可以重试。',
      qOriginal: '原画', qUltra: '超清', qHigh: '高清', qSmooth: '流畅',
      pairFailed: '配对没有成功，请在 Android 设备上换一个配对码再试。', tooManyRequests: '请求过于频繁，请稍后再试。',
      operationFailed: '操作未完成，请检查虚拟屏幕或应用授权。',
      sessionLost: '连接已断开，正在重连。', noApps: 'Android 设备端尚未勾选允许远控的应用',
      devicesTitle: 'Android 设备', current: '当前', allPhones: '全部 Android 设备', deviceHome: '返回设备列表', online: '在线', offline: '离线',
      devicesFoot: '点另一台在线的 Android 设备即可切换。', devicesFootBrowser: '在 DD远程 控制端中可以切换 Android 设备。',
      routeFoot: '线路由 DD远程 自动选择：能直连就直连，网络变化时自动切换。',
      catDisplay: '画质与分辨率', catMore: '更多设置',
      groupExperience: '画面与体验', groupGeneral: '通用',
      stabExcellent: '极佳', stabGood: '稳定', stabFair: '一般', stabPoor: '波动',
      qualityFoot: '原画最清晰；网络较慢时选流畅更稳。网络变差时，帧率和码率会自动降低。', custom: '自定义',
      widthAria: '宽度', heightAria: '高度', widthPh: '宽', heightPh: '高',
      forgetFoot: '取消配对后，这台控制端要用新的配对码才能再连接这台 Android 设备。', retry: '重试', thisPhone: '这台 Android 设备',
      linkConnecting: n => n ? `正在连接 ${n}` : '正在连接 Android 设备', linkOpening: '正在打开虚拟屏幕', linkLost: '连接中断，正在重连',
      linkEngineAccess: 'Android 设备需要重新授权', linkEngineAccessHelp: 'Android 设备已在线，但 DD远程 还拿不到系统权限（无线调试、Shizuku 或 Root），所以暂时没有画面。请在该设备上打开 DD远程 完成授权，授权后画面会自动出现。',
      linkEngineFailed: 'Android 远程服务暂未恢复',
      linkEngineStartFailed: '启动远程引擎失败。请在被控端打开 DD远程检查授权，或重启远程服务。后台还会继续尝试。',
      linkEngineDisplayFailed: '远程引擎在线，但虚拟屏幕还没能恢复。请在被控端检查服务状态。',
      launchDisplayUnavailable: '虚拟屏幕还没准备好，暂时无法打开应用。',
      linkEngine: 'Android 设备正在恢复远程服务', linkEngineHelp: '等待 Android 设备恢复虚拟屏幕。如果持续无法恢复，请在 Android 设备上检查系统授权。',
      engineUnavailable: 'Android 设备的远程服务暂时没有响应。',
      textFailed: '文字未能输入 Android 设备，请重试。',
      inputFailed: 'Android 设备未能执行这次操作，请重试。',
      inputScreenUnavailable: '虚拟屏幕暂时无法操作。请稍等片刻再试。',
      inputAppUnavailable: '当前应用还不能接收远程输入。请等应用打开，或在 Android 设备上检查允许远控的应用。',
      inputIgnored: '虚拟屏幕没有接收这次输入。请等画面更新后再试。',
      inputDenied: 'Android 系统拒绝了远程输入。请检查「开发者选项」中的模拟输入权限。若没有此项，请在被控端的 DD远程「授权方式」查看详情。',
      linkPicture: '已连接 Android 设备，正在恢复画面', linkPictureHelp: '设备仍在线，DD远程 会继续尝试接收画面。',
      linkFailed: '连不上这台 Android 设备', linkFailedWhy: '请确认 Android 设备已联网、首页的远程控制已开启。DD远程 会继续在后台重试。',
      linkAttempt: n => n > 1 ? `第 ${n} 次尝试` : '',
      connectionTitle: '连接', stRoute: '线路', stRtt: '延迟', stFps: '帧率', stRate: '码率', stStream: '画面',
      routeRtc: '直连', routeLocal: '同一 Wi‑Fi', routeDirect: '经 Tailscale · 直连', routeDerp: '经 Tailscale · 中转', routePeerRelay: '经 Tailscale · 中转',
      routeTunnel: '经 Tailscale', routeAccountless: 'Tailcat（免登录）', routeTailcatDirect: '经 Tailcat · 直连', routeTailcatRelay: '经 Tailcat · 中转', routeWs: '网页连接', routeHttp: '网页连接（兼容模式）', otherPhone: '切换 Android 设备',
      settings: '设置', settingsDone: '完成', quality: '画质', resolution: '分辨率与方向',
      resPortrait: '竖屏分辨率', resLandscape: '横屏分辨率（平板规格）',
      tabletHd: '高清', tabletStandard: '标准', tabletClassic: '4:3', tabletLight: '流畅',
      fitScreen: '适配本机屏幕', fitNote: '虚拟屏幕跟随这台设备的屏幕形状和大小，画面铺满底栏以上的区域；旋转这台设备时一起旋转。',
      landscapeNote: '横屏按常见平板规格（16:10，最小宽度 800dp）显示，应用会使用大屏布局。部分应用只在启动时读取布局，切换后如未生效，可在任务管理中关闭再打开。',
      orientation: '方向', portrait: '竖屏', landscape: '横屏', apply: '应用',
      wallpaper: '虚拟桌面', wpTitle: '壁纸', homeLayout: '布局', homeGrid: '图标', homeList: '列表', homeMore: '更多应用',
      homeLayoutFoot: '列表按 A 到 Z 排列全部应用，类似应用资源库。只影响这台控制端上的桌面。', wallpaperNote: '显示在 Android 设备的独立虚拟桌面上。',
      wpCobalt: '澄蓝', wpObsidian: '曜石', wpAurora: '极光', wpIris: '暮紫', wpSunset: '晚霞', wpGlacier: '冰川',
      wpCustomTitle: '我的壁纸', wpAdd: '添加图片', wpCustom: '自定义图片', wpRemove: '删除这张壁纸', wpUploading: '正在上传…',
      wpCustomFoot: '从这台设备选一张图片，会自动缩小后只发送到这台 Android 设备，最多保存 6 张。',
      wpUploadFailed: '图片没能上传，请换一张或稍后再试。', wpFull: '最多保存 6 张自定义壁纸，请先删除一张。',
      wpBadImage: '无法读取这张图片，请换一张。',
      deskIntroTitle: '这是 DD远程 的应用桌面', deskIntroApps: '这里只列出 Android 设备上允许远控的应用',
      deskIntroPrivate: '点开的应用在独立的虚拟屏幕上运行，不会出现在 Android 设备的屏幕上', deskIntroOk: '开始使用', deskIntroNever: '不再提醒',
      advancedSecurity: '安全校验', advancedPairing: '配对管理',
      routeLan: '局域网直连', routeP2p: '互联网直连',
      videoPath: '画面线路', inputPath: '操作线路',
      soundCaptureError: '被控端暂时无法采集声音，正在重试。',
      soundPlaybackError: '声音播放失败，请点击画面重试。',
      soundUnsupported: '当前浏览器不支持声音播放。',
      soundSuspended: '点击画面即可播放声音。',
      language: '语言', auto: '跟随系统', rotate: '旋转', native: '原机', nativeNote: '原机分辨率，与 Android 设备屏幕一致。',
      sizeFailed: '这个分辨率设置失败，请换一个。', sizeNote: '改变分辨率不会关闭已打开的应用。',
      leakWarning: '注意：检测到有窗口可能出现在 Android 设备的实体屏幕上，请核查，或立即停止远程控制。',
      aboutTitle: '关于', aboutTagline: '安全远程访问你的 Android 设备', aboutVersion: v => v ? `版本 ${v}` : '', updateCheck: '检查更新',
      website: '官方网站', sourceCode: '开源代码', privacyTitle: '隐私政策', shortcutsTitle: '操作与快捷键', licensesTitle: '开源许可',
      homeSearch: '搜索应用', homeEmpty: '尚未勾选应用，请在 Android 设备上选择允许远控的应用。', homeNoMatch: '没有匹配的应用',
      advancedTitle: '高级', lockScreen: '锁定', lockedTitle: '已锁定', unlockFailed: '没有解锁，请重试。',
      scTouchTitle: '鼠标与触控板', scRightClick: '右键 / 鼠标侧键返回', scBack: '返回上一页',
      scWheel: '滚轮 / 双指滑动', scScroll: '上下左右滚动', scPinch: 'Ctrl + 滚轮', scZoom: '双指缩放',
      scKeysTitle: '快捷键', scPin: '窗口置顶 / 取消置顶', scSwitch: '切换 Android 设备', scSettings: '打开设置',
      scReload: '刷新页面', scClipboard: '复制 / 粘贴 / 全选（映射到 Android 设备）',
      privIntro: 'DD远程 让你用自己的设备控制自己的 Android 设备。以下是本地保存的内容与数据流向说明。',
      priv1Title: '账号与数据收集', priv1Body: '不在同一网络时，DD远程 通过你的 Tailscale 账号让设备互相找到；同一 Wi‑Fi 下可以不登录。DD远程 不收集你的画面、操作或个人信息。',
      priv2Title: '设备间端到端加密传输', priv2Body: '画面和操作在 Android 设备与已配对的控制端之间端到端加密传输。',
      priv3Title: '用到的外部网络服务', priv3Body: '跨网连接使用 Tailscale 服务或公共中继来让设备相互找到，服务会处理网络地址。建立直连时，会向公共 STUN 服务器（哔哩哔哩、Cloudflare、Nextcloud、Google）查询公网地址，它们看不到画面和操作。',
      priv4Title: '保存在本地的内容', priv4Body: '配对令牌和已信任的安全校验码只保存在你自己的设备上，取消配对或移除信任后立即清除。',
      controllerDevice: '当前控制端',
    },
    en: {
      brand: 'DD-Remote', connecting: 'Connecting', connected: 'Connected', disconnected: 'Disconnected · retrying',
      navConnecting: 'Connecting', navReconnecting: 'Reconnecting', navOffline: 'Offline',
      pairTitle: 'Pair this device', pairHelp: 'On your Android device, open DD-Remote and tap Add a device. Confirm the verification code, then enter the 6-digit code.',
      pairCode: '6 digits', pairCodeAria: '6-digit pairing code', pair: 'Pair', pairing: 'Pairing…',
      pairWrong: n => `Wrong code. ${n} ${n === 1 ? 'try' : 'tries'} left.`, pairUsedUp: 'Wrong 3 times, so this code no longer works. Tap New code on the Android device.',
      pairExpired: 'This code has expired. Tap New code on the Android device.', pairNoCode: 'There is no open pairing code. Tap Add a device on your Android device.',
      pairKeyLabel: 'Verification code', pairKeyHint: 'Confirm this code matches your Android device before entering the pairing code.',
      pairKeyMismatch: 'Android device verification code mismatch — pairing was blocked.',
      pinVerifiedNote: 'Confirmed as your Android device',
      quickTitle: 'Device authentication', quickEnable: 'Enable device authentication', quickSkip: 'Not now', quickOn: 'On', quickOff: 'Off',
      quickExplain: 'Use system authentication on this controller next time. Your biometric data stays on this device.',
      usePassword: 'Use access password', systemAction: method => method ? `Unlock with ${method}` : 'Verify and unlock',
      quickFallback: 'Verification incomplete. Try again or use your access password.', quickFailed: 'Could not change device authentication settings. Try again.',
      lockTitle: 'Enter the access password to continue', lockHelp: 'The password is set on the Android device and can only be changed there.', thisPhoneTitle: 'This Android device',
      lockField: 'Access password', unlock: 'Unlock', unlocking: 'Unlocking…',
      showPassword: 'Show password', hidePassword: 'Hide password',
      lockWrong: n => `Wrong password. ${n} more wrong ${n === 1 ? 'try' : 'tries'} and this controller is removed.`,
      lockWait: (wait, n) => `Wrong password. Try again in ${wait}. ${n} more wrong ${n === 1 ? 'try' : 'tries'} and this controller is removed.`,
      waitSec: n => `${n} s`, waitMin: n => `${n} min`,
      lockRemoved: 'Too many wrong access passwords, so the Android device removed this controller. Tap Add a device on your Android device to pair again.',
      lockFailed: 'Could not unlock. Check the network and try again.',
      linkEnded: 'This connection was ended on the Android device', linkEndedWhy: 'Tap Reconnect when you need it.', reconnect: 'Reconnect',
      inUseTitle: n => `${n || 'Another device'} is using this Android device`, inUseWhy: n => `If you continue, ${n || 'the other device'} will be disconnected. Only one device can use it at a time.`,
      takenOverTitle: n => `${n || 'Another device'} is now using this Android device`, takenOverWhy: 'Disconnected here. Tap Use here when you need it; the other device will be disconnected.',
      continueUse: 'Continue', useHere: 'Use here',
      controlTitle: 'Separate virtual screen', controlSub: "Only apps you allow run here, and nothing shows on the Android device's own screen.",
      forget: 'Unpair this Android device', forgetConfirm: 'Unpair', cancel: 'Cancel', forgetAsk: 'Unpair this Android device? Local credentials will be cleared and a new pairing code will be needed next time.',
      waitingFrame: 'Connecting to virtual screen…', screenReady: 'Virtual screen',
      openApp: 'Open an app', openHelp: 'Choose an allowed app to open on the virtual screen.', apps: 'Apps', open: 'Open app', controls: 'Text',
      back: 'Back', home: 'Home', recents: 'Recents', fullscreen: 'Full', keyboard: 'Keyboard', screenInput: 'Remote screen input',
      tasks: 'Task manager', done: 'Close panel', tasksLoading: 'Loading virtual screen tasks…', tasksEmpty: 'No apps are open on the virtual screen.',
      tasksFailed: 'Could not load tasks.', taskClose: 'Close', taskCloseLabel: n => `Close ${n}`, taskOpenLabel: n => `Switch to ${n}`, taskOpenFailed: 'Could not switch to this app. Try again.', taskCloseFailed: 'Could not close the app. Try again.',
      tasksClear: 'Clear all', tasksClearing: 'Closing apps…', tasksClearFailed: 'Some apps could not be closed. Try again.',
      qOriginal: 'Original', qUltra: 'Ultra', qHigh: 'High', qSmooth: 'Smooth',
      pairFailed: 'Pairing did not work. Make a new code on the Android device and try again.', tooManyRequests: 'Too many attempts. Please try again shortly.',
      operationFailed: 'The action did not complete. Check the virtual screen or allowlist.',
      sessionLost: 'Connection lost. Reconnecting.', noApps: 'No apps allowed on the Android device yet',
      devicesTitle: 'Android device', current: 'Current', allPhones: 'All Android devices', deviceHome: 'Back to device list', online: 'Online', offline: 'Offline',
      devicesFoot: 'Tap another online Android device to switch to it.', devicesFootBrowser: 'Switch between Android devices in the DD-Remote app.',
      routeFoot: 'DD-Remote picks the fastest route that works and switches automatically when the network changes.',
      catDisplay: 'Quality & display', catMore: 'More',
      groupExperience: 'Display & experience', groupGeneral: 'General',
      stabExcellent: 'Excellent', stabGood: 'Stable', stabFair: 'Fair', stabPoor: 'Unstable',
      qualityFoot: 'Original is the sharpest; Smooth holds up best on a slow network. When the network gets worse, frame rate and bitrate adapt automatically.', custom: 'Custom',
      widthAria: 'Width', heightAria: 'Height', widthPh: 'W', heightPh: 'H',
      forgetFoot: 'This controller then needs a new pairing code to reach this Android device again.', retry: 'Try again', thisPhone: 'this Android device',
      linkConnecting: n => n ? `Connecting to ${n}` : 'Connecting to Android device', linkOpening: 'Opening the virtual screen', linkLost: 'Connection lost, reconnecting',
      linkEngineAccess: 'The Android device needs permission again', linkEngineAccessHelp: 'The device is online, but DD-Remote cannot get its system permission yet (wireless debugging, Shizuku or root), so there is no picture. Open DD-Remote on the device to grant it; the picture appears by itself afterwards.',
      linkEngineFailed: 'Android remote service has not recovered',
      linkEngineStartFailed: 'The remote engine could not start. Check access in DD-Remote on the Android device or restart the remote service. Background retries will continue.',
      linkEngineDisplayFailed: 'The remote engine is online, but the virtual screen has not recovered. Check the service on the Android device.',
      launchDisplayUnavailable: 'The virtual screen is not ready. Try opening the app again shortly.',
      linkEngine: 'The Android device is restarting its remote service', linkEngineHelp: 'Waiting for the virtual screen. If it stalls, check the system permission on the Android device.',
      engineUnavailable: "The Android device's remote service is not answering right now.",
      textFailed: 'The text could not be entered on the Android device. Try again.',
      inputFailed: 'The Android device could not complete that action. Try again.',
      inputScreenUnavailable: 'The virtual screen is temporarily unavailable for input. Try again in a moment.',
      inputAppUnavailable: 'The current app cannot receive remote input yet. Wait for it to open or check the list of allowed apps on the Android device.',
      inputIgnored: 'The virtual screen did not accept this input. Wait for the picture to update and try again.',
      inputDenied: 'Android blocked remote input. Check Developer options for simulated input. If unavailable, open Authorization in DD-Remote on the Android device.',
      linkPicture: 'Android device connected, recovering the picture', linkPictureHelp: 'The device is online. DD-Remote will keep trying to receive the picture.',
      linkFailed: "Can't reach this Android device", linkFailedWhy: 'Check that the Android device is online and Remote is turned on in its Home screen. DD-Remote keeps trying in the background.',
      linkAttempt: n => n > 1 ? `Attempt ${n}` : '',
      connectionTitle: 'Connection', stRoute: 'Route', stRtt: 'Latency', stFps: 'Frame rate', stRate: 'Bitrate', stStream: 'Picture',
      routeRtc: 'Direct', routeLocal: 'Same Wi‑Fi', routeDirect: 'Via Tailscale · direct', routeDerp: 'Via Tailscale · relay', routePeerRelay: 'Via Tailscale · relay',
      routeTunnel: 'Via Tailscale', routeAccountless: 'Tailcat (no sign-in)', routeTailcatDirect: 'Via Tailcat · direct', routeTailcatRelay: 'Via Tailcat · relay', routeWs: 'Web connection', routeHttp: 'Web connection (compatibility)', otherPhone: 'Switch Android device',
      settings: 'Settings', settingsDone: 'Done', quality: 'Picture quality', resolution: 'Resolution & orientation',
      resPortrait: 'Portrait sizes', resLandscape: 'Landscape sizes (tablet)',
      tabletHd: 'HD', tabletStandard: 'Standard', tabletClassic: '4:3', tabletLight: 'Smooth',
      fitScreen: 'Fit this screen', fitNote: "The virtual screen takes this device's screen shape and size, so the picture fills the space above the bar and turns when this device turns.",
      landscapeNote: 'Landscape uses common tablet sizes (16:10, 800dp smallest width), so apps show their large-screen layouts. Apps that read the layout only at launch switch after you close and reopen them from Task manager.',
      orientation: 'Orientation', portrait: 'Portrait', landscape: 'Landscape', apply: 'Apply',
      wallpaper: 'Virtual desktop', wpTitle: 'Wallpaper', homeLayout: 'Layout', homeGrid: 'Icons', homeList: 'List', homeMore: 'More apps',
      homeLayoutFoot: 'List shows every app A to Z, like an app library. Applies to the desktop on this controller.', wallpaperNote: "Shown on the Android device's separate virtual home screen.",
      wpCobalt: 'Cobalt', wpObsidian: 'Obsidian', wpAurora: 'Aurora', wpIris: 'Iris', wpSunset: 'Sunset', wpGlacier: 'Glacier',
      wpCustomTitle: 'My wallpapers', wpAdd: 'Add a picture', wpCustom: 'Custom picture', wpRemove: 'Delete this wallpaper', wpUploading: 'Uploading…',
      wpCustomFoot: 'Pick a picture from this device. It is resized and sent only to this Android device. Up to 6 are kept.',
      wpUploadFailed: 'The picture could not be uploaded. Try another one or try again later.', wpFull: 'Up to 6 custom wallpapers are kept. Delete one first.',
      wpBadImage: 'This picture could not be read. Try another one.',
      deskIntroTitle: 'Your DD-Remote app desktop', deskIntroApps: 'Only the apps allowed on the Android device appear here',
      deskIntroPrivate: "Apps you open run on their own virtual screen and never show on the Android device's own screen", deskIntroOk: 'Get started', deskIntroNever: "Don't show again",
      advancedSecurity: 'Security', advancedPairing: 'Pairing',
      routeLan: 'LAN direct', routeP2p: 'Internet direct',
      videoPath: 'Video route', inputPath: 'Input route',
      soundCaptureError: 'The Android device could not capture sound. Retrying.',
      soundPlaybackError: 'Sound playback failed. Tap the screen to retry.',
      soundUnsupported: 'This browser does not support sound playback.',
      soundSuspended: 'Tap the screen to play sound.',
      language: 'Language', auto: 'Follow system', rotate: 'Rotate', native: 'Native', nativeNote: "Native: the Android device's own screen size.",
      sizeFailed: 'That size could not be set. Try another.', sizeNote: 'Changing the size keeps your open apps.',
      leakWarning: "Alert: an app window may have appeared on the Android device's physical screen. Check it or stop remote control.",
      aboutTitle: 'About', aboutTagline: "Secure remote access to your Android device", aboutVersion: v => v ? `Version ${v}` : '', updateCheck: 'Check for updates',
      website: 'Website', sourceCode: 'Source code', privacyTitle: 'Privacy policy', shortcutsTitle: 'Controls & shortcuts', licensesTitle: 'Open-source licenses',
      homeSearch: 'Search apps', homeEmpty: 'No apps selected yet. Choose allowed apps on the Android device.', homeNoMatch: 'No app matches',
      advancedTitle: 'Advanced', lockScreen: 'Lock', lockedTitle: 'Locked', unlockFailed: 'Not unlocked. Try again.',
      scTouchTitle: 'Mouse & trackpad', scRightClick: 'Right-click / mouse Back button', scBack: 'Back',
      scWheel: 'Scroll wheel / two-finger scroll', scScroll: 'Scroll', scPinch: 'Ctrl + scroll', scZoom: 'Pinch zoom',
      scKeysTitle: 'Keyboard shortcuts', scPin: 'Keep window on top', scSwitch: 'Switch Android device', scSettings: 'Settings',
      scReload: 'Reload', scClipboard: 'Copy / Paste / Select all (on Android device)',
      privIntro: 'DD-Remote lets your own devices control your Android device. Here is what stays local, where traffic goes, and who can see it.',
      priv1Title: 'Account and data collection', priv1Body: 'On different networks, DD-Remote uses your Tailscale account so your devices can find each other; on the same Wi‑Fi no sign-in is needed. DD-Remote does not collect your screen, input or personal data.',
      priv2Title: 'End-to-end encrypted between your devices', priv2Body: 'Screen video and input are end-to-end encrypted between the Android device and the paired controller.',
      priv3Title: 'External network services used', priv3Body: 'Cross-network connections use Tailscale services or a public relay to help devices find each other. These services process network addresses. To set up a direct connection, public STUN servers (Bilibili, Cloudflare, Nextcloud and Google) are asked for public addresses; they never see the screen or input.',
      priv4Title: 'Stored locally', priv4Body: 'Pairing tokens and trusted verification codes stay only on your devices and are deleted as soon as you unpair or remove trust.',
      controllerDevice: 'This controller',
    }
  };

  function resolveLang(pref) {
    const raw = (pref || navigator.language || 'en').toLowerCase();
    if (raw.startsWith('zh')) return 'zh-CN';
    return 'en';
  }

  let langPref = '';
  try { langPref = localStorage.getItem('dd-remote-lang') || ''; } catch (_) {}
  let currentWallpaper = 'cobalt';
  const WALLPAPER_PRESETS = ['cobalt', 'obsidian', 'aurora', 'iris', 'sunset', 'glacier'];
  const CUSTOM_WALLPAPER = /^c-[0-9a-f]{16}$/;
  const MAX_CUSTOM_WALLPAPERS = 6;
  const EDGE_SAMPLES = 16, EDGE_BLACK = { css: 'rgb(0, 0, 0)', luma: 0 };
  let customWallpapers = [];
  let settingsPage = 'root';
  let phoneName = '', phoneModel = '', phoneNamed = false, phoneHasPassword = false;
  let localHomeShown = false, localHomeLeaving = false, phoneHome = false, homeModuleReady = false;
  let homeLayout = 'grid';
  try { homeLayout = localStorage.getItem('dd-remote-home-layout') === 'list' ? 'list' : 'grid'; } catch (_) {}
  // "Name (Model)", the way both ends show a device; the model is left out when the name already says it.
  function withModel(name, model) {
    name = String(name || '').trim();
    model = String(model || '').trim();
    if (!model || name.toLowerCase().includes(model.toLowerCase())) return name || model;
    return resolveLang(langPref) === 'zh-CN' ? `${name}（${model}）` : `${name} (${model})`;
  }
  let words = DICTS[resolveLang(langPref)];
  let tailnetRoutes = { accountless: words.routeAccountless, lan: words.routeLocal, direct: words.routeDirect, derp: words.routeDerp, peerRelay: words.routePeerRelay };
  let appVersion = '';

  const $ = id => document.getElementById(id);

  function applyI18nDOM() {
    const code = resolveLang(langPref);
    words = DICTS[code];
    tailnetRoutes = { accountless: words.routeAccountless, lan: words.routeLocal, direct: words.routeDirect, derp: words.routeDerp, peerRelay: words.routePeerRelay };
    document.title = words.brand;
    document.documentElement.lang = code;
    document.querySelectorAll('[data-i18n]').forEach(e => { const v = words[e.dataset.i18n]; if (typeof v === 'string') e.textContent = v; });
    document.querySelectorAll('[data-tip]').forEach(e => { const v = words[e.dataset.tip]; if (typeof v === 'string') { e.dataset.label = v; e.setAttribute('aria-label', v); } });
    document.querySelectorAll('[data-aria]').forEach(e => { const v = words[e.dataset.aria]; if (typeof v === 'string') e.setAttribute('aria-label', v); });
    document.querySelectorAll('[data-placeholder]').forEach(e => { const v = words[e.dataset.placeholder]; if (typeof v === 'string') e.placeholder = v; });
    if (typeof updateMenuSummaries === 'function') updateMenuSummaries();
    if (typeof updateSettingsHeader === 'function') updateSettingsHeader();
  }
  applyI18nDOM();

  // ---- a one-time note on what the virtual desktop is: "Got it" closes it for this window, "Don't show again" for good.
  const DESK_INTRO_KEY = 'dd-remote-desk-intro';
  let deskIntroOff = false, deskIntroShown = false;
  let endedReason = 'phone', endedBy = '', takeover = false;
  try { deskIntroOff = localStorage.getItem(DESK_INTRO_KEY) === 'off'; } catch (_) {}
  function maybeShowDeskIntro() {
    const panel = $('desk-intro');
    if (deskIntroOff || deskIntroShown || !panel) return;
    if (stopped || workspace.hidden === true || screenLocked || drawer.hidden === false || tasksSheet.hidden === false) return;
    deskIntroShown = true;
    panel.hidden = false;
    $('desk-intro-ok')?.focus({ preventScroll: true });
  }
  function closeDeskIntro(never) {
    const panel = $('desk-intro');
    if (!panel || panel.hidden) return;
    panel.hidden = true;
    if (never) {
      deskIntroOff = true;
      try { localStorage.setItem(DESK_INTRO_KEY, 'off'); } catch (_) {}
    }
    $('screen')?.focus({ preventScroll: true });
  }
  $('desk-intro-ok')?.addEventListener('click', () => closeDeskIntro(false));
  $('desk-intro-close')?.addEventListener('click', () => closeDeskIntro(false));
  $('desk-intro-never')?.addEventListener('click', () => closeDeskIntro(true));
  $('desk-intro')?.addEventListener('keydown', e => {
    if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); closeDeskIntro(false); }
  });
  $('desk-intro')?.addEventListener('pointerdown', e => { if (e.target === e.currentTarget) closeDeskIntro(false); });

  const setChildren = (el, ...nodes) => {
    if (typeof el.replaceChildren === 'function') { el.replaceChildren(...nodes); return; }
    el.textContent = '';
    for (const node of nodes) el.appendChild(node);
  };
  const decodeImageBlob = async blob => {
    if (typeof createImageBitmap === 'function') {
      try { return await createImageBitmap(blob); } catch (_) {}
    }
    if (typeof Image !== 'function' || typeof URL?.createObjectURL !== 'function') throw new Error('image decode unavailable');
    const url = URL.createObjectURL(blob);
    const img = new Image();
    img.src = url;
    try {
      if (typeof img.decode === 'function') {
        await img.decode();
      } else {
        await new Promise((resolve, reject) => {
          img.onload = resolve;
          img.onerror = reject;
        });
      }
      return {
        image: img,
        width: img.naturalWidth || img.width,
        height: img.naturalHeight || img.height,
        close() { URL.revokeObjectURL(url); }
      };
    } catch (err) {
      URL.revokeObjectURL(url);
      throw err;
    }
  };
  const framed = window.parent !== window;
  const nativeHost = framed ? null : (window.webkit?.messageHandlers?.ddremote || null);
  const inApp = framed || !!nativeHost;
  if (inApp) document.documentElement.classList.add('embedded');
  // A phone or tablet held in the hand: the page behaves like an app there, not a web page (no zoom, no callouts),
  // and its bar is the Android device's own navigation bar. Avoid (any-pointer: coarse), which falsely matches
  // Windows touchscreens, 2-in-1s and drawing tablets.
  let touchUI = typeof matchMedia === 'function' && matchMedia('(hover: none) and (pointer: coarse)').matches;
  if (touchUI) document.documentElement.classList.add('touch');
  const LOOPBACK_ORIGIN = /^http:\/\/(127\.0\.0\.1|localhost):\d+$/;
  let parentOrigin = '';
  function tellHost(message) {
    try {
      if (framed) {
        if (parentOrigin) window.parent.postMessage({ dd: message }, parentOrigin);
        else if (message.type === 'hello') window.parent.postMessage({ dd: message }, '*');
      } else {
        nativeHost?.postMessage(message);
      }
    } catch (_) {}
  }
  tellHost({ type: 'hello' });
  const pairPanel = $('pair-panel'), lockPanel = $('lock-panel'), workspace = $('workspace'), badge = $('connection'),
        streamBadge = $('stream-mode'), screen = $('screen'),
        canvas = $('video-canvas'), ctx = canvas.getContext('2d'),
        leakBanner = $('leak-banner'), fpsLabel = $('fps-label'),
        statusDot = $('status-dot');
  const edgeTop = $('session-edge-top'), edgeBottom = $('session-edge-bottom');
  const edgeSampler = document.createElement('canvas');
  edgeSampler.width = EDGE_SAMPLES;
  edgeSampler.height = 2;
  let edgeToEdge = false, edgeSamplerContext, edgeSampledAt = -Infinity, edgeTopLight = false;
  let statusBarHeight = 0, darkStatusIcons = null;

  // Segmented controls: one choice selected, shown with aria-checked.
  function seg(el, value) {
    el?.querySelectorAll('button').forEach(b => b.setAttribute('aria-checked', String(b.dataset.v === value)));
  }
  function onSeg(el, handler) {
    el?.addEventListener('click', e => {
      const b = e.target.closest('button[data-v]');
      if (b && el.contains(b)) handler(b.dataset.v);
    });
  }

  function wallpaperName(id) {
    if (CUSTOM_WALLPAPER.test(id)) return words.wpCustom;
    return ({
      cobalt: words.wpCobalt, obsidian: words.wpObsidian, aurora: words.wpAurora,
      iris: words.wpIris, sunset: words.wpSunset, glacier: words.wpGlacier,
    })[id] || words.wpCobalt;
  }

  function updateMenuSummaries() {
    const langLabel = langPref ? (LANG_LABELS[langPref] || words.auto) : words.auto;
    const langSum = $('language-summary');
    if (langSum) langSum.textContent = langLabel;
    const wpSum = $('wallpaper-summary');
    if (wpSum) wpSum.textContent = `${homeLayout === 'list' ? words.homeList : words.homeGrid} · ${wallpaperName(currentWallpaper)}`;
    const verBadge = $('about-ver-badge');
    if (verBadge) verBadge.textContent = appVersion || '';
    const aboutVer = $('about-version');
    if (aboutVer) {
      aboutVer.textContent = words.aboutVersion(appVersion);
      aboutVer.hidden = !appVersion;
    }
  }

  function setWallpaperChoice(id) {
    if (!WALLPAPER_PRESETS.includes(id) && !customWallpapers.includes(id)) return;
    if (id !== currentWallpaper && phoneName) tellHost({ type: 'phone_info', name: phoneName, model: phoneModel, wallpaper: id });
    currentWallpaper = id;
    const art = $('device-art');
    if (art && WALLPAPER_PRESETS.includes(id)) art.className = `device-art art-${id}`;
    if (homeModuleReady && localHomeShown) paintHomeWallpaper();
    seg($('wallpaper-grid'), id);
    seg($('wallpaper-custom'), id);
    const remove = $('wallpaper-remove');
    if (remove) remove.hidden = !customWallpapers.includes(id);
    updateMenuSummaries();
  }
  function chooseWallpaper(id) {
    setWallpaperChoice(id);
    if (inputChannel()) out.send(JSON.stringify({ type: 'wallpaper', id }));
  }
  seg($('wallpaper-grid'), currentWallpaper);
  onSeg($('wallpaper-grid'), chooseWallpaper);
  onSeg($('wallpaper-custom'), chooseWallpaper);

  function applyLang(pref, sync = false) {
    langPref = ['zh-CN', 'en'].includes(pref) ? pref : '';
    try {
      if (langPref) localStorage.setItem('dd-remote-lang', langPref);
      else localStorage.removeItem('dd-remote-lang');
    } catch (_) {}
    applyI18nDOM();
    seg($('lang-list'), langPref);
    if (typeof updateSizeControls === 'function') updateSizeControls();
    if (typeof renderDevices === 'function') renderDevices();
    if (typeof showStats === 'function') showStats();
    updateSoundNotice();
    if (typeof showDeviceState === 'function') showDeviceState();
    if (typeof showLink === 'function') showLink();
    if (typeof renderCustomWallpapers === 'function') renderCustomWallpapers();
    if (homeModuleReady) { renderLocalApps(); paintHomeHead(); }
    renderQuick();
    if (sync) tellHost({ type: 'language', lang: langPref });
  }
  seg($('lang-list'), langPref);
  onSeg($('lang-list'), pref => applyLang(pref, true));

  let displayW = 720, displayH = 1280;
  let displayRevision = 0, paintedDisplayRevision = -1;
  let reportedBarHeight = 0, screenSizeSet = false;
  const navbar = $('navbar');
  // A light tap of the hand, as the device's own navigation keys give.
  navbar.addEventListener('pointerdown', e => { if (touchUI && e.target.closest?.('button')) tellHost({ type: 'haptic' }); });
  let reorderedFrames = 0, frameGaps = 0;
  let rttMs = null, rttJitterMs = null, lastFps = 0, streamKbps = 0, streamCap = 60;
  function reportScreenSize(bar) {
    reportedBarHeight = bar;
    tellHost({ type: 'screen', width: displayW, height: displayH, bar, edgeToEdge: true });
  }
  function setDisplaySize(w, h) {
    if (!w || !h) return;
    const changed = !screenSizeSet || w !== displayW || h !== displayH;
    if (changed) {
      cancelActivePointers();
      displayRevision += 1;
      displayW = w; displayH = h;
      screenSizeSet = true;
      screen.style.setProperty('--ar', String(w / h));
    }
    const bar = navbar.offsetHeight || parseInt(getComputedStyle(document.documentElement).getPropertyValue('--bar'), 10) || 52;
    if (changed || reportedBarHeight !== bar) reportScreenSize(bar);
    updateSizeControls();
  }
  // When the window crosses the toolbar breakpoint, keep its picture and the native frame in sync.
  if (inApp && typeof ResizeObserver === 'function') {
    new ResizeObserver(() => {
      const bar = navbar.offsetHeight;
      if (bar && reportedBarHeight && bar !== reportedBarHeight) reportScreenSize(bar);
    }).observe(navbar);
  }
  // The pairing token. In the desktop app the app's own page keeps it, per phone, because a framed page's storage
  // is kept apart and may be cleared; in a browser this page keeps it.
  let token = '';
  if (!framed) {
    try { token = localStorage.getItem('dd-remote-token') || ''; } catch (_) {}
  }
  // The phone's session grant is held only in memory. Every new page must authenticate.
  let unlockGrant = '';
  function saveToken(value) {
    token = value;
    if (framed) tellHost({ type: 'token', token: value });
    else {
      try {
        if (value) localStorage.setItem('dd-remote-token', value);
        else localStorage.removeItem('dd-remote-token');
      } catch (_) {}
    }
  }
  let stopped = false, hasRenderedFrame = false;
  let pendingJpeg = null, decodingJpeg = false, homeVideoGeneration = 0;
  let engineRecovering = false;
  let engineReason = '';
  const engineNeedsAction = () => ['access', 'startup_failed', 'engine_timeout', 'display_unavailable'].includes(engineReason);
  const engineTitle = () => engineReason === 'access' ? words.linkEngineAccess
    : engineNeedsAction() ? words.linkEngineFailed : words.linkEngine;
  const engineHelp = () => engineReason === 'access' ? words.linkEngineAccessHelp
    : engineReason === 'display_unavailable' ? words.linkEngineDisplayFailed
    : engineNeedsAction() ? words.linkEngineStartFailed
    : [words.linkEngineHelp, words.linkAttempt(linkAttempts)].filter(Boolean).join(' ');
  let ws = null, wsAuthed = false, wsOpenedOnce = false, wsConsecutiveFails = 0;
  let mediaWs = null, mediaRetry = 0, mediaConnectTimer = 0, sessionId = '', iceServers = [], sentQuality = '';
  let lastMediaAt = 0;
  let wsVideoExpectedAt = 0, wsVideoProbeAt = 0;
  let pingTimer = null, statusTimer = null, pollTimer = null, reconnectTimer = null;
  let fallbackRequest = null;
  let frameCounter = 0, fpsWindowStart = performance.now(), lastPaintAt = 0;
  let videoExpectedSince = 0, lastPreviewAt = -Infinity, previewRequest = null, blackSince = null;
  let pictureSampler = null;
  let preferH264 = typeof VideoDecoder === 'function' && typeof EncodedVideoChunk === 'function';
  let temporaryJpeg = false;
  const decoders = new Map(); // Each path keeps its own references while the direct stream is being tried.
  let decoderConfig = null, h264Config = null, lastPaintedPts = -Infinity;
  let decoderGen = 0, pendingStreamId = 0, pendingChunks = [];
  let frameRecoverySince = 0, lastKeyRequestAt = -Infinity, decoderRetries = 0, frameRecoveryRetries = 0;
  let rtcVideoCommitted = false, directFrameProbeAt = 0;

  let serverPin = '';
  function setServerPin(hex) {
    const clean = String(hex || '').replace(/[^0-9a-f]/gi, '').toLowerCase();
    serverPin = clean.length === 64 ? clean : '';
    const formatted = serverPin ? serverPin.slice(0, 12).toUpperCase().replace(/(.{4})(?=.)/g, '$1-') : '';
    const box = $('pair-key'), val = $('pair-key-value');
    if (box && val) {
      val.textContent = formatted;
      box.hidden = !formatted;
    }
    const secRow = $('settings-pin-row'), secVal = $('settings-pin-value');
    if (secRow && secVal) {
      secVal.textContent = formatted;
      secRow.hidden = !formatted;
    }
  }

  // What this controller tells the phone about itself when it pairs, so the phone's owner can tell devices apart.
  // The application supplies its own device details when available.
  let hostDevice = null;
  async function describeDevice() {
    if (hostDevice) return { ...hostDevice, client: 'app' };
    const ua = navigator.userAgent || '';
    const touchMac = /Macintosh/.test(ua) && navigator.maxTouchPoints > 1;
    const platform = /iPhone/.test(ua) ? 'ios'
      : /iPad/.test(ua) || touchMac ? 'ipados'
      : /Android/.test(ua) ? 'android'
      : /CrOS/.test(ua) ? 'chromeos'
      : /Macintosh|Mac OS X/.test(ua) ? 'macos'
      : /Windows/.test(ua) ? 'windows'
      : /Linux/.test(ua) ? 'linux' : 'web';
    const label = { ios: 'iPhone', ipados: 'iPad', android: words.thisPhoneTitle, chromeos: 'ChromeOS', macos: 'Mac', windows: 'Windows', linux: 'Linux' }[platform];
    let model = '', os = '';
    const iosVersion = ua.match(/OS (\d+)[_.](\d+)/);
    if (iosVersion && (platform === 'ios' || platform === 'ipados')) os = `${platform === 'ios' ? 'iOS' : 'iPadOS'} ${iosVersion[1]}.${iosVersion[2]}`;
    const androidVersion = ua.match(/Android (\d+(?:\.\d+)?)/);
    if (androidVersion) os = `Android ${androidVersion[1]}`;
    try {
      // Chromium browsers tell the model and system version when asked; others keep them to themselves.
      const hints = await navigator.userAgentData?.getHighEntropyValues?.(['model', 'platformVersion']);
      if (hints?.model) model = hints.model;
      if (!os && hints?.platformVersion && platform === 'windows') {
        os = parseInt(hints.platformVersion, 10) >= 13 ? 'Windows 11' : 'Windows 10';
      }
    } catch (_) {}
    return { name: model || label || words.controllerDevice, platform, model, os };
  }

  let connOnline = false, connStateText = '';
  const statusPill = $('status-pill');
  function updateStatusPill() {
    if (!statusPill) return;
    const isErr = linkKind === 'failed' || linkKind === 'ended';
    const isWarn = !isErr && (!connOnline || (rttMs !== null && rttMs > 60 && rttMs <= 150));
    const isPoor = isErr || (connOnline && rttMs !== null && rttMs > 150);
    const isGood = connOnline && !isPoor && !isWarn;
    statusDot?.classList.toggle('live', isGood);
    statusDot?.classList.toggle('warn', !isPoor && isWarn);
    statusDot?.classList.toggle('err', isPoor);
    statusPill.classList.toggle('good', isGood);
    statusPill.classList.toggle('fair', !isPoor && isWarn && connOnline);
    statusPill.classList.toggle('poor', isPoor);
    const route = routeLabel(videoTransport);
    const shortRoute = route === '–' ? '' : route.split(' · ')[0];
    const rttEl = $('nav-rtt');
    if (rttEl) {
      if (rttMs !== null && connOnline) {
        const ms = `${Math.round(rttMs)} ms`;
        rttEl.textContent = shortRoute && window.innerWidth > 520 ? `${shortRoute} · ${ms}` : ms;
      } else if (isErr) rttEl.textContent = words.navOffline;
      else if (linkKind === 'lost') rttEl.textContent = words.navReconnecting;
      else rttEl.textContent = connOnline ? words.connected : words.navConnecting;
    }
    const parts = [];
    if (connOnline && videoTransport && route !== '–') parts.push(route);
    else if (connStateText) parts.push(connStateText);
    if (connOnline && rttMs !== null) parts.push(`${Math.round(rttMs)} ms`);
    if (connOnline && lastFps > 0) parts.push(`${lastFps} fps`);
    const tip = parts.join(' · ') || words.connectionTitle;
    statusPill.dataset.label = tip;
    statusPill.setAttribute('aria-label', tip);
  }

  function state(text, online = false) {
    connOnline = online;
    connStateText = text;
    badge.textContent = text;
    statusDot.title = text;
    badge.classList.toggle('online', online);
    $('conn-card')?.classList.toggle('live', connOnline && linkKind === null);
    updateStatusPill();
  }

  function dropDecoder(transport) {
    if (transport === 'rtc') resetRtcFrames();
    const source = decoders.get(transport);
    decoders.delete(transport);
    if (source?.decoder && source.decoder.state !== 'closed') source.decoder.close();
  }

  function resetDecoder(clearPending = true) {
    decoderGen++;
    for (const transport of decoders.keys()) dropDecoder(transport);
    decoderConfig = null;
    h264Config = null;
    lastPaintedPts = -Infinity;
    pendingVideoFrame?.frame.close();
    pendingVideoFrame = null;
    if (clearPending) {
      pendingStreamId = 0;
      pendingChunks = [];
    }
  }

  function acceptsVideo(transport) {
    // The phone starts sending backup keyframes before the ICE grace timer expires.
    if (transport === 'ws') return !rtcVideoCommitted || !!rtc?.disconnectGrace;
    return !!rtc?.ready && (rtcVideoCommitted || (rtc.probeAt && performance.now() - rtc.probeAt < 6000));
  }

  function decoderOutput(source, transport, frame) {
    if (decoders.get(transport) !== source || !acceptsVideo(transport) || frame.timestamp < lastPaintedPts ||
        (pendingVideoFrame?.transport === 'rtc' && transport === 'ws' && rtc?.ready)) {
      frame.close();
      return;
    }
    source.hasOutput = true;
    pendingVideoFrame?.frame.close();
    pendingVideoFrame = { source, transport, frame, revision: displayRevision };
    if (!paintScheduled) { paintScheduled = true; requestAnimationFrame(paintVideoFrame); }
  }

  let softwareDecode = false;
  function decoderFailed(source, transport) {
    if (decoders.get(transport) !== source) return;
    dropDecoder(transport);
    if (transport === 'rtc') fallBackDirectVideo(rtc);
    else if (!softwareDecode && h264Config) {
      softwareDecode = true;
      initH264Decoder(h264Config, true);
    } else if (!hasRenderedFrame || videoTransport === 'ws') fallbackToJpeg();
  }

  function feedDecoderChunk(isKey, ptsUs, data, transport) {
    if (!decoderConfig || !acceptsVideo(transport)) return;
    let source = decoders.get(transport);
    if (!isKey && (!source || source.waitingForKey || source.decoder.decodeQueueSize > 4)) {
      if (source && source.decoder.decodeQueueSize > 4) source.waitingForKey = true;
      requestKeyFrame(transport);
      return;
    }
    try {
      if (!source) {
        source = {
          lastPts: -Infinity, waitingForKey: true,
          displayW: h264Config?.displayWidth || h264Config?.width,
          displayH: h264Config?.displayHeight || h264Config?.height
        };
        decoders.set(transport, source);
        source.decoder = new VideoDecoder({
          output: frame => decoderOutput(source, transport, frame),
          error: () => decoderFailed(source, transport),
        });
        source.decoder.configure(decoderConfig);
      }
      if (ptsUs <= source.lastPts) return;
      source.decoder.decode(new EncodedVideoChunk({
        type: isKey ? 'key' : 'delta',
        timestamp: ptsUs,
        data
      }));
      source.lastPts = ptsUs;
      source.waitingForKey = false;
    } catch (_) {
      decoderFailed(source, transport);
    }
  }

  function fallbackToJpeg(temporary = false) {
    temporaryJpeg = temporary;
    preferH264 = false;
    fallBackDirectVideo(rtc);
    frameRecoverySince = 0;
    setVideoTransport(null);
    resetDecoder();
    if (ws && ws.readyState === WebSocket.OPEN && wsAuthed) {
      streamBadge.textContent = 'JPEG';
      out.send(JSON.stringify({ type: 'video', mode: 'jpeg' }));
    }
  }

  async function initH264Decoder(config, retry = false) {
    const { streamId, codec, width, height, displayWidth, displayHeight, provisional = false } = config;
    if (engineRecovering || !preferH264 || !streamId || streamId < Math.max(h264Config?.streamId || 0, pendingStreamId)) return;
    if (provisional && h264Config?.streamId === streamId && !h264Config.provisional) return;
    if (retry) softwareDecode = true;
    const cfg = { codec, codedWidth: width, codedHeight: height, optimizeForLatency: true };
    if (softwareDecode) cfg.hardwareAcceleration = 'prefer-software';
    if (!retry) setDisplaySize(displayWidth || width, displayHeight || height);
    if (!retry && h264Config?.streamId === streamId) {
      if (h264Config.codec === codec && h264Config.width === width && h264Config.height === height) {
        h264Config.provisional = provisional;
        return;
      }
    }

    pendingChunks = pendingStreamId === streamId ? pendingChunks : [];
    pendingStreamId = streamId;
    resetDecoder(false);
    if (!retry) {
      frameRecoverySince = performance.now();
      decoderRetries = 0;
    }
    const gen = decoderGen;
    h264Config = { streamId, codec, width, height, displayWidth, displayHeight, provisional };
    try {
      let chosen = cfg;
      let support = await VideoDecoder.isConfigSupported(chosen);
      if (gen !== decoderGen || !preferH264) return;
      if (!support.supported && !softwareDecode) {
        const sw = { ...cfg, hardwareAcceleration: 'prefer-software' };
        const swSupport = await VideoDecoder.isConfigSupported(sw);
        if (gen !== decoderGen || !preferH264) return;
        if (swSupport.supported) {
          softwareDecode = true;
          chosen = sw;
          support = swSupport;
        }
      } else if (!support.supported && softwareDecode) {
        const plain = { ...cfg };
        delete plain.hardwareAcceleration;
        const plainSupport = await VideoDecoder.isConfigSupported(plain);
        if (gen !== decoderGen || !preferH264) return;
        if (plainSupport.supported) {
          softwareDecode = false;
          chosen = plain;
          support = plainSupport;
        }
      }
      if (!support.supported) { fallbackToJpeg(); return; }
      decoderConfig = chosen;
      if (pendingStreamId === streamId) {
        const queued = pendingChunks;
        pendingChunks = [];
        for (const chunk of queued) {
          if (gen !== decoderGen) break;
          feedDecoderChunk(chunk.key, chunk.pts, chunk.data, chunk.transport);
        }
      }
      // The first key frame can cross the network while the decoder is still being configured.
      if (gen === decoderGen && !decoders.size) requestKeyFrame();
    } catch (_) {
      if (gen === decoderGen) fallbackToJpeg();
    }
  }

  let pendingVideoFrame = null, paintScheduled = false;
  function paintVideoFrame() {
    paintScheduled = false;
    const pending = pendingVideoFrame;
    pendingVideoFrame = null;
    if (!pending) return;
    const { frame: videoFrame, source, transport, revision } = pending;
    try {
      if (engineRecovering || (localHomeShown && !localHomeLeaving) ||
          decoders.get(transport) !== source || !acceptsVideo(transport)) return;
      try {
        const matching = source.displayW === displayW && source.displayH === displayH;
        drawPicture(videoFrame, videoFrame.displayWidth, videoFrame.displayHeight, matching ? revision : -1);
      } catch (_) {
        decoderFailed(source, transport);
        return;
      }
      lastPaintedPts = videoFrame.timestamp;
      directFrameProbeAt = 0;
      if (transport === 'rtc' && !rtcVideoCommitted && out.send(JSON.stringify({ type: 'video_route', route: 'rtc' }))) {
        rtcVideoCommitted = true;
        dropDecoder('ws');
        updateQuality();
      }
      picturePresented(transport, transport === 'rtc' ? 'H.264 · RTC' : 'H.264');
    } finally {
      videoFrame.close();
    }
  }

  function drawPicture(image, width, height, revision) {
    // Hardware AVC encoders align scaled stream dimensions up to 16px macroblocks. Reject only a mismatched orientation/ratio.
    const aspectMatches = Math.abs(width * displayH - height * displayW) <= 16 * Math.max(displayW, displayH);
    paintedDisplayRevision = aspectMatches ? revision : -1;
    if (canvas.width !== width) canvas.width = width;
    if (canvas.height !== height) canvas.height = height;
    ctx.drawImage(image, 0, 0, width, height);
    if (edgeToEdge) paintEdgeColors();
    canvas.hidden = false;
  }

  // Fill the system areas from the picture's edges. Only the colours are drawn behind the system bars.
  // Sample the canvas because WebKit does not honour a source rectangle on a decoded video frame.
  function paintEdgeColors(now = performance.now()) {
    const width = canvas.width, height = canvas.height;
    if (!width || !height) return;
    if (now - edgeSampledAt < 250) return;
    edgeSampledAt = now;
    let top = EDGE_BLACK, bottom = EDGE_BLACK;
    // Only a picture that fills the screen meets the system areas; a letterboxed one keeps them black.
    const box = screen.getBoundingClientRect?.();
    if (box?.height > 0 && Math.abs(box.width * height / width - box.height) <= 2) {
      if (!edgeSamplerContext) edgeSamplerContext = edgeSampler.getContext('2d', { willReadFrequently: true });
      const context = edgeSamplerContext;
      if (!context?.getImageData) return;
      const rows = Math.min(2, height);
      try {
        context.drawImage(canvas, 0, 0, width, rows, 0, 0, EDGE_SAMPLES, 1);
        context.drawImage(canvas, 0, height - rows, width, rows, 0, 1, EDGE_SAMPLES, 1);
        const pixels = context.getImageData(0, 0, EDGE_SAMPLES, 2).data;
        top = edgeColor(pixels, 0);
        bottom = edgeColor(pixels, 1);
      } catch (_) { return; }
    }
    edgeTop.style.backgroundColor = top.css;
    edgeBottom.style.backgroundColor = bottom.css;
    workspace.classList.toggle('light-edge', bottom.luma >= .179);
    // Black and white have equal contrast at .179. Use a small margin to avoid flicker near that point.
    const statusLight = top.luma >= (edgeTopLight ? .17 : .19);
    if (statusLight !== edgeTopLight) {
      edgeTopLight = statusLight;
      updateStatusBar();
    }
  }

  function edgeColor(pixels, row) {
    // The middle value of each channel, so a title or an icon on a plain bar does not tint it.
    const channel = offset => {
      const values = [];
      for (let x = 0; x < EDGE_SAMPLES; x++) values.push(pixels[(row * EDGE_SAMPLES + x) * 4 + offset]);
      values.sort((a, b) => a - b);
      return values[values.length >> 1];
    };
    const r = channel(0), g = channel(1), b = channel(2);
    const linear = value => {
      const s = value / 255;
      return s <= .04045 ? s / 12.92 : ((s + .055) / 1.055) ** 2.4;
    };
    return { css: `rgb(${r}, ${g}, ${b})`, luma: linear(r) * .2126 + linear(g) * .7152 + linear(b) * .0722 };
  }

  function picturePresented(transport, mode) {
    hasRenderedFrame = true;
    frameRecoverySince = 0;
    frameRecoveryRetries = 0;
    wsVideoProbeAt = 0;
    if (localHomeLeaving) finishLeavingHome();
    if (streamBadge.textContent !== mode) streamBadge.textContent = mode;
    setVideoTransport(transport);
    if (transport !== 'http' && (linkKind !== null || !connOnline)) {
      setLink(null);
      state(words.connected, true);
      $('error').textContent = '';
    }
    recordFps();
  }

  let videoTransport = null;
  function setVideoTransport(transport) {
    if (videoTransport === transport) return;
    videoTransport = transport;
    if (transport) setTimeout(maybeShowDeskIntro, 700);
    showStats();
  }

  function routeLabel(transport) {
    if (!transport) return '–';
    // Both peers use STUN only. Video received on the data channel travels directly over ICE.
    if (transport === 'rtc') return rtc?.path === 'lan' ? words.routeLan : rtc?.path === 'p2p' ? words.routeP2p : words.routeRtc;
    if (inApp) {
      const phone = devices.find(p => p.ip === currentIp);
      if (phone?.route === 'accountless') {
        if (phone.tailcatPath === 'direct') return words.routeTailcatDirect;
        if (phone.tailcatPath === 'derp') return words.routeTailcatRelay;
      }
      return tailnetRoutes[phone?.route] || (iceServers.length ? words.routeTunnel : words.routeWs);
    }
    return transport === 'ws' ? words.routeWs : words.routeHttp;
  }

  function connectionStability() {
    if (linkKind !== null || !videoTransport) return null;
    const phone = inApp ? devices.find(p => p.ip === currentIp) : null;
    const relayed = videoTransport !== 'rtc' &&
      (phone?.route === 'derp' || phone?.route === 'peerRelay' || phone?.tailcatPath === 'derp');
    if (videoTransport === 'http') return { cls: 'err', label: words.stabPoor };
    if (rttMs === null) return { cls: 'ok', label: words.stabGood };
    const jitter = rttJitterMs || 0;
    if (!relayed && rttMs <= 50 && jitter <= 20) return { cls: 'ok', label: words.stabExcellent };
    if (!relayed && rttMs <= 120 && jitter <= 45) return { cls: 'ok', label: words.stabGood };
    if (rttMs <= 220 && jitter <= 80) return { cls: 'warn', label: words.stabFair };
    return { cls: 'err', label: words.stabPoor };
  }

  // Live numbers: interactive latency pill in the bottom bar, and full diagnostics + stability in settings.
  function showStats() {
    const rtt = rttMs === null ? '–' : (rttJitterMs !== null && rttJitterMs >= 1
      ? `${Math.round(rttMs)} ms ±${Math.round(rttJitterMs)}`
      : `${Math.round(rttMs)} ms`);
    $('st-rtt').textContent = rtt;
    $('st-fps').textContent = videoTransport ? `${lastFps} / ${streamCap} fps` : '–';
    $('st-rate').textContent = streamKbps ? `${(streamKbps / 1000).toFixed(1)} Mbps` : '–';
    const activeW = canvas.width, activeH = canvas.height;
    $('st-stream').textContent = videoTransport && activeW && activeH ? `${activeW} × ${activeH}` : '–';
    const route = routeLabel(videoTransport);
    $('st-route').textContent = route;
    const input = rtcControl() ? 'rtc' : live() ? 'ws' : null;
    const split = videoTransport && input && routeLabel(input) !== route;
    $('st-route-title').textContent = split ? words.videoPath : words.stRoute;
    $('input-route').hidden = !split;
    $('st-input-route').textContent = split ? routeLabel(input) : '';
    renderConnPill();
    $('conn-card')?.classList.toggle('live', connOnline && linkKind === null);
    updateStatusPill();
  }

  function recordFps() {
    frameCounter++;
    const now = performance.now();
    lastPaintAt = now;
    if (now - fpsWindowStart >= 1000) {
      const fps = Math.round(frameCounter * 1000 / (now - fpsWindowStart));
      lastFps = fps;
      showStats();
      frameCounter = 0;
      fpsWindowStart = now;
    }
  }

  let lockCooldownTimer = 0, lockCooldownUntil = 0, lockTriesLeft = 0;
  function clearLockCooldown() {
    clearInterval(lockCooldownTimer);
    lockCooldownTimer = 0;
    lockCooldownUntil = 0;
    const btn = $('unlock');
    if (btn) btn.disabled = false;
  }

  function startLockCooldown(ms, triesLeft) {
    clearLockCooldown();
    if (!ms || ms <= 0) return;
    lockCooldownUntil = Date.now() + ms;
    lockTriesLeft = triesLeft;
    const paint = () => {
      const left = lockCooldownUntil - Date.now();
      if (left <= 0) {
        clearLockCooldown();
        $('lock-error').textContent = '';
        return;
      }
      $('unlock').disabled = true;
      $('lock-error').textContent = words.lockWait(waitText(left), lockTriesLeft);
    };
    paint();
    lockCooldownTimer = setInterval(paint, 1000);
  }

  function showPair() {
    lockEpoch++;
    quickAvailable = quickEnabled = false;
    unlockGrant = '';
    clearLockCooldown();
    closeTasks();
    tellHost({ type: 'pair' });
    linkKind = null;
    stopped = true;
    engineRecovering = false;
    $('text-error').textContent = '';
    hasRenderedFrame = false;
    canvas.hidden = true;
    closeTransport();
    workspace.hidden = true;
    lockPanel.hidden = true;
    pairPanel.hidden = false;
    state(words.disconnected);
    focusAfterEntrance(pairPanel, 'pair-code');
  }

  // Manual locking waits for a user gesture. Only opening a phone starts authentication automatically.
  function showLock(status) {
    lockEpoch++;
    quickSetup = false;
    if (signing) quickPending?.finish(null);
    signing = systemFailed = false;
    $('use-password').disabled = false;
    setLockMode(quickEnabled && (quickAvailable || checkingSystem) && !status?.retryAfterMs ? 'system' : 'password');
    clearLockCooldown();
    closeTasks();
    tellHost({ type: 'pair' });
    linkKind = null;
    stopped = true;
    engineRecovering = false;
    hasRenderedFrame = false;
    canvas.hidden = true;
    unlockGrant = '';
    closeTransport();
    workspace.hidden = true;
    pairPanel.hidden = true;
    lockPanel.hidden = false;
    renderLockDevice();
    const pw = $('lock-password');
    if (pw) {
      pw.type = 'password';
      if (typeof status?.numeric === 'boolean') pw.inputMode = status.numeric ? 'numeric' : 'text';
    }
    const eye = $('lock-toggle');
    if (eye) {
      eye.setAttribute('aria-pressed', 'false');
      eye.setAttribute('aria-label', words.showPassword);
    }
    if (status && status.retryAfterMs > 0) startLockCooldown(status.retryAfterMs, status.triesLeft);
    else $('lock-error').textContent = status ? lockMessage(status) : '';
    state(words.disconnected);
    if (lockMode === 'password') focusAfterEntrance(lockPanel, 'lock-password');
  }

  // A field focused while its card is still sliding in gets its cursor drawn where the card started (WebKit), so
  // the field takes focus once the card's entrance has finished.
  function focusAfterEntrance(panel, id) {
    setTimeout(() => {
      const focus = () => { if (!panel.hidden) $(id)?.focus?.(); };
      const running = panel.querySelector?.('.auth-card')?.getAnimations?.() || [];
      if (running.length) Promise.all(running.map(a => a.finished)).then(focus, focus);
      else focus();
    }, 0);
  }

  // The lock screen names the device being opened, like a sign-in page names the account.
  let lockArt = '';
  function renderLockDevice() {
    const name = $('lock-name');
    if (name) name.textContent = phoneName ? withModel(phoneName, phoneModel) : words.thisPhoneTitle;
    const art = $('lock-art');
    if (art) art.className = `device-art lg art-${WALLPAPER_PRESETS.includes(lockArt) ? lockArt : 'cobalt'}`;
  }

  function waitText(ms) {
    const s = Math.ceil(ms / 1000);
    return s < 60 ? words.waitSec(s) : words.waitMin(Math.ceil(s / 60));
  }

  function lockMessage(s) {
    if (s.retryAfterMs > 0) return words.lockWait(waitText(s.retryAfterMs), s.triesLeft);
    if (s.error === 'wrong_password') return words.lockWrong(s.triesLeft);
    return '';
  }

  let quickBridge = false, quickAvailable = false, quickEnabled = false, quickSetup = false;
  let signing = false;
  let lockMode = 'password', checkingSystem = false, systemFailed = false, systemMethod = '';
  let quickId = 0, quickPending, lockEpoch = 0, availability;
  function nativeQuick(op, challenge) {
    if (!quickBridge || quickPending) return Promise.resolve(null);
    const id = ++quickId;
    return new Promise(resolve => {
      const timer = setTimeout(() => quickPending?.finish(null), op === 'available' ? 3500 : 91000);
      quickPending = { id, finish(result) {
        clearTimeout(timer);
        quickPending = null;
        resolve(result);
      } };
      tellHost({ type: 'quick_unlock', op, id, challenge });
    });
  }

  function renderQuick() {
    const method = hostDevice?.platform === 'windows' ? 'Windows Hello'
      : systemMethod === 'faceID' ? 'Face ID' : systemMethod === 'touchID' ? 'Touch ID' : '';
    const busy = checkingSystem || signing;
    $('system-status').textContent = busy ? words.unlocking : systemFailed ? words.quickFallback : words.lockedTitle;
    $('quick-sign').textContent = $('use-system').textContent = words.systemAction(method);
    $('quick-sign').disabled = busy;
    $('use-system').hidden = !(quickAvailable && quickEnabled);
    $('quick-setting').hidden = !(phoneHasPassword && quickBridge && (quickAvailable || quickEnabled));
    $('quick-setting').setAttribute('aria-checked', String(quickEnabled));
    $('quick-state').textContent = quickEnabled ? words.quickOn : words.quickOff;
  }

  function setLockMode(mode) {
    lockMode = mode;
    $('system-lock').hidden = mode !== 'system';
    $('lock-title').hidden = $('lock-form').hidden = $('lock-help').hidden = mode !== 'password';
    $('quick-offer').hidden = mode !== 'offer';
    renderQuick();
  }

  $('use-password').addEventListener('click', () => {
    if (lockMode !== 'system' || $('unlock').disabled) return;
    // Discard outstanding challenges and prompts before allowing password entry.
    if (signing) {
      lockEpoch++;
      quickPending?.finish(null);
      signing = false;
    }
    setLockMode('password');
    $('lock-password').focus();
  });
  $('use-system').addEventListener('click', () => {
    if ($('unlock').disabled || !quickEnabled || !quickAvailable) return;
    $('lock-password').value = '';
    setLockMode('system');
    quickSign();
  });

  async function quickPost(action, data = {}) {
    const headers = { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' };
    if (unlockGrant) headers['X-DD-Unlock'] = unlockGrant;
    const request = new AbortController();
    const deadline = setTimeout(() => request.abort(), 12000);
    try {
      const response = await fetch('/api/quick/' + action, {
        method: 'POST', headers, body: JSON.stringify(data), cache: 'no-store', signal: request.signal
      });
      if (!response.ok) throw Error('quick unlock');
      return await response.json();
    } finally { clearTimeout(deadline); }
  }

  async function quickSign() {
    const epoch = lockEpoch;
    if (lockMode !== 'system' || lockPanel.hidden || $('unlock').disabled || signing || quickPending) return;
    if (!quickEnabled || !quickAvailable) return;
    signing = true;
    renderQuick();
    $('lock-error').textContent = '';
    try {
      const { challenge } = await quickPost('challenge');
      if (epoch !== lockEpoch) return;
      if (!challenge) throw Error();
      const signed = await nativeQuick('sign', challenge);
      if (epoch !== lockEpoch) return;
      if (!signed?.signature) throw Error();
      $('use-password').disabled = $('unlock').disabled = true;
      const { grant } = await quickPost('unlock', { challenge, signature: signed.signature });
      if (epoch !== lockEpoch) return;
      if (!grant) throw Error();
      $('lock-password').value = '';
      unlockGrant = grant;
      start();
    } catch (_) {
      if (epoch === lockEpoch) systemFailed = true;
    } finally {
      if (epoch === lockEpoch) {
        signing = false;
        $('use-password').disabled = $('unlock').disabled = false;
        renderQuick();
      }
    }
  }

  $('quick-sign').addEventListener('click', quickSign);
  $('quick-skip').addEventListener('click', () => { if (unlockGrant) start(); });
  $('quick-enable').addEventListener('click', async () => {
    const epoch = lockEpoch;
    if (!unlockGrant || quickPending) return;
    $('quick-enable').disabled = $('quick-skip').disabled = true;
    try {
      const key = await nativeQuick('enable');
      if (epoch !== lockEpoch) return;
      if (!key?.publicKey || !key.algorithm) throw Error();
      const result = await quickPost('enable', { publicKey: key.publicKey, algorithm: key.algorithm });
      if (epoch !== lockEpoch) return;
      if (!result.ok) throw Error();
      quickEnabled = true;
      renderQuick();
      start();
    } catch (_) {
      if (epoch === lockEpoch) { start(); showNote(words.quickFailed); }
    } finally {
      $('quick-enable').disabled = $('quick-skip').disabled = false;
    }
  });
  $('quick-setting').addEventListener('click', async () => {
    toggleSettings(false);
    if (!quickEnabled) {
      showLock();
      quickSetup = true;
      return;
    }
    $('quick-setting').disabled = true;
    try {
      if (!(await quickPost('disable')).ok) throw Error();
      quickEnabled = false;
      renderQuick();
      await nativeQuick('delete');
    } catch (_) { showNote(words.quickFailed); }
    finally { $('quick-setting').disabled = false; }
  });

  // Asks the phone whether it wants a password before connecting.
  async function openPhone() {
    let lock = null;
    try {
      const response = await fetch('/api/lock', { headers: { Authorization: 'Bearer ' + token }, cache: 'no-store' });
      if (response.status === 401) { saveToken(''); showPair(); return; }
      if (response.ok) lock = await response.json();
    } catch (_) {}
    phoneHasPassword = !!lock?.required;
    if (typeof updateLockButton === 'function') updateLockButton();
    if (!lock?.required || unlockGrant) { start(); return; }
    quickEnabled = lock.quickEnabled === true;
    checkingSystem = quickBridge && lock.quickSupported === true;
    quickAvailable = false;
    showLock(lock);
    if (!checkingSystem) return;
    const epoch = lockEpoch;
    availability = nativeQuick('available');
    const result = await availability;
    if (epoch !== lockEpoch || lockPanel.hidden) return;
    checkingSystem = false;
    quickAvailable = !!result;
    systemMethod = result?.method || '';
    renderQuick();
    if (lockMode !== 'system') return;
    if (quickAvailable) quickSign();
    else {
      setLockMode('password');
      $('lock-password').focus();
    }
  }

  async function unlock() {
    const password = $('lock-password').value;
    const btn = $('unlock');
    if (lockMode !== 'password' || !password || btn.disabled || unlockGrant) return;
    const epoch = lockEpoch;
    btn.disabled = true;
    btn.textContent = words.unlocking;
    $('lock-error').textContent = '';
    let coolingDown = false;
    try {
      const send = () => fetch('/api/unlock', {
        method: 'POST',
        headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
        body: JSON.stringify({ password }),
        cache: 'no-store'
      });
      let response = await send();
      // 502 means the desktop app reached no live server on the Android device (it just restarted), so the
      // password was never checked; the desktop app has dropped the stale connection, and one more try gets through.
      if (response.status === 502) response = await send();
      let body = {};
      try { body = await response.json(); } catch (_) {}
      if (epoch !== lockEpoch) return;
      $('lock-password').value = '';
      if (response.ok) {
        clearLockCooldown();
        unlockGrant = body.grant || '';
        if (availability) await availability;
        if (epoch !== lockEpoch) return;
        if (unlockGrant && quickAvailable && !quickEnabled && (quickSetup || body.quickOffer)) setLockMode('offer');
        else start();
      } else if (response.status === 401) {
        saveToken('');
        showPair();
        if (body.reason === 'too_many_tries') $('pair-error').textContent = words.lockRemoved;
      } else if (body.retryAfterMs > 0) {
        coolingDown = true;
        startLockCooldown(body.retryAfterMs, body.triesLeft);
      } else {
        $('lock-error').textContent = lockMessage(body) || words.lockFailed;
      }
    } catch (_) {
      $('lock-error').textContent = words.lockFailed;
    } finally {
      btn.textContent = words.unlock;
      if (!coolingDown) btn.disabled = false;
    }
  }

  function closeTransport() {
    previewRequest?.abort();
    previewRequest = null;
    lastPreviewAt = -Infinity;
    blackSince = null;
    clearLocalHome();
    pendingJpeg = null;
    resetAudioPlayback();
    closeRtc();
    closeVideoSocket();
    closeSignaling();
    sessionId = '';
    sentQuality = '';
    frameRecoverySince = 0;
    lastKeyRequestAt = -Infinity;
    rttMs = null;
    rttJitterMs = null;
    lastFps = frameCounter = 0;
    fpsWindowStart = performance.now();
    setVideoTransport(null);
    showStats();
    if (pingTimer) { clearInterval(pingTimer); pingTimer = null; }
    resetDecoder();
  }

  function closeSignaling(resuming = false) {
    clearTimeout(connectTimer);
    clearHandoverProbe();
    if (statusTimer) { clearInterval(statusTimer); statusTimer = null; }
    if (pollTimer) { clearTimeout(pollTimer); pollTimer = null; }
    stopFallbackPoll();
    if (reconnectTimer) { clearTimeout(reconnectTimer); reconnectTimer = null; }
    if (ws) {
      const target = ws;
      ws = null;
      wsAuthed = false;
      try { target.close(resuming ? 4010 : 1000); } catch (_) {}
    }
  }

  async function api(path, method = 'GET', body, signal) {
    const requestToken = token, requestGrant = unlockGrant;
    const currentAuth = () => token === requestToken && unlockGrant === requestGrant && !signal?.aborted;
    const headers = { Authorization: 'Bearer ' + requestToken };
    if (requestGrant) headers['X-DD-Unlock'] = requestGrant;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const response = await fetch(path, {
      method, headers, signal,
      body: body === undefined ? undefined : JSON.stringify(body),
      cache: 'no-store'
    });
    if (response.status === 401) {
      if (currentAuth()) {
        saveToken('');
        showPair();
      }
      throw Error('unauthorized');
    }
    if (!response.ok) {
      let failure = {};
      try { failure = await response.json() || {}; } catch (_) {}
      const detail = failure.error || '';
      if (response.status === 403 && detail === 'locked' && currentAuth()) showLock();
      const error = Error(detail || words.operationFailed);
      error.status = response.status;
      error.code = detail;
      error.by = typeof failure.by === 'string' ? failure.by.slice(0, 100) : '';
      throw error;
    }
    return response;
  }

  async function pair(code, via = 'code') {
    code = String(code || '').replace(/\D/g, '');
    if (!code) return;
    const btn = $('pair');
    btn.disabled = true;
    btn.textContent = words.pairing;
    $('pair-error').textContent = '';
    try {
      if (!serverPin) {
        const error = Error('pairing');
        error.status = 403;
        error.reason = 'key_mismatch';
        throw error;
      }
      const body = { code, via, expectedKey: serverPin, device: await describeDevice() };
      const response = await fetch('/api/pair', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
        cache: 'no-store'
      });
      if (!response.ok) {
        let refusal = {};
        try { refusal = await response.json(); } catch (_) {}
        const error = Error('pairing');
        error.status = response.status;
        error.reason = refusal.reason;
        error.triesLeft = refusal.triesLeft;
        throw error;
      }
      const paired = await response.json();
      token = paired.token;
      if (!token) throw Error('pairing');
      saveToken(token);
      if (paired.phoneName) tellHost({ type: 'phone_info', name: paired.phoneName, model: paired.phoneModel });
      $('pair-code').value = '';
      openPhone();
    } catch (error) {
      console.error('pairing failed', error);
      showPair();
      $('pair-error').textContent = error.status === 429 ? words.tooManyRequests
        : error.reason === 'wrong_code' ? words.pairWrong(error.triesLeft)
        : error.reason === 'key_mismatch' ? words.pairKeyMismatch
        : error.reason === 'used_up' ? words.pairUsedUp
        : error.reason === 'expired' ? words.pairExpired
        : error.reason === 'no_code' ? words.pairNoCode
        : words.pairFailed;
    } finally {
      btn.textContent = words.pair;
      btn.disabled = false;
    }
  }

  async function renderJpegBlob(blob, transport, socket = null) {
    if (engineRecovering || (localHomeShown && !localHomeLeaving)) return;
    // Retain the visible picture during decoding and keep only the newest frame waiting to decode.
    pendingJpeg = { blob, transport, socket, h264Pts: lastPaintedPts, homeVideoGeneration, revision: displayRevision };
    if (decodingJpeg) return;
    decodingJpeg = true;
    while (pendingJpeg) {
      const next = pendingJpeg;
      pendingJpeg = null;
      let bitmap;
      try {
        bitmap = await decodeImageBlob(next.blob);
        if (stopped || engineRecovering || next.homeVideoGeneration !== homeVideoGeneration) continue;
        if (next.transport === 'ws') {
          if (next.socket !== mediaWs || !acceptsVideo('ws') || next.h264Pts !== lastPaintedPts) continue;
        } else if (live() || canResumeDirect()) continue;
        drawPicture(bitmap.image || bitmap, bitmap.width, bitmap.height, next.revision);
        picturePresented(next.transport, next.transport === 'ws' ? 'JPEG' : 'HTTP');
      } catch (_) {
        // A frame that fails to decode leaves the previous picture on screen.
      } finally {
        bitmap?.close();
      }
    }
    decodingJpeg = false;
  }

  function sendWsOrRest(wsPayload, restPath, restBody) {
    if (engineRecovering) return;
    const message = JSON.stringify(wsPayload);
    const channel = inputChannel();
    if (out.send(message, channel) || (channel && channel !== ws && live() && out.send(message, ws))) return;
    action(restPath, restBody);
  }

  async function action(path, data) {
    $('error').textContent = '';
    try {
      const res = await (await api('/api/' + path, 'POST', data)).json();
      if (res.ok === false && inputActions.has(path)) showInputFailure(path, res.error);
      if (typeof res.leakedToDefaultDisplay === 'boolean') {
        leakBanner.hidden = !res.leakedToDefaultDisplay;
      }
    } catch (e) {
      if (e.code === 'engine_unavailable') {
        if (!live()) showEngineRecovery();
        else if (!engineRecovering) $('error').textContent = words.engineUnavailable;
      } else if (e.code === 'in_use' && !live() && !canResumeDirect()) {
        endedByPhone('in_use', e.by);
      } else if (e.status === 409 && inputActions.has(path)) {
        showInputFailure(path, e.code);
      } else if (inputActions.has(path) && (e.status === 502 || e instanceof TypeError)) {
        showNote(words.sessionLost);
      } else {
        $('error').textContent = e.message === 'unauthorized' ? '' : (e.message || words.operationFailed);
      }
    }
  }

  // A short note over the picture for an action that did not go through.
  let noteTimer = 0;
  function showNote(message) {
    const note = $('text-error');
    note.textContent = message;
    clearTimeout(noteTimer);
    noteTimer = setTimeout(() => { note.textContent = ''; }, 6500);
  }
  const inputActions = new Set(['touch', 'tap', 'swipe', 'scroll', 'key', 'keyev', 'text']);

  function showInputFailure(op, error) {
    if (error === 'virtual display is not interactive' || error === 'virtual display unavailable') {
      showNote(words.inputScreenUnavailable);
    } else if (error === 'app_not_allowed') {
      showNote(words.inputAppUnavailable);
    } else if (error === 'touch injection refused' || error === 'key injection refused' ||
        error === 'scroll injection refused' || error === 'injectInputEvent returned false') {
      showNote(words.inputIgnored);
    } else if (typeof error === 'string' && error.startsWith('INPUT_INJECTION_DENIED:')) {
      showNote(words.inputDenied);
    } else {
      showNote(op === 'text' ? words.textFailed : words.inputFailed);
    }
  }


  // ---- transport: WebRTC data channels when they come up, the WebSocket otherwise.
  // The data channel gives a lost packet a short chance to recover and drops it past its deadline.
  const RTC_SIGNAL_TIMEOUT_MS = 12000, RTC_ICE_TIMEOUT_MS = 30000;
  const RTC_RETRY_BASE_MS = 2000, RTC_RETRY_MAX_MS = 30000;
  const RTC_CONTROL_TIMEOUT_MS = 4000, RTC_CONTROL_BUFFER_LIMIT = 32 * 1024;
  const RTC_DISCONNECT_GRACE_MS = 2500, RTC_PATH_PROBE_MS = 1200;
  const MAX_UNSENT_ICE = 64;
  let rtcFailCount = 0;
  let lastRtcAt = 0;
  let rtc = null, rtcId = 0, rtcRetry = 0;
  const frames = new Map(); // frameId -> chunks
  let lastFrameId = -1;

  function rtcControl() {
    // Inbound video can be healthy even when control packets no longer reach the phone.
    const channel = rtc?.ctl;
    if (rtc?.ready && !rtc.disconnectGrace && channel?.readyState === 'open' && rtc.controlPongAt &&
        performance.now() - rtc.controlPongAt <= RTC_CONTROL_TIMEOUT_MS &&
        channel.bufferedAmount < RTC_CONTROL_BUFFER_LIMIT) return channel;
    return null;
  }

  const inputChannel = () => rtcControl() || (live() ? ws : null);
  const canResumeDirect = () => !engineRecovering && !!sessionId && !!rtcControl();
  const out = {
    send(text, channel = inputChannel()) {
      if (engineRecovering || !channel) return false;
      if (channel.readyState !== 'open' && channel.readyState !== WebSocket.OPEN) return false;
      try { channel.send(text); return true; } catch (_) { return false; }
    }
  };

  function handleVideoPacket(streamId, key, pts, data, transport) {
    if (engineRecovering || (localHomeShown && !localHomeLeaving) || !preferH264 || !acceptsVideo(transport) ||
        streamId < Math.max(h264Config?.streamId || 0, pendingStreamId)) return;
    if (h264Config?.streamId === streamId && decoderConfig) {
      feedDecoderChunk(key, pts, data, transport);
      return;
    }

    if (streamId > pendingStreamId) {
      pendingStreamId = streamId;
      pendingChunks = [];
      if (!frameRecoverySince) frameRecoverySince = performance.now();
    }
    if (key) pendingChunks = pendingChunks.filter(chunk => chunk.transport !== transport);
    if (key || (pendingChunks.some(chunk => chunk.transport === transport) && pendingChunks.length < 16)) {
      pendingChunks.push({ key, pts, data, transport });
    }
  }

  function requestKeyFrame(transport = videoTransport, loss = false) {
    const source = decoders.get(transport);
    if (source) source.waitingForKey = true;
    const now = performance.now();
    if (!frameRecoverySince && (!videoTransport || transport === videoTransport)) frameRecoverySince = now;
    if (!inputChannel() || now - lastKeyRequestAt < 650) return;
    lastKeyRequestAt = now;
    out.send(JSON.stringify({ type: 'keyframe', loss: loss || undefined }));
  }

  function onRtcVideo(buffer) {
    const view = new DataView(buffer);
    if (view.byteLength <= 22 || view.getUint8(0) !== 3) return;
    lastRtcAt = performance.now();
    const key = (view.getUint8(1) & 1) !== 0;
    const id = view.getUint32(2), index = view.getUint16(6), count = view.getUint16(8);
    const streamId = view.getUint32(10), pts = Number(view.getBigInt64(14));
    if (!count || count > 64 || index >= count || id <= lastFrameId) return;
    if (streamId < Math.max(h264Config?.streamId || 0, pendingStreamId)) return;
    if (!acceptsVideo('rtc')) return;
    let f = frames.get(id);
    if (!f) {
      f = { parts: new Array(count), got: 0, streamId, pts, key };
      frames.set(id, f);
    }
    if (f.parts.length !== count || f.streamId !== streamId || f.pts !== pts || f.key !== key || f.parts[index]) return;
    f.parts[index] = new Uint8Array(buffer, 22);
    f.got++;
    // Bound incomplete frames even when every frame loses a fragment.
    for (const k of frames.keys()) if (k < id - 8) frames.delete(k);
    if (f.got !== count) return;
    f.completeAt = performance.now();
    drainRtcFrames();
  }

  let reorderTimer = 0;
  function resetRtcFrames() {
    clearTimeout(reorderTimer);
    reorderTimer = 0;
    frames.clear();
    lastFrameId = -1;
  }

  function drainRtcFrames() {
    clearTimeout(reorderTimer);
    reorderTimer = 0;
    while (frames.size) {
      const complete = [...frames.keys()].filter(id => frames.get(id).completeAt !== undefined);
      if (!complete.length) return;
      // A keyframe can start a new dependency chain immediately.
      const keys = complete.filter(id => frames.get(id).key);
      const id = keys.length ? Math.max(...keys) : Math.min(...complete);
      const f = frames.get(id);
      if (!f.key && lastFrameId >= 0 && id !== lastFrameId + 1) {
        // Only out-of-order frames wait. Later arrivals cannot extend this deadline.
        const first = Math.min(...complete.map(k => frames.get(k).completeAt));
        const remaining = first + Math.min(50, 18 + (rttJitterMs || 0)) - performance.now();
        if (remaining > 0 && complete.length < 8) {
          f.held = true;
          reorderTimer = setTimeout(drainRtcFrames, Math.ceil(remaining));
          return;
        }
        frameGaps++;
        lastFrameId = Math.max(...complete);
        for (const k of frames.keys()) if (k <= lastFrameId) frames.delete(k);
        requestKeyFrame('rtc', rtcVideoCommitted);
        return;
      }
      if (f.held) reorderedFrames++;
      for (const k of frames.keys()) if (k <= id) frames.delete(k);
      lastFrameId = id;
      const data = new Uint8Array(f.parts.reduce((size, part) => size + part.length, 0));
      let at = 0;
      for (const part of f.parts) { data.set(part, at); at += part.length; }
      handleVideoPacket(f.streamId, f.key, f.pts, data, 'rtc');
    }
  }

  function closeRtc() {
    clearTimeout(rtcRetry);
    rtcRetry = 0;
    const attempt = rtc;
    rtc = null;
    rtcVideoCommitted = false;
    directFrameProbeAt = 0;
    clearTimeout(attempt?.timeout);
    clearTimeout(attempt?.disconnectGrace);
    clearTimeout(attempt?.disconnectedTimer);
    clearTimeout(attempt?.restartTimer);
    clearTimeout(attempt?.pathTimer);
    attempt?.pc?.close();
    dropDecoder('rtc');
  }

  function sendRtcSignal(attempt, type, fields = {}) {
    if (ws !== attempt.socket || !live()) {
      if (type === 'rtc_ice' && attempt.unsentIce && attempt.unsentIce.length < MAX_UNSENT_ICE) {
        attempt.unsentIce.push(fields);
      }
      return false;
    }
    try { ws.send(JSON.stringify({ type, rtcId: attempt.id, ...fields })); return true; } catch (_) {
      if (type === 'rtc_ice' && attempt.unsentIce && attempt.unsentIce.length < MAX_UNSENT_ICE) {
        attempt.unsentIce.push(fields);
      }
      return false;
    }
  }

  function flushUnsentIce(attempt) {
    if (!attempt?.unsentIce?.length || ws !== attempt.socket || !live()) return;
    const queued = attempt.unsentIce.splice(0, attempt.unsentIce.length);
    for (const ice of queued) sendRtcSignal(attempt, 'rtc_ice', ice);
  }

  function flushLocalIce(attempt) {
    for (const ice of attempt.localIce) sendRtcSignal(attempt, 'rtc_ice', ice);
    attempt.localIce.length = 0;
  }

  function applyQueuedIce(attempt) {
    attempt.remoteSet = true;
    for (const ice of attempt.remoteIce) addRemoteIce(attempt, ice);
    attempt.remoteIce.length = 0;
  }

  // A peer-reflexive candidate can still be a LAN address. A hidden address
  // or a public IPv6 host address alone cannot establish an Internet hop.
  const PRIVATE_ADDRESS = /^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|169\.254\.|f[cd][0-9a-f]{2}:|fe[89ab][0-9a-f]:)/i;
  function candidateScope(candidate) {
    const address = (candidate?.address || candidate?.ip || '').replace(/^::ffff:/i, '');
    if (!address || !candidate.candidateType || candidate.candidateType === 'relay') return '';
    if (PRIVATE_ADDRESS.test(address) || /\.local\.?$/i.test(address)) return 'lan';
    if (candidate.candidateType === 'srflx' || candidate.candidateType === 'prflx') return 'public';
    return '';
  }
  async function detectRtcPath(attempt) {
    if (!attempt?.pc?.getStats) return;
    const check = attempt.pathCheck = (attempt.pathCheck || 0) + 1;
    attempt.pathCheckedAt = performance.now();
    try {
      const stats = await attempt.pc.getStats();
      let pair = null;
      stats.forEach(report => {
        if (!pair && report.type === 'transport' && report.selectedCandidatePairId) pair = stats.get(report.selectedCandidatePairId);
      });
      if (!pair) stats.forEach(report => {
        if (!pair && report.type === 'candidate-pair' && report.state === 'succeeded' && (report.selected || report.nominated)) pair = report;
      });
      if (rtc !== attempt || check !== attempt.pathCheck) return;
      const local = candidateScope(pair && stats.get(pair.localCandidateId));
      const remote = candidateScope(pair && stats.get(pair.remoteCandidateId));
      const path = local === 'lan' && remote === 'lan' ? 'lan'
        : iceServers.length && (remote === 'public' || local === 'public') ? 'p2p' : '';
      if (attempt.path !== path) {
        attempt.path = path;
        showStats();
      }
    } catch (_) {
      if (rtc === attempt && check === attempt.pathCheck && attempt.path) {
        attempt.path = '';
        showStats();
      }
    }
  }

  // An ICE restart keeps the data channels and finds a new path after the network changes, instead of starting over.
  // A phone that does not answer it within a few seconds gets a fresh connection as before.
  const RTC_RESTART_TIMEOUT_MS = 5000;
  async function restartRtcIce(attempt) {
    if (rtc !== attempt || attempt.restarting || !attempt.remoteSet || !attempt.pc) return false;
    if (!live() || ws !== attempt.socket) {
      attempt.restartAfterReconnect = true;
      return false;
    }
    attempt.restarting = true;
    attempt.restartAfterReconnect = false;
    // Trickle candidates belong to the new descriptions even if gathering starts during setLocalDescription.
    attempt.offerSent = false;
    attempt.remoteSet = false;
    try {
      const offer = await attempt.pc.createOffer({ iceRestart: true });
      if (rtc !== attempt) return false;
      await attempt.pc.setLocalDescription(offer);
      if (rtc !== attempt) return false;
      if (!sendRtcSignal(attempt, 'rtc_restart', { sdp: offer.sdp })) {
        await rollbackRtcRestart(attempt);
        if (rtc === attempt) {
          attempt.restartAfterReconnect = true;
          if (live()) restartRtcIce(attempt);
        }
        return false;
      }
      attempt.offerSent = true;
      flushLocalIce(attempt);
      clearTimeout(attempt.restartTimer);
      attempt.restartTimer = setTimeout(() => restartUnanswered(attempt), RTC_RESTART_TIMEOUT_MS);
      return true;
    } catch (error) {
      attempt.restarting = false;
      retryRtc(attempt, 'ICE restart failed: ' + error.name, 300);
      return false;
    }
  }

  async function rollbackRtcRestart(attempt) {
    await attempt.pc.setLocalDescription({ type: 'rollback' });
    if (rtc !== attempt) return;
    attempt.localIce.length = 0;
    attempt.remoteIce.length = 0;
    attempt.offerSent = attempt.remoteSet = true;
    attempt.restarting = false;
  }
  async function restartUnanswered(attempt) {
    if (rtc !== attempt || !attempt.restarting) return;
    if (!attempt.ready) { retryRtc(attempt, 'ICE restart unanswered', 300); return; }
    try { await rollbackRtcRestart(attempt); } catch (_) { retryRtc(attempt, 'ICE restart rollback failed', 300); }
  }
  async function applyRestartAnswer(attempt, sdp) {
    clearTimeout(attempt.restartTimer);
    try {
      await attempt.pc.setRemoteDescription({ type: 'answer', sdp });
      if (rtc === attempt) {
        applyQueuedIce(attempt);
        attempt.restarting = false;
        attempt.restartAfterReconnect = false;
      }
    } catch (error) {
      retryRtc(attempt, error.name, 300);
    }
  }

  function beginRtc() {
    if (!live() || rtc || typeof RTCPeerConnection !== 'function') return;
    const attempt = { id: ++rtcId, socket: ws, localIce: [], remoteIce: [], unsentIce: [] };
    rtc = attempt;
    attempt.timeout = setTimeout(() => retryRtc(attempt, 'SDP exchange timed out'), RTC_SIGNAL_TIMEOUT_MS);
    startRtc(attempt);
  }

  function retryRtc(attempt, reason, delay) {
    if (rtc !== attempt) return;
    if (attempt) {
      console.debug('WebRTC retry:', reason);
      sendRtcSignal(attempt, 'rtc_cancel');
    }
    const socket = ws;
    closeRtc();
    if (!live()) return;
    if (attempt?.authed && preferH264) requestKeyFrame();
    updateQuality();
    const wait = delay !== undefined ? delay : Math.min(RTC_RETRY_MAX_MS, RTC_RETRY_BASE_MS * (2 ** Math.min(rtcFailCount, 4)));
    if (delay === undefined) rtcFailCount++;
    rtcRetry = setTimeout(() => { if (ws === socket) beginRtc(); }, wait);
  }

  function refreshRtcReady(attempt) {
    if (rtc !== attempt || !attempt.authed || attempt.hostReady === false || attempt.video.readyState !== 'open' ||
        !['connected', 'completed'].includes(attempt.pc.iceConnectionState)) return;
    clearTimeout(attempt.disconnectGrace);
    attempt.disconnectGrace = null;
    clearTimeout(attempt.disconnectedTimer);
    attempt.disconnectedTimer = null;
    if (attempt.ready) return;
    attempt.ready = true;
    rtcFailCount = 0;
    lastRtcAt = performance.now();
    clearTimeout(attempt.timeout);
    if (temporaryJpeg) {
      preferH264 = true;
      temporaryJpeg = false;
      if (live()) out.send(JSON.stringify({ type: 'video', mode: 'h264' }), ws);
    }
    out.send(JSON.stringify({ type: 'ping', t: performance.now() }), attempt.ctl);
    updateQuality();
    detectRtcPath(attempt);
  }

  async function startRtc(attempt) {
    try {
      const pc = new RTCPeerConnection({ iceServers, iceCandidatePoolSize: 2 });
      attempt.pc = pc;
      const ctl = attempt.ctl = pc.createDataChannel('ctl');
      const video = attempt.video = pc.createDataChannel('video', { ordered: false, maxPacketLifeTime: 220 });
      const audioChannel = pc.createDataChannel('audio', { ordered: false, maxPacketLifeTime: 80 });
      audioChannel.binaryType = 'arraybuffer';
      audioChannel.onmessage = e => { if (rtc === attempt && e.data instanceof ArrayBuffer) handleAudioPacket(e.data); };
      const onChannelLoss = () => retryRtc(attempt, 'data channel closed');
      ctl.onclose = ctl.onerror = video.onclose = video.onerror = onChannelLoss;
      video.binaryType = 'arraybuffer';
      video.onopen = () => refreshRtcReady(attempt);
      video.onmessage = e => {
        if (rtc !== attempt || !(e.data instanceof ArrayBuffer)) return;
        refreshRtcReady(attempt);
        onRtcVideo(e.data);
      };
      ctl.onopen = () => { if (rtc === attempt) ctl.send(JSON.stringify({ type: 'auth', token })); };
      ctl.onmessage = e => {
        if (rtc !== attempt) return;
        lastRtcAt = performance.now();
        let msg;
        try { msg = JSON.parse(e.data); } catch (_) { return; }
        if (msg.type === 'auth_ok') {
          attempt.authed = true;
          refreshRtcReady(attempt);
        } else if (attempt.authed) {
          const now = performance.now();
          if (msg.type === 'pong' && msg.t > 0 && msg.t <= now && now - msg.t <= RTC_CONTROL_TIMEOUT_MS) {
            attempt.controlPongAt = now;
            if (attempt.pathTimer && msg.t >= attempt.pathProbeAt) {
              clearTimeout(attempt.pathTimer);
              attempt.pathTimer = null;
            }
            probeDirectVideo(now);
          }
          handleServerMessage(msg, 'rtc');
        }
      };
      pc.onicecandidate = e => {
        if (rtc !== attempt || !e.candidate?.candidate) return;
        const { candidate, sdpMid, sdpMLineIndex } = e.candidate;
        const ice = { candidate, sdpMid, sdpMLineIndex };
        if (attempt.offerSent) sendRtcSignal(attempt, 'rtc_ice', ice);
        else attempt.localIce.push(ice);
      };
      pc.oniceconnectionstatechange = () => {
        if (rtc !== attempt) return;
        const state = pc.iceConnectionState;
        if (state === 'closed') retryRtc(attempt, 'ICE closed');
        else if (state === 'failed') suspendRtc(attempt);
        else if (state === 'disconnected') waitForRtcRecovery(attempt);
        else if (state === 'connected' || state === 'completed') {
          const alreadyReady = attempt.ready;
          refreshRtcReady(attempt);
          if (alreadyReady) detectRtcPath(attempt);
        }
      };
      pc.onconnectionstatechange = () => {
        if (rtc !== attempt) return;
        if (pc.connectionState === 'closed') retryRtc(attempt, 'peer connection closed');
        else if (pc.connectionState === 'failed') suspendRtc(attempt);
      };
      const offer = await pc.createOffer();
      if (rtc !== attempt) return;
      await pc.setLocalDescription(offer);
      if (rtc !== attempt) return;
      sendRtcSignal(attempt, 'rtc_offer', { sdp: offer.sdp });
      attempt.offerSent = true;
      flushLocalIce(attempt);
    } catch (error) {
      retryRtc(attempt, error.name);
    }
  }

  function addRemoteIce(attempt, ice) {
    attempt.pc.addIceCandidate(ice).catch(error => {
      if (rtc === attempt) console.debug('WebRTC ICE candidate rejected:', error.name);
    });
  }

  async function applyRtcAnswer(attempt, sdp) {
    if (!attempt.offerSent || attempt.answerReceived) return;
    attempt.answerReceived = true;
    try {
      await attempt.pc.setRemoteDescription({ type: 'answer', sdp });
      if (rtc !== attempt) return;
      if (!attempt.ready) {
        clearTimeout(attempt.timeout);
        attempt.timeout = setTimeout(() => retryRtc(attempt, 'ICE checks timed out'), RTC_ICE_TIMEOUT_MS);
      }
      applyQueuedIce(attempt);
    } catch (error) {
      retryRtc(attempt, error.name);
    }
  }

  function fallBackDirectVideo(attempt) {
    if (!attempt || rtc !== attempt || (!rtcVideoCommitted && !attempt.probeAt)) return;
    attempt.probeAt = 0;
    attempt.videoRetryAt = performance.now() + 3000;
    rtcVideoCommitted = false;
    directFrameProbeAt = 0;
    dropDecoder('rtc');
    out.send(JSON.stringify({ type: 'video_route', route: 'ws' }));
    if (preferH264) requestKeyFrame('ws');
    updateQuality();
  }

  function waitForRtcRecovery(attempt) {
    if (attempt.disconnectGrace || attempt.disconnectedTimer) return;
    attempt.disconnectGrace = setTimeout(() => suspendRtc(attempt), RTC_DISCONNECT_GRACE_MS);
  }

  function suspendRtc(attempt) {
    if (rtc !== attempt || attempt.disconnectedTimer) return;
    clearTimeout(attempt.disconnectGrace);
    attempt.disconnectGrace = null;
    attempt.ready = false;
    attempt.controlPongAt = 0;
    fallBackDirectVideo(attempt);
    const restarting = attempt.restarting || attempt.remoteSet;
    if (restarting) restartRtcIce(attempt);
    attempt.disconnectedTimer = setTimeout(() => retryRtc(attempt, 'ICE disconnected'), restarting ? 6500 : 2200);
  }

  function pathChanged(networkChanged = false) {
    if (stopped || !token) return;
    if (!live()) {
      if (networkChanged && rtc) rtc.restartAfterReconnect = true;
      if (!ws || performance.now() - connectingSince > 1000) relink();
      return;
    }
    if (networkChanged && !rtc?.restarting) {
      if (rtc?.remoteSet && rtcControl()) {
        if (!rtc.pathTimer) {
          const attempt = rtc;
          attempt.pathProbeAt = performance.now();
          attempt.pathTimer = setTimeout(() => {
            attempt.pathTimer = null;
            restartRtcIce(attempt);
          }, RTC_PATH_PROBE_MS);
        }
      } else if (rtc?.remoteSet) restartRtcIce(rtc);
      else retryRtc(rtc, 'network changed', 350);
    }
    if (!handoverTimer) {
      const socket = ws;
      handoverPingAt = performance.now();
      handoverTimer = setTimeout(() => {
        clearHandoverProbe();
        if (ws === socket) relink();
      }, HANDOVER_PROBE_MS);
    }
    probeLinks();
  }
  window.addEventListener('online', () => pathChanged(true));
  navigator.connection?.addEventListener?.('change', () => pathChanged(true));
  document.addEventListener('visibilitychange', () => { if (!document.hidden) pathChanged(); });

  function handleRtcSignal(msg) {
    if (msg.type === 'network_changed') { pathChanged(true); return true; }
    if (!['rtc_answer', 'rtc_ice', 'rtc_state', 'rtc_error'].includes(msg.type)) return false;
    const attempt = rtc;
    if (!attempt || msg.rtcId !== attempt.id) return true;
    switch (msg.type) {
      case 'rtc_answer':
        if (attempt.restarting) applyRestartAnswer(attempt, msg.sdp);
        else applyRtcAnswer(attempt, msg.sdp);
        break;
      case 'rtc_ice': {
        const { candidate, sdpMid, sdpMLineIndex } = msg;
        const ice = { candidate, sdpMid, sdpMLineIndex };
        if (attempt.remoteSet) addRemoteIce(attempt, ice);
        else attempt.remoteIce.push(ice);
        break;
      }
      case 'rtc_state':
        attempt.hostReady = msg.ready === true;
        if (attempt.hostReady) refreshRtcReady(attempt);
        else if (attempt.ready) waitForRtcRecovery(attempt);
        break;
      case 'rtc_error':
        if (msg.reason === 'phone ICE failed') suspendRtc(attempt);
        else retryRtc(attempt, msg.reason);
        break;
    }
    return true;
  }

  function showEngineRecovery(reason) {
    if (reason !== undefined) engineReason = reason;
    engineRecovering = true;
    frameRecoverySince = 0;
    lastFps = 0;
    rttMs = null;
    setVideoTransport(null);
    state(engineTitle());
    setLink('engine');
    $('error').textContent = '';
    showStats();
  }

  function handleServerMessage(msg, transport) {
      if (msg.type === 'engine_recovering') { showEngineRecovery(msg.reason || ''); return; }
      if (msg.type === 'quality') { streamKbps = msg.kbps || 0; streamCap = msg.fps || 60; showStats(); return; }
      if (msg.type === 'pong') {
        if (!engineRecovering && msg.t && (transport === 'rtc') === !!rtcControl()) {
          const sample = Math.max(0, performance.now() - msg.t);
          if (rttMs !== null) {
            const delta = Math.abs(sample - rttMs);
            rttJitterMs = rttJitterMs === null ? delta : rttJitterMs * 0.7 + delta * 0.3;
          }
          rttMs = sample;
          if (transport === 'rtc' && rtcVideoCommitted) trackDirectLatency(rtc, sample);
          showStats();
        }
        return;
      }
      if (msg.type === 'audio_state') { handleAudioState(msg); return; }
      if (msg.type === 'wallpaper_result') {
        applyWallpaperState(msg);
        return;
      }
      if (msg.type === 'status' || msg.type === 'display_result') {
        if (msg.phoneName && (msg.phoneName !== phoneName || String(msg.phoneModel || '') !== phoneModel)) {
          phoneName = String(msg.phoneName);
          phoneModel = String(msg.phoneModel || '');
          phoneNamed = true;
          renderDevices();
          if (homeModuleReady) paintHomeHead();
          tellHost({ type: 'phone_info', name: phoneName, model: phoneModel, wallpaper: currentWallpaper });
        }
        applyWallpaperState(msg);
        const reportedDpi = Number(msg.density || msg.dpi || 0);
        if (reportedDpi > 0) displayDpi = reportedDpi;
        if (msg.nativeWidth) {
          phone = { w: msg.nativeWidth, h: msg.nativeHeight, dpi: msg.nativeDpi, custom: !!msg.custom };
        } else if (phone && 'custom' in msg) {
          phone.custom = !!msg.custom;
        }
        setDisplaySize(msg.width, msg.height);
        if (msg.type === 'status') scheduleFit();
        if (typeof msg.home === 'boolean') {
          const top = typeof msg.topComponent === 'string' ? msg.topComponent : '';
          const topIsApp = !!top && !top.endsWith('/.VirtualHomeActivity') && !top.endsWith('/com.ybblab.ddremote.VirtualHomeActivity');
          setPhoneHome(msg.home && !topIsApp);
        }
        if (msg.type === 'display_result') { $('error').textContent = msg.ok ? '' : words.sizeFailed; if (!msg.ok) setTimeout(() => { $('error').textContent = ''; }, 4000); }
      }
      if (msg.type === 'video_config') {
        initH264Decoder(msg);
        return;
      }
      if (msg.type === 'ended_by_phone') { endedByPhone(); return; }
      if (msg.type === 'taken_over') { endedByPhone('taken_over', msg.by || ''); return; }
      if (msg.type === 'locked') { showLock(); return; }
      if (msg.type === 'error' && msg.error === 'not_authorized') {
        token = '';
        saveToken('');
        showPair();
        return;
      }
      if (msg.type === 'apps_changed') { loadLocalApps(); return; }
      if (msg.type === 'home') { setPhoneHome(msg.visible === true); return; }
      if (msg.type === 'launch_result') {
        if (msg.leakedToDefaultDisplay === true) leakBanner.hidden = false;
        if (!homeLaunch || (msg.requestId !== undefined && msg.requestId !== homeLaunch.id)) return;
        if (msg.ok === true) {
          syncLocalHome(false);
          out.send(JSON.stringify({ type: 'status' }));
          const launchId = homeLaunch.id;
          homeLaunch.poll = setTimeout(() => {
            if (homeLaunch?.id === launchId && phoneHome && live()) out.send(JSON.stringify({ type: 'status' }));
          }, 500);
        } else {
          clearHomeLaunch();
          showNote(localizeServerError(msg.error));
        }
        return;
      }
      if (msg.type === 'keyboard_requested') {
        // An editor on the phone took focus, as a tap on a text field does: open this device's keyboard for it.
        if (workspace.hidden || screenLocked || engineRecovering || !$('settings').hidden ||
            workspace.classList.contains('home-active')) return;
        if (nativeKeyboard) {
          if (nativeKeyboardShown) layoutKeyboard(); // Focus moved to another field with the keyboard still up.
          else tellHost({ type: 'native_keyboard', show: true });
        } else if (keyboardInset !== null) {
          if (!(keyboardInset > 0) || document.activeElement !== imeInput) openRemoteKeyboard();
          else layoutKeyboard();
        }
        return;
      }
      if (msg.type === 'ack' && msg.op === 'compose') {
        if (msg.ok === false && composeText) {
          hostComposes = false;
          showLocalComposition();
        }
        return;
      }
      if (typeof msg.leakedToDefaultDisplay === 'boolean') {
        leakBanner.hidden = !msg.leakedToDefaultDisplay;
      }
      if ((msg.type === 'error' || msg.type === 'ack') && msg.error === 'engine_unavailable') {
        if (!engineRecovering) $('error').textContent = words.engineUnavailable;
      } else if (msg.type === 'ack' && msg.ok !== true && inputActions.has(msg.op)) {
        showInputFailure(msg.op, msg.error);
      } else if (msg.type === 'error' && msg.error) {
        $('error').textContent = localizeServerError(msg.error);
      } else if (msg.type === 'status' && msg.ok && $('error').textContent === words.engineUnavailable) {
        $('error').textContent = '';
      }
  }

  function localizeServerError(code) {
    if (code === 'engine_unavailable') return words.engineUnavailable;
    if (code === 'launch_display_unavailable') return words.launchDisplayUnavailable;
    if (code === 'unsupported_size' || code === 'resize_failed') return words.sizeFailed;
    if (code === 'too_many_requests') return words.tooManyRequests;
    return words.operationFailed;
  }

  // Measure control and direct paths separately: old video packets cannot keep a dead control link alive.
  const CONTROL_TIMEOUT_MS = 8500, RELAY_CONTROL_TIMEOUT_MS = 14000, SIGNAL_TIMEOUT_MS = 15000, CONNECT_TIMEOUT_MS = 19000, VIDEO_CONNECT_TIMEOUT_MS = 10000, HANDOVER_PROBE_MS = 2500;
  const VIDEO_QUIET_MS = 6000, VIDEO_KEYFRAME_TIMEOUT_MS = 4500;
  let lastControlAt = 0, connectTimer = null, connectingSince = 0;
  let handoverTimer = null, handoverPingAt = 0;

  function clearHandoverProbe() {
    clearTimeout(handoverTimer);
    handoverTimer = null;
    handoverPingAt = 0;
  }

  function probeWebSocketVideo(now, expectingVideo) {
    if (!live() || !expectingVideo || rtcVideoCommitted || document.hidden ||
        mediaWs?.readyState !== WebSocket.OPEN) {
      wsVideoExpectedAt = wsVideoProbeAt = 0;
      return;
    }
    if (!wsVideoExpectedAt) wsVideoExpectedAt = now;
    if (now - Math.max(wsVideoExpectedAt, lastPaintAt) < VIDEO_QUIET_MS) return;
    if (!wsVideoProbeAt) {
      // A static display may produce no frames until asked to draw one.
      wsVideoProbeAt = now;
      requestKeyFrame('ws');
    } else if (now - wsVideoProbeAt >= VIDEO_KEYFRAME_TIMEOUT_MS) {
      if (now - lastPreviewAt > 6000 && (linkKind === null || linkKind === 'opening')) setLink('picture');
      connectVideoSocket();
    }
  }

  function probeDirectVideo(now) {
    const channel = rtcControl();
    if (!preferH264 || rtcVideoCommitted || !channel || (localHomeShown && !localHomeLeaving) ||
        now < (rtc.videoRetryAt || 0) || (rtc.probeAt && now - rtc.probeAt < 12000)) return;
    rtc.probeAt = now;
    dropDecoder('rtc');
    out.send(JSON.stringify({ type: 'video_route', route: 'probe' }), channel);
  }

  function probeLinks() {
    if (!live() && !rtc?.ready) return;
    const now = performance.now();
    // The selected pair can change without a new ICE connection-state event.
    if (rtc?.ready && !document.hidden && now - rtc.pathCheckedAt >= 6000) detectRtcPath(rtc);
    if (!engineRecovering && rtc?.ready && now - lastRtcAt > 5800) suspendRtc(rtc);
    const phone = devices.find(p => p.ip === currentIp);
    const tailcatRelayed = phone?.route === 'accountless' && phone.tailcatPath !== 'direct';
    const timeout = rtcControl() ? SIGNAL_TIMEOUT_MS : tailcatRelayed ? RELAY_CONTROL_TIMEOUT_MS : CONTROL_TIMEOUT_MS;
    if (live() && now - lastControlAt > timeout) { relink(); return; }
    const ping = JSON.stringify({ type: 'ping', t: now });
    if (live()) ws.send(ping);
    if (rtc?.ready && rtc.ctl.readyState === 'open' && rtc.ctl.bufferedAmount < RTC_CONTROL_BUFFER_LIMIT) {
      rtc.ctl.send(ping);
    }
    const expectingVideo = !localHomeShown || localHomeLeaving;
    if (!engineRecovering && preferH264 && rtcVideoCommitted && expectingVideo && now - lastPaintAt > 5000) {
      if (!directFrameProbeAt) {
        directFrameProbeAt = now;
        requestKeyFrame('rtc', true);
      } else if (now - directFrameProbeAt >= 3000) fallBackDirectVideo(rtc);
    }
    if (mediaWs?.readyState === WebSocket.OPEN) {
      if (now - lastMediaAt > 6500) connectVideoSocket();
      else mediaWs.send('ping');
    }
    probeWebSocketVideo(now, !engineRecovering && expectingVideo);
    if (live() && !engineRecovering && expectingVideo && !document.hidden) {
      const stalled = now - Math.max(videoExpectedSince, lastPaintAt) > (hasRenderedFrame ? 6500 : 3500);
      // A decoded frame can still leave a black canvas. Compare it with an independently captured JPEG
      // before switching codecs, so an app that is actually drawing black keeps its normal video path.
      if (preferH264 && videoTransport && !stalled && isBlackPicture(canvas)) { if (blackSince === null) blackSince = now; }
      else blackSince = null;
      if (stalled || (blackSince !== null && now - blackSince >= 1500)) recoverPicture(now, !stalled);
      if (stalled && !hasRenderedFrame && linkKind === 'opening') setLink('picture');
    }
    if (lastFps && now - lastPaintAt > 2000) { lastFps = 0; showStats(); }
    if (!engineRecovering && preferH264 && frameRecoverySince && expectingVideo) {
      const waiting = now - frameRecoverySince;
      const transport = rtcVideoCommitted ? 'rtc' : 'ws';
      const decoder = decoders.get(transport);
      if (waiting > 2000 && decoderRetries === 0 && h264Config && decoder && !decoder.hasOutput) {
        // A resize can leave a configured decoder accepting chunks without output.
        // Recreate it on a fresh keyframe before switching codec implementations.
        decoderRetries++;
        dropDecoder(transport);
        requestKeyFrame(transport);
      } else if (waiting > 4500 && decoderRetries < 2 && h264Config && decoders.size) {
        decoderRetries = 2;
        initH264Decoder(h264Config, true);
      } else if (waiting > 8000 && rtcVideoCommitted && frameRecoveryRetries < 2) {
        frameRecoveryRetries++;
        frameRecoverySince = now;
        fallBackDirectVideo(rtc);
      } else if (waiting > 12000) {
        frameRecoveryRetries = 0;
        fallbackToJpeg(true);
      } else {
        requestKeyFrame();
      }
    }
  }

  function relink() {
    if (stopped || !token) return;
    if (!canResumeDirect()) {
      state(words.disconnected);
      setLink(hasRenderedFrame || wsOpenedOnce ? 'lost' : 'connecting');
    }
    connectWebSocket();
  }

  // ---- what the screen says while it has no picture: connecting, reconnecting, or that the phone can't be
  // reached and why. Never a black screen with nothing on it.
  const LINK_FAIL_MS = 25000;
  let linkKind = 'connecting', linkSince = performance.now(), linkAttempts = 1;
  const trouble = k => k === 'lost' || k === 'connecting' || k === 'failed';
  // The current phone's line in the settings: connected and by which route, or what the connection is doing.
  function showDeviceState() { renderConnPill(); }
  // The card's single status: "Connected · Stable" while the picture flows, otherwise what the link is doing.
  function renderConnPill() {
    const el = $('st-stability'), text = $('st-stability-text');
    if (!el || !text) return;
    const ok = linkKind === null && !!inputChannel();
    if (ok) {
      const stab = connectionStability();
      el.className = `status-pill ${stab ? stab.cls : 'ok'}`;
      text.textContent = stab ? `${words.connected} · ${stab.label}` : words.connected;
      return;
    }
    el.className = `status-pill ${linkKind === 'failed' || linkKind === 'ended' ? 'err' : 'warn'}`;
    text.textContent = linkKind === 'ended' ? endedTitle() : linkKind === 'failed' ? words.linkFailed
      : linkKind === 'lost' ? words.linkLost : linkKind === 'engine' ? engineTitle()
      : linkKind === 'picture' ? words.linkPicture : words.connecting;
  }
  function setLink(kind) {
    // While it says the phone can't be reached, further failed tries only count; it keeps trying meanwhile.
    if (linkKind === 'failed' && trouble(kind)) { linkAttempts++; showLink(); return; }
    if (kind === linkKind) { if (trouble(kind)) linkAttempts++; showLink(); return; }
    // A new spell of trouble starts the clock; moving within one (lost, then opening the screen) keeps it.
    if (!(trouble(linkKind) && (trouble(kind) || kind === 'opening'))) { linkSince = performance.now(); linkAttempts = 1; }
    linkKind = kind;
    tellHost({ type: 'link', state: kind });
    if (typeof updateLocalHome === 'function') updateLocalHome();
    showDeviceState();
    showLink();
    showStats();
  }
  function showLink() {
    const box = $('link');
    box.hidden = linkKind === null;
    box.dataset.state = linkKind || 'connected';
    box.classList.toggle('over', hasRenderedFrame || localHomeShown);
    if (linkKind === null) return;
    const ended = linkKind === 'ended';
    const failed = linkKind === 'failed';
    const picture = linkKind === 'picture';
    const engineIssue = linkKind === 'engine' && engineNeedsAction();
    const showActions = failed || picture || ended || engineIssue;
    $('link-spin').hidden = failed || ended || engineIssue;
    const icon = $('link-icon');
    if (icon) icon.hidden = !(failed || ended || engineIssue);
    $('link-actions').hidden = !showActions;
    const cancelPhones = $('link-cancel-phones');
    if (cancelPhones) cancelPhones.hidden = !inApp || showActions;
    $('link-retry').textContent = !ended ? words.retry
      : endedReason === 'in_use' ? words.continueUse : endedReason === 'taken_over' ? words.useHere : words.reconnect;
    if (ended) {
      $('link-title').textContent = endedTitle();
      $('link-detail').textContent = endedReason === 'in_use' ? words.inUseWhy(endedBy)
        : endedReason === 'taken_over' ? words.takenOverWhy : words.linkEndedWhy;
      return;
    }
    $('link-title').textContent = failed ? words.linkFailed
      : picture ? words.linkPicture
      : linkKind === 'engine' ? engineTitle()
      : linkKind === 'lost' ? words.linkLost
      : linkKind === 'opening' ? words.linkOpening
      : words.linkConnecting(phoneName);
    $('link-detail').textContent = failed ? words.linkFailedWhy
      : picture ? words.linkPictureHelp
      : linkKind === 'engine' ? engineHelp()
      : words.linkAttempt(linkAttempts);
  }
  setInterval(() => {
    if (linkKind === null) return;
    if (['connecting', 'lost', 'opening'].includes(linkKind) && performance.now() - linkSince > LINK_FAIL_MS) {
      setLink(live() || linkKind === 'opening' ? 'picture' : 'failed');
    } else showLink();
  }, 1000);

  function openSocket(path) {
    const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
    return new WebSocket(`${proto}//${location.host}${path}`);
  }

  function closeVideoSocket() {
    clearTimeout(mediaRetry);
    clearTimeout(mediaConnectTimer);
    const socket = mediaWs;
    mediaWs = null;
    wsVideoExpectedAt = wsVideoProbeAt = 0;
    socket?.close();
  }

  function connectVideoSocket() {
    if (!live() || !sessionId) return;
    closeVideoSocket();
    const socket = openSocket('/ws/video');
    mediaWs = socket;
    socket.binaryType = 'arraybuffer';
    mediaConnectTimer = setTimeout(() => mediaSocketLost(socket), VIDEO_CONNECT_TIMEOUT_MS);
    socket.onopen = () => {
      if (mediaWs !== socket || !live()) return;
      lastMediaAt = performance.now();
      wsVideoExpectedAt = lastMediaAt;
      socket.send(JSON.stringify({ type: 'auth', token, session: sessionId }));
    };
    socket.onmessage = e => {
      if (mediaWs !== socket) return;
      lastMediaAt = performance.now();
      clearTimeout(mediaConnectTimer);
      if (!(e.data instanceof ArrayBuffer)) return;
      const bytes = new Uint8Array(e.data);
      if (bytes.length > 9 && bytes[0] === 0x01) {
        renderJpegBlob(new Blob([bytes.subarray(9)], { type: 'image/jpeg' }), 'ws', socket);
      } else if (bytes.length > 14 && bytes[0] === 0x02) {
        const view = new DataView(e.data);
        handleVideoPacket(view.getUint32(2), (bytes[1] & 1) !== 0, Number(view.getBigInt64(6)), bytes.subarray(14), 'ws');
      } else if (bytes.length > 18 && bytes[0] === 0x03) {
        handleAudioPacket(e.data);

      }
    };
    socket.onclose = () => mediaSocketLost(socket);
  }

  function mediaSocketLost(socket) {
    if (mediaWs !== socket) return;
    closeVideoSocket();
    if (!rtc?.ready && !localHomeShown && linkKind === null) setLink('opening');
    mediaRetry = setTimeout(connectVideoSocket, 1200);
  }

  function connectWebSocket() {
    if (stopped || !token) return;
    const resumeSession = sessionId || undefined;
    if (resumeSession) closeSignaling(true);
    else closeTransport();
    const socket = openSocket('/ws');
    ws = socket;
    connectingSince = performance.now();
    connectTimer = setTimeout(() => { if (!wsAuthed) controlSocketLost(socket); }, CONNECT_TIMEOUT_MS);
    if (!canResumeDirect()) pollTimer = setTimeout(scheduleFallbackPoll, 350);

    socket.onopen = () => {
      if (ws !== socket) return;
      if (temporaryJpeg) {
        preferH264 = true;
        temporaryJpeg = false;
      }
      socket.send(JSON.stringify({ type: 'auth', token, unlock: unlockGrant, resumeSession, video: preferH264 ? 'h264' : 'jpeg',
        takeover: takeover || undefined }));
    };

    socket.onmessage = event => {
      if (ws !== socket) return;
      let msg;
      try { msg = JSON.parse(event.data); } catch (_) { return; }
      lastControlAt = performance.now();
      if (handoverTimer && msg.type === 'pong' && msg.t >= handoverPingAt) clearHandoverProbe();
      if (msg.type === 'auth_ok' && !wsAuthed && msg.session) {
        // Taking over is the owner's choice for this one connection; a later reconnect asks again.
        takeover = false;
        clearTimeout(connectTimer);
        clearTimeout(pollTimer);
        pollTimer = null;
        stopFallbackPoll();
        const resumed = resumeSession === msg.session;
        if (resumed) {
          if (rtc && !rtc.ready && !rtc.remoteSet && !rtc.restarting) closeRtc();
          if (rtc) {
            rtc.socket = socket;
            flushUnsentIce(rtc);
          }
          if (msg.mediaRebind) closeVideoSocket();
        } else if (resumeSession) {
          rtcFailCount = 0;
          closeRtc();
          closeVideoSocket();
          resetDecoder();
          // A replacement engine numbers its streams from scratch. Only a true resume
          // can reuse the old decoder and its duplicate/reordering checks.
          resetAudioStream();
          setVideoTransport(null);
        }
        sessionId = msg.session;
        iceServers = (msg.iceServers || []).map(urls => ({ urls }));
        if (resumed && msg.mediaRebind && rtc?.pc) {
          try { rtc.pc.setConfiguration?.({ iceServers }); }
          catch (_) { rtc.restartAfterReconnect = true; }
        }
        wsAuthed = wsOpenedOnce = true;
        wsConsecutiveFails = 0;
        engineRecovering = false;
        if (msg.engineRecovering === true) {
          showEngineRecovery(msg.engineReason || '');
        } else if (!resumed || linkKind === 'lost' || linkKind === 'failed') {
          videoExpectedSince = lastControlAt;
          setLink('opening');
          if (preferH264) frameRecoverySince = lastControlAt;
        }
        if (!resumed) streamBadge.textContent = preferH264 ? 'H.264' : 'JPEG';
        sentQuality = '';
        updateQuality();
        if (!mediaWs) connectVideoSocket();
        sentLocalHome = localHomeShown && !localHomeLeaving;
        socket.send(JSON.stringify({ type: 'local_home', on: sentLocalHome }));
        requestSound();
        loadLocalApps();
        if (resumed && rtc?.restartAfterReconnect) restartRtcIce(rtc);
        beginRtc();
        probeLinks();
        if (!pingTimer) pingTimer = setInterval(probeLinks, 1500);
        statusTimer = setInterval(() => { if (live()) socket.send(JSON.stringify({ type: 'status' })); }, 10000);
      } else if (!handleRtcSignal(msg)) {
        handleServerMessage(msg, 'ws');
      }
    };

    socket.onclose = event => controlSocketLost(socket, event.code, event.reason);
  }

  function controlSocketLost(socket, code, reason) {
    if (ws !== socket) return;
    if (code === 4001) {
      token = '';
      saveToken('');
      showPair();
      return;
    }
    if (code === 4003) { endedByPhone(); return; }
    if (code === 4004) { showLock(); return; }
    // One controller uses the phone at a time: another is using it (4005), or another took it over (4006).
    if (code === 4005) { endedByPhone('in_use', nameInReason(reason)); return; }
    if (code === 4006) { endedByPhone('taken_over', nameInReason(reason)); return; }
    const direct = canResumeDirect();
    if (rtc?.restarting) rtc.restartAfterReconnect = true;
    if (sessionId) closeSignaling(true);
    else closeTransport();
    if (!direct) {
      streamBadge.textContent = 'HTTP';
      if (wsOpenedOnce) state(words.disconnected);
      setLink(hasRenderedFrame || wsOpenedOnce ? 'lost' : 'connecting');
      scheduleFallbackPoll();
    }
    if (stopped || !token) return;
    wsConsecutiveFails++;
    const retryMs = wsConsecutiveFails <= 1 ? 150 : wsConsecutiveFails <= 3 ? 1000 : 3000;
    reconnectTimer = setTimeout(connectWebSocket, retryMs);
  }

  function stopFallbackPoll() {
    fallbackRequest?.abort();
    fallbackRequest = null;
  }

  function isBlackPicture(image) {
    if (!image.width || !image.height) return false;
    if (!pictureSampler) {
      const sample = document.createElement('canvas');
      sample.width = 8;
      sample.height = 6;
      pictureSampler = sample.getContext('2d', { willReadFrequently: true });
    }
    if (!pictureSampler?.getImageData) return false;
    try {
      pictureSampler.clearRect(0, 0, 8, 6);
      pictureSampler.drawImage(image, 0, 0, 8, 6);
      const pixels = pictureSampler.getImageData(0, 0, 8, 6).data;
      for (let i = 0; i < pixels.length; i += 4) {
        if (pixels[i] > 8 || pixels[i + 1] > 8 || pixels[i + 2] > 8) return false;
      }
      return true;
    } catch (_) { return false; }
  }

  let lastPreviewRequestAt = -Infinity;
  async function recoverPicture(now, checkBlack) {
    if (previewRequest || now - lastPreviewRequestAt < (checkBlack ? 5000 : 1800)) return;
    const request = previewRequest = new AbortController();
    lastPreviewRequestAt = now;
    const generation = homeVideoGeneration, socket = ws, previousPaint = lastPaintAt, revision = displayRevision;
    const deadline = setTimeout(() => request.abort(), 4000);
    let bitmap;
    try {
      const response = await api('/api/frame', 'GET', undefined, request.signal);
      bitmap = await decodeImageBlob(await response.blob());
      const source = bitmap.image || bitmap;
      if (request.signal.aborted || ws !== socket || !live() || engineRecovering || screenLocked ||
          generation !== homeVideoGeneration || (localHomeShown && !localHomeLeaving)) return;
      if (checkBlack ? !preferH264 || blackSince === null || !isBlackPicture(canvas) || isBlackPicture(source)
                     : lastPaintAt !== previousPaint) return;
      drawPicture(source, bitmap.width, bitmap.height, revision);
      lastPreviewAt = performance.now();
      hasRenderedFrame = true;
      if (localHomeLeaving) finishLeavingHome();
      if (checkBlack) fallbackToJpeg();
      setLink(null);
      state(words.connected, true);
    } catch (_) {
      // Keep the last picture and let the streaming recovery continue.
    } finally {
      clearTimeout(deadline);
      bitmap?.close();
      if (previewRequest === request) previewRequest = null;
    }
  }

  async function scheduleFallbackPoll() {
    if (stopped || fallbackRequest || canResumeDirect() || live()) return;
    const request = fallbackRequest = new AbortController();
    const deadline = setTimeout(() => request.abort(), 4000);
    try {
      const response = await api('/api/frame', 'GET', undefined, request.signal);
      const blob = await response.blob();
      if (fallbackRequest === request && !stopped && !live() && !canResumeDirect()) {
        engineRecovering = false;
        renderJpegBlob(blob, 'http');
      }
    } catch (e) {
      if (fallbackRequest === request && !stopped && token && !live() && !canResumeDirect()) {
        if (e.code === 'engine_unavailable') showEngineRecovery();
        else if (e.status === 503) { engineRecovering = false; if (linkKind !== 'picture') setLink('opening'); }
        else if (linkKind === 'engine' || linkKind === 'opening' || linkKind === 'picture') {
          engineRecovering = false;
          state(words.disconnected);
          setLink('lost');
        }
      }
    } finally {
      clearTimeout(deadline);
      if (fallbackRequest === request) {
        fallbackRequest = null;
        if (!stopped && !live() && !canResumeDirect()) pollTimer = setTimeout(scheduleFallbackPoll, 500);
      }
    }
  }

  // The phone's owner ended this connection, or another controller is using the phone: stay paired but do not
  // reconnect until asked to, so two controllers never take the phone back and forth by themselves.
  function endedByPhone(reason = 'phone', by = '') {
    endedReason = reason;
    endedBy = by;
    stopped = true;
    closeTransport();
    state(words.disconnected);
    if (linkKind === 'ended') showLink();
    setLink('ended');
  }
  const nameInReason = reason => String(reason || '').split('|').slice(1).join('|');
  function endedTitle() {
    return endedReason === 'in_use' ? words.inUseTitle(endedBy)
      : endedReason === 'taken_over' ? words.takenOverTitle(endedBy) : words.linkEnded;
  }

  function start() {
    stopped = false;
    wsOpenedOnce = false;
    wsConsecutiveFails = 0;
    reportedBarHeight = 0;
    pairPanel.hidden = true;
    lockPanel.hidden = true;
    workspace.hidden = false;
    leakBanner.hidden = true;
    state(words.connecting);
    linkKind = null;
    setLink('connecting');
    connectWebSocket();
  }

  $('pair').addEventListener('click', () => pair($('pair-code').value));
  $('pair-code').addEventListener('keydown', e => { if (e.key === 'Enter') pair(e.currentTarget.value); });
  // Six digits typed or pasted are enough; pairing starts by itself.
  $('pair-code').addEventListener('input', e => {
    const digits = e.currentTarget.value.replace(/\D/g, '').slice(0, 6);
    e.currentTarget.value = digits.length > 3 ? `${digits.slice(0, 3)} ${digits.slice(3)}` : digits;
    if (digits.length === 6 && !$('pair').disabled) pair(digits);
  });
  $('unlock').addEventListener('click', unlock);
  $('lock-password').addEventListener('keydown', e => { if (e.key === 'Enter') unlock(); });
  $('lock-toggle')?.addEventListener('click', () => {
    const pw = $('lock-password'), btn = $('lock-toggle');
    if (!pw || !btn) return;
    const shown = pw.type === 'text';
    pw.type = shown ? 'password' : 'text';
    btn.setAttribute('aria-pressed', String(!shown));
    btn.setAttribute('aria-label', shown ? words.showPassword : words.hidePassword);
    pw.focus?.();
  });
  const confirmDialog = $('confirm-dialog');
  let confirmAction = null;
  function closeConfirm(restoreFocus = false) {
    if (!confirmDialog || confirmDialog.hidden) return;
    confirmDialog.hidden = true;
    confirmAction = null;
    if (restoreFocus) $('forget')?.focus?.({ preventScroll: true });
  }
  function openConfirm(onConfirm) {
    if (!confirmDialog) {
      if (typeof confirm === 'function' && !confirm(words.forgetAsk)) return;
      onConfirm();
      return;
    }
    confirmAction = onConfirm;
    confirmDialog.hidden = false;
    $('confirm-cancel')?.focus?.({ preventScroll: true });
  }
  $('confirm-cancel')?.addEventListener('click', () => closeConfirm(true));
  $('confirm-ok')?.addEventListener('click', () => {
    const action = confirmAction;
    closeConfirm(false);
    action?.();
  });
  confirmDialog?.addEventListener('click', e => { if (e.target === confirmDialog) closeConfirm(true); });
  $('forget').addEventListener('click', () => {
    openConfirm(() => {
      toggleSettings(false);
      unlockGrant = '';
      token = '';
      saveToken('');
      showPair();
    });
  });
  $('back').addEventListener('click', () => sendWsOrRest({ type: 'key', key: 4 }, 'key', { key: 4 }));
  $('home').addEventListener('click', () => sendWsOrRest({ type: 'key', key: 3 }, 'key', { key: 3 }));
  function point(event) {
    if (canvas.hidden || paintedDisplayRevision !== displayRevision) return null;
    const box = canvas.getBoundingClientRect();
    const aspect = canvas.width / canvas.height;
    // Desktop fills the element; mobile edge-to-edge uses object-fit: contain.
    const w = edgeToEdge ? Math.min(box.width, box.height * aspect) : box.width;
    const h = edgeToEdge ? w / aspect : box.height;
    if (!(w > 0) || !(h > 0)) return null;
    const left = box.left + (box.width - w) / 2, top = box.top + (box.height - h) / 2;
    return {
      x: Math.max(0, Math.min(displayW - 1, Math.floor((event.clientX - left) * displayW / w))),
      y: Math.max(0, Math.min(displayH - 1, Math.floor((event.clientY - top) * displayH / h)))
    };
  }

  const live = () => ws && ws.readyState === WebSocket.OPEN && wsAuthed;
  window.addEventListener('pagehide', event => {
    if (!event.persisted) out.send(JSON.stringify({ type: 'session_end' }), live() ? ws : rtcControl());
  });
  const sendKeyCode = code => sendWsOrRest({ type: 'key', key: code }, 'key', { key: code });

  // ---- touch: every finger is forwarded, with the original timestamps, so pinch and fling feel native.
  const fingers = new Map(); // pointerId -> { slot, x, y }
  let gestureDownTime = 0, edgeCandidate = null;
  let gestureChannel = null;
  const EDGE_PX = 22, EDGE_TRIGGER = 56;

  function slotFor(pointerId) {
    const used = new Set([...fingers.values()].map(f => f.slot));
    for (let i = 0; i < 10; i++) if (!used.has(i)) return i;
    return -1;
  }

  function isChannelOpen(channel) {
    return !!channel && (channel.readyState === 'open' || channel.readyState === WebSocket.OPEN);
  }

  function sendTouch(action, idx, time) {
    if (screenLocked) return;
    if (action === 0 || !isChannelOpen(gestureChannel)) gestureChannel = inputChannel();
    if (!gestureChannel) return;
    const pts = [...fingers.values()].map(f => ({ id: f.slot, x: f.x, y: f.y }));
    if (!pts.length) return;
    out.send(JSON.stringify({
      type: 'touch', action, idx, pts,
      downTime: Math.round(gestureDownTime), eventTime: Math.round(time)
    }), gestureChannel);
    if (action === 1 || action === 3) gestureChannel = null;
  }

  function cancelActivePointers() {
    clearTimeout(pinchTimer);
    pinch = null;
    edgeCandidate = null;
    clearEdgeHints();
    if (!fingers.size) return;
    sendTouch(3, 0, performance.now());
    fingers.clear();
  }
  window.addEventListener('blur', cancelActivePointers);
  document.addEventListener('visibilitychange', () => { if (document.hidden) cancelActivePointers(); });

  const edgeL = $('edge-l'), edgeR = $('edge-r');
  function showEdgeProgress(c, e) {
    const dx = e.clientX - c.x, dy = e.clientY - c.y;
    const p = Math.max(0, Math.min(1, (c.side === 'left' ? dx : c.side === 'right' ? -dx : -dy) / EDGE_TRIGGER));
    if (c.side === 'left') { edgeL.style.opacity = p; edgeL.style.transform = `translateX(${p * 18 - 18}px)`; }
    if (c.side === 'right') { edgeR.style.opacity = p; edgeR.style.transform = `translateX(${18 - p * 18}px)`; }
  }
  function clearEdgeHints() {
    edgeL.style.opacity = 0; edgeR.style.opacity = 0;
  }

  function goBackGesture() { sendKeyCode(4); }
  function goHomeGesture() { sendKeyCode(3); }

  screen.addEventListener('contextmenu', e => { e.preventDefault(); goBackGesture(); });
  screen.addEventListener('auxclick', e => {
    if (e.button === 3) { e.preventDefault(); goBackGesture(); }
  });

  screen.addEventListener('pointerdown', e => {
    if ((e.pointerType === 'mouse' && e.button !== 0) || e.target.closest('#link')) return;
    e.preventDefault();
    if (fingers.size === 0) {
      positionIme(e);
      if (e.pointerType !== 'touch') imeInput.focus({ preventScroll: true });
    }
    try { screen.setPointerCapture(e.pointerId); } catch (_) {}
    const p = point(e);
    if (fingers.size === 0) {
      const box = screen.getBoundingClientRect();
      if (e.pointerType === 'touch') {
        const fromLeft = e.clientX - box.left < EDGE_PX, fromRight = box.right - e.clientX < EDGE_PX;
        const fromBottom = box.bottom - e.clientY < EDGE_PX;
        const keyboardEdge = nativeKeyboardShown && keyboardInset > 0 &&
          Math.min(box.bottom, workspace.getBoundingClientRect().bottom - keyboardInset) - e.clientY < EDGE_PX;
        if (fromLeft || fromRight || fromBottom || keyboardEdge) {
          const side = fromBottom ? 'bottom' : keyboardEdge ? 'keyboard' : fromLeft ? 'left' : 'right';
          edgeCandidate = { id: e.pointerId, x: e.clientX, y: e.clientY, side, p, t: e.timeStamp };
          return;
        }
      }
    }
    if (!p) return;
    const slot = slotFor(e.pointerId);
    if (slot < 0) return;
    const first = fingers.size === 0;
    fingers.set(e.pointerId, { slot, x: p.x, y: p.y });
    if (first) {
      gestureDownTime = e.timeStamp;
      sendTouch(0, 0, e.timeStamp);
    } else {
      sendTouch(5, [...fingers.keys()].indexOf(e.pointerId), e.timeStamp);
    }
  });

  screen.addEventListener('pointermove', e => {
    if (edgeCandidate && edgeCandidate.id === e.pointerId) { showEdgeProgress(edgeCandidate, e); return; }
    const finger = fingers.get(e.pointerId);
    if (!finger) return;
    const samples = e.getCoalescedEvents ? e.getCoalescedEvents() : [];
    const latest = samples.length ? samples[samples.length - 1] : e;
    const p = point(latest);
    if (!p) { cancelActivePointers(); return; }
    finger.x = p.x;
    finger.y = p.y;
    sendTouch(2, 0, latest.timeStamp || e.timeStamp);
  });

  function endPointer(e, cancel) {
    if (edgeCandidate && edgeCandidate.id === e.pointerId) {
      const c = edgeCandidate;
      edgeCandidate = null;
      clearEdgeHints();
      const dx = e.clientX - c.x, dy = e.clientY - c.y;
      if (!cancel && (c.side === 'bottom' || c.side === 'keyboard') &&
          nativeKeyboardShown && keyboardInset > 0 && dy > EDGE_TRIGGER && dy > Math.abs(dx)) {
        tellHost({ type: 'native_keyboard', show: false });
      } else if (!cancel && c.side === 'bottom' && -dy > EDGE_TRIGGER) goHomeGesture();
      else if (!cancel && c.side === 'left' && dx > EDGE_TRIGGER) goBackGesture();
      else if (!cancel && c.side === 'right' && -dx > EDGE_TRIGGER) goBackGesture();
      else if (!cancel && c.p && paintedDisplayRevision === displayRevision && Math.hypot(dx, dy) < 12 && inputChannel()) {
        // An edge tap is still a tap.
        gestureDownTime = c.t;
        const channel = inputChannel();
        const touch = { type: 'touch', idx: 0, pts: [{ id: 0, x: c.p.x, y: c.p.y }], downTime: Math.round(c.t) };
        out.send(JSON.stringify({ ...touch, action: 0, eventTime: touch.downTime }), channel);
        out.send(JSON.stringify({ ...touch, action: 1, eventTime: Math.round(e.timeStamp) }), channel);
      }
      return;
    }
    const finger = fingers.get(e.pointerId);
    if (!finger) return;
    e.preventDefault();
    const p = point(e);
    if (!p) { cancelActivePointers(); return; }
    finger.x = p.x;
    finger.y = p.y;
    if (cancel) {
      sendTouch(3, 0, e.timeStamp);
      fingers.clear();
      clearTimeout(pinchTimer);
      pinch = null;
    } else if (fingers.size === 1) {
      sendTouch(1, 0, e.timeStamp);
      fingers.clear();
      clearTimeout(pinchTimer);
      pinch = null;
    } else {
      sendTouch(6, [...fingers.keys()].indexOf(e.pointerId), e.timeStamp);
      fingers.delete(e.pointerId);
    }
  }
  screen.addEventListener('pointerup', e => endPointer(e, false));
  screen.addEventListener('pointercancel', e => endPointer(e, true));

  // ---- wheel and trackpad: real scroll events, one message per frame; pinch (ctrl+wheel) becomes two fingers.
  let wheelAcc = null, wheelFrame = 0;
  let pinch = null, pinchTimer = 0;

  function flushWheel() {
    wheelFrame = 0;
    if (!wheelAcc) return;
    const w = wheelAcc;
    wheelAcc = null;
    if (w.revision !== displayRevision || paintedDisplayRevision !== displayRevision) return;
    sendWsOrRest({ type: 'scroll', x: w.x, y: w.y, dx: w.dx, dy: w.dy }, 'swipe', {
      x1: w.x, y1: w.y, x2: w.x, y2: Math.max(0, Math.min(displayH - 1, Math.round(w.y + w.dy * 40))), duration: 140
    });
  }

  function pinchStep(e, p) {
    const now = performance.now();
    if (!pinch || !fingers.has(-1) || !fingers.has(-2)) {
      pinch = { cx: p.x, cy: p.y, spread: Math.round(displayW * 0.12), t0: now };
      gestureDownTime = now;
      fingers.clear();
      fingers.set(-1, { slot: 0, x: Math.max(0, p.x - pinch.spread), y: p.y });
      sendTouch(0, 0, now);
      fingers.set(-2, { slot: 1, x: Math.min(displayW - 1, p.x + pinch.spread), y: p.y });
      sendTouch(5, 1, now);
    }
    pinch.spread = Math.max(24, Math.min(Math.round(displayW * 0.45), pinch.spread - e.deltaY * 3));
    fingers.get(-1).x = Math.max(0, pinch.cx - pinch.spread);
    fingers.get(-2).x = Math.min(displayW - 1, pinch.cx + pinch.spread);
    sendTouch(2, 0, now);
    clearTimeout(pinchTimer);
    pinchTimer = setTimeout(() => {
      const t = performance.now();
      if (fingers.has(-2)) {
        sendTouch(6, 1, t);
        fingers.delete(-2);
      }
      if (fingers.has(-1)) sendTouch(1, 0, t);
      fingers.clear();
      pinch = null;
    }, 140);
  }

  screen.addEventListener('wheel', e => {
    e.preventDefault();
    const p = point(e);
    if (!p) return;
    if (e.ctrlKey && inputChannel()) { pinchStep(e, p); return; }
    const unit = e.deltaMode === 1 ? 1 : e.deltaMode === 2 ? 8 : 1 / 40;
    // A browser wheel down means content moves up; Android reports that as a negative scroll axis.
    const dx = Math.max(-12, Math.min(12, e.deltaX * unit));
    const dy = Math.max(-12, Math.min(12, -e.deltaY * unit));
    if (!wheelAcc || wheelAcc.revision !== displayRevision) {
      wheelAcc = { x: p.x, y: p.y, dx: 0, dy: 0, revision: displayRevision };
    }
    wheelAcc.x = p.x; wheelAcc.y = p.y;
    wheelAcc.dx = Math.max(-12, Math.min(12, wheelAcc.dx + dx));
    wheelAcc.dy = Math.max(-12, Math.min(12, wheelAcc.dy + dy));
    if (!wheelFrame) wheelFrame = requestAnimationFrame(flushWheel);
  }, { passive: false });

  // ---- keyboard: non-printable keys and shortcuts are real key events; typed text arrives as text,
  // so any host keyboard layout and IME (including Chinese composition) types what the user sees.
  const imeInput = $('ime-input');
  const imePreview = $('ime-preview');
  const keyboard = $('keyboard');
  let keyboardInset = null;
  let keyboardPan = 0, imePositioned = false;
  let imeX = .5, imeY = .5;
  imeInput.setAttribute('aria-label', words.screenInput);
  function positionIme(e) {
    const box = screen.getBoundingClientRect();
    if (!(box.width > 0) || !(box.height > 0)) return;
    imePositioned = true;
    imeX = Math.max(0, Math.min(1, (e.clientX - box.left) / box.width));
    imeY = Math.max(0, Math.min(1, (e.clientY - box.top) / box.height));
    imeInput.style.setProperty('--ime-x', `clamp(0px, ${imeX * 100}%, 100% - 2rem)`);
    imeInput.style.setProperty('--ime-y', `clamp(10px, ${imeY * 100}%, 100% - 10px)`);
    positionImePreview();
  }

  function positionImePreview() {
    if (imePreview.hidden) return;
    const view = workspace.getBoundingClientRect();
    const picture = screen.getBoundingClientRect();
    const x = picture.left - view.left + picture.width * imeX;
    const y = picture.top - view.top + picture.height * imeY;
    imePreview.style.setProperty('--ime-preview-x', `${Math.max(8, Math.min(x, view.width - 32))}px`);
    imePreview.style.setProperty('--ime-preview-y', `${Math.max(10, Math.min(y, view.height - (keyboardInset || 0) - 16))}px`);
  }

  function resetImeInput() {
    // A soft keyboard needs a character to delete before WebView emits beforeinput.
    imeInput.value = keyboardInset === null ? '' : '\u200b';
  }

  function layoutKeyboard() {
    const visible = keyboardInset > 0 && (document.activeElement === imeInput || nativeKeyboardShown);
    workspace.classList.toggle('ime-visible', visible);
    let pan = 0;
    if (visible && edgeToEdge && !workspace.classList.contains('home-active')) {
      const view = workspace.getBoundingClientRect();
      const picture = screen.getBoundingClientRect();
      // Undo the existing pan before measuring the selected spot. Keep the Android display and touch scale fixed.
      const anchor = picture.top + keyboardPan + picture.height * (imePositioned ? imeY : 1);
      const visibleBottom = view.top + view.height - keyboardInset - 40;
      pan = Math.min(keyboardInset, Math.max(0, Math.round(anchor - visibleBottom)));
    }
    keyboardPan = pan;
    workspace.style.setProperty('--keyboard-pan', `${pan}px`);
    positionImePreview();
  }

  function updateKeyboardInset(bottom) {
    if (!Number.isFinite(bottom) || bottom < 0) return;
    const wasOpen = keyboardInset > 0;
    keyboardInset = bottom;
    document.documentElement.classList.add('keyboard-overlay');
    workspace.style.setProperty('--keyboard-inset', `${bottom}px`);
    const active = document.activeElement === imeInput;
    layoutKeyboard();
    // Android can dismiss its keyboard without blurring the editor.
    if (wasOpen && bottom === 0 && active) imeInput.blur();
    if (wasOpen && bottom === 0) scheduleFit();
  }
  window.addEventListener('resize', layoutKeyboard);

  function openRemoteKeyboard() {
    imeInput.focus({ preventScroll: true });
    if (keyboardInset !== null) tellHost({ type: 'remote_keyboard', active: true, show: true });
  }

  keyboard.addEventListener('pointerdown', e => e.preventDefault());
  keyboard.addEventListener('click', () => {
    if (nativeKeyboard) { tellHost({ type: 'native_keyboard', show: !nativeKeyboardShown }); return; }
    const active = document.activeElement === imeInput;
    if (keyboardInset === null ? active : workspace.classList.contains('ime-visible')) {
      imeInput.blur();
      if (keyboardInset > 0) tellHost({ type: 'remote_keyboard', active: true, dismiss: true });
    } else openRemoteKeyboard();
  });
  imeInput.addEventListener('focus', () => {
    keyboard.setAttribute('aria-pressed', 'true');
    if (keyboardInset === null) return;
    resetImeInput();
    workspace.classList.toggle('ime-visible', keyboardInset > 0);
    tellHost({ type: 'remote_keyboard', active: true });
  });
  imeInput.addEventListener('blur', () => {
    keyboard.setAttribute('aria-pressed', 'false');
    if (!(keyboardInset > 0)) workspace.classList.remove('ime-visible');
  });
  document.addEventListener('focusin', e => {
    if (keyboardInset !== null && e.target !== imeInput && e.target.matches('input, textarea')) {
      workspace.classList.remove('ime-visible');
      tellHost({ type: 'remote_keyboard', active: false });
    }
  });
  const ANDROID_KEYS = {
    Enter: 66, NumpadEnter: 66, Backspace: 67, Delete: 112, Tab: 61, Escape: 111, Space: 62,
    ArrowUp: 19, ArrowDown: 20, ArrowLeft: 21, ArrowRight: 22,
    Home: 122, End: 123, PageUp: 92, PageDown: 93, Insert: 124,
    ShiftLeft: 59, ShiftRight: 60, ControlLeft: 113, ControlRight: 114, AltLeft: 57, AltRight: 58
  };
  for (let i = 0; i < 26; i++) ANDROID_KEYS['Key' + String.fromCharCode(65 + i)] = 29 + i;
  for (let i = 0; i < 10; i++) ANDROID_KEYS['Digit' + i] = 7 + i;
  const isMac = /Mac|iPhone|iPad/.test(navigator.platform || navigator.userAgent);
  keyboard.hidden = isMac && navigator.maxTouchPoints === 0;

  function metaOf(e) {
    // On macOS, Command is the shortcut key; Android's shortcuts use Ctrl. Meta is never forwarded.
    const ctrl = e.ctrlKey || (isMac && e.metaKey);
    return (e.shiftKey ? 0x1 | 0x40 : 0) | (e.altKey ? 0x2 | 0x10 : 0) | (ctrl ? 0x1000 | 0x2000 : 0);
  }

  function sendKeyEv(code, down, meta, repeat, channel = inputChannel()) {
    if (screenLocked) return;
    out.send(JSON.stringify({ type: 'keyev', key: code, down, meta, repeat: repeat || 0 }), isChannelOpen(channel) ? channel : inputChannel());
  }

  let composing = false, compositionEcho = '', echoTimer = 0;
  // The phone takes up to 1000 characters a message; longer text, such as a paste, goes in order in parts.
  const TEXT_PART = 1000;
  function commitText(text) {
    if (!text) return;
    hideLocalComposition();
    let part = '';
    for (const ch of text) {
      if (part.length + ch.length > TEXT_PART) { sendWsOrRest({ type: 'text', text: part }, 'text', { text: part }); part = ''; }
      part += ch;
    }
    if (part) sendWsOrRest({ type: 'text', text: part }, 'text', { text: part });
  }

  // Text still being composed (pinyin, a word Gboard has not finished) shows in the phone's editor as it is typed.
  // Only when the phone cannot show it does this page show it beside the cursor instead.
  let hostComposes = true, composeText = '', remoteComposition = false;
  function sendCompose(text) {
    composeText = text.slice(0, TEXT_PART).replace(/[\uD800-\uDBFF]$/u, '');
    const message = JSON.stringify({ type: 'compose', text: composeText });
    if (!composeText) {
      if (remoteComposition && !screenLocked) out.send(message);
      remoteComposition = false;
      hideLocalComposition();
      return;
    }
    if (hostComposes && !screenLocked && out.send(message)) {
      remoteComposition = true;
    } else {
      hostComposes = false;
      showLocalComposition();
    }
  }
  function finishComposition(text) {
    if (!text) { sendCompose(''); return; }
    composeText = '';
    remoteComposition = false;
    commitText(text);
  }
  function showLocalComposition() {
    if (keyboardInset === null && !nativeKeyboard) {
      imeInput.classList.toggle('composing', !!composeText);
      imeInput.style.setProperty('--ime-width', `${Math.max(2, Array.from(composeText).length + 1)}em`);
    } else {
      imePreview.textContent = composeText;
      imePreview.hidden = !composeText;
      positionImePreview();
    }
  }
  function hideLocalComposition() {
    imeInput.classList.remove('composing');
    imeInput.style.removeProperty('--ime-width');
    imePreview.hidden = true;
  }

  // ---- the app's own keyboard (iOS): a native text field takes the keys and composes Chinese and other scripts
  // with the system's own input methods; this page gets the finished text, the text being composed, and the keys.
  let nativeKeyboard = false, nativeKeyboardShown = false;
  function onNativeInput(m) {
    if (typeof m.shown === 'boolean') {
      nativeKeyboardShown = m.shown;
      keyboard.setAttribute('aria-pressed', String(m.shown));
      if (!m.shown) sendCompose('');
      layoutKeyboard();
      return;
    }
    if (typeof m.compose === 'string') {
      if (!composeText) hostComposes = true;
      sendCompose(m.compose);
      return;
    }
    if (typeof m.text === 'string') {
      finishComposition(m.text);
      return;
    }
    if (['Backspace', 'Enter', 'ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'].includes(m.key)) {
      sendEditingKey(ANDROID_KEYS[m.key], m.shift === true ? 0x1 | 0x40 : 0);
    }
  }

  imeInput.addEventListener('compositionstart', () => {
    composing = true;
    compositionEcho = '';
    hostComposes = true;
    composeText = '';
  });
  imeInput.addEventListener('compositionupdate', e => sendCompose(e.data || ''));
  imeInput.addEventListener('compositionend', e => {
    composing = false;
    const raw = (e.data || imeInput.value || '').replace(/\u200b/g, '');
    compositionEcho = raw;
    clearTimeout(echoTimer);
    // WebKit can dispatch a final input event for the same committed text in this turn.
    echoTimer = setTimeout(() => { compositionEcho = ''; }, 0);
    // Finished text replaces the composing text on the phone; nothing finished (Escape) removes it.
    finishComposition(raw);
    resetImeInput();
  });
  imeInput.addEventListener('input', e => {
    if (composing || e.isComposing || e.inputType === 'insertCompositionText') return;
    const raw = e.data ?? imeInput.value;
    const text = keyboardInset === null ? raw : String(raw || '').replace(/\u200b/g, '');
    if (!forwardEditingInput(e.inputType) && (!e.inputType || e.inputType.startsWith('insert')) && text !== compositionEcho) {
      commitText(text);
    }
    compositionEcho = '';
    resetImeInput();
  });
  imeInput.addEventListener('paste', e => {
    const text = e.clipboardData?.getData('text/plain');
    if (text === undefined) return;
    e.preventDefault();
    compositionEcho = '';
    commitText(text);
  });

  const forwardedKeys = new Map();
  imeInput.addEventListener('keydown', e => {
    if (composing || e.isComposing || e.key === 'Process' || e.keyCode === 229) return;
    compositionEcho = '';
    // Dead keys and AltGraph produce local text; macOS Option also produces printable characters.
    if (e.key === 'Dead' || e.getModifierState('AltGraph')) return;
    const code = ANDROID_KEYS[e.code];
    const ctrlLike = e.ctrlKey || e.metaKey;
    // Paste goes through the paste event so text from the host clipboard arrives intact.
    if (ctrlLike && e.code === 'KeyV') return;
    if (code === undefined) return;
    const printable = e.key.length === 1 && !ctrlLike && (!e.altKey || isMac);
    if (printable) return; // typed through the input event
    e.preventDefault();
    if (!inputChannel()) return;
    if (!forwardedKeys.has(code)) forwardedKeys.set(code, inputChannel());
    sendKeyEv(code, true, metaOf(e), e.repeat ? 1 : 0, forwardedKeys.get(code));
  });
  imeInput.addEventListener('keyup', e => {
    const code = ANDROID_KEYS[e.code];
    const channel = forwardedKeys.get(code);
    if (!forwardedKeys.delete(code)) return;
    e.preventDefault();
    sendKeyEv(code, false, metaOf(e), 0, channel);
  });
  imeInput.addEventListener('blur', () => {
    forwardedKeys.forEach((channel, code) => sendKeyEv(code, false, 0, 0, channel));
    forwardedKeys.clear();
  });

  function sendEditingKey(code, meta = 0) {
    const channel = inputChannel();
    // Android text fields track the modifier press itself for Shift+arrow selection.
    if (meta & 1) sendKeyEv(ANDROID_KEYS.ShiftLeft, true, meta, 0, channel);
    sendKeyEv(code, true, meta, 0, channel);
    sendKeyEv(code, false, meta, 0, channel);
    if (meta & 1) sendKeyEv(ANDROID_KEYS.ShiftLeft, false, 0, 0, channel);
  }
  function forwardEditingInput(type) {
    const code = { deleteContentBackward: 67, deleteContentForward: 112, insertLineBreak: 66, insertParagraph: 66 }[type];
    if (!code) return false;
    sendEditingKey(code);
    return true;
  }
  imeInput.addEventListener('beforeinput', e => {
    if (!composing && !e.isComposing && e.cancelable && forwardEditingInput(e.inputType)) e.preventDefault();
  });
  let qualityPreset = 'ultra';
  try { qualityPreset = localStorage.getItem('dd-remote-quality') || qualityPreset; } catch (_) {}
  function trackDirectLatency(attempt, sample) {
    if (!attempt.videoRtt) attempt.videoRtt = [];
    const samples = attempt.videoRtt;
    samples.push(sample);
    if (samples.length > 6) samples.shift();
    const floor = attempt.videoRttFloor ?? Math.min(...samples);
    // A consistently high RTT may just be distance. Repeated spikes above this path's recent floor indicate
    // queueing or instability, even when the encoder's send queue and ICE connection still look healthy.
    const spikes = samples.filter(rtt => rtt >= Math.max(125, floor + 80, floor * 1.5)).length;
    const previous = attempt.videoLimit;
    let next = previous;
    if (spikes >= 2) next = Math.min(3, (previous || 0) + 1);
    else if (previous && samples.length === 6 && spikes === 0) next = previous - 1;
    if (next === previous) return;
    attempt.videoLimit = next;
    attempt.videoRttFloor = next ? floor : undefined;
    samples.length = 0;
    updateQuality();
  }

  function updateQuality() {
    if (!live()) return;
    const phone = devices.find(p => p.ip === currentIp);
    const limitTailcat = !rtcVideoCommitted && phone?.route === 'accountless' && phone.tailcatPath !== 'direct';
    const relay = !rtcVideoCommitted && (phone?.route === 'derp' || phone?.route === 'peerRelay');
    // Keep a detected weak-link cap during a temporary video fallback on the same peer.
    const limitDirect = preferH264 ? rtc?.videoLimit : undefined;
    let maxFps = 60, maxKbps = 0;
    if (limitTailcat) { maxFps = 10; maxKbps = 500; }
    else if (relay) { maxFps = 15; maxKbps = 1000; }
    else if (limitDirect === 1) { maxFps = 45; maxKbps = 3500; }
    else if (limitDirect === 2) { maxFps = 30; maxKbps = 1800; }
    else if (limitDirect === 3) { maxFps = 15; maxKbps = 800; }
    const text = JSON.stringify({
      // Adjust the direct stream in place. Changing the preset scale would restart the encoder.
      type: 'quality', preset: limitTailcat ? 'smooth' : qualityPreset,
      maxFps, maxKbps,
    });
    if (text === sentQuality) return;
    sentQuality = text;
    ws.send(text);
  }
  seg($('quality'), qualityPreset);
  onSeg($('quality'), v => {
    qualityPreset = v;
    seg($('quality'), v);
    try { localStorage.setItem('dd-remote-quality', v); } catch (_) {}
    if (live() && preferH264) frameRecoverySince = performance.now();
    updateQuality();
  });

  // ---- screen size: portrait uses the Android device's own shape (native or scaled down);
  // landscape uses common tablet sizes so apps show their large-screen layouts.
  let phone = null; // { w, h, dpi, custom } the Android device's own portrait screen, once reported
  let displayDpi = 0;
  const TABLET_PRESETS = [
    { id: 'tablet-standard', w: 1920, h: 1200, dpi: 240, labelKey: 'tabletStandard' },
    { id: 'tablet-hd', w: 2560, h: 1600, dpi: 320, labelKey: 'tabletHd' },
    { id: 'tablet-classic', w: 1600, h: 1200, dpi: 240, labelKey: 'tabletClassic' },
    { id: 'tablet-light', w: 1280, h: 800, dpi: 160, labelKey: 'tabletLight' },
  ];
  const evenInt = v => Math.max(2, Math.round(v / 2) * 2);
  // A custom landscape size keeps the tablet layout: about 720dp across its short side.
  function tabletDpiFor(w, h) {
    return Math.max(160, Math.min(320, Math.round((Math.min(w, h) * 160) / 720)));
  }
  function portraitSize(shortSide) {
    return { w: evenInt(shortSide), h: evenInt(shortSide * phone.h / phone.w) };
  }
  function resOptions(landscape) {
    if (landscape) {
      return TABLET_PRESETS.map(p => ({ id: p.id, size: { w: p.w, h: p.h }, dpi: p.dpi, label: words[p.labelKey] }));
    }
    const list = [{ id: 'native', size: portraitSize(phone.w), label: words.native }];
    for (const s of [1080, 720, 540]) if (s < phone.w - 8) list.push({ id: String(s), size: portraitSize(s), label: s + 'p' });
    return list;
  }
  // A touch screen cannot take the picture's shape the way a desktop window does, so by default the virtual screen
  // takes the space above the bar instead: same shape, and about one Android dp per CSS pixel here.
  let touchController = touchUI;
  let fitScreen = touchController;
  let inMultiWindow = false;
  function loadFitPreference() {
    fitScreen = touchController;
    try {
      const kept = localStorage.getItem('dd-remote-fit');
      if (touchController && kept !== null) fitScreen = kept === '1';
    } catch (_) {}
  }
  loadFitPreference();
  const stage = document.querySelector('#workspace .stage');
  let fitTimer = 0, fitAsked = '', fitBox = null;
  function setFitScreen(on) {
    fitScreen = touchController && on;
    try { localStorage.setItem('dd-remote-fit', fitScreen ? '1' : '0'); } catch (_) {}
  }
  function fitSize() {
    if (!phone || !stage) return null;
    const box = stage.getBoundingClientRect();
    const cssShort = Math.min(box.width, box.height), cssLong = Math.max(box.width, box.height);
    if (cssShort < 120) return null;
    // Never more pixels across than the Android device's own screen, so the encoder works no harder than usual.
    let short = Math.min(phone.w, phone.h, Math.round(cssShort * (window.devicePixelRatio || 1)));
    let long = short * cssLong / cssShort;
    const scale = Math.min(1, 3840 / long, Math.sqrt(4_600_000 / (short * long)));
    short = evenInt(short * scale); long = evenInt(long * scale);
    if (short < 360) return null;
    const dpi = Math.max(120, Math.min(640, Math.round(short * 160 / cssShort)));
    return box.width >= box.height ? { w: long, h: short, dpi } : { w: short, h: long, dpi };
  }
  function applyFit() {
    if (!fitScreen || inMultiWindow || !live() || keyboardInset > 0) return;
    // Space taken from the bottom alone (the on-screen keyboard, also while it slides away) leaves the virtual
    // screen as it is; turning this device always changes the width, and the space coming back fits again.
    const box = stage.getBoundingClientRect();
    if (keyboardInset === null && fitBox && Math.abs(box.width - fitBox.width) < 1 && box.height < fitBox.height - 1) return;
    fitBox = { width: box.width, height: box.height };
    const size = fitSize();
    if (!size) return;
    // Ignore small viewport rounding differences without restarting the virtual display.
    const tolerance = 2 * (window.devicePixelRatio || 1);
    const sameSize = Math.abs(size.w - displayW) <= tolerance && Math.abs(size.h - displayH) <= tolerance;
    if (sameSize && (!displayDpi || Math.abs(size.dpi - displayDpi) <= 4)) return;
    // Ask once per shape, so a refused size or another controller's choice does not start a tug of war.
    const key = `${size.w}x${size.h}@${size.dpi}`;
    if (key === fitAsked) return;
    fitAsked = key;
    sendDisplay(size.w, size.h, size.dpi);
  }
  function scheduleFit() {
    if (!fitScreen) return;
    clearTimeout(fitTimer);
    fitTimer = setTimeout(applyFit, 350);
  }
  function refreshEdgeColors() {
    edgeSampledAt = -Infinity;
    if (edgeToEdge && !canvas.hidden) paintEdgeColors();
  }
  if (touchController && stage && typeof ResizeObserver === 'function') {
    new ResizeObserver(() => { scheduleFit(); refreshEdgeColors(); }).observe(stage);
  }

  let landscapeNow = false;
  function currentChoice() {
    if (fitScreen) return 'fit';
    const hit = resOptions(landscapeNow).find(o => Math.abs(o.size.w - displayW) <= 2 && Math.abs(o.size.h - displayH) <= 2);
    return hit ? hit.id : 'custom';
  }
  function updateSizeControls() {
    if (!phone) return;
    landscapeNow = displayW > displayH;
    seg($('orient'), landscapeNow ? 'landscape' : 'portrait');
    const resTitle = $('res-title');
    if (resTitle) resTitle.textContent = landscapeNow ? words.resLandscape : words.resPortrait;
    const list = $('res-list');
    const choice = currentChoice();
    list.innerHTML = '';
    const fit = touchController ? fitSize() : null;
    const options = resOptions(landscapeNow);
    if (fit) options.unshift({ id: 'fit', size: fit, label: words.fitScreen });
    for (const o of options) {
      const b = document.createElement('button');
      b.type = 'button'; b.dataset.v = o.id; b.setAttribute('role', 'radio');
      b.className = 'row no-tile';
      b.innerHTML = '<span class="text"><span class="t-body"></span></span><span class="value"></span><span class="check" aria-hidden="true"></span>';
      b.querySelector('.t-body').textContent = o.label;
      b.querySelector('.value').textContent = `${o.size.w} × ${o.size.h}`;
      list.appendChild(b);
    }
    seg(list, choice);
    if (document.activeElement !== $('custom-w') && document.activeElement !== $('custom-h')) {
      $('custom-w').value = displayW; $('custom-h').value = displayH;
    }
    $('size-note').textContent = choice === 'fit' ? words.fitNote : landscapeNow ? words.landscapeNote
      : (choice === 'native' ? words.nativeNote : words.sizeNote);
    const dispSum = $('display-summary');
    if (dispSum) dispSum.textContent = `${displayW} × ${displayH} · ${landscapeNow ? words.landscape : words.portrait}`;
  }
  function sendDisplay(w, h, dpi) {
    if (!live()) return;
    out.send(JSON.stringify({ type: 'display', width: w, height: h, dpi: dpi || 0 }));
  }
  function resetDisplay() {
    if (live()) out.send(JSON.stringify({ type: 'display', reset: true }));
  }
  onSeg($('res-list'), id => {
    if (!phone) return;
    if (id === 'fit') { setFitScreen(true); fitAsked = ''; fitBox = null; updateSizeControls(); applyFit(); return; }
    setFitScreen(false);
    const o = resOptions(landscapeNow).find(x => x.id === id);
    if (!o) return;
    if (o.id === 'native') { resetDisplay(); return; }
    sendDisplay(o.size.w, o.size.h, landscapeNow ? o.dpi : 0);
  });
  function setOrientation(landscape) {
    if (!phone || landscape === (displayW > displayH)) return;
    setFitScreen(false);
    if (!landscape) { resetDisplay(); return; }
    const preset = TABLET_PRESETS[0];
    sendDisplay(preset.w, preset.h, preset.dpi);
  }
  onSeg($('orient'), v => setOrientation(v === 'landscape'));
  $('custom-apply').addEventListener('click', () => {
    const w = evenInt(parseInt($('custom-w').value, 10) || 0), h = evenInt(parseInt($('custom-h').value, 10) || 0);
    if (w < 2 || h < 2) return;
    setFitScreen(false);
    sendDisplay(w, h, w > h ? tabletDpiFor(w, h) : 0);
  });

  // ---- hierarchical settings sheet ----
  const drawer = $('settings'), settingsBtn = $('settings-btn');
  const SETTINGS_VIEWS = ['root', 'devices', 'display', 'wallpaper', 'language', 'advanced', 'about', 'shortcuts', 'privacy'];
  const SETTINGS_PARENTS = {
    devices: 'root',
    display: 'root',
    wallpaper: 'root',
    language: 'root',
    advanced: 'root',
    about: 'root',
    shortcuts: 'about',
    privacy: 'about'
  };

  function updateSettingsHeader() {
    const backBtn = $('settings-back'), title = $('settings-title');
    if (backBtn) backBtn.hidden = settingsPage === 'root';
    if (!title) return;
    const titles = {
      root: words.settings,
      devices: words.allPhones,
      display: words.resolution,
      wallpaper: words.wallpaper,
      language: words.language,
      advanced: words.advancedTitle,
      about: words.aboutTitle,
      shortcuts: words.shortcutsTitle,
      privacy: words.privacyTitle
    };
    title.textContent = titles[settingsPage] || words.settings;
  }

  function showSettingsPage(page) {
    settingsPage = SETTINGS_VIEWS.includes(page) ? page : 'root';
    for (const v of SETTINGS_VIEWS) {
      const el = $(`settings-${v}`);
      if (el) {
        el.hidden = v !== settingsPage;
        if (!el.hidden) el.scrollTop = 0;
      }
    }
    updateSettingsHeader();
    $('settings-title').focus({ preventScroll: true });
    if (settingsPage === 'about') updateMenuSummaries();
  }

  function toggleSettings(open, sectionId = '', page = 'root') {
    drawer.hidden = !open;
    updateStatusBar();
    settingsBtn.setAttribute('aria-expanded', String(open));
    if (open) {
      closeTasks();
      showSettingsPage(page);
      updateMenuSummaries();
      if (live()) {
        out.send(JSON.stringify({ type: 'status' }));
      }
      tellHost({ type: 'devices' });
      imeInput.blur();
      updateSizeControls();
      if (sectionId) {
        const target = $(sectionId);
        target?.scrollIntoView?.({ behavior: 'smooth', block: 'start' });
      }
    }
  }
  settingsBtn.addEventListener('click', () => toggleSettings(drawer.hidden));
  statusPill?.addEventListener('click', () => toggleSettings(true, 'sec-connection'));
  $('settings-back')?.addEventListener('click', () => showSettingsPage(SETTINGS_PARENTS[settingsPage] || 'root'));
  $('open-devices')?.addEventListener('click', () => {
    if (!inApp && devices.length === 0) return;
    showSettingsPage('devices');
  });
  $('open-display')?.addEventListener('click', () => showSettingsPage('display'));
  $('open-wallpaper')?.addEventListener('click', () => showSettingsPage('wallpaper'));
  $('open-language')?.addEventListener('click', () => showSettingsPage('language'));
  $('open-advanced')?.addEventListener('click', () => showSettingsPage('advanced'));
  $('open-about')?.addEventListener('click', () => showSettingsPage('about'));
  const openUpdatesBtn = $('open-updates');
  openUpdatesBtn?.addEventListener('click', () => tellHost({ type: 'open_updates' }));
  $('open-shortcuts')?.addEventListener('click', () => showSettingsPage('shortcuts'));
  $('open-privacy')?.addEventListener('click', () => showSettingsPage('privacy'));
  const openLicensesBtn = $('open-licenses');
  if (openLicensesBtn) {
    openLicensesBtn.hidden = !inApp;
    openLicensesBtn.addEventListener('click', () => tellHost({ type: 'open_licenses' }));
  }

  const openExternal = url => {
    if (inApp) tellHost({ type: 'open', url });
    else window.open(url, '_blank', 'noopener');
  };
  $('open-website')?.addEventListener('click', () => openExternal('https://dd-remote.ybblab.com'));
  $('open-source')?.addEventListener('click', () => openExternal('https://github.com/ybblab/DD-Remote'));

  // ---- custom virtual desktop wallpapers: pictures kept on the Android device, previews fetched with the pairing token.
  const wallpaperThumbs = new Map(); // id -> object URL
  function authHeaders(extra = {}) {
    const headers = { Authorization: 'Bearer ' + token, ...extra };
    if (unlockGrant) headers['X-DD-Unlock'] = unlockGrant;
    return headers;
  }
  function wallpaperError(text) {
    const foot = $('wallpaper-custom-foot');
    if (!foot) return;
    foot.textContent = text || words.wpCustomFoot;
    foot.classList.toggle('err-text', !!text);
  }
  async function loadWallpaperThumb(id, img) {
    if (wallpaperThumbs.has(id)) { img.src = wallpaperThumbs.get(id); return; }
    try {
      const response = await fetch('/api/wallpaper/' + id, { headers: authHeaders(), cache: 'no-store' });
      if (!response.ok) return;
      const url = URL.createObjectURL(await response.blob());
      wallpaperThumbs.set(id, url);
      img.src = url;
    } catch (_) { /* The preview stays blank; choosing it still works. */ }
  }
  function renderCustomWallpapers() {
    const grid = $('wallpaper-custom'), add = $('wallpaper-add');
    if (!grid || !add) return;
    grid.querySelectorAll('button[data-v]').forEach(b => b.remove());
    for (const id of customWallpapers) {
      const b = document.createElement('button');
      b.type = 'button'; b.className = 'wp-tile'; b.dataset.v = id; b.setAttribute('role', 'radio');
      b.innerHTML = '<span class="wp-preview wp-photo"><img alt=""><span class="wp-clock">18:32</span><span class="wp-pill"></span>' +
        '<span class="wp-check"><svg viewBox="0 0 24 24"><path d="M20 6 9 17l-5-5"/></svg></span></span><span class="wp-label"></span>';
      b.querySelector('.wp-label').textContent = words.wpCustom;
      loadWallpaperThumb(id, b.querySelector('img'));
      grid.insertBefore(b, add);
    }
    add.hidden = customWallpapers.length >= MAX_CUSTOM_WALLPAPERS;
    seg(grid, currentWallpaper);
    for (const [id, url] of wallpaperThumbs) {
      if (!customWallpapers.includes(id)) { URL.revokeObjectURL(url); wallpaperThumbs.delete(id); }
    }
  }
  function applyWallpaperState(msg) {
    if (Array.isArray(msg.customWallpapers)) {
      const list = msg.customWallpapers.filter(id => CUSTOM_WALLPAPER.test(id)).slice(0, MAX_CUSTOM_WALLPAPERS);
      if (list.join() !== customWallpapers.join()) {
        customWallpapers = list;
        renderCustomWallpapers();
      }
    }
    if (msg.wallpaper) setWallpaperChoice(msg.wallpaper);
  }
  // Shrinks the picture so its long side is at most 2560 px and sends it as JPEG; the phone decodes and checks it again.
  async function encodeWallpaper(file) {
    const url = URL.createObjectURL(file);
    try {
      const img = new Image();
      img.src = url;
      await img.decode();
      const scale = Math.min(1, 2560 / Math.max(img.naturalWidth, img.naturalHeight));
      const c = document.createElement('canvas');
      c.width = Math.max(1, Math.round(img.naturalWidth * scale));
      c.height = Math.max(1, Math.round(img.naturalHeight * scale));
      c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
      return await new Promise(resolve => c.toBlob(resolve, 'image/jpeg', .86));
    } finally {
      URL.revokeObjectURL(url);
    }
  }
  const wallpaperFile = $('wallpaper-file');
  $('wallpaper-add')?.addEventListener('click', () => {
    if (customWallpapers.length >= MAX_CUSTOM_WALLPAPERS) { wallpaperError(words.wpFull); return; }
    wallpaperFile?.click();
  });
  wallpaperFile?.addEventListener('change', async () => {
    const file = wallpaperFile.files?.[0];
    wallpaperFile.value = '';
    if (!file || !live()) return;
    const add = $('wallpaper-add');
    const label = add?.querySelector('.wp-label');
    if (add) add.disabled = true;
    if (label) label.textContent = words.wpUploading;
    wallpaperError('');
    try {
      let blob;
      try { blob = await encodeWallpaper(file); } catch (_) { blob = null; }
      if (!blob) { wallpaperError(words.wpBadImage); return; }
      const response = await fetch('/api/wallpaper', {
        method: 'POST', headers: authHeaders({ 'Content-Type': 'image/jpeg' }), body: blob, cache: 'no-store'
      });
      if (!response.ok) {
        let code = '';
        try { code = (await response.json()).error || ''; } catch (_) {}
        if (response.status === 403 && code === 'locked') showLock();
        wallpaperError(code === 'full' ? words.wpFull : code === 'bad_image' ? words.wpBadImage : words.wpUploadFailed);
        return;
      }
      applyWallpaperState(await response.json());
    } catch (_) {
      wallpaperError(words.wpUploadFailed);
    } finally {
      if (add) add.disabled = false;
      if (label) label.textContent = words.wpAdd;
    }
  });
  $('wallpaper-remove')?.addEventListener('click', () => {
    if (!customWallpapers.includes(currentWallpaper) || !inputChannel()) return;
    out.send(JSON.stringify({ type: 'wallpaper_remove', id: currentWallpaper }));
  });


  const tasksSheet = $('tasks-sheet'), tasksButton = $('tasks-btn'), tasksList = $('tasks-list'), tasksStatus = $('tasks-status');
  const taskActions = $('task-actions'), clearTasksButton = $('tasks-clear');
  let taskRequest = 0;
  let clearingTasks = false, closingTasks = 0;

  function updateClearTasks() {
    taskActions.hidden = tasksList.hidden;
    clearTasksButton.disabled = clearingTasks || closingTasks > 0;
  }

  function closeTasks() {
    if (tasksSheet.hidden) return;
    taskRequest++;
    tasksSheet.hidden = true;
    updateStatusBar();
    tasksButton.setAttribute('aria-expanded', 'false');
    tasksButton.focus();
  }

  function captureTaskPreview() {
    const w = canvas.width, h = canvas.height;
    if (!videoTransport || !w || !h) return Promise.resolve(null);
    const snapshot = document.createElement('canvas');
    const scale = Math.min(1, 480 / Math.max(w, h));
    snapshot.width = Math.round(w * scale);
    snapshot.height = Math.round(h * scale);
    snapshot.getContext('2d').drawImage(canvas, 0, 0, snapshot.width, snapshot.height);
    return new Promise(resolve => snapshot.toBlob(resolve, 'image/jpeg', .87));
  }

  async function loadTasks(closed = [], clearFailed = false) {
    const request = ++taskRequest;
    tasksStatus.textContent = words.tasksLoading;
    tasksList.hidden = true;
    updateClearTasks();
    try {
      const preview = captureTaskPreview();
      let { tasks } = await (await api('/api/tasks')).json();
      const deadline = performance.now() + 1000;
      const stillClosing = () => tasks.some(task => closed.includes(task.id));
      while (stillClosing() && request === taskRequest && performance.now() < deadline) {
        await new Promise(resolve => setTimeout(resolve, 125));
        if (request !== taskRequest) return;
        ({ tasks } = await (await api('/api/tasks')).json());
      }
      const activePicture = await preview;
      if (request !== taskRequest) return;
      setChildren(tasksList, ...tasks.map(task => taskCard(task, task.active ? activePicture : null)));
      tasksList.hidden = tasks.length === 0;
      updateClearTasks();
      // Like a phone's recents screen: open on the app used before this one, a tap away.
      const previous = tasksList.children[Math.min(1, tasksList.childElementCount - 1)];
      tasksList.scrollLeft = previous ? previous.offsetLeft + previous.offsetWidth / 2 - tasksList.clientWidth / 2 : 0;
      tasksStatus.textContent = tasks.length
        ? (clearFailed || stillClosing() ? words.tasksClearFailed : '')
        : words.tasksEmpty;
    } catch (_) {
      if (request === taskRequest) tasksStatus.textContent = words.tasksFailed;
    }
  }

  function taskImage(blob, className) {
    const image = document.createElement('img');
    image.className = className;
    image.alt = '';
    image.draggable = false;
    const src = URL.createObjectURL(blob);
    const release = () => URL.revokeObjectURL(src);
    image.addEventListener('load', release, { once: true });
    image.addEventListener('error', release, { once: true });
    image.src = src;
    return image;
  }

  function taskCard(task, picture) {
    const card = document.createElement('article');
    card.className = 'task-card';
    const heading = document.createElement('div');
    heading.className = 'task-heading';
    const name = document.createElement('span');
    name.className = 't-title';
    name.textContent = task.name;
    const preview = document.createElement('div');
    preview.className = 'task-preview';
    let icon = null;
    if (task.icon) {
      try { icon = new Blob([Uint8Array.from(atob(task.icon), c => c.charCodeAt(0))], { type: 'image/png' }); } catch (_) {}
    }
    if (icon) heading.append(taskImage(icon, 'task-icon'));
    if (picture) preview.append(taskImage(picture, 'task-image'));
    else if (icon) preview.append(taskImage(icon, 'task-icon'));
    else preview.textContent = task.name;
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'btn-text task-close-app';
    button.textContent = words.taskClose;
    button.setAttribute('aria-label', words.taskCloseLabel(task.name));
    async function closeTask() {
      if (button.disabled || clearingTasks) return;
      const request = taskRequest;
      button.disabled = true;
      closingTasks++;
      updateClearTasks();
      try {
        await api('/api/tasks/close', 'POST', { id: task.id, component: task.component });
        if (request === taskRequest) {
          card.remove();
          tasksList.hidden = !tasksList.childElementCount;
          tasksStatus.textContent = tasksList.hidden ? words.tasksEmpty : '';
          (tasksList.querySelector('button') || $('tasks-close')).focus();
        }
      } catch (_) {
        if (request === taskRequest) {
          tasksStatus.textContent = words.taskCloseFailed;
          button.disabled = false;
          card.style.removeProperty('--lift');
          card.style.removeProperty('--task-opacity');
        }
      } finally {
        closingTasks--;
        updateClearTasks();
      }
    }
    button.addEventListener('click', closeTask);
    async function openTask() {
      if (clearingTasks || button.disabled) return;
      closeTasks();
      try {
        const res = await api('/api/tasks/open', 'POST', { id: task.id, component: task.component });
        if (!res.ok) throw new Error(String(res.status));
      } catch (_) {
        showNote(words.taskOpenFailed);
      }
    }
    preview.tabIndex = 0;
    preview.setAttribute('role', 'button');
    preview.setAttribute('aria-label', words.taskOpenLabel(task.name));
    preview.addEventListener('keydown', event => {
      if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); openTask(); }
    });
    // A tap switches to the app, an upward drag closes it, and a sideways drag is left to the track, which scrolls
    // from one app to the next.
    let gesture = null;
    preview.addEventListener('pointerdown', event => {
      if (!event.isPrimary || event.button !== 0) return;
      gesture = { id: event.pointerId, x: event.clientX, y: event.clientY, lift: 0, moved: false };
    });
    preview.addEventListener('pointermove', event => {
      if (gesture?.id !== event.pointerId) return;
      const dx = Math.abs(gesture.x - event.clientX), dy = gesture.y - event.clientY;
      if (dx > 8 || Math.abs(dy) > 8) gesture.moved = true;
      if (!gesture.lift && dy <= Math.max(8, dx)) return;
      if (!gesture.lift) try { preview.setPointerCapture(event.pointerId); } catch (_) {}
      gesture.lift = Math.max(0, dy);
      card.style.setProperty('--lift', `${-gesture.lift}px`);
      card.style.setProperty('--task-opacity', String(Math.max(.28, 1 - gesture.lift / 210)));
    });
    const finishGesture = event => {
      if (gesture?.id !== event.pointerId) return;
      const { lift, moved } = gesture;
      gesture = null;
      if (event.type === 'pointerup' && lift > 70) { closeTask(); return; }
      card.style.removeProperty('--lift');
      card.style.removeProperty('--task-opacity');
      if (event.type === 'pointerup' && !moved && !trackDragged) openTask();
    };
    preview.addEventListener('pointerup', finishGesture);
    preview.addEventListener('pointercancel', finishGesture);
    heading.append(name, button);
    card.append(heading, preview);
    return card;
  }

  // A mouse drags the track sideways and a wheel turns it, as a finger swipes it on a touch screen.
  let trackDrag = null, trackDragged = false;
  tasksList.addEventListener('pointerdown', event => {
    trackDragged = false;
    if (event.pointerType !== 'mouse' || event.button !== 0) return;
    trackDrag = { x: event.clientX, left: tasksList.scrollLeft };
  });
  tasksList.addEventListener('pointermove', event => {
    if (!trackDrag) return;
    const dx = event.clientX - trackDrag.x;
    if (!trackDragged && Math.abs(dx) < 8) return;
    trackDragged = true;
    tasksList.classList.add('dragging');
    tasksList.scrollLeft = trackDrag.left - dx;
  });
  const endTrackDrag = () => {
    if (!trackDrag) return;
    trackDrag = null;
    tasksList.classList.remove('dragging');
  };
  window.addEventListener('pointerup', endTrackDrag);
  window.addEventListener('pointercancel', endTrackDrag);
  tasksList.addEventListener('wheel', event => {
    if (Math.abs(event.deltaY) <= Math.abs(event.deltaX)) return;
    event.preventDefault();
    tasksList.scrollBy({ left: event.deltaY, behavior: 'smooth' });
  }, { passive: false });

  tasksButton.addEventListener('click', () => {
    toggleSettings(false);
    tasksSheet.hidden = false;
    updateStatusBar();
    tasksList.style.setProperty('--task-aspect', String(displayW / displayH));
    tasksButton.setAttribute('aria-expanded', 'true');
    $('tasks-close').focus();
    loadTasks();
  });
  $('tasks-close').addEventListener('click', closeTasks);
  // Clear all works like a phone's recents screen: the panel closes at once and the apps close behind it.
  // Only a failure brings a note back.
  clearTasksButton.addEventListener('click', async () => {
    if (clearTasksButton.disabled) return;
    clearingTasks = true;
    updateClearTasks();
    closeTasks();
    let failed = false;
    try {
      const result = await (await api('/api/tasks/close-all', 'POST')).json();
      failed = result.failed > 0;
    } catch (_) {
      failed = true;
    } finally {
      clearingTasks = false;
      updateClearTasks();
    }
    if (failed) {
      const note = $('error');
      note.textContent = words.tasksClearFailed;
      setTimeout(() => { if (note.textContent === words.tasksClearFailed) note.textContent = ''; }, 5000);
    }
  });
  tasksSheet.addEventListener('keydown', event => { if (event.key === 'Escape') closeTasks(); });
  // ---- devices: root shows the current Android device; tapping enters the full Android devices sub-page.
  let devices = [], currentIp = '';
  function renderDevices() {
    $('device-name').textContent = phoneName ? withModel(phoneName, phoneModel) : words.thisPhone;
    const openChev = $('open-devices-chev'), openBtn = $('open-devices');
    const canBrowse = inApp || devices.length > 0;
    if (openChev) openChev.hidden = !canBrowse;
    if (openBtn) openBtn.disabled = !canBrowse;

    const list = $('device-list');
    list.innerHTML = '';
    const sorted = [...devices].sort((a, b) => ((b.ip === currentIp) - (a.ip === currentIp)) || (b.online - a.online) || a.name.localeCompare(b.name));
    for (const p of sorted) {
      const isCurrent = p.ip === currentIp;
      const b = document.createElement(isCurrent ? 'div' : 'button');
      if (!isCurrent) {
        b.type = 'button';
        b.disabled = !p.online;
      }
      b.className = 'row' + (!isCurrent && !p.online ? ' offline' : '');
      const art = WALLPAPER_PRESETS.includes(isCurrent ? currentWallpaper : p.art) ? (isCurrent ? currentWallpaper : p.art) : 'cobalt';
      b.innerHTML = `<span class="phone-row-art"><span class="device-art art-${art}${!isCurrent && !p.online ? ' off' : ''}"></span></span>` +
        `<span class="text"><span class="t-body"></span><span class="t-small"><i class="dot${p.online || isCurrent ? ' ok' : ''}"></i><span></span></span></span>` +
        (isCurrent ? `<span class="badge ok">${words.current}</span>` : (p.online ? '<svg class="chev" viewBox="0 0 24 24"><path d="M9 6l6 6-6 6"/></svg>' : ''));
      b.querySelector('.t-body').textContent = isCurrent && phoneName ? withModel(phoneName, phoneModel)
        : String(p.label || p.name).replace(/^dd-remote-/i, '');
      const route = tailnetRoutes[p.route];
      b.querySelector('.t-small span').textContent = (p.online || isCurrent) ? [words.online, route].filter(Boolean).join(' · ') : words.offline;
      if (!isCurrent) b.addEventListener('click', () => { toggleSettings(false); tellHost({ type: 'switch', ip: p.ip }); });
      list.appendChild(b);
    }
    $('all-phones').hidden = !inApp;
    $('devices-foot').textContent = inApp ? words.devicesFoot : words.devicesFootBrowser;
  }
  // The native window tells the page where it extends beyond the safe area.
  function setSafeArea(insets) {
    const root = document.documentElement;
    for (const side of ['top', 'right', 'bottom', 'left']) {
      const v = Number(insets[side]);
      const inset = Number.isFinite(v) && v > 0 ? v : 0;
      root.style.setProperty(`--safe-${side}`, `${inset}px`);
      if (side === 'top') statusBarHeight = inset;
    }
    const extend = insets.edgeToEdge === true;
    if (edgeToEdge !== extend) {
      edgeToEdge = extend;
      darkStatusIcons = null;
      root.classList.toggle('mobile-edge', extend);
      (extend ? $('session-wallpaper') : localHome).appendChild($('local-home-wall'));
      scheduleFit();
    }
    refreshEdgeColors();
    updateStatusBar();
  }

  function acceptParentMessage(e) {
    if (e.source !== window.parent || !e.data) return false;
    if (!e.origin || !LOOPBACK_ORIGIN.test(e.origin)) return false;
    if (!parentOrigin) parentOrigin = e.origin;
    else if (e.origin !== parentOrigin) return false;
    return true;
  }

  function arrangeToolbar(platform) {
    const root = document.documentElement;
    const desktop = platform === 'macos' || platform === 'windows' || platform === 'linux';
    const mobile = platform === 'ios' || platform === 'ipados' || platform === 'android';
    if (desktop && (touchUI || touchController || fitScreen)) {
      touchUI = false;
      touchController = false;
      fitScreen = false;
      clearTimeout(fitTimer);
      root.classList.remove('touch');
      if (typeof updateSizeControls === 'function') updateSizeControls();
    } else if (mobile && !touchUI) {
      touchUI = true;
      touchController = true;
      root.classList.add('touch');
      loadFitPreference();
      if (typeof updateSizeControls === 'function') updateSizeControls();
      scheduleFit();
    }
    const ios = platform === 'ios' || platform === 'ipados';
    if (ios === root.classList.contains('ios-app')) return;
    root.classList.toggle('ios-app', ios);
  }

  window.addEventListener('message', e => {
    if (!acceptParentMessage(e)) return;
    if (e.data.type === 'multi_window') {
      inMultiWindow = e.data.active === true;
      if (inMultiWindow) clearTimeout(fitTimer);
      else scheduleFit();
      return;
    }
    if (e.data.type === 'keyboard_inset') { updateKeyboardInset(e.data.bottom); return; }
    if (e.data.type === 'session_resumed') { pathChanged(); return; }
    if (e.data.type === 'network_changed') { pathChanged(true); return; }
    if (e.data.type === 'route_changed') { relink(); return; }
    if (e.data.type === 'safe_area') { setSafeArea(e.data); return; }
    if (e.data.type === 'native_keyboard_ready') { nativeKeyboard = true; return; }
    if (e.data.type === 'native_input') { if (nativeKeyboard && !screenLocked) onNativeInput(e.data); return; }
    if (e.data.type === 'phone_pin') { setServerPin(e.data.pin || ''); return; }
    if (e.data.type === 'language') { applyLang(e.data.lang || '', false); return; }
    if (e.data.type === 'quick_result') {
      if (quickPending && e.data.id === quickPending.id) quickPending.finish(e.data.ok === true ? e.data : null);
      return;
    }
    if (e.data.type === 'version') {
      quickBridge = framed && e.data.quickBridge === true;
      appVersion = String(e.data.version || '');
      if (openUpdatesBtn) openUpdatesBtn.hidden = e.data.appUpdates !== true;
      updateMenuSummaries();
      return;
    }
    if (e.data.type === 'open_settings') { if (!screenLocked) toggleSettings(true); return; }
    if (e.data.type === 'unlock_result') { unlockResult(e.data.ok === true); return; }
    if (e.data.type === 'device') {
      hostDevice = e.data.device && typeof e.data.device === 'object' ? e.data.device : null;
      const platform = hostDevice?.platform;
      document.documentElement.classList.toggle('desktop', ['macos', 'windows', 'linux'].includes(platform));
      arrangeToolbar(platform);
      updateLockButton();
      return;
    }
    if (e.data.type !== 'devices') return;
    devices = Array.isArray(e.data.phones) ? e.data.phones : [];
    currentIp = e.data.current || '';
    if (!phoneNamed && e.data.currentName) phoneName = String(e.data.currentLabel || e.data.currentName).replace(/^dd-remote-/i, '');
    lockArt = devices.find(p => p.ip === currentIp)?.art || lockArt;
    if (!lockPanel.hidden) renderLockDevice();
    renderDevices();
    showLink();
    showStats();
    updateQuality();
  });
  $('all-phones').addEventListener('click', () => tellHost({ type: 'phones' }));
  $('link-retry').addEventListener('click', () => {
    if (linkKind === 'ended') {
      takeover = endedReason !== 'phone';
      start();
      return;
    }
    linkKind = null; setLink('connecting'); connectWebSocket();
  });
  $('link-phones').hidden = !inApp;
  $('pair-phones').hidden = !inApp;
  $('lock-phones').hidden = !inApp;
  const allPhonesRow = $('all-phones-row');
  if (allPhonesRow) {
    allPhonesRow.hidden = !inApp;
    allPhonesRow.addEventListener('click', () => { toggleSettings(false); tellHost({ type: 'phones' }); });
  }

  // ---- lock: hides the picture and stops all input until unlocked. A device with an access password asks for it
  // again (the phone drops this controller's grant, so the lock holds even against the page itself); otherwise the
  // desktop app asks for this computer's owner (Touch ID or the login password).
  const navLock = $('nav-lock'), screenLock = $('screen-lock');
  let screenLocked = false;
  // The apps whose window can ask for the device's owner (Touch ID, Windows Hello, the screen lock). Without
  // one, and with no access password, a lock could not be trusted, so there is none.
  const OWNER_CHECK = ['macos', 'windows', 'android', 'ios', 'ipados'];
  const ownerCheck = () => inApp && (!hostDevice || OWNER_CHECK.includes(hostDevice.platform));
  function updateLockButton() { if (navLock) navLock.hidden = !(phoneHasPassword || ownerCheck()); }
  function lockScreen() {
    if (phoneHasPassword) { showLock(); return; }
    if (!ownerCheck() || !screenLock) return;
    screenLocked = true;
    toggleSettings(false);
    closeTasks();
    cancelActivePointers();
    imeInput.blur();
    if (nativeKeyboard) tellHost({ type: 'native_keyboard', show: false });
    flushSoundOutput();
    suspendSoundOutput();
    $('screen-lock-name').textContent = phoneName ? withModel(phoneName, phoneModel) : words.thisPhoneTitle;
    $('screen-lock-error').textContent = '';
    screenLock.hidden = false;
    updateStatusBar();
    $('screen-unlock')?.focus({ preventScroll: true });
  }
  navLock?.addEventListener('click', lockScreen);
  $('screen-unlock')?.addEventListener('click', () => {
    if (!screenLocked) return;
    $('screen-lock-error').textContent = '';
    $('screen-unlock').disabled = true;
    tellHost({ type: 'unlock_request' });
  });
  function unlockResult(ok) {
    $('screen-unlock').disabled = false;
    if (!screenLocked) return;
    if (!ok) { $('screen-lock-error').textContent = words.unlockFailed; return; }
    screenLocked = false;
    screenLock.hidden = true;
    // A session authenticated while locked hasn't subscribed to audio yet.
    requestSound();
    pathChanged();
    updateStatusBar();
    $('screen')?.focus({ preventScroll: true });
  }
  // Nothing reaches the Android device while locked.
  for (const type of ['keydown', 'keyup', 'pointerdown', 'wheel', 'paste', 'contextmenu', 'auxclick', 'beforeinput', 'input', 'compositionend']) {
    window.addEventListener(type, e => {
      if (!screenLocked || e.target?.closest?.('#screen-lock')) return;
      e.preventDefault();
      e.stopImmediatePropagation();
    }, true);
  }
  updateLockButton();
  $('link-cancel-phones')?.addEventListener('click', () => tellHost({ type: 'phones' }));
  $('lock-phones').addEventListener('click', () => tellHost({ type: 'phones' }));
  $('pair-phones').addEventListener('click', () => tellHost({ type: 'phones' }));
  $('link-phones').addEventListener('click', () => tellHost({ type: 'phones' }));
  // ---- the virtual desktop, drawn here: while the Android device shows its virtual home, this page draws the same
  // desktop from the app list, the wallpaper and the device's name, sharp at any network quality, and the phone sends
  // no video. Tapping an app launches it there; its first picture replaces this copy. The list is fetched again only
  // when the phone says apps changed (installed, removed, updated or allowed).
  const localHome = $('local-home'), homeGrid = $('local-home-grid'), homeQuery = $('local-home-query');
  const homeWall = $('local-home-wall');
  const appIcons = new Map(); // pkg -> { v, url }
  const ICON_CONCURRENCY = 4;
  let localApps = [], localAppsLoaded = false, appsRequest = 0, appsRetryTimer = 0;
  let leaveTimer = 0, wallUrl = '', wallFor = '', loadingWall = '', sentLocalHome = false;
  let homeLaunch = null, homeLaunchId = 0;
  let iconQueue = [], iconInFlight = 0, iconQueueGen = 0;
  let statusSample = '', wallpaperIsLight = false;

  function syncLocalHome(on) {
    const want = !!on;
    const channel = inputChannel();
    if (!channel) { sentLocalHome = false; return; }
    if (want === sentLocalHome) return;
    if (out.send(JSON.stringify({ type: 'local_home', on: want }), channel)) sentLocalHome = want;
  }

  function lightWallpaperBehindStatusBar() {
    if (homeWall.hidden || wallFor !== currentWallpaper || !homeWall.complete || !homeWall.naturalWidth || !statusBarHeight) return false;
    const width = homeWall.clientWidth, height = homeWall.clientHeight;
    if (!width || !height) return false;
    const key = `${homeWall.src}:${width}x${height}:${statusBarHeight}`;
    if (key === statusSample) return wallpaperIsLight;
    const scale = Math.max(width / homeWall.naturalWidth, height / homeWall.naturalHeight);
    const visibleWidth = width / scale, visibleHeight = height / scale;
    const sample = document.createElement('canvas');
    sample.width = 12;
    sample.height = 2;
    const context = sample.getContext('2d', { willReadFrequently: true });
    if (!context) return false;
    let pixels;
    try {
      context.drawImage(homeWall,
        (homeWall.naturalWidth - visibleWidth) / 2, (homeWall.naturalHeight - visibleHeight) / 2,
        visibleWidth, statusBarHeight / scale, 0, 0, sample.width, sample.height);
      pixels = context.getImageData(0, 0, sample.width, sample.height).data;
    } catch (_) { return wallpaperIsLight; }
    // Sample the area behind the time and the indicators. The center sits behind the camera.
    let brightness = 0, count = 0;
    for (let y = 0; y < sample.height; y++) {
      for (const x of [1, 2, 3, 8, 9, 10]) {
        const i = (y * sample.width + x) * 4;
        brightness += pixels[i] * .2126 + pixels[i + 1] * .7152 + pixels[i + 2] * .0722;
        count++;
      }
    }
    statusSample = key;
    wallpaperIsLight = brightness / count >= 155;
    return wallpaperIsLight;
  }

  function updateStatusBar() {
    const sheetOpen = [drawer, tasksSheet, screenLock].some(panel => panel.hidden === false);
    workspace.classList.toggle('sheet-open', sheetOpen);
    if (!edgeToEdge) return;
    // The sheets are always light, so the icons over them are dark.
    const dark = sheetOpen || (localHomeShown ? lightWallpaperBehindStatusBar() : edgeTopLight);
    if (dark === darkStatusIcons) return;
    darkStatusIcons = dark;
    tellHost({ type: 'status_bar', darkIcons: dark });
  }

  homeWall.addEventListener('load', updateStatusBar);
  window.addEventListener('resize', updateStatusBar);

  async function loadLocalApps(attempt = 0) {
    clearTimeout(appsRetryTimer);
    appsRetryTimer = 0;
    const request = ++appsRequest;
    try {
      const { apps } = await (await api('/api/apps')).json();
      if (request !== appsRequest || !Array.isArray(apps)) return;
      localApps = apps.filter(a => a && typeof a.component === 'string' && typeof a.name === 'string');
      localAppsLoaded = true;
      renderLocalApps();
      updateLocalHome();
    } catch (_) {
      // Retry a few times while connected so a transient wake/reconnect error does not leave the desktop stuck.
      if (request === appsRequest && !stopped && live() && attempt < 4) {
        appsRetryTimer = setTimeout(() => {
          if (request === appsRequest && !stopped && live()) loadLocalApps(attempt + 1);
        }, Math.min(1000 * (1 << attempt), 8000));
      }
    }
  }

  function resetIconQueue() {
    iconQueueGen++;
    iconQueue = [];
  }

  function pumpIconQueue() {
    while (iconInFlight < ICON_CONCURRENCY && iconQueue.length) {
      const job = iconQueue.shift();
      if (job.gen !== iconQueueGen) continue;
      iconInFlight++;
      fetchIcon(job).finally(() => {
        iconInFlight--;
        pumpIconQueue();
      });
    }
  }

  async function fetchIcon({ app, pkg, img, gen }) {
    const cached = appIcons.get(pkg);
    if (cached && cached.v === app.v) { img.src = cached.url; return; }
    try {
      const response = await api('/api/icon/' + encodeURIComponent(pkg));
      const url = URL.createObjectURL(await response.blob());
      const prev = appIcons.get(pkg);
      if (prev) URL.revokeObjectURL(prev.url);
      appIcons.set(pkg, { v: app.v, url });
      if (gen === iconQueueGen) img.src = url;
    } catch (_) {
      if (gen === iconQueueGen) img.classList.add('missing');
    }
  }

  function iconFor(app, img) {
    const pkg = String(app.pkg || app.component.split('/')[0]);
    const cached = appIcons.get(pkg);
    if (cached && cached.v === app.v) { img.src = cached.url; return; }
    iconQueue.push({ app, pkg, img, gen: iconQueueGen });
    pumpIconQueue();
  }

  function appButton(app, className) {
    const b = document.createElement('button');
    b.type = 'button'; b.className = className; b.setAttribute('role', 'listitem');
    b.innerHTML = '<img alt=""><span></span>';
    b.querySelector('span').textContent = app.name;
    b.title = app.name;
    iconFor(app, b.querySelector('img'));
    b.addEventListener('click', () => launchFromHome(app, b));
    return b;
  }

  // The letter an app files under in the list: its first Latin letter, or the pinyin initial of a Chinese name
  // (found by where the name sorts among the first characters of each initial), else "#".
  const PINYIN_EDGES = '阿八嚓哒妸发旮哈讥咔垃妈拏噢妑七呥仨他屲夕丫帀';
  const PINYIN_LETTERS = 'ABCDEFGHJKLMNOPQRSTWXYZ';
  const zhCollator = new Intl.Collator('zh-CN-u-co-pinyin');
  function initialOf(name) {
    const ch = String(name).trim().charAt(0);
    if (/[a-z]/i.test(ch)) return ch.toUpperCase();
    if (/[一-鿿]/.test(ch)) {
      let letter = '#';
      for (let i = 0; i < PINYIN_EDGES.length; i++) {
        if (zhCollator.compare(ch, PINYIN_EDGES[i]) >= 0) letter = PINYIN_LETTERS[i]; else break;
      }
      return letter;
    }
    return '#';
  }

  function renderLocalApps() {
    if (!homeGrid) return;
    resetIconQueue();
    const query = (homeQuery?.value || '').trim().toLowerCase();
    const shown = query ? localApps.filter(a => a.name.toLowerCase().includes(query) || a.component.toLowerCase().includes(query)) : localApps;
    const empty = $('local-home-empty');
    empty.hidden = shown.length > 0;
    empty.textContent = localApps.length ? words.homeNoMatch : words.homeEmpty;
    const list = $('local-home-list'), index = $('local-home-index');
    const asList = homeLayout === 'list';
    localHome?.classList.toggle('as-list', asList);
    homeGrid.hidden = asList;
    list.hidden = !asList;
    index.hidden = !asList || !!query || shown.length < 12;
    if (!asList) {
      setChildren(homeGrid, ...shown.map(app => appButton(app, 'local-app')));
      setChildren(list);
      setChildren(index);
      requestAnimationFrame(updateMoreHint);
      return;
    }
    setChildren(homeGrid);
    const groups = new Map();
    for (const app of [...shown].sort((x, y) => {
      const a = initialOf(x.name), b = initialOf(y.name);
      if (a !== b) return a === '#' ? 1 : b === '#' ? -1 : a.localeCompare(b);
      return zhCollator.compare(x.name, y.name);
    })) {
      const letter = initialOf(app.name);
      if (!groups.has(letter)) groups.set(letter, []);
      groups.get(letter).push(app);
    }
    const sections = [];
    for (const [letter, apps] of groups) {
      const section = document.createElement('section');
      section.className = 'local-list-group';
      section.dataset.letter = letter;
      const head = document.createElement('h4');
      head.textContent = letter;
      const rows = document.createElement('div');
      rows.className = 'local-list-rows';
      rows.append(...apps.map(app => appButton(app, 'local-row')));
      section.append(head, rows);
      sections.push(section);
    }
    setChildren(list, ...sections);
    setChildren(index, ...[...groups.keys()].map(letter => {
      const b = document.createElement('button');
      b.type = 'button'; b.textContent = letter;
      b.addEventListener('click', () => list.querySelector(`[data-letter="${letter}"]`)?.scrollIntoView?.({ block: 'start' }));
      return b;
    }));
    $('local-home-more').hidden = true;
  }

  // In the icon grid, more apps below the fold get a fade and a "More apps" hint that scrolls down a screen.
  function updateMoreHint() {
    const more = $('local-home-more');
    if (!more || !homeGrid) return;
    const below = homeLayout === 'grid' && homeGrid.scrollHeight - homeGrid.scrollTop - homeGrid.clientHeight > 8;
    more.hidden = !below;
    homeGrid.classList.toggle('fade-bottom', below);
  }
  homeGrid?.addEventListener('scroll', updateMoreHint, { passive: true });
  $('local-home-more')?.addEventListener('click', () => {
    homeGrid.scrollBy?.({ top: homeGrid.clientHeight * 0.8, behavior: 'smooth' });
  });

  seg($('home-layout'), homeLayout);
  onSeg($('home-layout'), v => {
    homeLayout = v === 'list' ? 'list' : 'grid';
    try { localStorage.setItem('dd-remote-home-layout', homeLayout); } catch (_) {}
    seg($('home-layout'), homeLayout);
    updateMenuSummaries();
    renderLocalApps();
  });

  function launchFromHome(app, button) {
    if (homeLaunch) return;
    const id = ++homeLaunchId;
    if (!out.send(JSON.stringify({ type: 'launch', component: app.component, requestId: id }))) {
      showNote(words.operationFailed);
      return;
    }
    button?.classList.add('launching');
    const timer = setTimeout(() => {
      clearHomeLaunch();
      if (phoneHome && !stopped) showNote(words.operationFailed);
      out.send(JSON.stringify({ type: 'status' }));
    }, 10000);
    homeLaunch = { id, button, timer };
  }

  function clearHomeLaunch() {
    if (!homeLaunch) return;
    clearTimeout(homeLaunch.timer);
    clearTimeout(homeLaunch.poll);
    homeLaunch.button?.classList.remove('launching');
    homeLaunch = null;
  }

  function paintHomeHead() {
    if (!localHome || localHome.hidden) return;
    const now = new Date();
    const lang = resolveLang(langPref);
    $('local-home-clock').textContent = now.toLocaleTimeString(lang, { hour: 'numeric', minute: '2-digit' }).replace(/\s?[AP]M$/i, '');
    $('local-home-date').textContent = now.toLocaleDateString(lang, { weekday: 'long', month: 'long', day: 'numeric' });
    $('local-home-device').textContent = phoneName ? withModel(phoneName, phoneModel) : '';
  }
  setInterval(paintHomeHead, 15000);

  async function paintHomeWallpaper() {
    const preset = WALLPAPER_PRESETS.includes(currentWallpaper) ? currentWallpaper : 'cobalt';
    const background = $('session-wallpaper');
    for (const id of WALLPAPER_PRESETS) {
      localHome.classList.toggle(`wp-${id}`, id === preset);
      background.classList.toggle(`wp-${id}`, id === preset);
    }
    if (wallFor === currentWallpaper && wallUrl) {
      homeWall.hidden = false;
      localHome.classList.add('has-photo');
      updateStatusBar();
      return;
    }
    homeWall.hidden = true;
    localHome.classList.remove('has-photo');
    updateStatusBar();
    if (!customWallpapers.includes(currentWallpaper) || loadingWall === currentWallpaper) return;
    const want = currentWallpaper;
    loadingWall = want;
    try {
      const response = await api(`/api/wallpaper/${want}/full`);
      const url = URL.createObjectURL(await response.blob());
      if (want !== currentWallpaper) { URL.revokeObjectURL(url); return; }
      if (wallUrl) URL.revokeObjectURL(wallUrl);
      wallUrl = url; wallFor = want;
      homeWall.src = url;
      homeWall.hidden = false;
      localHome.classList.add('has-photo');
    } catch (_) { /* The preset remains visible while the photo is unavailable. */ }
    finally { if (loadingWall === want) loadingWall = ''; }
  }

  function setPhoneHome(visible) {
    phoneHome = visible;
    if (!visible) clearHomeLaunch();
    if (!visible && localHomeShown) {
      if (localHomeLeaving) return;
      // The phone skipped frames while the desktop was visible. Resume with a new key frame.
      homeVideoGeneration++;
      lastPaintedPts = -Infinity;
      pendingJpeg = null;
      for (const transport of decoders.keys()) dropDecoder(transport);
      pendingVideoFrame?.frame.close();
      pendingVideoFrame = null;
      pendingChunks = [];
      localHomeLeaving = true;
      syncLocalHome(false);
      videoExpectedSince = performance.now();
      if (preferH264) {
        frameRecoverySince = performance.now();
        decoderRetries = 0;
        probeDirectVideo(frameRecoverySince);
        requestKeyFrame();
      }
      leaveTimer = setTimeout(() => {
        if (linkKind === null) setLink('opening');
      }, 1500);
      return;
    }
    updateLocalHome();
  }

  function finishLeavingHome() {
    clearTimeout(leaveTimer);
    localHomeLeaving = false;
    if (!phoneHome) {
      localHomeShown = false;
      if (localHome) localHome.hidden = true;
      workspace.classList.remove('home-active');
      syncLocalHome(false);
      updateStatusBar();
      homeGrid?.querySelectorAll('.launching').forEach(b => b.classList.remove('launching'));
      if (homeQuery) homeQuery.value = '';
    }
  }

  function clearLocalHome() {
    clearTimeout(leaveTimer);
    clearTimeout(appsRetryTimer);
    appsRetryTimer = 0;
    resetIconQueue();
    clearHomeLaunch();
    homeVideoGeneration++;
    phoneHome = false;
    sentLocalHome = false;
    finishLeavingHome();
  }

  function updateLocalHome() {
    if (!homeModuleReady || !localHome) return;
    const show = phoneHome && localAppsLoaded && !!inputChannel() && !engineRecovering;
    if (show === localHomeShown && !localHomeLeaving) return;
    if (show) {
      clearTimeout(leaveTimer);
      homeVideoGeneration++;
      localHomeLeaving = false;
      localHomeShown = true;
      localHome.hidden = false;
      workspace.classList.add('home-active');
      syncLocalHome(true);
      homeGrid?.querySelectorAll('.launching').forEach(b => b.classList.remove('launching'));
      paintHomeHead();
      paintHomeWallpaper();
      requestAnimationFrame(updateMoreHint);
      frameRecoverySince = 0;
      if (linkKind === 'opening' || linkKind === 'picture') setLink(null);
      state(words.connected, true);
      setTimeout(maybeShowDeskIntro, 700);
    } else if (!localHomeLeaving) {
      localHomeShown = false;
      localHome.hidden = true;
      workspace.classList.remove('home-active');
      syncLocalHome(false);
      updateStatusBar();
    }
  }

  homeQuery?.addEventListener('input', renderLocalApps);
  homeQuery?.addEventListener('keydown', e => {
    e.stopPropagation();
    if (e.key !== 'Enter') return;
    const query = homeQuery.value.trim().toLowerCase();
    const hits = localApps.filter(a => a.name.toLowerCase().includes(query));
    if (query && hits.length === 1) launchFromHome(hits[0], homeGrid.querySelector('.local-app'));
  });
  for (const type of ['pointerdown', 'pointermove', 'pointerup', 'wheel', 'contextmenu', 'auxclick']) {
    localHome?.addEventListener(type, e => e.stopPropagation());
  }
  homeModuleReady = true;

  renderDevices();
  updateMenuSummaries();
  screen.addEventListener('pointerdown', () => { if (!drawer.hidden) toggleSettings(false); }, true);
  function closeSettings() {
    toggleSettings(false);
    settingsBtn.focus({ preventScroll: true });
  }
  $('settings-close').addEventListener('click', closeSettings);
  document.addEventListener('keydown', e => {
    if (e.key !== 'Escape') return;
    if (confirmDialog && !confirmDialog.hidden) { closeConfirm(true); return; }
    if (drawer.hidden) return;
    const parent = SETTINGS_PARENTS[settingsPage];
    if (parent) showSettingsPage(parent);
    else closeSettings();
  });
  screen.addEventListener('focus', () => {
    if (keyboardInset === null && !nativeKeyboard) imeInput.focus({ preventScroll: true });
  });

  // ---- sound: virtual-space playback routed here at full level, with no control of its own: this device's
  // volume keys set how loud it is, as they would for any app.
  let soundCodec = '';
  let soundCtx = null, soundNode = null, soundGraph = null, soundDecoder = null, soundDecoderStream = -1;
  let soundStarted = false, soundOutputFailed = false, soundCaptureFailed = false;
  let lastSoundStream = -1, lastSoundSeq = -1;

  async function pickSoundCodec() {
    if (soundCodec) return soundCodec;
    soundCodec = 'adpcm';
    try {
      if (typeof AudioDecoder === 'function' && typeof EncodedAudioChunk === 'function') {
        const res = await AudioDecoder.isConfigSupported({ codec: 'opus', sampleRate: 48000, numberOfChannels: 2 });
        if (res?.supported) soundCodec = 'opus';
      }
    } catch (_) {}
    return soundCodec;
  }

  function canPlaySound() {
    const Ctor = typeof AudioContext === 'function' ? AudioContext : (typeof webkitAudioContext === 'function' ? webkitAudioContext : null);
    return !!(Ctor && typeof AudioWorkletNode === 'function');
  }

  // Keep the remote route active when the user mutes playback on this controller.
  async function requestSound() {
    if (!canPlaySound()) { reportSoundOutputFailure(); return; }
    const session = sessionId;
    const codec = await pickSoundCodec();
    if (session !== sessionId || screenLocked || engineRecovering || (!live() && !rtc?.ready)) return;
    out.send(JSON.stringify({ type: 'audio', enabled: true, codec }));
    ensureSoundGraph(false);
  }

  function ensureSoundGraph(fromGesture) {
    const Ctor = typeof AudioContext === 'function' ? AudioContext : (typeof webkitAudioContext === 'function' ? webkitAudioContext : null);
    if (!Ctor || typeof AudioWorkletNode !== 'function') {
      reportSoundOutputFailure();
      return null;
    }
    if (!soundCtx || soundCtx.state === 'closed') {
      try {
        const ctx = new Ctor({ latencyHint: 'interactive' });
        if (!ctx.audioWorklet) { ctx.close(); throw new Error('AudioWorklet unavailable'); }
        soundCtx = ctx;
        soundNode = soundGraph = null;
        soundStarted = ctx.state === 'running';
        ctx.onstatechange = () => {
          if (soundCtx !== ctx) return;
          if (ctx.state === 'running') {
            soundStarted = true;
            if (soundNode) soundOutputFailed = false;
          }
          updateSoundNotice();
        };
      } catch (error) {
        reportSoundOutputFailure(error);
        return null;
      }
    }
    if ((fromGesture || soundStarted) && (soundCtx.state === 'suspended' || soundCtx.state === 'interrupted')) {
      const ctx = soundCtx;
      ctx.resume().catch(error => { if (ctx === soundCtx) reportSoundOutputFailure(error); });
    }
    if (soundNode || soundGraph) return soundGraph;
    const ctx = soundCtx;
    soundGraph = ctx.audioWorklet.addModule('/audio-worklet.js').then(() => {
      if (soundCtx !== ctx) return null;
      const node = new AudioWorkletNode(ctx, 'dd-audio-player', { outputChannelCount: [2] });
      node.connect(ctx.destination);
      node.onprocessorerror = () => {
        if (node !== soundNode) return;
        node.disconnect();
        soundNode = soundGraph = null;
        reportSoundOutputFailure();
      };
      soundNode = node;
      soundOutputFailed = false;
      updateSoundNotice();
      return node;
    }).catch(error => {
      if (ctx !== soundCtx) return null;
      soundGraph = null;
      reportSoundOutputFailure(error);
      return null;
    });
    return soundGraph;
  }

  function reportSoundOutputFailure(error) {
    soundOutputFailed = true;
    if (error) console.debug('Sound unavailable:', error);
    updateSoundNotice();
  }

  function updateSoundNotice() {
    if (!sessionId || screenLocked || engineRecovering) return;
    const next = soundOutputFailed ? (canPlaySound() ? words.soundPlaybackError : words.soundUnsupported)
      : soundCaptureFailed ? words.soundCaptureError
      : soundNode && soundCtx?.state !== 'running' ? words.soundSuspended : '';
    const status = $('sound-notice');
    if (next === status.textContent) return;
    const note = $('text-error');
    if (note.textContent === status.textContent) note.textContent = '';
    status.hidden = !next;
    status.textContent = next;
    if (next && next !== words.soundUnsupported && !note.textContent) showNote(next);
  }

  // A mouse press or a completed touch can unlock playback.
  const startSoundOnGesture = () => { if (!screenLocked && (live() || rtc?.ready)) ensureSoundGraph(true); };
  document.addEventListener('pointerdown', e => { if (e.pointerType === 'mouse') startSoundOnGesture(); }, true);
  document.addEventListener('pointerup', e => { if (e.pointerType !== 'mouse') startSoundOnGesture(); }, true);
  document.addEventListener('touchend', startSoundOnGesture, true);
  document.addEventListener('keydown', startSoundOnGesture, true);
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && !screenLocked && (live() || rtc?.ready) && soundStarted) ensureSoundGraph(true);
  });

  function suspendSoundOutput() {
    if (soundCtx && soundCtx.state === 'running' && typeof soundCtx.suspend === 'function') {
      try { void soundCtx.suspend(); } catch (_) {}
    }
  }

  function closeSoundDecoder() {
    try { if (soundDecoder && soundDecoder.state !== 'closed') soundDecoder.close(); } catch (_) {}
    soundDecoder = null;
    soundDecoderStream = -1;
  }

  function flushSoundOutput() {
    closeSoundDecoder();
    try { soundNode?.port.postMessage({ type: 'flush' }); } catch (_) {}
  }

  function resetAudioStream() {
    flushSoundOutput();
    lastSoundStream = -1;
    lastSoundSeq = -1;
    soundCaptureFailed = false;
    const status = $('sound-notice');
    if ($('text-error').textContent === status.textContent) $('text-error').textContent = '';
    status.textContent = '';
    status.hidden = true;
  }

  function resetAudioPlayback() {
    resetAudioStream();
    suspendSoundOutput();
  }

  function fallbackSound(dec) {
    if (soundDecoder !== dec) return;
    closeSoundDecoder();
    if (soundCodec === 'opus') { soundCodec = 'adpcm'; requestSound(); }
  }

  function soundDecoderFor(streamId) {
    if (soundDecoder?.state === 'configured' && soundDecoderStream === streamId) return soundDecoder;
    closeSoundDecoder();
    if (typeof AudioDecoder !== 'function') return null;
    try {
      const dec = new AudioDecoder({
        output: data => {
          try {
            if (soundDecoder !== dec || !soundNode || screenLocked) return;
            const frames = data.numberOfFrames, ch = data.numberOfChannels;
            if (!frames || !ch) return;
            const left = new Float32Array(frames), right = new Float32Array(frames);
            let copied = false;
            try {
              data.copyTo(left, { planeIndex: 0, format: 'f32-planar' });
              if (ch > 1) data.copyTo(right, { planeIndex: 1, format: 'f32-planar' }); else right.set(left);
              copied = true;
            } catch (_) {}
            if (!copied) {
              const fmt = String(data.format || '');
              if (fmt === 'f32-planar') {
                data.copyTo(left, { planeIndex: 0 });
                if (ch > 1) data.copyTo(right, { planeIndex: 1 }); else right.set(left);
              } else if (fmt === 's16-planar') {
                const raw = new Int16Array(frames);
                data.copyTo(raw, { planeIndex: 0 });
                for (let i = 0; i < frames; i++) left[i] = raw[i] / 32768;
                if (ch > 1) { data.copyTo(raw, { planeIndex: 1 }); for (let i = 0; i < frames; i++) right[i] = raw[i] / 32768; }
                else right.set(left);
              } else if (fmt === 's32-planar') {
                const raw = new Int32Array(frames);
                data.copyTo(raw, { planeIndex: 0 });
                for (let i = 0; i < frames; i++) left[i] = raw[i] / 2147483648;
                if (ch > 1) { data.copyTo(raw, { planeIndex: 1 }); for (let i = 0; i < frames; i++) right[i] = raw[i] / 2147483648; }
                else right.set(left);
              } else {
                const f32 = fmt === 'f32', s32 = fmt === 's32', u8 = fmt === 'u8';
                const inter = f32 ? new Float32Array(frames * ch) : s32 ? new Int32Array(frames * ch) : u8 ? new Uint8Array(frames * ch) : new Int16Array(frames * ch);
                data.copyTo(inter, { planeIndex: 0 });
                for (let i = 0; i < frames; i++) {
                  const l = inter[i * ch], r = ch > 1 ? inter[i * ch + 1] : l;
                  left[i] = f32 ? l : s32 ? l / 2147483648 : u8 ? (l - 128) / 128 : l / 32768;
                  right[i] = f32 ? r : s32 ? r / 2147483648 : u8 ? (r - 128) / 128 : r / 32768;
                }
              }
            }
            soundNode.port.postMessage({ type: 'pcm', left, right, sampleRate: data.sampleRate || 48000 }, [left.buffer, right.buffer]);
          } catch (_) {
            fallbackSound(dec);
          } finally {
            data.close();
          }
        },
        error: () => {
          // This engine cannot play Opus after all: ask for the simpler codec.
          fallbackSound(dec);
        },
      });
      dec.configure({ codec: 'opus', sampleRate: 48000, numberOfChannels: 2 });
      soundDecoder = dec;
      soundDecoderStream = streamId;
      return dec;
    } catch (_) {
      soundCodec = 'adpcm';
      requestSound();
      return null;
    }
  }

  function handleAudioPacket(buffer) {
    if (engineRecovering || screenLocked || buffer.byteLength <= 18) return;
    const view = new DataView(buffer);
    if (view.getUint8(0) !== 0x03) return;
    const flags = view.getUint8(1), streamId = view.getUint32(2), seq = view.getUint32(6);
    const ptsUs = Number(view.getBigInt64(10));
    if (streamId < lastSoundStream || (streamId === lastSoundStream && seq <= lastSoundSeq)) return;
    if (streamId > lastSoundStream) flushSoundOutput();
    lastSoundStream = streamId;
    lastSoundSeq = seq;
    if (!soundNode) return;
    if (soundCtx?.state !== 'running') return;
    const payload = new Uint8Array(buffer.slice(18));
    if (flags & 1) {
      soundNode.port.postMessage({ type: 'adpcm', bytes: payload.buffer, sampleRate: 24000 }, [payload.buffer]);
      return;
    }
    const dec = soundDecoderFor(streamId);
    if (!dec) return;
    try { dec.decode(new EncodedAudioChunk({ type: 'key', timestamp: ptsUs, data: payload })); } catch (_) { fallbackSound(dec); }
  }

  function handleAudioState(msg) {
    soundCaptureFailed = !!msg.error;
    updateSoundNotice();
  }



  const begin = () => { if (token) openPhone(); else showPair(); };
  if (!framed) begin();
  else {
    // Wait for the app's page to hand over this phone's token; without one, ask for a pairing code.
    let begun = false;
    const go = () => { if (!begun) { begun = true; begin(); } };
    window.addEventListener('message', e => {
      if (!acceptParentMessage(e) || e.data.type !== 'token') return;
      const received = e.data.token || '';
      if (!begun) {
        token = received;
        go();
      } else if (received && !token && !pairPanel.hidden) {
        token = received;
        openPhone();
      }
    });
    setTimeout(go, 1500);
  }
})();
