// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

// The shared controller home, device trust checks, and settings.
// Served by the shared core so every desktop platform shares one interface.
'use strict';
(() => {
  const LANG_LABELS = { 'zh-CN': '简体中文', en: 'English' };
  const ALLOWED_FRAME_URLS = new Set(['https://dd-remote.ybblab.com', 'https://github.com/ybblab/DD-Remote']);

  const DICTS = {
    'zh-CN': {
      app: 'DD远程', phoneFrameTitle: 'Android 设备画面',
      addDevice: '添加设备',
      emptyTitle: '还没有设备', emptyBody: '在 Android 设备上安装 DD远程 并开启远程控制，然后在这里添加。',
      devicesSummary: (online, total) => online === total ? `${total} 台设备在线` : `${online} 台在线，共 ${total} 台`,
      pairNearbyTitle: '局域网连接', pairNearbyHint: '两台设备连接同一 Wi‑Fi',
      pairCrossGroup: '跨网连接', pairCatTitle: '使用 Tailcat 免登录', pairAccountTitle: '使用 Tailscale 账号登录',
      pairCatHint: '通过一次性邀请跨网配对',
      pairChoiceFoot: '在 Android 设备上打开 DD远程 › 添加设备，选择相同的连接方式。',
      pairSignedInBadge: '已登录',
      pairMethodTabs: '配对方式',
      pairCatPaste: '粘贴邀请码',
      pairCatInvite: 'Tailcat 邀请码', pairCatPasteHint: '粘贴 Android 设备上生成的完整邀请码。',
      pairCatCodeInvalid: '请粘贴完整的长邀请码。',
      pairCatRetrying: '暂未联系到被控端，正在重试连接。请保持邀请页面打开，并检查两端网络。',
      pairCatConnectingTitle: '正在连接',
      pairCatFetching: '正在获取中继节点列表…',
      pairCatConnectingRelay: '正在连接中继并握手…',
      pairCatSecuring: '正在建立加密连接…',
      pairCatWaitingTitle: '确认配对', pairCatVerifyCode: '配对校验码',
      pairCatWaiting: '核对两端的校验码。确认一致后，在被控端点「一致，允许配对」。',
      pairCatWaitBadge: '等待 Android 设备确认',
      pairCatCancel: '取消配对',
      pairCatRetry: '返回重试',
      pairCatFailedTitle: '未完成配对',
      pairCatInvalid: '邀请码无效、已失效或已取消。请在 Android 设备上生成新邀请。',
      pairCatUnreachable: '无法通过中继联系到 Android 设备。请检查两端网络；若 Android 端刚切换过网络，请重新生成邀请。',
      pairCatMismatch: '设备身份校验失败，请确认邀请码来自你要连接的 Android 设备。',
      pairCatFailed: '暂时无法完成配对，请重试。',
      pairCatRelayMeta: region => `中继 ${region}`,
      pairAccountReady: '在 Android 设备上开启远程控制并登录同一 Tailscale 账号，设备会自动出现在「我的设备」。',
      pairAccountReadyWithAccount: account => `当前账号：${account}。请确认 Android 设备已开启远程控制，且在「连接方式」里显示相同的 Tailscale 账号和网络。`,
      pairAccountHint: '两端登录同一账号自动发现设备',
      pairAccountSetupTitle: '登录 Tailscale 账号',
      pairAccountSignedTitle: '已连接 Tailscale',
      pairAccountDone: '返回我的设备',
      tailReconnecting: '正在重连',
      tailReconnectingTitle: 'Tailscale 暂时连不上服务器',
      tailReconnectingDetail: account => account
        ? `当前账号：${account}。已登录但暂时无法连接 Tailscale 服务器，设备列表可能无法更新。请检查网络或代理设置。`
        : '已登录但暂时无法连接 Tailscale 服务器，设备列表可能无法更新。请检查网络或代理设置。',
      tailReconnectingAccount: account => account ? `正在重连 · ${account}` : '正在重连',
      tailTagged: '设备已打标签',
      tailTaggedDetail: account => account
        ? `当前账号：${account}。这台控制端在 Tailscale 中带有标签（Tag），DD远程 仅允许同一用户的个人设备互通，请移除标签或使用个人账号重新登录。`
        : '这台控制端在 Tailscale 中带有标签（Tag），DD远程 仅允许同一用户的个人设备互通，请移除标签或使用个人账号重新登录。',
      tailFilteredDetail: (account, n) => account
        ? `当前账号：${account}。当前网络中有 ${n} 台 DD远程 设备，但它们属于其他 Tailscale 用户、共享设备或带有标签。请确认两端登录同一个 Tailscale 个人账号（不同登录方式如 Google 与 GitHub 即使邮箱相同也会生成不同网络）。`
        : `当前网络中有 ${n} 台 DD远程 设备，但它们属于其他 Tailscale 用户、共享设备或带有标签。请确认两端登录同一个 Tailscale 个人账号。`,
      tailnetPeerOffline: 'Tailscale 离线 · 请在 Android 设备开启远程控制',
      emptySignedInBody: account => `已登录 Tailscale（${account}）。请确认 Android 设备已开启远程控制，并在「连接方式」里核对两端的 Tailscale 账号与网络是否一致。`,
      emptyTailOffline: account => account
        ? `已登录 Tailscale（${account}），但当前连不上 Tailscale 服务器。请检查网络或代理设置，或改用局域网 / Tailcat 连接。`
        : '已登录 Tailscale，但当前连不上 Tailscale 服务器。请检查网络或代理设置，或改用局域网 / Tailcat 连接。',
      pairScanHelp: '扫描或选取 Android 设备上的配对二维码',
      pairScanFootLan: '请确保两台设备连接同一 Wi‑Fi，且 Android 设备已开启局域网连接。',
      pairScanFootCat: '扫码后请在 Android 设备上核对校验码并允许配对。',
      lanScan: '扫描二维码',
      lanCamera: '打开摄像头', lanImage: '从图片识别',
      lanCameraOpening: '正在打开摄像头…',
      lanImageReading: '正在读取二维码图片…',
      lanCameraDenied: '请在 macOS「系统设置」的「隐私与安全性 → 摄像头」中允许 DD远程 访问。',
      lanCameraOff: '无法使用摄像头。也可以选择二维码图片。',
      lanQrInvalid: '没有识别到配对二维码，请重试。',
      lanPairing: '正在核验 Android 设备并配对…',
      lanPairFailed: '配对失败。请确认两端连着同一 Wi‑Fi，并扫描 Android 设备上最新的配对二维码。',
      accountlessTitle: 'Tailcat（免登录）',
      accountlessRelayHint: '请确认被控端仍开启 Tailcat，而且两端能访问公共中继。',
      pairCodeEntry: '输入配对码',
      pairCode: '6 位配对码', pairCodeHint: '输入 Android 端「DD远程 › 添加设备」显示的 6 位配对码（非系统无线调试配对码）', pairIpInvalid: '请输入 Android 上显示的局域网或虚拟组网 IPv4 地址（包括 100.64–100.127 网段）。', pairManualIp: '手动输入 Android IP（含虚拟局域网）', pairSubmit: '配对',
      pairVerifyTitle: '核对设备', pairVerifyLabel: '安全校验码', pairChecking: '正在读取设备校验码…',
      pairVerifyHelp: '核对这组安全校验码是否和 Android 设备屏幕上显示的一致。',
      pairCodesMatch: '一致，配对', pairCodesDiffer: '返回重选',
      pairPhone: '选择 Android 设备', pairFinding: '正在查找附近的 Android 设备…',
      pairNoPhones: '没有找到设备。请确认两端在同一 Wi‑Fi，且 Android 设备已开启局域网连接。',
      pairRetrySearch: '重新查找',
      pairKeyMismatch: '设备的校验码已变化，请返回重新核对。',
      pairPhoneMissing: '暂时找不到所选设备，请检查 Wi‑Fi 和 Android 设备的局域网连接。',
      pairCodeFailed: '配对失败。请确认 Android 设备屏幕上的配对码仍然有效。',
      tailStarting: '正在连接', tailStartingDetail: '正在连接 Tailscale…',
      tailStartingHint: seconds => `已等待 ${seconds} 秒。请确认这台设备可以访问互联网。`,
      settings: '设置', back: '返回', close: '关闭', done: '完成', copy: '复制', copied: '已复制', copyFailed: '复制失败',
      auto: '跟随系统',
      language: '语言', langFoot: '同步应用到菜单栏、设备列表与远程控制画面。',
      securityTitle: '安全与已信任设备', shortcutsTitle: '操作与快捷键',
      groupAccount: '账号与安全', groupGeneral: '通用',
      updateCheck: '检查更新', updateAuto: '自动检查更新', updateLater: '稍后', updateClose: '关闭',
      updateAvailable: v => `发现新版本 ${v}`, updateTitle: v => `DD远程 ${v} 可更新`,
      updateChecking: '正在检查…', updateCurrent: '已是最新版本', updateNoRelease: '暂未发布正式版',
      updateNoAsset: '新版暂无适用于此设备的安装包', updateUnsupported: '此构建无法检查更新',
      updateNetwork: '无法连接 GitHub，点击重试', updateInvalid: '发行信息无效，点击重试',
      updateDownload: '下载更新', updateRetry: '重试下载', updateCancel: '取消下载',
      updateDownloading: (p, attempt) => `正在下载 ${p}%${attempt > 1 ? ` · 第 ${attempt} 次尝试` : ''}`,
      updateDownloadFailed: '下载失败，请检查网络和剩余空间后重试。',
      updateIntegrity: '安装包校验失败，请重新下载。',
      updateInvalidApk: '安装包与当前应用的包名、签名或版本不匹配，或与系统不兼容。',
      updateInvalidPublisher: '应用无法验证安装包的发布者。请从官方发布页下载并手动更新。',
      updateOfficialRelease: '打开官方发布页',
      updatePermission: '允许此应用安装未知应用，返回后再点「安装更新」。',
      updateOpenFailed: '无法打开安装文件。若文件已被清除，请重新下载。', updateReady: '下载及校验已完成。', updateVerifying: '正在校验安装包…',
      updateInstall: '安装更新', updateOpen: '打开磁盘映像', updateFolder: '显示下载文件', updateShare: '分享安装包',
      updateMac: '打开磁盘映像后，退出 DD远程，再将新版拖到「应用程序」并替换。',
      updateWindows: '点击「安装更新」后，控制端会退出，再按安装向导完成更新。',
      updateLinux: '解压下载的文件，然后运行其中的 install.sh。',
      updateIOS: '将 IPA 保存到「文件」，再使用 SideStore 或 AltStore 为新版签名并安装。',
      aboutTitle: '关于', aboutTagline: '安全远程访问你的 Android 设备',
      aboutVersion: v => v ? `版本 ${v}` : '',
      aboutThisDevice: '当前控制端', aboutDeviceName: '名称', aboutDeviceModel: '型号', aboutDeviceOs: '系统',
      website: '官方网站', sourceCode: '开源代码', privacyTitle: '隐私政策', licensesTitle: '开源许可',
      tailSignedOut: '未登录', tailWaiting: '等待授权', tailFailed: '连接失败',
      tailApproval: '等待设备审批',
      tailApprovalDetail: '请让 Tailscale 网络管理员审批这台控制端。审批通过后，设备列表会自动更新。',
      tailSetup: '两端登录同一个 Tailscale 账号，并在 Android 上开启远程控制。',
      signinOpen: '登录 Tailscale',
      signinWait: '在浏览器完成授权后，回到 DD远程。',
      connect: '连接',
      phonesTitle: '我的设备', discoveredTitle: '新发现的 Android 设备',
      newlyFound: '新发现', lastOnline: '上次在线', lastSignedIn: '上次已登录',
      refreshDevices: '刷新设备', pullToRefresh: '松手刷新', refreshingDevices: '正在刷新…',
      refreshedDevices: '已更新', refreshDevicesFailed: '暂无法刷新', refreshSyncTimeout: '同步超时，请重试',
      online: '在线', routes: { accountless: 'Tailcat（免登录）', lan: '同一 Wi‑Fi', direct: '经 Tailscale · 直连', derp: '经 Tailscale · 中转', peerRelay: '经 Tailscale · 中转' },
      checkingDevice: '正在确认状态…', unconfirmedDevice: '暂未确认在线', last: '上次使用',
      errorTitle: 'Tailscale 无法启动', signOut: '退出登录',
      signOutAsk: '退出 Tailscale 登录？这台设备会清除本地身份、已信任的安全校验码和配对令牌，之后可换账号重新登录。',
      signedIn: n => n ? `已登录 · ${n}` : '已登录',
      dialing: n => `正在连接 ${n}`, dialFailed: n => `暂时连不上 ${n}`,
      attempt: n => n > 1 ? `第 ${n} 次尝试` : '',
      autoRetry: '正在自动重试',
      why1: 'Android 设备首页的远程控制打开了吗？', why2: 'Android 设备联网了吗？', why3: '登录的是同一个 Tailscale 账号吗？',
      whyLan: '两端连接的是同一 Wi‑Fi，且 Android 设备已开启局域网连接吗？',
      whyTailcat: 'Android 设备上的免登录（Tailcat）还开着吗？两端都能访问公共中继吗？',
      whyBattery: 'Android 设备上的 DD远程 电池用量设为「不受限制」了吗？省电策略会在设备闲置时断开它。',
      retry: '重试', backToList: '返回设备列表', cancel: '取消',
      pinAlertBar: '安全校验提示',
      pinAlertTitle: n => `${n} 的安全校验码已变化`,
      pinAlertDesc: '为保护你的隐私，DD远程 已阻止连接且未发送任何数据。这通常发生在 Android 设备重装应用后，但也可能是另一台设备在冒充此地址。',
      pinCompareTitle: '安全校验码对比', pinOldLabel: '此前信任的校验码', pinNewLabel: '当前收到的校验码',
      pinCheckHint: '请打开 Android 设备上的 DD远程 › 设置 › 关于 › 高级信息，确认“安全校验码”与上方新校验码完全一致。',
      pinKeepBlocked: '保持拦截并返回', pinTrustNew: '已核对一致，更新信任并重连',
      pinTrustConfirm: code => `确认 Android 设备上显示的安全校验码确实是 ${code}？更新信任后需要用新的配对码重新配对。`,
      pinFirstTitle: n => `核对 ${n} 的安全校验码`,
      pinFirstDesc: '首次连接这台 Android 设备。为防止中间人劫持，DD远程 尚未加载对方页面或发送任何数据，请先核对校验码。',
      pinFirstHint: '请打开 Android 设备上的 DD远程 › 添加设备（或设置 › 关于 › 高级信息），确认“安全校验码”与上方完全一致。',
      pinFirstCancel: '取消并返回', pinFirstTrust: '已核对一致，信任并连接',
      secPostureTitle: '客户端安全保护',
      secTransportLabel: '传输通道', secTransportVal: '局域网、Tailcat 和 Tailscale 加密连接',
      secTransportHint: '配对后优先使用可达的局域网。跨网可使用已通过邀请配对的 Tailcat，或在两端登录同一个 Tailscale 账号。',
      secPinLabel: '身份校验', secPinVal: '每台 Android 设备单独核对安全校验码',
      secPinHint: '第一次连接前要核对安全校验码，配对时与它绑定；之后如果它意外变化，DD远程 会立即拦截并提醒你重新核对。',
      secStorageLabel: '本地凭据', secStorageVal: '加密保存在这台设备上',
      secStorageHint: '配对令牌和信任记录只保存在这台设备上，移除信任或退出 Tailscale 登录时彻底清除。',
      secPinsTitle: '已信任的 Android 设备', secPinsCount: n => `${n} 台`, secPinsNone: '无',
      secPinsEmpty: '还没有已信任的 Android 设备。第一次核对安全校验码并信任后，会记录在这里。',
      secPinsFoot: '移除信任会同时清除这台 Android 设备的安全校验码记录和配对令牌，下次连接要重新核对并配对。',
      removeTrust: '移除信任', removeTrustAsk: n => `移除对“${n}”的信任？下次连接要重新核对安全校验码并重新配对。`,
      scTouchTitle: '鼠标与触控板', scRightClick: '右键 / 鼠标侧键返回', scBack: '返回上一页',
      scWheel: '滚轮 / 双指滑动', scScroll: '上下左右滚动', scPinch: 'Ctrl + 滚轮', scZoom: '双指缩放',
      scKeysTitle: '快捷键', scPin: '窗口置顶 / 取消置顶', scSwitch: '切换 Android 设备', scSettings: '打开设置',
      scReload: '刷新页面', scClipboard: '复制 / 粘贴 / 全选（映射到 Android 设备）',
      scFoot: '控制 Android 设备时，点击左下角的延迟胶囊可直接打开连接状态与线路详情。',
      privIntro: 'DD远程 让你用自己的设备控制自己的 Android 设备。以下是本地保存的内容与数据流向说明。',
      priv1Title: '账号与数据收集', priv1Body: '局域网和 Tailcat 免登录方式无需账号。使用 Tailscale 账号时，两端登录同一账号。DD远程 不收集你的画面、操作或个人信息。',
      priv2Title: '设备间端到端加密传输', priv2Body: '画面和操作在 Android 设备与已配对的控制端之间端到端加密传输。',
      priv3Title: '用到的外部网络服务', priv3Body: '跨网连接使用 Tailscale 服务或公共中继来让设备相互找到，服务会处理网络地址。建立直连时，会向公共 STUN 服务器（哔哩哔哩、Cloudflare、Nextcloud、Google）查询公网地址，它们看不到画面和操作。应用会从 GitHub 读取发行信息和下载更新包。你可以在「关于」关闭自动检查。',
      priv4Title: '保存在这台设备上的内容', priv4Body: 'Tailscale 登录状态、已信任的安全校验码和配对令牌加密保存在这台设备上；移除信任或退出 Tailscale 登录后立即删除。',
      licensesEmpty: '开源许可证文件随应用一起附带。',
      licensesFoot: 'DD远程 以 Apache-2.0 许可证开源发布。',
      pinChanged: '这台 Android 设备的安全校验码已变化，已阻止连接且未发送任何数据。'
    },
    en: {
      app: 'DD-Remote', phoneFrameTitle: 'Android device screen',
      addDevice: 'Add device',
      emptyTitle: 'No devices yet', emptyBody: 'Install DD-Remote on your Android device and turn on Remote, then add it here.',
      devicesSummary: (online, total) => online === total ? `${total} ${total === 1 ? 'device' : 'devices'} online` : `${online} of ${total} online`,
      pairNearbyTitle: 'Local network', pairNearbyHint: 'Both devices are on the same Wi-Fi',
      pairCrossGroup: 'Across networks', pairCatTitle: 'Use Tailcat without signing in', pairAccountTitle: 'Sign in with Tailscale',
      pairCatHint: 'Pair across networks with a one-time invitation',
      pairChoiceFoot: 'Open DD-Remote › Add a device on your Android device and choose the same method.',
      pairSignedInBadge: 'Signed in',
      pairMethodTabs: 'Pairing method',
      pairCatPaste: 'Paste invitation',
      pairCatInvite: 'Tailcat invitation', pairCatPasteHint: 'Paste the full invitation from the Android device.',
      pairCatCodeInvalid: 'Paste the full invitation code.',
      pairCatRetrying: 'Trying again over the relay. Keep the invitation open on Android and check both networks.',
      pairCatConnectingTitle: 'Connecting',
      pairCatFetching: 'Getting relay list…',
      pairCatConnectingRelay: 'Connecting to relay…',
      pairCatSecuring: 'Establishing encrypted connection…',
      pairCatWaitingTitle: 'Confirm pairing', pairCatVerifyCode: 'Verification code',
      pairCatWaiting: 'Check that the codes match, then tap Codes match, allow pairing on Android.',
      pairCatWaitBadge: 'Waiting for Android approval',
      pairCatCancel: 'Cancel pairing',
      pairCatRetry: 'Try again',
      pairCatFailedTitle: 'Pairing incomplete',
      pairCatInvalid: 'The invitation is invalid, expired or canceled. Create a new one on Android.',
      pairCatUnreachable: 'Could not reach the Android device through the relay. Check both networks, or create a new invitation if Android switched networks.',
      pairCatMismatch: 'Device verification failed. Check that the invitation came from the intended Android device.',
      pairCatFailed: 'Pairing could not be completed. Try again.',
      pairCatRelayMeta: region => `Relay ${region}`,
      pairAccountReady: 'On Android, turn on remote control and sign in to the same Tailscale account. The device will appear in My devices.',
      pairAccountReadyWithAccount: account => `Signed in as ${account}. Check that Remote is on and Android shows the same Tailscale account and tailnet under Connection.`,
      pairAccountHint: 'Sign in to the same account on both devices',
      pairAccountSetupTitle: 'Sign in to Tailscale',
      pairAccountSignedTitle: 'Connected to Tailscale',
      pairAccountDone: 'Back to My devices',
      tailReconnecting: 'Reconnecting',
      tailReconnectingTitle: 'Can’t reach Tailscale yet',
      tailReconnectingDetail: account => account
        ? `Signed in as ${account}, but this device cannot reach Tailscale servers right now. Check your internet or proxy settings.`
        : 'Signed in, but this device cannot reach Tailscale servers right now. Check your internet or proxy settings.',
      tailReconnectingAccount: account => account ? `Reconnecting · ${account}` : 'Reconnecting',
      tailTagged: 'Tagged device',
      tailTaggedDetail: account => account
        ? `Signed in as ${account}. This controller has Tailscale tags; DD-Remote only connects personal devices owned by the same user. Remove the tags or sign in with a personal account.`
        : 'This controller has Tailscale tags; DD-Remote only connects personal devices owned by the same user. Remove the tags or sign in with a personal account.',
      tailFilteredDetail: (account, n) => account
        ? `Signed in as ${account}. Found ${n} DD-Remote ${n === 1 ? 'device' : 'devices'} on this tailnet owned by another user, shared in, or tagged. Make sure both ends use the exact same Tailscale login provider and account.`
        : `Found ${n} DD-Remote ${n === 1 ? 'device' : 'devices'} on this tailnet owned by another user, shared in, or tagged. Make sure both ends use the exact same Tailscale login provider and account.`,
      tailnetPeerOffline: 'Offline on Tailscale · turn on Remote on Android',
      emptySignedInBody: account => `Signed in to Tailscale (${account}). Check that Remote is on and both devices show the same Tailscale account and tailnet under Connection.`,
      emptyTailOffline: account => account
        ? `Signed in to Tailscale (${account}), but Tailscale servers are currently unreachable. Check your internet or proxy settings, or use Local network / Tailcat.`
        : 'Signed in to Tailscale, but Tailscale servers are currently unreachable. Check your internet or proxy settings, or use Local network / Tailcat.',
      pairScanHelp: 'Scan or choose the pairing QR code on Android',
      pairScanFootLan: 'Make sure both devices are on the same Wi-Fi with Local network enabled on Android.',
      pairScanFootCat: 'After scanning, confirm the verification code on your Android device.',
      lanScan: 'Scan QR code',
      lanCamera: 'Open camera', lanImage: 'Choose a QR image',
      lanCameraOpening: 'Opening camera…',
      lanImageReading: 'Reading QR code image…',
      lanCameraDenied: 'Allow DD-Remote in macOS System Settings under Privacy & Security → Camera.',
      lanCameraOff: 'The camera is unavailable. You can also choose a QR image.',
      lanQrInvalid: 'Could not read a pairing QR code. Try again.',
      lanPairing: 'Verifying and pairing with the Android device…',
      lanPairFailed: 'Pairing failed. Check that both devices are on the same Wi-Fi and scan the latest QR code on Android.',
      accountlessTitle: 'Tailcat (no sign-in)',
      accountlessRelayHint: 'Check that Tailcat is enabled on the Android device and both devices can reach the public relay.',
      pairCodeEntry: 'Enter pairing code',
      pairCode: '6-digit pairing code', pairCodeHint: 'Enter the 6-digit code shown in DD-Remote › Add a device on Android (not Wireless debugging)', pairIpInvalid: 'Enter the private or virtual LAN IPv4 address shown on Android (including 100.64–100.127).', pairManualIp: 'Android IP (optional, including virtual LAN)', pairSubmit: 'Pair',
      pairVerifyTitle: 'Verify device', pairVerifyLabel: 'Verification code', pairChecking: 'Reading the device verification code…',
      pairVerifyHelp: 'Check that this verification code matches the one shown on Android.',
      pairCodesMatch: 'Codes match, pair', pairCodesDiffer: 'Go back',
      pairPhone: 'Choose Android device', pairFinding: 'Looking for nearby Android devices…',
      pairNoPhones: 'No devices found. Check that both are on the same Wi-Fi and local access is on in Android.',
      pairRetrySearch: 'Search again',
      pairKeyMismatch: 'The device verification code changed. Go back and check it again.',
      pairPhoneMissing: 'The selected device is unavailable. Check Wi-Fi and local access on Android.',
      pairCodeFailed: 'Pairing failed. Check that the code on Android is still valid.',
      tailStarting: 'Connecting', tailStartingDetail: 'Connecting to Tailscale…',
      tailStartingHint: seconds => `Waiting for ${seconds}s. Check this device’s internet connection.`,
      settings: 'Settings', back: 'Back', close: 'Close', done: 'Done', copy: 'Copy', copied: 'Copied', copyFailed: 'Copy failed',
      auto: 'Follow system',
      language: 'Language', langFoot: 'Syncs across the menu bar, device list, and remote screen controls.',
      securityTitle: 'Security & trusted devices', shortcutsTitle: 'Controls & shortcuts',
      groupAccount: 'Account & security', groupGeneral: 'General',
      updateCheck: 'Check for updates', updateAuto: 'Automatically check for updates', updateLater: 'Later', updateClose: 'Close',
      updateAvailable: v => `Version ${v} available`, updateTitle: v => `DD-Remote ${v} is available`,
      updateChecking: 'Checking…', updateCurrent: 'You’re up to date', updateNoRelease: 'No stable release yet',
      updateNoAsset: 'The new release has no package for this device', updateUnsupported: 'Updates are unavailable in this build',
      updateNetwork: 'Could not reach GitHub. Tap to retry.', updateInvalid: 'Invalid release information. Tap to retry.',
      updateDownload: 'Download update', updateRetry: 'Retry download', updateCancel: 'Cancel download',
      updateDownloading: (p, attempt) => `Downloading ${p}%${attempt > 1 ? ` · Attempt ${attempt}` : ''}`,
      updateDownloadFailed: 'Download failed. Check your connection and available space, then try again.',
      updateIntegrity: 'Could not verify the package. Download it again.',
      updateInvalidApk: 'The APK does not match the installed app’s package, signing key or version, or is incompatible with this device.',
      updateInvalidPublisher: 'Could not verify the package publisher. Download it from the official release page to update manually.',
      updateOfficialRelease: 'Open official release page',
      updatePermission: 'Allow this app to install unknown apps, then return and choose Install update.',
      updateOpenFailed: 'Could not open the package. If the file was removed, download it again.', updateReady: 'Downloaded and verified.', updateVerifying: 'Verifying package…',
      updateInstall: 'Install update', updateOpen: 'Open disk image', updateFolder: 'Show download', updateShare: 'Share package',
      updateMac: 'Open the disk image, quit DD-Remote, then drag the new app to Applications and replace the existing copy.',
      updateWindows: 'Choose Install update to close DD-Remote and continue in the installer.',
      updateLinux: 'Extract the downloaded archive and run the install.sh script inside.',
      updateIOS: 'Save the IPA to Files, then use SideStore or AltStore to sign and install the update.',
      aboutTitle: 'About', aboutTagline: "Secure remote access to your Android device",
      aboutVersion: v => v ? `Version ${v}` : '',
      aboutThisDevice: 'This controller', aboutDeviceName: 'Name', aboutDeviceModel: 'Model', aboutDeviceOs: 'System',
      website: 'Website', sourceCode: 'Source code', privacyTitle: 'Privacy policy', licensesTitle: 'Open-source licenses',
      tailSignedOut: 'Not signed in', tailWaiting: 'Waiting for authorization', tailFailed: 'Connection failed',
      tailApproval: 'Device approval pending',
      tailApprovalDetail: 'Ask your Tailscale network administrator to approve this controller. The device list updates automatically after approval.',
      tailSetup: 'Sign in to the same Tailscale account on both devices and turn on remote control on Android.',
      signinOpen: 'Sign in to Tailscale',
      signinWait: 'Waiting for authorization in your browser. Return to DD-Remote when it finishes.',
      connect: 'Connect',
      phonesTitle: 'My devices', discoveredTitle: 'Discovered Android devices',
      newlyFound: 'Newly found', lastOnline: 'Previously online', lastSignedIn: 'Previously signed in',
      refreshDevices: 'Refresh devices', pullToRefresh: 'Release to refresh', refreshingDevices: 'Refreshing…',
      refreshedDevices: 'Updated', refreshDevicesFailed: 'Could not refresh', refreshSyncTimeout: 'Sync timed out. Try again.',
      online: 'Online', routes: { accountless: 'Tailcat (no sign-in)', lan: 'Same Wi‑Fi', direct: 'Via Tailscale · direct', derp: 'Via Tailscale · relay', peerRelay: 'Via Tailscale · relay' },
      checkingDevice: 'Checking status…', unconfirmedDevice: 'Online status unconfirmed', last: 'Last used',
      errorTitle: 'Tailscale could not start', signOut: 'Sign out',
      signOutAsk: 'Sign out of Tailscale? This device clears its local identity, trusted verification codes and pairing tokens so you can sign in with another account.',
      signedIn: n => n ? `Signed in · ${n}` : 'Signed in',
      dialing: n => `Connecting to ${n}`, dialFailed: n => `Can't reach ${n} yet`,
      attempt: n => n > 1 ? `Attempt ${n}` : '',
      autoRetry: 'Retrying automatically',
      why1: "Is Remote turned on in the Android device's Home screen?", why2: 'Is the Android device online?', why3: 'Is it signed in to the same Tailscale account?',
      whyLan: 'Are both devices on the same Wi-Fi, with Local network enabled on the Android device?',
      whyTailcat: 'Does the Android device still have No sign-in (Tailcat) turned on, and can both devices reach the public relay?',
      whyBattery: 'Is DD-Remote set to Unrestricted battery use on the Android device? Power saving can cut it off while the device is idle.',
      retry: 'Try again', backToList: 'Back to device list', cancel: 'Cancel',
      pinAlertBar: 'Security check',
      pinAlertTitle: n => `${n}'s verification code changed`,
      pinAlertDesc: 'DD-Remote blocked this connection and sent no data. This happens after reinstalling the app on the Android device, or if another device answered at this address.',
      pinCompareTitle: 'Verification codes', pinOldLabel: 'Previously trusted', pinNewLabel: 'Received just now',
      pinCheckHint: 'On your Android device, open DD-Remote › Settings › About › Advanced and confirm that the verification code matches the new code above.',
      pinKeepBlocked: 'Keep blocked and go back', pinTrustNew: 'I verified it — trust the new code and connect',
      pinTrustConfirm: code => `Confirm that your Android device shows verification code ${code}? Updating trust requires pairing again with a new code.`,
      pinFirstTitle: n => `Verify ${n}'s verification code`,
      pinFirstDesc: 'This is your first connection to this Android device. To prevent hijacking, DD-Remote has not loaded its page or sent any data yet.',
      pinFirstHint: 'On your Android device, open DD-Remote › Add a device (or Settings › About › Advanced) and confirm that the verification code matches.',
      pinFirstCancel: 'Cancel and go back', pinFirstTrust: 'I verified it — trust and connect',
      secPostureTitle: 'Client security',
      secTransportLabel: 'Transport', secTransportVal: 'Encrypted local, Tailcat and Tailscale connections',
      secTransportHint: 'A reachable local network takes priority. Away from it, use Tailcat after pairing with an invitation, or sign in with the same Tailscale account on both devices.',
      secPinLabel: 'Identity check', secPinVal: 'A verification code for each Android device',
      secPinHint: 'You check the verification code before the first connection, and pairing is bound to it. If it changes unexpectedly, DD-Remote blocks the connection before sending any data and asks you to check again.',
      secStorageLabel: 'Local credentials', secStorageVal: 'Encrypted on this device',
      secStorageHint: 'Pairing tokens and trust records stay only on this device and are wiped when you remove trust or sign out of Tailscale.',
      secPinsTitle: 'Trusted Android devices', secPinsCount: n => `${n}`, secPinsNone: 'None',
      secPinsEmpty: 'No trusted Android devices yet. A device is listed here after you check its verification code and trust it.',
      secPinsFoot: 'Removing trust clears the saved verification code and pairing token for that Android device.',
      removeTrust: 'Remove trust', removeTrustAsk: n => `Remove trust for "${n}"? Next time you'll check its verification code again and pair again.`,
      scTouchTitle: 'Mouse & trackpad', scRightClick: 'Right-click / mouse Back button', scBack: 'Back',
      scWheel: 'Scroll wheel / two-finger scroll', scScroll: 'Scroll', scPinch: 'Ctrl + scroll', scZoom: 'Pinch zoom',
      scKeysTitle: 'Keyboard shortcuts', scPin: 'Keep window on top', scSwitch: 'Switch Android device', scSettings: 'Settings',
      scReload: 'Reload', scClipboard: 'Copy / Paste / Select all (on Android device)',
      scFoot: 'While controlling an Android device, click the latency pill at the bottom-left to jump straight to connection diagnostics.',
      privIntro: 'DD-Remote lets your own devices control your Android device. Here is what stays local, where traffic goes, and who can see it.',
      priv1Title: 'Account and data collection', priv1Body: 'Local network and Tailcat work without an account. The Tailscale method uses the same account on both devices. DD-Remote does not collect your screen, input or personal data.',
      priv2Title: 'End-to-end encrypted between your devices', priv2Body: 'Screen video and input are end-to-end encrypted between the Android device and the paired controller.',
      priv3Title: 'External network services used', priv3Body: 'Cross-network connections use Tailscale services or a public relay to help devices find each other. These services process network addresses. To set up a direct connection, public STUN servers (Bilibili, Cloudflare, Nextcloud and Google) are asked for public addresses; they never see the screen or input. GitHub serves release information and update packages. You can turn off automatic checks in About.',
      priv4Title: 'Stored on this device', priv4Body: 'Tailscale sign-in state, trusted verification codes and pairing tokens are encrypted on this device and deleted as soon as you remove trust or sign out of Tailscale.',
      licensesEmpty: 'Open-source license notices are bundled with the app.',
      licensesFoot: 'DD-Remote is open source under the Apache-2.0 license.',
      pinChanged: "This Android device's verification code changed; connection blocked and nothing was sent."
    }
  };

  function resolveLang(pref) {
    const raw = (pref || navigator.language || 'en').toLowerCase();
    if (raw.startsWith('zh')) return 'zh-CN';
    return 'en';
  }

  const $ = id => document.getElementById(id);
  const iosHome = document.documentElement.hasAttribute('data-ddremote-ios');
  const remember = (k, v) => { try { localStorage.setItem(k, v); } catch (_) {} };
  const recall = k => { try { return localStorage.getItem(k); } catch (_) { return null; } };
  const forget = k => { try { localStorage.removeItem(k); } catch (_) {} };
  const originOf = u => { const m = /^https?:\/\/[^/]+/i.exec(String(u || '')); return m ? m[0] : ''; };
  const formatPin = hex => {
    const clean = String(hex || '').replace(/[^0-9a-f]/gi, '').toUpperCase();
    return clean.length >= 12 ? clean.slice(0, 12).replace(/(.{4})(?=.)/g, '$1-') : '–';
  };

  const recallSession = k => { try { return sessionStorage.getItem(k); } catch (_) { return null; } };
  const rememberSession = (k, v) => { try { sessionStorage.setItem(k, v); } catch (_) {} };
  const setChildren = (el, ...nodes) => {
    if (typeof el.replaceChildren === 'function') { el.replaceChildren(...nodes); return; }
    el.textContent = '';
    for (const node of nodes) el.appendChild(node);
  };
  const key = new URLSearchParams(location.hash.slice(1)).get('k') || recallSession('k') || '';
  if (key) rememberSession('k', key);
  try {
    if (location.hash || location.search) history.replaceState(null, '', location.pathname || '/');
  } catch (_) {}

  // The window around the pages (controller/README.md): WebKit (macOS, iOS, Linux) takes objects; WebView2
  // (Windows) and Android's WebView take JSON text.
  const objectHost = window.webkit?.messageHandlers?.ddremote || null;
  const textHost = objectHost ? null : (window.chrome?.webview || window.ddremote || null);
  const linuxHost = document.documentElement?.hasAttribute?.('data-ddremote-linux') === true;
  const inApp = !!(objectHost || textHost || linuxHost);
  const tellHost = m => {
    try {
      if (objectHost) objectHost.postMessage(m);
      else if (textHost) textHost.postMessage(JSON.stringify(m));
      else if (linuxHost) document.dispatchEvent(new CustomEvent('ddremote-shell', { detail: JSON.stringify(m) }));
      else return false;
      return true;
    } catch (_) {}
    return false;
  };

  let langPref = recall('dd-remote-lang') || '';
  let T = DICTS[resolveLang(langPref)];
  let appVersion = '';
  let localComputer = null;
  let knownPins = new Map(); // ip -> hex
  let pendingMismatch = null;
  let prefsPage = 'root';
  let licenseTitle = '';

  function seg(el, value) {
    el?.querySelectorAll('button').forEach(b => b.setAttribute('aria-checked', String(b.dataset.v === value)));
  }

  function languageSummary() {
    return langPref ? (LANG_LABELS[langPref] || T.auto) : T.auto;
  }

  function applyTexts() {
    const resolved = resolveLang(langPref);
    T = DICTS[resolved];
    document.documentElement.lang = resolved;
    document.title = T.app;
    document.querySelectorAll('[data-t]').forEach(e => { const v = T[e.dataset.t]; if (typeof v === 'string') e.textContent = v; });
    document.querySelectorAll('[data-t-aria]').forEach(e => { const v = T[e.dataset.tAria]; if (typeof v === 'string') e.setAttribute('aria-label', v); });
    document.querySelectorAll('[data-t-title]').forEach(e => { const v = T[e.dataset.tTitle]; if (typeof v === 'string') e.setAttribute('title', v); });
    document.querySelectorAll('[data-t-placeholder]').forEach(e => { const v = T[e.dataset.tPlaceholder]; if (typeof v === 'string') e.placeholder = v; });
    const av = $('about-version');
    if (av) {
      av.textContent = T.aboutVersion(appVersion);
      av.hidden = !appVersion;
    }
    const pv = $('pref-version-val');
    if (pv) pv.textContent = appVersion || '';
    const langVal = $('pref-language-val');
    if (langVal) langVal.textContent = languageSummary();
    seg($('pref-lang'), langPref);
    updatePrefsHeader();
    renderPins();
    renderUpdates();
    if (pendingMismatch) renderPinAlert();
    if (lanCodePane()) renderPairingPhones();
  }

  function postToFrame(msg) {
    if (!current || !currentOrigin || !frame.contentWindow) return;
    frame.contentWindow.postMessage(msg, currentOrigin);
  }

  function applyLanguage(pref, sync = true) {
    langPref = ['zh-CN', 'en'].includes(pref) ? pref : '';
    if (langPref) remember('dd-remote-lang', langPref);
    else forget('dd-remote-lang');
    applyTexts();
    setRefreshStatus(refreshStatus);
    render();
    if (sync) {
      tellHost({ type: 'language', lang: resolveLang(langPref), pref: langPref });
      postToFrame({ type: 'language', lang: langPref });
    }
  }

  let state = { state: 'starting' }, phones = [], heroLead = null;
  const homeCacheKey = 'ios-home-snapshot';
  let savedHome = {};
  if (iosHome) {
    try { savedHome = JSON.parse(recall(homeCacheKey) || '{}') || {}; } catch (_) {}
  }
  let cachedPhones = Array.isArray(savedHome.phones) ? savedHome.phones : [];
  let devicesReady = false, devicesRevision = -1, cacheSettled = false, settleTimer = 0, pinsLoaded = false;
  let refreshStatus = '', refreshTimer = 0, refreshRequest = null, pullStart = null;
  let startingSince = 0, startingTick = 0, loginURLInUse = '';

  function tailscaleAccountLabel() {
    const account = String(state.account || '').trim();
    const tailnet = String(state.tailnet || '').trim();
    if (account && tailnet && account.toLowerCase() !== tailnet.toLowerCase()) return `${account} · ${tailnet}`;
    return account || tailnet || '';
  }

  function renderTailStatus() {
    const phase = state.state;
    const canSignIn = phase === 'needs_login' && !!state.url;
    const waiting = canSignIn && loginURLInUse === state.url;
    const running = phase === 'running';
    const tailOffline = running && state.online === 'false';
    const selfTagged = running && state.selfTagged === 'true';
    const filteredPeers = running ? Number(state.filteredPeers || 0) : 0;
    const accountLabel = tailscaleAccountLabel();
    const failed = phase === 'error';
    const pending = phase === 'starting' || phase === 'needs_approval' || waiting || tailOffline || selfTagged || filteredPeers > 0;
    let status, detail, heading;
    if (phase === 'starting') {
      if (!startingTick) {
        startingSince = Date.now();
        startingTick = setInterval(renderTailStatus, 1000);
      }
      const seconds = Math.floor((Date.now() - startingSince) / 1000);
      status = iosHome && savedHome.signedIn ? T.lastSignedIn : T.tailStarting;
      detail = seconds >= 10 ? T.tailStartingHint(seconds) : T.tailStartingDetail;
      heading = T.tailStarting;
    } else {
      clearInterval(startingTick);
      startingTick = 0;
      if (!canSignIn) loginURLInUse = '';
      if (failed) {
        status = T.tailFailed;
        detail = state.message || T.errorTitle;
        heading = T.errorTitle;
      } else if (phase === 'needs_approval') {
        status = T.tailApproval;
        detail = T.tailApprovalDetail;
        heading = T.tailApproval;
      } else if (tailOffline) {
        status = T.tailReconnecting;
        detail = T.tailReconnectingDetail(accountLabel);
        heading = T.tailReconnectingTitle;
      } else if (selfTagged) {
        status = T.tailTagged;
        detail = T.tailTaggedDetail(accountLabel);
        heading = T.pairAccountSignedTitle;
      } else if (filteredPeers > 0) {
        status = T.signedIn();
        detail = T.tailFilteredDetail(accountLabel, filteredPeers);
        heading = T.pairAccountSignedTitle;
      } else {
        status = running ? (iosHome && !devicesReady ? T.lastSignedIn : T.signedIn())
          : waiting ? T.tailWaiting : T.tailSignedOut;
        detail = running ? (accountLabel ? T.pairAccountReadyWithAccount(accountLabel) : T.pairAccountReady)
          : waiting ? T.signinWait : T.tailSetup;
        heading = running ? T.pairAccountSignedTitle : waiting ? T.tailWaiting : T.pairAccountSetupTitle;
      }
    }
    const tone = failed ? 'err' : pending ? 'warn' : running ? 'ok' : '';
    $('tail-pill').className = tone ? `status-pill ${tone}` : 'status-pill';
    $('tail-dot').className = running || pending ? 'live-dot pulse' : 'live-dot';
    $('tail-tile').className = tone ? `tile pair-tile ${tone}` : 'tile pair-tile';
    $('tail-heading').textContent = heading;
    $('tail-status').textContent = status;
    const detailLine = $('tail-detail');
    if (detailLine.textContent !== detail) detailLine.textContent = detail;
    $('open-login').hidden = !canSignIn;
    $('error-retry').hidden = !failed;
    $('account-done').hidden = !running;
    const badge = $('pair-account-badge');
    badge.hidden = !running;
    badge.className = tailOffline || selfTagged ? 'badge warn' : 'badge ok';
    badge.textContent = tailOffline ? T.tailReconnecting : selfTagged ? T.tailTagged : T.pairSignedInBadge;
  }

  function render() {
    renderTailStatus();
    renderPhones();

    const accountLabel = tailscaleAccountLabel() || computerLabel();
    const signedText = state.state === 'running'
      ? (state.online === 'false' ? T.tailReconnectingAccount(accountLabel) : T.signedIn(accountLabel))
      : '';
    const me = $('me-card');
    if (me) {
      me.hidden = !localComputer;
      if (localComputer) {
        $('me-name').textContent = computerLabel();
        $('me-detail').textContent = [localComputer.os, appVersion && `${T.app} ${appVersion}`].filter(Boolean).join(' · ');
      }
    }

    const prefAccRow = $('pref-account-row');
    if (prefAccRow) prefAccRow.hidden = state.state !== 'running';
    const prefAcc = $('pref-account-name');
    if (prefAcc) prefAcc.textContent = signedText;

    const pinsVal = $('pref-pins-val');
    if (pinsVal) pinsVal.textContent = knownPins.size ? T.secPinsCount(knownPins.size) : T.secPinsNone;
    const pv = $('pref-version-val');
    if (pv) pv.textContent = appVersion || '';
    const av = $('about-version');
    if (av) {
      av.textContent = T.aboutVersion(appVersion);
      av.hidden = !appVersion;
    }
  }

  const pretty = name => String(name || '').replace(/^dd-remote-/i, '');

  // "Name (Model)", the way both ends show a device; the model is left out when the name already says it.
  function withModel(name, model) {
    name = String(name || '').trim();
    model = String(model || '').trim();
    if (!model || name.toLowerCase().includes(model.toLowerCase())) return name || model;
    return resolveLang(langPref) === 'zh-CN' ? `${name}（${model}）` : `${name} (${model})`;
  }
  function computerLabel() {
    return localComputer ? withModel(localComputer.name, localComputer.model) : '';
  }

  // Names and models are supplied by each Android device after pairing.
  const ART = ['cobalt', 'obsidian', 'aurora', 'iris', 'sunset', 'glacier'];
  let phoneInfo = {};
  try { phoneInfo = JSON.parse(recall('phone-info') || '{}') || {}; } catch (_) { phoneInfo = {}; }
  function phoneLabel(p, model = true) {
    if (knownPins.has(p.ip) || (p.cached && p.trusted)) {
      const info = phoneInfo[p.ip];
      if (info?.name) return model ? withModel(info.name, info.model) : shortName(info.name);
      if (p.displayName) return model ? withModel(p.displayName, p.model) : shortName(p.displayName);
    }
    return pretty(p.name) || p.ip;
  }
  // Home shows the name alone: a bracketed model makes it too long to read at a glance.
  const shortName = name => String(name || '').replace(/\s*[(（][^()（）]*[)）]\s*$/, '').trim() || String(name || '').trim();
  function phoneArt(p) {
    const wallpaper = phoneInfo[p.ip]?.wallpaper;
    if (ART.includes(wallpaper)) return wallpaper;
    let hash = 0;
    for (const ch of String(p.ip || p.name)) hash = (hash * 31 + ch.charCodeAt(0)) >>> 0;
    return ART[hash % ART.length];
  }
  function artElement(p, large) {
    const art = document.createElement('span');
    art.className = `device-art art-${phoneArt(p)}${large ? ' lg' : ''}${p.online ? '' : ' off'}`;
    return art;
  }
  function savePhoneInfo(ip, m) {
    const clip = v => String(v || '').trim().slice(0, 80);
    const wallpaper = m.wallpaper ?? phoneInfo[ip]?.wallpaper;
    const next = { name: clip(m.name), model: clip(m.model), wallpaper: ART.includes(wallpaper) ? wallpaper : '' };
    if (!next.name) return;
    const before = JSON.stringify(phoneInfo[ip] || {});
    if (before === JSON.stringify(next)) return;
    phoneInfo = { ...phoneInfo, [ip]: next };
    remember('phone-info', JSON.stringify(phoneInfo));
    renderPhones();
    sendDevices();
  }
  const chevron = '<svg class="chev" viewBox="0 0 24 24"><path d="M9 6l6 6-6 6"/></svg>';

  function phoneStatus(p) {
    if (p.checking) return T.checkingDevice;
    if (p.cached && p.online) return T.lastOnline;
    if (p.discovered && !p.online) return p.discoverable ? T.newlyFound : T.tailnetPeerOffline;
    return p.online ? [T.online, T.routes[p.route]].filter(Boolean).join(' · ') : T.unconfirmedDevice;
  }

  function phoneRow(p, last) {
    const b = document.createElement('button');
    b.type = 'button';
    b.dataset.ip = p.ip;
    b.className = 'row' + (p.checking || p.online || (p.discovered && p.discoverable) ? '' : ' offline');
    // Once the core has confirmed the pairing, a saved address can be tried while its status is checked.
    b.disabled = !!p.cached && !knownPins.has(p.ip);
    b.innerHTML = `<span class="phone-row-art"></span><span class="text"><span class="t-body"></span><span class="t-small"><i class="dot${p.online && !p.cached ? ' ok' : ''}"></i><span></span></span></span>` +
      `<span class="phone-meta-right">${p.ip === last ? `<span class="phone-last">${T.last}</span>` : ''}${!b.disabled ? chevron : ''}</span>`;
    b.querySelector('.phone-row-art').appendChild(artElement(p, false));
    b.querySelector('.t-body').textContent = phoneLabel(p, false);
    b.querySelector('.t-small span').textContent = phoneStatus(p);
    b.addEventListener('click', () => { if (!b.disabled) connect(p); });
    return b;
  }

  function renderPhoneRows(list, devices, last) {
    const signature = JSON.stringify([resolveLang(langPref), last, devices.map(p =>
      [p.ip, p.name, phoneLabel(p), phoneArt(p), p.online, p.route, p.cached, p.discovered, p.discoverable, p.checking, knownPins.has(p.ip)])]);
    if (list.dataset.rendered === signature) return;
    list.dataset.rendered = signature;
    const focusedIP = list.contains(document.activeElement) ? document.activeElement?.dataset.ip : '';
    const rows = devices.map(p => phoneRow(p, last));
    setChildren(list, ...rows);
    if (focusedIP) rows.find(row => row.dataset.ip === focusedIP)?.focus({ preventScroll: true });
  }

  function renderPhones() {
    const last = recall('last-phone');
    const checking = refreshStatus === 'refreshingDevices';
    const visible = new Map(cachedPhones.map(p => [p.ip, { ...p, cached: true }]));
    for (const p of phones) visible.set(p.ip, devicesReady ? p : { ...p, cached: true });
    const savedNames = new Map(pinsCache.map(p => [p.ip, p.name]));
    const trusted = [...knownPins.keys()].map(ip => {
      const p = visible.get(ip) || { ip, online: false };
      return { ...p, name: p.name || savedNames.get(ip) || '', checking: !p.online && (checking || p.checking === true) };
    });
    if (iosHome && !pinsLoaded) {
      for (const p of cachedPhones) {
        if (p.trusted && !knownPins.has(p.ip)) trusted.push({ ...p, cached: true });
      }
    }
    trusted.sort((a, b) => (b.online - a.online) || Number(b.route === 'accountless') - Number(a.route === 'accountless') || Number(b.route === 'lan') - Number(a.route === 'lan') || Number(b.ip === last) - Number(a.ip === last) ||
      phoneLabel(a).localeCompare(phoneLabel(b)));
    const displayed = new Set();
    const devices = trusted.filter(p => {
      const pin = knownPins.get(p.ip) || p.ip;
      if (displayed.has(pin)) return false;
      displayed.add(pin);
      return true;
    });
    const trustedIPs = new Set(trusted.map(p => p.ip));
    // Unpaired LAN phones are offered only inside local pairing.
    const discovered = [...visible.values()].filter(p => (p.discoverable || p.tailnetPeer) && !trustedIPs.has(p.ip) && p.route !== 'lan')
      .map(p => ({ ...p, discovered: true }))
      .sort((a, b) => Number(Boolean(b.discoverable)) - Number(Boolean(a.discoverable)) || phoneLabel(a).localeCompare(phoneLabel(b)));
    $('discovered-phones').hidden = iosHome || discovered.length === 0;
    if (!iosHome) renderPhoneRows($('discovered-list'), discovered, last);
    const lead = devices.length === 1 ? devices[0] : null;
    heroLead = lead || null;
    $('hero-card').hidden = !lead;
    $('phones').classList.toggle('solo', !!lead);
    if (lead) {
      $('hero-title').textContent = phoneLabel(lead, false);
      $('hero-dot').classList.toggle('on', !!lead.online && !lead.cached);
      $('hero-status').textContent = phoneStatus(lead);
      const art = artElement(lead, true);
      const heroArt = $('hero-art');
      if (heroArt.dataset.art !== art.className) {
        heroArt.dataset.art = art.className;
        setChildren(heroArt, art);
      }
      $('hero-go').hidden = false;
      const canConnect = !lead.cached || knownPins.has(lead.ip);
      $('hero-go').disabled = !canConnect;
      $('hero-go').textContent = T.connect;
      $('hero-go').classList.toggle('primary', canConnect);
      $('hero-go').classList.toggle('secondary', !canConnect);
    }
    const rows = lead ? [] : devices.slice();
    if (iosHome) rows.push(...discovered);
    $('phone-list').hidden = rows.length === 0;
    renderPhoneRows($('phone-list'), rows, last);
    const empty = pinsLoaded && !checking && devices.length === 0 && discovered.length === 0;
    $('empty-stage').hidden = !empty;
    const emptyBody = $('empty-body');
    if (emptyBody) {
      const accountLabel = tailscaleAccountLabel();
      const filteredPeers = Number(state.filteredPeers || 0);
      if (state.state === 'running' && state.online === 'false') emptyBody.textContent = T.emptyTailOffline(accountLabel);
      else if (state.state === 'running' && state.selfTagged === 'true') emptyBody.textContent = T.tailTaggedDetail(accountLabel);
      else if (state.state === 'running' && filteredPeers > 0) emptyBody.textContent = T.tailFilteredDetail(accountLabel, filteredPeers);
      else if (state.state === 'running' && accountLabel) emptyBody.textContent = T.emptySignedInBody(accountLabel);
      else emptyBody.textContent = T.emptyBody;
    }
    $('phones').classList.toggle('empty', empty);
    $('phones-card').hidden = empty || (!lead && rows.length === 0 && $('discovered-phones').hidden);
    const online = devices.filter(p => p.online && !p.cached).length;
    $('home-summary').textContent = devicesReady && devices.length > 1 && (online > 0 || !devices.some(p => p.checking)) ? T.devicesSummary(online, devices.length) : '';
    if (iosHome && pinsLoaded && devicesReady && cacheSettled && state.state !== 'starting' && state.state !== 'error') {
      const snapshot = {
        signedIn: state.state === 'running',
        phones: [...devices, ...discovered].map(({ ip, name, online, route, displayName, model, discoverable, tailnetPeer }) =>
          ({ ip, name, online, route, displayName, model, discoverable, tailnetPeer, trusted: knownPins.has(ip) }))
      };
      const stored = JSON.stringify(snapshot);
      if (stored !== JSON.stringify(savedHome)) remember(homeCacheKey, stored);
      savedHome = snapshot;
    }
  }

  async function api(path, body, signal) {
    const r = await fetch(path, { method: body ? 'POST' : 'GET', headers: { 'X-Key': key, 'Content-Type': 'application/json' },
      body: body ? JSON.stringify(body) : undefined, cache: 'no-store', signal });
    if (!r.ok) throw Object.assign(new Error('api'), { status: r.status });
    return r.status === 204 ? null : r.json();
  }

  let autoUpdates = recall('dd-remote-auto-updates') !== 'off';
  let checkingUpdate = false, updateStatus = '', updateOffer = null;
  let updateDownload = null, updateFile = '', updateMessage = '', updatePercent = 0, updateAttempt = 1, updateDialogGeneration = 0;
  const updateDialog = $('update-dialog');

  function renderUpdates() {
    const statuses = { up_to_date: T.updateCurrent, no_release: T.updateNoRelease, no_asset: T.updateNoAsset,
      invalid: T.updateInvalid, unsupported: T.updateUnsupported, network: T.updateNetwork };
    $('update-status').textContent = checkingUpdate ? T.updateChecking : updateOffer ? T.updateAvailable(updateOffer.version) : statuses[updateStatus] || '';
    $('check-update').disabled = checkingUpdate;
    $('auto-update').setAttribute('aria-checked', String(autoUpdates));
    $('open-prefs').classList.toggle('has-update', !!updateOffer);
    $('pref-update-dot').hidden = $('about-update-dot').hidden = !updateOffer;
    if (!updateOffer || !updateDialog.open) return;
    const offer = updateOffer;
    $('update-title').textContent = T.updateTitle(offer.version);
    const size = offer.size >= 1024 * 1024 ? offer.size / (1024 * 1024) : offer.size / 1024;
    $('update-size').textContent = `${new Intl.NumberFormat(document.documentElement.lang, { maximumFractionDigits: 1 }).format(size)} ${offer.size >= 1024 * 1024 ? 'MB' : 'KB'}`;
    const notes = offer.notes[document.documentElement.lang.startsWith('zh') ? 'zh' : 'en'];
    if ($('update-notes').dataset.lang !== document.documentElement.lang) renderReleaseNotes(notes);
    const instruction = { open: T.updateMac, windows: T.updateWindows, linux: T.updateLinux, share: T.updateIOS }[offer.action];
    $('update-instructions').textContent = instruction || '';
    $('update-progress').hidden = !updateDownload;
    $('update-progress').value = updatePercent / 100;
    $('update-progress').setAttribute('aria-label', T.updateDownloading(updatePercent, updateAttempt));
    const messages = { ready: T.updateReady, opening: T.updateVerifying, download_failed: T.updateDownloadFailed,
      integrity: T.updateIntegrity, invalid_apk: T.updateInvalidApk, invalid_publisher: T.updateInvalidPublisher,
      permission: T.updatePermission, open_failed: T.updateOpenFailed };
    $('update-message').textContent = updateDownload ? T.updateDownloading(updatePercent, updateAttempt) : messages[updateMessage] || '';
    $('update-later').textContent = updateDownload ? T.updateCancel : updateFile ? T.updateClose : T.updateLater;
    $('update-action').disabled = !!updateDownload || updateMessage === 'opening';
    const actions = { install: T.updateInstall, open: T.updateOpen, windows: T.updateInstall, linux: T.updateFolder, share: T.updateShare };
    $('update-action').textContent = updateMessage === 'invalid_publisher' ? T.updateOfficialRelease
      : updateFile ? actions[offer.action] : updateMessage ? T.updateRetry : T.updateDownload;
  }

  function renderReleaseNotes(notes) {
    const container = $('update-notes');
    setChildren(container);
    container.dataset.lang = document.documentElement.lang;
    let list = null;
    for (const raw of notes.split('\n')) {
      const line = raw.trim();
      if (!line) continue;
      if (line.startsWith('- ')) {
        if (!list) { list = document.createElement('ul'); container.append(list); }
        const item = document.createElement('li');
        item.textContent = line.slice(2).replace(/\*\*/g, '');
        list.append(item);
      } else {
        list = null;
        const heading = /^#{1,6} +/.test(line);
        const item = document.createElement(heading ? 'h3' : 'p');
        item.textContent = line.replace(/^#{1,6} +|\*\*/g, '');
        container.append(item);
      }
    }
  }

  function showUpdate() {
    if (!updateOffer || updateDialog.open) return;
    remember('dd-remote-announced-update', updateOffer.version);
    $('update-notes').dataset.lang = '';
    if (typeof updateDialog.showModal === 'function') updateDialog.showModal();
    else { updateDialog.open = true; updateDialog.setAttribute('open', ''); }
    renderUpdates();
  }

  function closeUpdate() {
    updateDialogGeneration++;
    updateDownload?.abort();
    if (updateMessage === 'opening') updateMessage = 'ready';
    if (typeof updateDialog.close === 'function') updateDialog.close();
    else { updateDialog.open = false; updateDialog.removeAttribute('open'); }
  }

  function announceUpdateWhenIdle() {
    if (autoUpdates && updateOffer && recall('dd-remote-announced-update') !== updateOffer.version &&
        !document.hidden && !current && !addingDevice && $('prefs').hidden && $('pin-alert').hidden) showUpdate();
  }

  async function checkUpdates(automatic = false) {
    if (checkingUpdate || updateDownload || updateDialog.open) return;
    if (!automatic && updateOffer) { showUpdate(); return; }
    checkingUpdate = true;
    renderUpdates();
    try {
      const result = await api(`/api/updates/check${automatic ? '?auto=1' : ''}`, {});
      if (updateOffer?.version !== result.offer?.version) { updateFile = ''; updateMessage = ''; }
      updateStatus = result.status;
      updateOffer = result.offer || null;
    } catch (_) { updateStatus = 'network'; }
    finally { checkingUpdate = false; renderUpdates(); }
    if (!automatic) showUpdate();
    else announceUpdateWhenIdle();
  }

  async function openUpdateFile() {
    if (!updateOffer || !updateFile || updateMessage === 'opening') return;
    const generation = updateDialogGeneration;
    const { version } = updateOffer;
    const name = updateFile;
    updateMessage = 'opening';
    renderUpdates();
    try {
      const result = await api('/api/updates/verify', { version });
      if (generation !== updateDialogGeneration || !updateDialog.open) return;
      if (result.state === 'ready' && result.name === name) {
        if (!tellHost({ type: 'open_update', name, version })) window.ddUpdateOpened('open_failed');
      } else {
        window.ddUpdateOpened(result.state === 'integrity' ? 'integrity' : 'open_failed');
      }
    } catch (_) {
      if (generation === updateDialogGeneration) window.ddUpdateOpened('open_failed');
    }
  }

  window.ddUpdateOpened = result => {
    if (updateMessage !== 'opening') return;
    updateMessage = result === 'opened' ? 'ready' : result;
    if (result === 'open_failed' || result === 'invalid_apk' || result === 'invalid_publisher' || result === 'integrity') updateFile = '';
    renderUpdates();
  };

  async function downloadUpdate() {
    if (updateDownload || !updateOffer) return;
    if (updateFile) { openUpdateFile(); return; }
    const offer = updateOffer;
    const controller = new AbortController();
    updateDownload = controller;
    updateMessage = '';
    updatePercent = 0;
    updateAttempt = 1;
    renderUpdates();
    try {
      const response = await fetch('/api/updates/download', { method: 'POST', cache: 'no-store', signal: controller.signal,
        headers: { 'X-Key': key, 'Content-Type': 'application/json' }, body: JSON.stringify({ version: offer.version }) });
      if (!response.ok) throw new Error('download');
      const reader = response.body.getReader(), decoder = new TextDecoder();
      let pending = '', finished = false;
      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        pending += decoder.decode(value, { stream: true });
        const lines = pending.split('\n');
        pending = lines.pop();
        for (const line of lines) {
          if (!line.trim()) continue;
          const event = JSON.parse(line);
          if (event.state === 'downloading') {
            updatePercent = Math.min(100, Math.floor(100 * (event.received || 0) / offer.size));
            updateAttempt = event.attempt;
          } else {
            finished = true;
            updateMessage = event.state;
            if (event.state === 'ready' && event.name === offer.name && updateOffer === offer) updateFile = event.name;
          }
        }
        renderUpdates();
      }
      if (!finished) throw new Error('download interrupted');
    } catch (_) {
      if (!controller.signal.aborted) updateMessage = 'download_failed';
    } finally {
      updateDownload = null;
      renderUpdates();
    }
    // The Windows installer closes the controller, so let the user choose Install update first.
    if (offer.action !== 'windows' && updateFile && updateDialog.open && !controller.signal.aborted) openUpdateFile();
  }

  $('check-update').addEventListener('click', () => checkUpdates());
  $('auto-update').addEventListener('click', () => {
    autoUpdates = !autoUpdates;
    remember('dd-remote-auto-updates', autoUpdates ? 'on' : 'off');
    renderUpdates();
    if (autoUpdates) checkUpdates(true);
  });
  $('update-action').addEventListener('click', () => {
    if (updateMessage === 'invalid_publisher') openExternal('https://github.com/ybblab/DD-Remote/releases');
    else downloadUpdate();
  });
  $('update-later').addEventListener('click', closeUpdate);
  updateDialog.addEventListener('cancel', e => { e.preventDefault(); closeUpdate(); });

  // ---- settings sub-page navigation ----
  const PREFS_VIEWS = ['root', 'language', 'security', 'about', 'shortcuts', 'privacy', 'licenses', 'license-detail'];
  const PREFS_PARENTS = {
    language: 'root',
    security: 'root',
    about: 'root',
    shortcuts: 'about',
    privacy: 'about',
    licenses: 'about',
    'license-detail': 'licenses'
  };

  function updatePrefsHeader() {
    const backBtn = $('prefs-back'), title = $('prefs-title');
    if (backBtn) backBtn.hidden = prefsPage === 'root';
    if (!title) return;
    const titles = {
      root: T.settings,
      language: T.language,
      security: T.securityTitle,
      about: T.aboutTitle,
      shortcuts: T.shortcutsTitle,
      privacy: T.privacyTitle,
      licenses: T.licensesTitle,
      'license-detail': licenseTitle || T.licensesTitle
    };
    title.textContent = titles[prefsPage] || T.settings;
  }

  function renderAboutDevice() {
    const c = localComputer || {};
    const fields = [
      ['about-name-row', 'about-device-name', c.name],
      ['about-model-row', 'about-device-model', c.model],
      ['about-os-row', 'about-device-os', c.os]
    ];
    for (const [rowId, valId, value] of fields) {
      const row = $(rowId), val = $(valId);
      if (row) row.hidden = !value;
      if (val && value) val.textContent = value;
    }
  }

  async function loadLocalDevice() {
    if (!localComputer) {
      try {
        const device = await api('/api/device');
        if (!device || typeof device !== 'object') return null;
        localComputer = device;
        renderPlatform();
        render();
      } catch (_) { return null; }
    }
    renderAboutDevice();
    return localComputer;
  }

  const DEVICE_ICONS = {
    android: '<rect x="13" y="4" width="22" height="40" rx="4"/><path d="M21 38h6"/>',
    ios: '<rect x="13" y="4" width="22" height="40" rx="4"/><path d="M21 38h6"/>',
    ipados: '<rect x="8" y="5" width="32" height="38" rx="4"/><path d="M21 38h6"/>'
  };
  // What differs by the device the app runs on: its picture, and the shortcuts the window around the pages
  // handles (Command on a Mac, Ctrl on Windows and Linux, none on a phone or tablet).
  function renderPlatform() {
    const platform = localComputer?.platform || '';
    document.documentElement.classList.toggle('desktop', ['macos', 'windows', 'linux'].includes(platform));
    const icon = $('me-icon');
    if (icon && DEVICE_ICONS[platform]) icon.innerHTML = DEVICE_ICONS[platform];
    const keys = $('sc-keys');
    if (keys) keys.hidden = ['android', 'ios', 'ipados'].includes(platform);
    document.querySelectorAll('#sc-keys .kbd').forEach(el => {
      if (!el.dataset.mac) el.dataset.mac = el.textContent;
      el.textContent = platform === 'macos' || !platform
        ? el.dataset.mac
        : el.dataset.mac.replace(/⇧⌘/g, 'Ctrl+Shift+').replace(/⌘/g, 'Ctrl+');
    });
  }

  let prefsDirectLicenses = false;

  function showPrefsPage(page) {
    prefsPage = PREFS_VIEWS.includes(page) ? page : 'root';
    for (const v of PREFS_VIEWS) {
      const el = $(`prefs-${v}`);
      if (el) {
        el.hidden = v !== prefsPage;
        if (!el.hidden) el.scrollTop = 0;
      }
    }
    updatePrefsHeader();
    $('prefs-title').focus({ preventScroll: true });
    if (prefsPage === 'security') loadPins();
    if (prefsPage === 'about') loadLocalDevice();
    if (prefsPage === 'licenses') loadLicenses();
  }

  function togglePrefs(open, page = 'root', directLicenses = false) {
    const sheet = $('prefs');
    if (!sheet) return;
    prefsDirectLicenses = open && directLicenses;
    sheet.hidden = !open;
    $('controller-page').inert = open;
    $('open-prefs').setAttribute('aria-expanded', String(open));
    if (open) {
      if (addingDevice) {
        stopLanCamera();
        pairStatus('lan-status');
      }
      showPrefsPage(page);
      if (page === 'root') loadPins();
    } else announceUpdateWhenIdle();
  }

  let pinsCache = [];
  async function loadPins() {
    try {
      const res = await api('/api/pins');
      if (!res || !Array.isArray(res.pins)) return;
      pinsCache = res.pins;
      knownPins = new Map(res.pins.map(item => [item.ip, item.pin]));
      pinsLoaded = true;
      // Resume local discovery for controllers that have already trusted a local peer.
      if (res.pins.some(({ ip }) => /^(10\.|192\.168\.|172\.(?:1[6-9]|2\d|3[01])\.)/.test(ip))) startLanDiscovery();
      renderPins();
      render();
    } catch (_) {}
  }

  const shieldIcon = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3 5 6v6c0 4.5 3 7.8 7 9 4-1.2 7-4.5 7-9V6l-7-3z"/><path d="m9.5 12 1.8 1.8 3.5-3.6"/></svg>';

  function renderPins() {
    const list = $('pins-list'), empty = $('pins-empty'), count = $('pins-count'), val = $('pref-pins-val');
    if (val) val.textContent = knownPins.size ? T.secPinsCount(knownPins.size) : T.secPinsNone;
    if (!list || !empty) return;
    const items = pinsCache.length ? pinsCache : [...knownPins.entries()].map(([ip, pin]) => ({ ip, pin, name: phones.find(p => p.ip === ip)?.name || '' }));
    if (count) count.textContent = items.length ? T.secPinsCount(items.length) : '';
    empty.hidden = items.length > 0;
    list.hidden = items.length === 0;
    // Device updates arrive every few seconds; rebuild only when something shown here changed.
    const signature = JSON.stringify([resolveLang(langPref), items.map(item => {
      const live = phones.find(p => p.ip === item.ip) || {};
      return [item.ip, item.pin, item.name, live.displayName, live.model, live.route, phoneInfo[item.ip]?.name];
    })]);
    if (list.dataset.rendered === signature) return;
    list.dataset.rendered = signature;
    list.innerHTML = '';
    for (const item of items) {
      // The pairing record keeps only the network name; the device list knows what the owner calls the phone.
      const live = phones.find(p => p.ip === item.ip) || {};
      const displayName = phoneLabel({ ...item, displayName: item.displayName || live.displayName, model: item.model || live.model });
      const code = formatPin(item.pin);
      const row = document.createElement('div');
      row.className = 'pin-row';
      row.innerHTML = `<div class="pin-row-top"><span class="tile ok">${shieldIcon}</span><span class="text"><span class="t-body"></span><span class="t-small"></span></span></div>` +
        `<div class="pin-row-code"><span class="pin-code-text"></span><span class="pin-row-actions">` +
        `<button type="button" class="btn-text pin-copy"></button><button type="button" class="btn-text danger-text pin-forget"></button></span></div>`;
      row.querySelector('.t-body').textContent = displayName;
      // A Tailcat address is a long key-derived IPv6 that tells a person nothing; name the method instead.
      row.querySelector('.t-small').textContent = live.route === 'accountless' ? T.routes.accountless : item.ip;
      row.querySelector('.pin-code-text').textContent = code;
      const copyBtn = row.querySelector('.pin-copy');
      copyBtn.textContent = T.copy;
      copyBtn.addEventListener('click', () => copyText(code, copyBtn));
      const forgetBtn = row.querySelector('.pin-forget');
      forgetBtn.textContent = T.removeTrust;
      forgetBtn.addEventListener('click', async () => {
        if (!confirm(T.removeTrustAsk(displayName))) return;
        try {
          await api('/api/pin/reset', { ip: item.ip, forget: true });
          knownPins.delete(item.ip);
          pinsCache = pinsCache.filter(x => x.ip !== item.ip);
          renderPins();
          render();
        } catch (_) {}
      });
      list.appendChild(row);
    }
  }

  async function loadLicenses() {
    const list = $('licenses-list'), empty = $('licenses-empty');
    if (!list) return;
    try {
      const res = await api('/api/licenses');
      const files = Array.isArray(res?.files) ? res.files : [];
      list.hidden = files.length === 0;
      if (empty) empty.hidden = files.length > 0;
      list.innerHTML = '';
      for (const name of files) {
        const b = document.createElement('button');
        b.type = 'button';
        b.className = 'row no-tile';
        b.innerHTML = `<span class="text"><span class="t-body"></span></span>${chevron}`;
        b.querySelector('.t-body').textContent = name.replace(/\.txt$/i, '');
        b.addEventListener('click', async () => {
          try {
            const detail = await api(`/api/licenses?name=${encodeURIComponent(name)}`);
            licenseTitle = name.replace(/\.txt$/i, '');
            const pre = $('license-text');
            if (pre) pre.textContent = detail?.text || '';
            showPrefsPage('license-detail');
          } catch (_) {}
        });
        list.appendChild(b);
      }
    } catch (_) {
      list.hidden = true;
      if (empty) empty.hidden = false;
    }
  }

  const copyFeedbackTimers = new WeakMap();
  async function copyText(text, btn) {
    if (!text) return;
    let copied = false;
    if (inApp) {
      copied = tellHost({ type: 'copy', text });
    } else {
      try {
        await navigator.clipboard.writeText(text);
        copied = true;
      } catch (_) {}
    }
    if (!btn) return;
    clearTimeout(copyFeedbackTimers.get(btn));
    btn.textContent = copied ? T.copied : T.copyFailed;
    copyFeedbackTimers.set(btn, setTimeout(() => {
      copyFeedbackTimers.delete(btn);
      btn.textContent = T[btn.dataset.t || 'copy'];
    }, 1500));
  }

  // ---- first-trust & key mismatch verification sheet ----
  function renderPinAlert() {
    const sheet = $('pin-alert');
    if (!sheet || !pendingMismatch) return;
    const isFirst = pendingMismatch.mode === 'first';
    const name = pretty(pendingMismatch.name) || pendingMismatch.ip;
    const icon = $('pin-alert-icon');
    if (icon) icon.className = isFirst ? 'tile ok lg' : 'tile err lg';
    const title = $('pin-alert-title');
    if (title) title.textContent = isFirst ? T.pinFirstTitle(name) : T.pinAlertTitle(name);
    const desc = $('pin-alert-desc');
    if (desc) desc.textContent = isFirst ? T.pinFirstDesc : T.pinAlertDesc;
    const oldRow = $('pin-old-row');
    if (oldRow) oldRow.hidden = isFirst;
    const oldEl = $('pin-old'), newEl = $('pin-new');
    if (oldEl) oldEl.textContent = formatPin(pendingMismatch.oldPin);
    if (newEl) newEl.textContent = formatPin(pendingMismatch.newPin);
    const hint = $('pin-check-hint');
    if (hint) hint.textContent = isFirst ? T.pinFirstHint : T.pinCheckHint;
    const cancelBtn = $('pin-cancel');
    if (cancelBtn) {
      cancelBtn.textContent = isFirst ? T.pinFirstCancel : T.pinKeepBlocked;
      cancelBtn.className = isFirst ? 'btn secondary' : 'btn primary';
    }
    const trustBtn = $('pin-trust');
    if (trustBtn) {
      trustBtn.hidden = !pendingMismatch.newPin;
      trustBtn.textContent = isFirst ? T.pinFirstTrust : T.pinTrustNew;
      trustBtn.className = isFirst ? 'btn primary' : 'btn danger-soft';
    }
    sheet.hidden = false;
  }

  function closePinAlert() {
    pendingMismatch = null;
    const sheet = $('pin-alert');
    if (sheet) sheet.hidden = true;
  }

  // ---- reaching an Android device: the core opens a tunnel, then its page loads in the frame and says hello.
  const WARN_AFTER = 2, LOAD_MS = 22000, DIAL_HANDOVER_DEBOUNCE_MS = 1500;
  let current = null, currentOrigin = '', routeEndpoint = '', routeRequest = null, routeTimer = 0, dialTry = 1, dialTimer = 0, dialTick = 0, helloed = false;
  let routeNeedsRetry = false;
  let dialGeneration = 0, dialRequest = null, lastDialAt = 0, networkRedialTimer = 0;
  const frame = $('phone-frame');
  let pendingTunnel = null;
  window.ddTunnelReady = port => {
    if (pendingTunnel?.port !== port) return;
    const { url } = pendingTunnel;
    pendingTunnel = null;
    frame.src = url;
  };
  // How far the window reaches past the safe area (the camera, the Home indicator), from a phone or tablet's app.
  let safeArea = null;
  window.ddSafeArea = insets => {
    safeArea = insets;
    if (helloed) postToFrame({ type: 'safe_area', ...insets });
  };
  let keyboardInset = null;

  // The app's own keyboard (iOS): its text and keys go to the Android device's page as they come.
  let nativeKeyboard = false;
  window.ddEnableNativeKeyboard = () => {
    nativeKeyboard = true;
    if (helloed) postToFrame({ type: 'native_keyboard_ready' });
  };
  window.ddNativeInput = input => {
    if (helloed && input && typeof input === 'object') postToFrame({ ...input, type: 'native_input' });
  };

  window.ddKeyboardInset = bottom => {
    keyboardInset = bottom;
    if (helloed) postToFrame({ type: 'keyboard_inset', bottom });
  };
  let multiWindow = false;
  window.ddMultiWindow = active => {
    multiWindow = active === true;
    if (helloed) postToFrame({ type: 'multi_window', active: multiWindow });
  };

  function showRemote(on) {
    if (on) { showAddDevice(false); togglePrefs(false); closePinAlert(); }
    $('remote').hidden = !on;
    document.querySelector('.page').hidden = on;
    if (!on) {
      dialGeneration++;
      dialRequest?.abort();
      dialRequest = null;
      resetQuick();
      frame.src = 'about:blank';
      pendingTunnel = null;
      tellHost({ type: 'tunnel', port: 0 });
      current = null;
      currentOrigin = '';
      routeEndpoint = ''; routeNeedsRetry = false; clearTimeout(routeTimer);
      clearTimeout(dialTimer);
      clearTimeout(networkRedialTimer); networkRedialTimer = 0;
      clearInterval(dialTick);
      tellHost({ type: 'plain' });
      render();
      announceUpdateWhenIdle();
    }
  }

  function dial(kind) {
    $('dial').hidden = kind === null;
    if (kind === null) { clearInterval(dialTick); return; }
    const failed = kind === 'failed';
    const name = current ? phoneLabel(current) : '';
    $('dial-spin').hidden = failed;
    const icon = $('dial-icon');
    if (icon) icon.hidden = !failed;
    $('dial-why').hidden = !failed;
    const local = current?.route === 'lan';
    $('dial-why-remote').hidden = local;
    const accountless = current?.route === 'accountless';
    $('dial-why-tail').hidden = local || accountless;
    $('dial-why-accountless').hidden = !accountless;
    $('dial-why-lan').hidden = !local;
    $('dial-actions').hidden = !failed;
    $('dial-cancel').hidden = failed;
    $('dial-title').textContent = failed ? T.dialFailed(name) : T.dialing(name);
    const paint = () => {
      const attempt = T.attempt(dialTry);
      $('dial-detail').textContent = failed ? [T.autoRetry, attempt].filter(Boolean).join(' · ') : attempt;
    };
    paint();
    clearInterval(dialTick);
    dialTick = setInterval(paint, 1000);
  }

  async function connect(p, attempt = 1) {
    const generation = ++dialGeneration;
    dialRequest?.abort();
    const request = dialRequest = new AbortController();
    lastDialAt = Date.now();
    clearTimeout(networkRedialTimer); networkRedialTimer = 0;
    pendingTunnel = null;
    if (attempt === 1) remember('last-phone', p.ip);
    resetQuick();
    current = p; routeEndpoint = p.ip; dialTry = attempt; helloed = false;
    routeNeedsRetry = false;
    clearTimeout(routeTimer);
    $('phones-error').textContent = '';
    showRemote(true);
    dial(attempt > WARN_AFTER ? 'failed' : 'dialing');
    clearTimeout(dialTimer);
    const again = () => {
      if (generation !== dialGeneration) return;
      if (attempt >= WARN_AFTER) dial('failed');
      dialTimer = setTimeout(() => {
        if (generation === dialGeneration && !helloed) connect(p, attempt + 1);
      }, attempt >= WARN_AFTER ? 5000 : 800);
    };
    let res;
    try { res = await api('/api/connect', { ip: p.ip, name: p.name }, request.signal); }
    catch (_) { again(); return; }
    finally { if (dialRequest === request) dialRequest = null; }
    if (generation !== dialGeneration) return;
    if (res && res.needsTrust && res.pin) {
      showRemote(false);
      pendingMismatch = { mode: 'first', ip: res.ip || p.ip, name: res.name || p.name, oldPin: '', newPin: res.pin };
      renderPinAlert();
      return;
    }
    const url = res?.url;
    const origin = originOf(url);
    const port = Number(/^http:\/\/127\.0\.0\.1:(\d+)$/.exec(origin)?.[1]);
    if (!Number.isInteger(port) || port < 1024 || port > 65535) { again(); return; }
    routeEndpoint = res.endpoint || p.ip;
    currentOrigin = origin;
    if (inApp) {
      pendingTunnel = { url, port };
      if (!tellHost({ type: 'tunnel', port })) { again(); return; }
    } else frame.src = url;
    dialTimer = setTimeout(() => { if (!helloed) again(); }, LOAD_MS);
  }

  function sendDevices() {
    if (!current) return;
    postToFrame({ type: 'devices', phones: phones.map(p => ({ ...p, label: phoneLabel(p), art: phoneArt(p) })), current: routeEndpoint || current.ip,
      currentName: current.name, currentLabel: phoneLabel(current) });
  }

  async function recoverRoute() {
    if (!current || !helloed || routeRequest === dialGeneration) return;
    clearTimeout(routeTimer);
    const generation = dialGeneration;
    routeRequest = generation;
    try {
      const result = await api('/api/route', { ip: current.ip });
      if (generation !== dialGeneration || !result.endpoint) return;
      routeEndpoint = result.endpoint;
      sendDevices();
      if (result.changed) postToFrame({ type: 'route_changed' });
    } catch (_) {
      // The controller can be between networks while this probe runs.
    } finally {
      if (routeRequest === generation) routeRequest = null;
      if (generation === dialGeneration && routeNeedsRetry) {
        clearTimeout(routeTimer);
        routeTimer = setTimeout(recoverRoute, 1500);
      }
    }
  }

  function networkChanged() {
    if (!current) {
      refreshHomeDevices();
      return;
    }
    if (helloed) {
      postToFrame({ type: 'network_changed' });
      recoverRoute();
      return;
    }
    // Avoid cancelling an in-flight /api/connect during rapid Wi-Fi/cellular flapping.
    const elapsed = Date.now() - lastDialAt;
    if (dialRequest && elapsed < DIAL_HANDOVER_DEBOUNCE_MS) {
      if (!networkRedialTimer) {
        const generation = dialGeneration;
        networkRedialTimer = setTimeout(() => {
          networkRedialTimer = 0;
          if (generation === dialGeneration && current && !helloed && !currentOrigin) connect(current, dialTry + 1);
        }, DIAL_HANDOVER_DEBOUNCE_MS - elapsed);
      }
      return;
    }
    connect(current, dialTry + 1);
  }

  function updatePhones(next) {
    const ip = current?.ip;
    const wasOnline = phones.some(p => p.ip === ip && p.online);
    const oldLAN = new Set(phones.filter(p => p.route === 'lan' && p.discoverable).map(p => p.ip));
    phones = next;
    renderPins();
    if (lanCodePane()) renderPairingPhones();
    if (cachedPhones.length && pinsLoaded) {
      const received = new Set(next.map(p => p.ip));
      cachedPhones = cachedPhones.filter(p => !received.has(p.ip));
    }
    sendDevices();
    if (ip && (!phones.some(p => p.ip === routeEndpoint && p.online) ||
        phones.some(p => p.route === 'lan' && p.discoverable && !oldLAN.has(p.ip)))) {
      clearTimeout(routeTimer);
      routeTimer = setTimeout(recoverRoute, 500);
    } else if (!wasOnline && phones.some(p => p.ip === ip && p.online)) networkChanged();
  }

  function sanitizeFrameHostMessage(m) {
    const finite = v => typeof v === 'number' && Number.isFinite(v);
    switch (m.type) {
      case 'screen': {
        const out = { type: 'screen' };
        if (finite(m.width) && m.width > 0 && m.width <= 16384) out.width = m.width;
        if (finite(m.height) && m.height > 0 && m.height <= 16384) out.height = m.height;
        if (finite(m.bar) && m.bar >= 0 && m.bar <= 1024) out.bar = m.bar;
        if (typeof m.edgeToEdge === 'boolean') out.edgeToEdge = m.edgeToEdge;
        return out;
      }
      case 'pair': case 'plain': case 'haptic':
        return { type: m.type };
      case 'remote_keyboard':
        return { type: 'remote_keyboard', active: m.active === true, show: m.show === true, dismiss: m.dismiss === true };
      case 'native_keyboard':
        return { type: 'native_keyboard', show: m.show === true };
      case 'status_bar':
        return { type: 'status_bar', darkIcons: m.darkIcons === true };
      default:
        return null;
    }
  }

  // Never accept a key alias or native request ID from a phone. A new frame or
  // pairing invalidates outstanding callbacks, including late system prompts.
  let pairing = Promise.resolve(null), pendingQuick = null;
  function resetQuick() {
    clearTimeout(pendingQuick?.timer);
    pendingQuick = null;
  }
  window.ddQuickResult = result => {
    const req = pendingQuick;
    if (!req || result?.id !== req.id) return;
    resetQuick();
    if (req.phone !== current || req.origin !== currentOrigin || !helloed) return;
    const { ok, publicKey, algorithm, signature, method } = result;
    postToFrame({ type: 'quick_result', id: req.clientId, ok: ok === true, publicKey, algorithm, signature, method });
  };
  async function quickRequest({ id, op, challenge }) {
    if (!helloed || !Number.isSafeInteger(id) || !['available', 'enable', 'delete', 'sign'].includes(op)) return;
    if (pendingQuick || (op === 'sign' && !/^[A-Za-z0-9+/]{43}=$/.test(challenge))) {
      postToFrame({ type: 'quick_result', id, ok: false });
      return;
    }
    const bytes = window.crypto.getRandomValues(new Uint8Array(16));
    const nativeId = Array.from(bytes, b => b.toString(16).padStart(2, '0')).join('');
    const fail = () => window.ddQuickResult({ id: nativeId, ok: false });
    const req = pendingQuick = { id: nativeId, phone: current, origin: currentOrigin, clientId: id,
      timer: setTimeout(fail, op === 'available' ? 3000 : 90000) };
    try {
      const { quickScope: scope } = await pairing;
      if (pendingQuick !== req || current !== req.phone || currentOrigin !== req.origin) return;
      if (/^[a-f0-9]{64}$/.test(scope) && tellHost({ type: 'quick_unlock', id: nativeId, op, scope,
        ...(op === 'sign' ? { challenge } : {}) })) return;
    } catch (_) {}
    fail();
  }

  // What the Android device's page asks of the window around it. Strict origin match against the active tunnel.
  window.addEventListener('message', e => {
    if (!current || e.source !== frame.contentWindow || !e.data || !e.data.dd || typeof e.data.dd !== 'object') return;
    if (!currentOrigin || e.origin !== currentOrigin) return;
    const m = e.data.dd;
    switch (m.type) {
      case 'quick_unlock':
        if (objectHost || textHost) quickRequest(m);
        break;
      case 'hello':
        resetQuick();
        startLanDiscovery();
        helloed = true; clearTimeout(dialTimer); dial(null);
        if (safeArea) postToFrame({ type: 'safe_area', ...safeArea });
        if (nativeKeyboard) postToFrame({ type: 'native_keyboard_ready' });
        if (keyboardInset !== null) postToFrame({ type: 'keyboard_inset', bottom: keyboardInset });
        if (multiWindow) postToFrame({ type: 'multi_window', active: true });
        {
          const target = e.source;
          const targetOrigin = currentOrigin;
          const ip = current?.ip || '';
          target.postMessage({ type: 'language', lang: langPref }, targetOrigin);
          target.postMessage({ type: 'version', version: appVersion, appUpdates: true, quickBridge: !!(objectHost || textHost) }, targetOrigin);
          if (ip) {
            api(`/api/pin?ip=${encodeURIComponent(ip)}`)
              .then(res => {
                if (res && res.pin) {
                  knownPins.set(ip, res.pin);
                  target.postMessage({ type: 'phone_pin', pin: res.pin }, targetOrigin);
                }
              })
              .catch(() => {});
          }
          const initialPairing = pairing = ip
            ? api(`/api/token?ip=${encodeURIComponent(ip)}`).catch(() => null)
            : Promise.resolve(null);
          Promise.all([
            loadLocalDevice(),
            initialPairing
          ]).then(([device, saved]) => {
            if (initialPairing !== pairing || ip !== current?.ip || targetOrigin !== currentOrigin) return;
            if (device) target.postMessage({ type: 'device', device }, targetOrigin);
            target.postMessage({ type: 'token', token: saved?.token || '' }, targetOrigin);
            if (ip === current?.ip && targetOrigin === currentOrigin) recoverRoute();
          });
        }
        sendDevices();
        break;
      case 'token': {
        if (!current?.ip) break;
        resetQuick();
        const ip = current.ip, token = m.token ? String(m.token) : '';
        pairing = api('/api/token', { ip, token })
          .then(() => token ? api('/api/token?ip=' + encodeURIComponent(ip)) : null)
          .then(saved => saved?.token === token ? saved : null).catch(() => null);
        break;
      }
      case 'open': {
        if (typeof m.url === 'string' && ALLOWED_FRAME_URLS.has(m.url)) openExternal(m.url);
        break;
      }
      case 'open_licenses': togglePrefs(true, 'licenses', true); break;
      case 'open_updates':
        togglePrefs(true, 'about');
        checkUpdates();
        break;
      case 'language': applyLanguage(m.lang || '', false); tellHost({ type: 'language', lang: resolveLang(langPref), pref: langPref }); break;
      case 'screen': case 'pair': case 'plain': case 'remote_keyboard': case 'haptic': case 'native_keyboard': case 'status_bar': {
        const safe = sanitizeFrameHostMessage(m);
        if (safe) tellHost(safe);
        break;
      }
      // The page's lock asks this computer's owner; only the window around the page can do that.
      case 'unlock_request': tellHost({ type: 'unlock_request' }); break;
      case 'link':
        if (m.state === 'lost' || m.state === 'failed' || m.state === 'picture') {
          routeNeedsRetry = true;
          recoverRoute();
        } else if (m.state !== 'opening') {
          routeNeedsRetry = false;
          clearTimeout(routeTimer);
        }
        break;
      case 'devices': sendDevices(); break;
      case 'phone_info': if (current?.ip) savePhoneInfo(current.ip, m); break;
      case 'phones': showRemote(false); break;
      case 'switch': { const p = phones.find(x => x.ip === m.ip); if (p && p.online) connect(p); break; }
    }
  });

  window.ddShowPhones = () => showRemote(false);
  window.ddUnlockResult = ok => { if (current && helloed) postToFrame({ type: 'unlock_result', ok: ok === true }); };
  window.ddOpenSettings = () => {
    if (current && helloed) postToFrame({ type: 'open_settings' });
    else togglePrefs(true, 'root');
  };
  let addingDevice = false;
  let nativeDiscoveryTimer, lanCamera, lanScanTimer, lanGeneration = 0, lanPairing = false;
  let macQRRequest = null;
  let pairPane = 'choice', pairDiscoveryTimer = 0, pendingVerification = null, pairChannel = 'lan', selectedPairPhone = '';
  let tailcatJob = '', tailcatPollTimer = 0, tailcatDeadline = 0, tailcatGeneration = 0, tailcatStartedAt = 0;
  let tailcatReturnPane = 'scan';
  const pairPages = {
    choice: 'pair-choice', scan: 'pair-scan-page', code: 'pair-code-page', account: 'pair-account-page',
    catWait: 'pair-cat-wait-page', verify: 'pair-verify-page',
  };
  const pairTitles = {
    choice: 'addDevice', account: 'pairAccountTitle',
    catWait: 'pairCatConnectingTitle', verify: 'pairVerifyTitle',
  };
  const lanCodePane = () => addingDevice && pairPane === 'code' && pairChannel === 'lan';

  function pairStatus(id, key, error = false) {
    const el = $(id);
    el.textContent = key ? T[key] : '';
    el.classList.toggle('is-error', Boolean(key && error));
  }

  function labelPairingElement(id, key) {
    const el = $(id);
    el.dataset.t = key;
    if (el.textContent !== T[key]) el.textContent = T[key];
  }

  function beginLanDiscovery() {
    clearTimeout(pairDiscoveryTimer);
    pairDiscoveryTimer = setTimeout(() => {
      pairDiscoveryTimer = 0;
      renderPairingPhones();
    }, 5000);
    startLanDiscovery();
    renderPairingPhones();
  }

  function showPairPane(pane, focus = true) {
    stopLanCamera();
    for (const id of ['lan-status', 'pair-code-status', 'pair-cat-code-status', 'pair-verify-status']) pairStatus(id);
    clearTimeout(pairDiscoveryTimer);
    pairDiscoveryTimer = 0;
    if (pairPane === 'catWait' && pane !== 'catWait') cancelTailcatPairing();
    if (pairPane === 'code' && pane !== 'verify') $('pair-cat-invite').value = '';
    if (pane === 'choice') {
      $('pair-code').value = '';
      if ($('pair-ip')) $('pair-ip').value = '';
      selectedPairPhone = '';
    }
    pairPane = pane;
    if (pane !== 'verify') pendingVerification = null;
    for (const [name, id] of Object.entries(pairPages)) $(id).hidden = name !== pane;
    const tailcat = pairChannel === 'tailcat';
    const tabbed = pane === 'scan' || pane === 'code';
    $('pair-method-tabs').hidden = !tabbed;
    $('pair-scan').setAttribute('aria-checked', String(pane === 'scan'));
    $('pair-enter-code').setAttribute('aria-checked', String(pane === 'code'));
    const codeTitle = tailcat ? 'pairCatPaste' : 'pairCodeEntry';
    const title = tabbed ? (tailcat ? 'pairCatTitle' : 'pairNearbyTitle') : pairTitles[pane];
    labelPairingElement('connection-heading', title);
    $('add-device-back').hidden = pane === 'catWait';
    labelPairingElement('pair-back-label', 'back');
    if (tabbed) {
      labelPairingElement('pair-enter-code', codeTitle);
      labelPairingElement('pair-scan-foot', tailcat ? 'pairScanFootCat' : 'pairScanFootLan');
    }
    if (focus) $('connection-heading').focus();
    if (pane === 'account') renderTailStatus();
    if (pane === 'code') {
      $('pair-code-form').hidden = tailcat;
      $('pair-cat-form').hidden = !tailcat;
      if (tailcat) {
        $('pair-device-row').hidden = true;
        $('pair-cat-submit').disabled = !$('pair-cat-invite').value.trim();
      } else beginLanDiscovery();
    }
  }

  function startLanDiscovery() {
    api('/api/lan/discover', {}).catch(() => {});
    tellHost({ type: 'lan_discover' });
    if (!nativeDiscoveryTimer) {
      nativeDiscoveryTimer = setInterval(() => tellHost({ type: 'lan_discover' }), 5000);
    }
  }

  function showAddDevice(open, focus = false) {
    if (addingDevice === open) return;
    addingDevice = open;
    showPairPane('choice', false);
    if (open) renderTailStatus();
    $('device-home').hidden = open;
    $('add-device-page').hidden = !open;
    if (focus) $(open ? 'connection-heading' : 'add-device').focus();
    if (!open) announceUpdateWhenIdle();
  }

  function stopLanCamera() {
    lanGeneration++;
    if (macQRRequest !== null) {
      const request = macQRRequest;
      macQRRequest = null;
      if (request.source === 'camera') tellHost({ type: 'lan_qr_camera_cancel' });
    }
    clearInterval(lanScanTimer);
    lanCamera?.getTracks().forEach(track => track.stop());
    lanCamera = null;
    const preview = $('lan-preview');
    if (preview) { preview.srcObject = null; preview.hidden = true; }
    $('lan-preview-wrap').hidden = true;
    $('lan-placeholder').hidden = false;
  }

  let lanQrCanvas = null;
  function decodeLanQR(image, width, height, attemptBoth = false) {
    if (!width || !height || width * height > 40_000_000 || !window.jsQR) return '';
    const canvas = lanQrCanvas || (lanQrCanvas = document.createElement('canvas'));
    const scale = Math.min(1, 960 / Math.max(width, height));
    const w = Math.max(1, Math.round(width * scale));
    const h = Math.max(1, Math.round(height * scale));
    if (canvas.width !== w) canvas.width = w;
    if (canvas.height !== h) canvas.height = h;
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    ctx.drawImage(image, 0, 0, w, h);
    const data = ctx.getImageData(0, 0, w, h);
    return window.jsQR(data.data, data.width, data.height, { inversionAttempts: attemptBoth ? 'attemptBoth' : 'dontInvert' })?.data || '';
  }

  const pairingButtons = ['lan-camera', 'lan-image', 'pair-code-submit', 'pair-verify-confirm'];
  async function submitLANPairing(payload) {
    if (lanPairing || !addingDevice) return;
    stopLanCamera();
    lanPairing = true;
    for (const id of pairingButtons) $(id).disabled = true;
    const generation = lanGeneration;
    const fromQR = Boolean(payload.invitation);
    const status = fromQR ? 'lan-status' : 'pair-verify-status';
    pairStatus(status, 'lanPairing');
    try {
      const phone = await api('/api/lan/pair', { ...payload, channel: 'lan' });
      if (phone.displayName) savePhoneInfo(phone.ip, { name: phone.displayName, model: phone.model });
      if (generation === lanGeneration) showAddDevice(false, true);
    } catch (err) {
      if (generation === lanGeneration) {
        if (err.status === 412 && !fromQR) pendingVerification = null;
        pairStatus(status, fromQR ? 'lanPairFailed'
          : err.status === 412 ? 'pairKeyMismatch' : err.status === 404 ? 'pairPhoneMissing' : 'pairCodeFailed', true);
      }
    } finally {
      lanPairing = false;
      for (const id of pairingButtons) $(id).disabled = false;
      if (lanCodePane()) renderPairingPhones();
      if (pairPane === 'verify') $('pair-verify-confirm').disabled = !pendingVerification;
    }
  }

  function pairLanQR(invitation) {
    if (pairChannel === 'tailcat') {
      if (invitation.startsWith('ddremote://tailcat?') && invitation.length <= 2400) void startTailcatPairing(invitation, 'qr');
      else { stopLanCamera(); pairStatus('lan-status', 'lanQrInvalid', true); }
      return;
    }
    if (pairChannel !== 'lan' || !invitation.startsWith('ddremote://lan?') || invitation.length > 256) {
      stopLanCamera();
      pairStatus('lan-status', 'lanQrInvalid', true);
      return;
    }
    return submitLANPairing({ invitation });
  }

  function cancelTailcatPairing() {
    tailcatGeneration++;
    clearTimeout(tailcatPollTimer);
    const id = tailcatJob;
    tailcatJob = '';
    if (id) api('/api/tailcat/invite', { action: 'cancel', id }).catch(() => {});
  }

  const tailcatConnectingStates = ['fetching_relays', 'connecting_relay', 'securing', 'retrying'];
  const tailcatFastPollStates = ['fetching_relays', 'connecting_relay', 'securing'];

  function showTailcatPairing(state) {
    if (state.state === 'paired') {
      if (state.phone?.displayName) savePhoneInfo(state.phone.ip, { name: state.phone.displayName, model: state.phone.model });
      showAddDevice(false, true);
      return;
    }
    const waiting = state.state === 'waiting';
    const connecting = tailcatConnectingStates.includes(state.state);
    const failed = !waiting && !connecting;
    const verification = $('pair-cat-verification');
    const code = waiting ? state.verification || '' : '';
    if (verification.textContent !== code) verification.textContent = code;
    $('pair-cat-code-panel').hidden = !waiting;
    $('pair-cat-wait-pill').hidden = !waiting;
    $('pair-cat-spinner-tile').hidden = !connecting;
    $('pair-cat-shield-tile').hidden = !waiting;
    $('pair-cat-error-tile').hidden = !failed;
    $('add-device-back').hidden = !failed;
    $('pair-cat-cancel').hidden = failed;
    $('pair-cat-retry').hidden = !failed;
    const titleKey = waiting ? 'pairCatWaitingTitle' : connecting ? 'pairCatConnectingTitle' : 'pairCatFailedTitle';
    labelPairingElement('connection-heading', titleKey);
    labelPairingElement('pair-cat-status', {
      waiting: 'pairCatWaiting',
      fetching_relays: 'pairCatFetching',
      connecting_relay: 'pairCatConnectingRelay',
      securing: 'pairCatSecuring',
      retrying: 'pairCatRetrying',
      expired: 'pairCatInvalid',
      unreachable: 'pairCatUnreachable',
      mismatch: 'pairCatMismatch',
      failed: 'pairCatFailed',
    }[state.state] || 'pairCatFailed');
    const detail = $('pair-cat-detail');
    const parts = [];
    if (state.stats?.regionCode) parts.push(T.pairCatRelayMeta(state.stats.regionCode));
    const elapsedMs = state.stats?.totalMs || (tailcatStartedAt ? Math.round(performance.now() - tailcatStartedAt) : 0);
    if (elapsedMs >= 1000 && !waiting) parts.push(`${(elapsedMs / 1000).toFixed(1)}s`);
    detail.hidden = parts.length === 0;
    detail.textContent = parts.join(' · ');
  }

  async function pollTailcatPairing(id) {
    if (id !== tailcatJob || pairPane !== 'catWait') return;
    if (performance.now() >= tailcatDeadline) {
      cancelTailcatPairing();
      showTailcatPairing({ state: 'expired' });
      return;
    }
    let delay = 1000;
    try {
      const state = await api('/api/tailcat/invite', { action: 'status', id });
      if (id !== tailcatJob) return;
      showTailcatPairing(state);
      if (state.state !== 'waiting' && !tailcatConnectingStates.includes(state.state)) return;
      if (tailcatFastPollStates.includes(state.state)) delay = 400;
    } catch (_) {
      if (id !== tailcatJob) return;
    }
    tailcatPollTimer = setTimeout(() => pollTailcatPairing(id), delay);
  }

  async function startTailcatPairing(invitation, via) {
    if (!addingDevice || pairChannel !== 'tailcat' || pairPane !== (via === 'qr' ? 'scan' : 'code')) return;
    tailcatReturnPane = pairPane;
    showPairPane('catWait');
    const generation = ++tailcatGeneration;
    tailcatStartedAt = performance.now();
    tailcatDeadline = tailcatStartedAt + 185000;
    showTailcatPairing({ state: 'fetching_relays' });
    try {
      const reply = await api('/api/tailcat/invite', { action: 'start', invitation, via });
      if (generation !== tailcatGeneration || pairPane !== 'catWait' || !addingDevice) {
        api('/api/tailcat/invite', { action: 'cancel', id: reply.id }).catch(() => {});
        return;
      }
      tailcatJob = reply.id;
      void pollTailcatPairing(tailcatJob);
    } catch (err) {
      if (generation === tailcatGeneration && pairPane === 'catWait')
        showTailcatPairing({ state: err.status === 400 ? 'expired' : 'failed' });
    }
  }

  const PRIVATE_IPV4 = /^(?:10\.(?:\d{1,3}\.){2}\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3})$/;
  function validManualIp(raw) {
    const ip = String(raw || '').trim();
    const parts = ip.split('.');
    if (parts.length !== 4 || !parts.every(p => /^(0|[1-9]\d{0,2})$/.test(p) && Number(p) <= 255)) return '';
    const [a, b, c] = parts.map(Number);
    const virtual = a === 100 && b >= 64 && b <= 127 && ip !== '100.100.100.100' &&
      !(b === 115 && (c === 92 || c === 93));
    return virtual || PRIVATE_IPV4.test(ip) ? ip : '';
  }

  function renderPairingPhones() {
    const local = phones.filter(p => p.discoverable && p.route === 'lan');
    const typed = $('pair-ip').value.trim();
    const discoveredTarget = typed ? '' : local.length === 1 ? local[0].ip : local.some(p => p.ip === selectedPairPhone) ? selectedPairPhone : '';
    const target = discoveredTarget || validManualIp(typed);
    selectedPairPhone = discoveredTarget;
    const list = $('pair-device-list');
    $('pair-device-row').hidden = local.length <= 1;
    if (local.length > 1) {
      const signature = JSON.stringify([discoveredTarget, local.map(p => [p.ip, p.displayName || p.name])]);
      if (list.dataset.rendered !== signature) {
        list.dataset.rendered = signature;
        setChildren(list, ...local.map(p => {
          const b = document.createElement('button');
          b.type = 'button';
          b.className = 'row no-tile';
          b.dataset.ip = p.ip;
          b.setAttribute('role', 'radio');
          b.setAttribute('aria-checked', String(p.ip === discoveredTarget));
          b.innerHTML = '<span class="text"><span class="t-body"></span><span class="t-small"></span></span><span class="check" aria-hidden="true"></span>';
          b.querySelector('.t-body').textContent = p.displayName || p.name;
          b.querySelector('.t-small').textContent = p.ip;
          b.addEventListener('click', () => { $('pair-ip').value = ''; pairStatus('pair-code-status'); selectedPairPhone = p.ip; renderPairingPhones(); });
          return b;
        }));
      }
    } else if (list.dataset.rendered) {
      list.dataset.rendered = '';
      setChildren(list);
    }
    $('pair-target-bar').hidden = local.length !== 1 || Boolean(typed);
    if (local.length === 1) {
      $('pair-target-name').textContent = `${local[0].displayName || local[0].name} · ${local[0].ip}`;
    }
    if (typed && !target) pairStatus('pair-code-status', 'pairIpInvalid', true);
    const searching = local.length === 0 && Boolean(pairDiscoveryTimer);
    $('pair-discovery-box').hidden = local.length > 0 || Boolean(typed);
    $('pair-discovery-spinner').hidden = !searching;
    $('pair-discovery-status').textContent = local.length ? '' : searching ? T.pairFinding : T.pairNoPhones;
    $('pair-rediscover').hidden = local.length > 0 || searching;
    $('pair-code-submit').disabled = lanPairing || !target || !/^[0-9]{6}$/.test($('pair-code').value);
  }

  $('pair-nearby').addEventListener('click', () => { pairChannel = 'lan'; showPairPane('scan'); });
  $('pair-cat').addEventListener('click', () => {
    pairChannel = 'tailcat';
    showPairPane('scan');
    api('/api/tailcat/invite', { action: 'prepare' }).catch(() => {});
  });
  $('pair-account').addEventListener('click', () => showPairPane('account'));
  $('pair-scan').addEventListener('click', () => { if (pairPane !== 'scan') showPairPane('scan', false); });
  $('pair-enter-code').addEventListener('click', () => { if (pairPane !== 'code') showPairPane('code', false); });
  $('pair-rediscover').addEventListener('click', () => { if (lanCodePane()) beginLanDiscovery(); });
  $('pair-cat-retry').addEventListener('click', () => showPairPane(tailcatReturnPane));
  $('account-done').addEventListener('click', () => showAddDevice(false, true));
  $('pair-cat-form').addEventListener('submit', e => {
    e.preventDefault();
    if (pairPane !== 'code' || pairChannel !== 'tailcat') return;
    const invitation = $('pair-cat-invite').value.trim();
    if (!invitation.startsWith('ddremote://tailcat?') || invitation.length > 2400) {
      pairStatus('pair-cat-code-status', 'pairCatCodeInvalid', true);
      return;
    }
    void startTailcatPairing(invitation, 'code');
  });
  $('pair-ip')?.addEventListener('input', () => {
    pairStatus('pair-code-status');
    renderPairingPhones();
  });
  $('pair-code').addEventListener('input', () => {
    const cleaned = String($('pair-code').value || '').replace(/\D+/g, '').slice(0, 6);
    if ($('pair-code').value !== cleaned) $('pair-code').value = cleaned;
    pairStatus('pair-code-status');
    renderPairingPhones();
  });
  $('pair-cat-invite').addEventListener('input', () => {
    $('pair-cat-submit').disabled = !$('pair-cat-invite').value.trim();
    pairStatus('pair-cat-code-status');
  });
  $('pair-code-form').addEventListener('submit', async e => {
    e.preventDefault();
    const manual = !selectedPairPhone;
    const ip = selectedPairPhone || validManualIp($('pair-ip')?.value);
    const code = $('pair-code').value;
    if (!ip || !/^[0-9]{6}$/.test(code) || !lanCodePane() || lanPairing) return;
    stopLanCamera();
    pairStatus('lan-status');
    lanPairing = true;
    for (const id of pairingButtons) $(id).disabled = true;
    pairStatus('pair-code-status', 'pairChecking');
    const generation = lanGeneration;
    try {
      // The phone only receives a TLS handshake before the user confirms its key.
      const verification = await api('/api/lan/verify', manual ? { ip, channel: 'lan', manual: true } : { ip, channel: 'lan' });
      const activeIp = selectedPairPhone || validManualIp($('pair-ip')?.value);
      if (generation !== lanGeneration || activeIp !== ip || $('pair-code').value !== code) return;
      if (!/^[0-9a-f]{64}$/.test(verification?.pin)) throw new Error('Invalid device fingerprint');
      pendingVerification = manual ? { ip, code, pin: verification.pin, manual: true } : { ip, code, pin: verification.pin };
      showPairPane('verify');
      $('pair-verification-code').textContent = formatPin(verification.pin);
    } catch (_) {
      if (generation === lanGeneration) pairStatus('pair-code-status', 'pairPhoneMissing', true);
    } finally {
      lanPairing = false;
      for (const id of pairingButtons) $(id).disabled = false;
      if (lanCodePane()) {
        renderPairingPhones();
        if ($('pair-code-status').textContent === T.pairChecking) pairStatus('pair-code-status');
      }
    }
  });
  $('pair-verify-confirm').addEventListener('click', () => {
    if (pairPane === 'verify' && pendingVerification) void submitLANPairing(pendingVerification);
  });
  $('pair-verify-back').addEventListener('click', () => showPairPane('code'));

  async function scanLanImage(src) {
    if (!addingDevice || pairPane !== 'scan' || lanPairing) return;
    if (!src) { pairStatus('lan-status', 'lanQrInvalid', true); return; }
    const generation = lanGeneration;
    const image = new Image();
    image.src = src;
    try {
      await image.decode();
      if (generation !== lanGeneration) return;
      const invitation = decodeLanQR(image, image.naturalWidth, image.naturalHeight, true);
      if (invitation) await pairLanQR(invitation);
      else pairStatus('lan-status', 'lanQrInvalid', true);
    } catch (_) { if (generation === lanGeneration) pairStatus('lan-status', 'lanQrInvalid', true); }
  }

  function choosePairingImage() {
    if (lanPairing || !addingDevice || pairPane !== 'scan' || macQRRequest !== null) return;
    stopLanCamera();
    pairStatus('lan-status');
    if (window.ddNativePairingQR) readMacPairingQR('image');
    else if (/Android/i.test(navigator.userAgent || '')) tellHost({ type: 'lan_qr_file' });
    else $('lan-file').click();
  }
  $('lan-image').addEventListener('click', choosePairingImage);
  window.ddLanImage = base64 => {
    if (typeof base64 === 'string' && base64.length <= 2_000_000)
      void scanLanImage(base64 ? 'data:image/jpeg;base64,' + base64 : '');
  };
  $('lan-file')?.addEventListener('change', async e => {
    const file = e.currentTarget.files?.[0];
    e.currentTarget.value = '';
    if (!file || !addingDevice || pairPane !== 'scan') return;
    if (file.size > 12 * 1024 * 1024) { pairStatus('lan-status', 'lanQrInvalid', true); return; }
    const url = URL.createObjectURL(file);
    try { await scanLanImage(url); }
    finally { URL.revokeObjectURL(url); }
  });
  async function scanPairingCamera() {
    if (lanPairing || !addingDevice || pairPane !== 'scan' || macQRRequest !== null) return;
    stopLanCamera();
    pairStatus('lan-status');
    if (window.ddNativePairingQR) { readMacPairingQR('camera'); return; }
    const generation = lanGeneration;
    const preview = $('lan-preview');
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: 'environment' } }, audio: false });
      if (generation !== lanGeneration) { stream.getTracks().forEach(track => track.stop()); return; }
      lanCamera = stream;
      preview.hidden = false;
      $('lan-preview-wrap').hidden = false;
      $('lan-placeholder').hidden = true;
      preview.srcObject = stream;
      preview.play?.().catch(() => {});
      lanScanTimer = setInterval(() => {
        try {
          const invitation = decodeLanQR(preview, preview.videoWidth, preview.videoHeight);
          if (invitation) void pairLanQR(invitation);
        } catch (_) {}
      }, 250);
    } catch (_) {
      if (generation === lanGeneration) pairStatus('lan-status', 'lanCameraOff', true);
    }
  }
  function readMacPairingQR(source) {
    if (tellHost({ type: 'lan_qr_read', source, request: lanGeneration, channel: pairChannel })) {
      macQRRequest = { id: lanGeneration, source };
      pairStatus('lan-status', source === 'camera' ? 'lanCameraOpening' : 'lanImageReading');
    } else {
      pairStatus('lan-status', source === 'camera' ? 'lanCameraOff' : 'lanQrInvalid', true);
    }
  }
  window.ddMacPairingQRResult = (request, status, invitation) => {
    if (request !== macQRRequest?.id || !addingDevice || pairPane !== 'scan') return;
    macQRRequest = null;
    if (status === 'found' && typeof invitation === 'string') void pairLanQR(invitation);
    else if (status === 'denied') pairStatus('lan-status', 'lanCameraDenied', true);
    else if (status === 'invalid') pairStatus('lan-status', 'lanQrInvalid', true);
    else pairStatus('lan-status', status === 'cancelled' ? undefined : 'lanCameraOff', status !== 'cancelled');
  };
  $('lan-camera').addEventListener('click', scanPairingCamera);
  window.ddLanFound = ip => {
    if (typeof ip === 'string') api('/api/lan/discovered', { ip }).catch(() => {});
  };
  document.addEventListener('visibilitychange', () => { if (document.hidden) stopLanCamera(); });
  window.addEventListener('pagehide', () => { stopLanCamera(); clearInterval(nativeDiscoveryTimer); });

  $('open-prefs')?.addEventListener('click', () => togglePrefs(true, 'root'));
  $('add-device').addEventListener('click', () => showAddDevice(true, true));
  function backFromPairing() {
    if (pairPane === 'choice') showAddDevice(false, true);
    else if (pairPane === 'verify') showPairPane('code');
    else if (pairPane === 'catWait') showPairPane(tailcatReturnPane);
    else showPairPane('choice');
  }
  $('add-device-back').addEventListener('click', backFromPairing);
  $('pair-cat-cancel').addEventListener('click', backFromPairing);
  $('hero-go')?.addEventListener('click', () => { if (heroLead && (!heroLead.cached || knownPins.has(heroLead.ip))) connect(heroLead); });
  function closePrefs() {
    togglePrefs(false);
    $(addingDevice ? 'connection-heading' : 'open-prefs').focus();
  }
  $('close-prefs')?.addEventListener('click', closePrefs);
  $('prefs-back')?.addEventListener('click', () => {
    if (prefsDirectLicenses && prefsPage === 'licenses') { togglePrefs(false); return; }
    showPrefsPage(PREFS_PARENTS[prefsPage] || 'root');
  });
  $('open-language')?.addEventListener('click', () => showPrefsPage('language'));
  $('open-security')?.addEventListener('click', () => showPrefsPage('security'));
  $('open-about')?.addEventListener('click', () => showPrefsPage('about'));
  $('open-shortcuts')?.addEventListener('click', () => showPrefsPage('shortcuts'));
  $('open-privacy')?.addEventListener('click', () => showPrefsPage('privacy'));
  $('open-licenses')?.addEventListener('click', () => showPrefsPage('licenses'));

  // Closes the topmost sheet or settings page; false when there is none.
  function closeTop() {
    if (updateDialog.open) { closeUpdate(); return true; }
    if ($('pin-alert') && !$('pin-alert').hidden) { closePinAlert(); return true; }
    if ($('prefs') && !$('prefs').hidden) {
      if (prefsDirectLicenses && prefsPage === 'licenses') { togglePrefs(false); return true; }
      const parent = PREFS_PARENTS[prefsPage];
      if (parent) showPrefsPage(parent);
      else closePrefs();
      return true;
    }
    if (addingDevice) {
      backFromPairing();
      return true;
    }
    return false;
  }
  document.addEventListener('keydown', e => { if (e.key === 'Escape' && closeTop()) e.preventDefault(); });
  // The system's Back (Android): close what is open, then leave the Android device for the list; false at the
  // list itself, so the window can do what Back does there.
  window.ddBack = () => {
    if (closeTop()) return true;
    if (!current) return false;
    showRemote(false);
    return true;
  };

  $('pref-lang')?.addEventListener('click', e => {
    const b = e.target.closest('button[data-v]');
    if (b) applyLanguage(b.dataset.v, true);
  });

  const openExternal = url => {
    if (inApp) tellHost({ type: 'open', url }); else window.open(url, '_blank', 'noopener');
  };
  $('open-website')?.addEventListener('click', () => openExternal('https://dd-remote.ybblab.com'));
  $('open-source')?.addEventListener('click', () => openExternal('https://github.com/ybblab/DD-Remote'));

  $('dial-retry')?.addEventListener('click', () => current && connect(current));
  $('dial-back')?.addEventListener('click', () => showRemote(false));
  $('dial-cancel')?.addEventListener('click', () => showRemote(false));

  $('error-retry')?.addEventListener('click', async () => {
    const previous = state;
    const restarting = { state: 'starting' };
    state = restarting;
    renderTailStatus();
    try { await api('/api/restart', {}); }
    catch (_) {
      if (state === restarting) {
        state = previous;
        renderTailStatus();
      }
    }
  });

  $('pin-close')?.addEventListener('click', closePinAlert);
  $('pin-cancel')?.addEventListener('click', closePinAlert);
  $('pin-trust')?.addEventListener('click', async () => {
    if (!pendingMismatch || !pendingMismatch.newPin) return;
    const { mode, ip, name, newPin } = pendingMismatch;
    if (mode !== 'first' && !confirm(T.pinTrustConfirm(formatPin(newPin)))) return;
    try {
      await api('/api/pin/reset', { ip, newPin });
      knownPins.set(ip, newPin);
      closePinAlert();
      const target = phones.find(p => p.ip === ip) || { ip, name: name || ip, online: true };
      connect(target);
    } catch (_) {
      closePinAlert();
      $('phones-error').textContent = T.pinChanged;
    }
  });

  $('open-login')?.addEventListener('click', () => {
    if (state.state !== 'needs_login' || !state.url) return;
    loginURLInUse = state.url;
    openExternal(state.url);
    renderTailStatus();
  });
  $('sign-out')?.addEventListener('click', async () => {
    if (!confirm(T.signOutAsk)) return;
    refreshRequest?.abort();
    refreshRequest = null;
    setRefreshStatus('');
    togglePrefs(false);
    knownPins.clear();
    pinsCache = [];
    forget('last-phone');
    forget('tokens');
    forget('phone-info');
    phoneInfo = {};
    try { await api('/api/logout', {}); } catch (_) {}
    if (iosHome) {
      forget(homeCacheKey);
      savedHome = {};
      cachedPhones = [];
      phones = phones.filter(p => p.route === 'lan');
      devicesReady = false;
    }
    state = { state: 'starting' }; render();
  });

  function setRefreshStatus(status) {
    refreshStatus = status;
    $('refresh-devices').setAttribute('aria-busy', String(status === 'refreshingDevices'));
    $('devices-refresh-status').textContent = T[status] || '';
  }

  function finishRefresh(status) {
    if (refreshStatus !== 'refreshingDevices') return;
    clearTimeout(refreshTimer);
    setRefreshStatus(status);
    if (status) refreshTimer = setTimeout(() => setRefreshStatus(''), 2200);
  }

  async function refreshDevices(automatic = false) {
    if (refreshStatus === 'refreshingDevices') return;
    clearTimeout(refreshTimer);
    pullStart = null;
    setRefreshStatus('refreshingDevices');
    renderPhones();
    if (nativeDiscoveryTimer) startLanDiscovery();
    const request = refreshRequest = new AbortController();
    const timeout = setTimeout(() => request.abort(), 25000);
    try {
      const snapshot = await api('/api/devices/refresh', {}, request.signal);
      if (request !== refreshRequest) return;
      if (snapshot.state.state !== 'error' && snapshot.state.state !== 'starting') {
        cachedPhones = cachedPhones.filter(p => p.route === 'lan');
      }
      applyDeviceSnapshot(snapshot);
      const status = phones.some(p => p.route === 'accountless') ? 'refreshedDevices' :
        { running: 'refreshedDevices', needs_login: 'signinOpen', needs_approval: 'tailApproval' }[state.state];
      finishRefresh(automatic || phones.some(p => p.checking) ? '' : status || 'refreshDevicesFailed');
      render();
    } catch (err) {
      if (request === refreshRequest) {
        finishRefresh(automatic ? '' : err.status === 504 || request.signal.aborted ? 'refreshSyncTimeout' : 'refreshDevicesFailed');
        renderPhones();
      }
    } finally {
      clearTimeout(timeout);
      if (request === refreshRequest) refreshRequest = null;
    }
  }

  $('refresh-devices').addEventListener('click', () => refreshDevices());
  if (iosHome) {
    const home = document.querySelector('.page');
    home.addEventListener('touchstart', e => {
      pullStart = !addingDevice && window.scrollY === 0 && e.touches.length === 1 &&
        refreshStatus !== 'refreshingDevices' ? e.touches[0].clientY : null;
    }, { passive: true });
    home.addEventListener('touchmove', e => {
      if (pullStart === null || e.touches.length !== 1) return;
      const distance = e.touches[0].clientY - pullStart;
      if (distance > 0 && e.cancelable) e.preventDefault();
      if (distance < 0) pullStart = null;
      if (distance >= 56) {
        clearTimeout(refreshTimer);
        setRefreshStatus('pullToRefresh');
      } else if (refreshStatus === 'pullToRefresh') setRefreshStatus('');
    }, { passive: false });
    home.addEventListener('touchend', () => {
      pullStart = null;
      if (refreshStatus === 'pullToRefresh') refreshDevices();
    });
    home.addEventListener('touchcancel', () => {
      pullStart = null;
      if (refreshStatus === 'pullToRefresh') setRefreshStatus('');
    });
  }

  function applyDeviceSnapshot(m) {
    // A refresh response and the live stream can reach the page in either order.
    if (m.revision < devicesRevision) return;
    devicesRevision = m.revision;
    const completedLogin = addingDevice && pairPane === 'account' && loginURLInUse && m.state.state === 'running';
    devicesReady = true;
    state = m.state;
    if (m.version && m.version !== appVersion) {
      appVersion = m.version;
      postToFrame({ type: 'version', version: appVersion, appUpdates: true, quickBridge: !!(objectHost || textHost) });
    }
    updatePhones(m.phones);
    if (completedLogin) showAddDevice(false, true);
    if (iosHome && !cacheSettled && !settleTimer && state.state !== 'starting' && state.state !== 'error') {
      // Local discovery can finish after the first snapshot on a cold start.
      settleTimer = setTimeout(() => {
        settleTimer = 0;
        if (!devicesReady || state.state === 'starting' || state.state === 'error') return;
        cachedPhones = [];
        cacheSettled = true;
        render();
      }, cachedPhones.length ? 5000 : 0);
    }
  }

  let events, eventRetry;
  function listen() {
    clearTimeout(eventRetry);
    events?.close();
    const stream = events = new EventSource(`/api/events?k=${encodeURIComponent(key)}`);
    stream.onmessage = e => {
      if (stream !== events) return;
      let m; try { m = JSON.parse(e.data); } catch (_) { return; }
      if (m.state) applyDeviceSnapshot(m);
      else if (m.type === 'network_changed') networkChanged();
      else if (m.type === 'phone_pin') {
        // A device just paired: return to the list so the user can choose when to connect.
        if (m.pin && !knownPins.has(m.ip) && addingDevice && !lanPairing && pairPane !== 'catWait') showAddDevice(false);
        if (m.pin) {
          knownPins.set(m.ip, m.pin);
          const idx = pinsCache.findIndex(x => x.ip === m.ip);
          if (idx >= 0) pinsCache[idx] = { ...pinsCache[idx], pin: m.pin };
          else if (pinsCache.length) pinsCache.push({ ip: m.ip, pin: m.pin, name: phones.find(p => p.ip === m.ip)?.name || '' });
        } else {
          knownPins.delete(m.ip);
          pinsCache = pinsCache.filter(x => x.ip !== m.ip);
        }
        renderPins();
        if (current && m.ip === current.ip && m.pin) postToFrame({ type: 'phone_pin', pin: m.pin });
      }
      else if (m.type === 'pin_mismatch') {
        showRemote(false);
        if (m.ip && (m.oldPin || m.newPin)) {
          pendingMismatch = { mode: 'mismatch', ip: m.ip, name: m.name || '', oldPin: m.oldPin || '', newPin: m.newPin || '' };
          renderPinAlert();
        } else {
          $('phones-error').textContent = T.pinChanged;
        }
      }
      render();
    };
    stream.onerror = () => {
      if (stream !== events) return;
      stream.close();
      events = null;
      devicesReady = false;
      sendDevices();
      render();
      eventRetry = setTimeout(listen, 1500);
    };
  }
  function refreshHomeDevices() {
    if (!current && !document.hidden) refreshDevices(true);
  }
  window.ddRefreshState = () => {
    listen();
    if (!current) refreshDevices(true);
    else if (helloed) {
      postToFrame({ type: 'session_resumed' });
      recoverRoute();
    }
  };
  tellHost({ type: 'plain' });
  applyLanguage(langPref, true);
  listen();
  refreshDevices(true);
  if (autoUpdates) checkUpdates(true);
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) return;
    refreshHomeDevices();
    if (autoUpdates) {
      announceUpdateWhenIdle();
      checkUpdates(true);
    }
  });
  if (iosHome && cachedPhones.some(p => p.route === 'lan')) startLanDiscovery();
  window.addEventListener('online', networkChanged);
  window.addEventListener('focus', refreshHomeDevices);
  loadLocalDevice();
  loadPins();
})();
