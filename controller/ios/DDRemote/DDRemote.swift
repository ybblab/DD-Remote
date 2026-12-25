// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

import AVFoundation
import Darwin
import Ddcore
import LocalAuthentication
import Network
import Security
import UIKit
import WebKit

/// The iPhone and iPad window around the shared core and pages, the counterpart of controller/macos: it starts the
/// core (linked in as a library; iOS allows no helper process), shows its pages and the phone's in WKWebView, and
/// does for the pages what only the system can (controller/README.md lists the messages).

/// The design/ui.css canvas. DD-Remote has one light appearance; Info.plist keeps the app in it.
private let canvasColor = UIColor(red: 0xF5 / 255.0, green: 0xF6 / 255.0, blue: 0xF8 / 255.0, alpha: 1)

private func zh() -> Bool {
    let pref = UserDefaults.standard.string(forKey: "ddremote.language") ?? ""
    return (pref.isEmpty ? (Locale.preferredLanguages.first ?? "en") : pref).lowercased().hasPrefix("zh")
}

/// Keeps the core's state key (the 32 bytes that seal its sign-in, pairing tokens and pinned keys) in the Keychain,
/// on this device only and never in backups.
///
/// The core names the key after its state folder's full path, but iOS may move an app's data container when the
/// app is updated, which would orphan the key and with it the sign-in and every pairing. This app has one state
/// folder and its Keychain items are its own, so the key is stored under one fixed account instead.
final class CoreHost: NSObject, DdcoreHostProtocol {
    var onRestart: (() -> Void)?

    private func query(_ account: String?) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "DD-Remote", kSecAttrAccount as String: "state"]
    }

    func loadKey(_ account: String?) throws -> Data {
        var q = query(account)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        let status = SecItemCopyMatching(q as CFDictionary, &out)
        if status == errSecItemNotFound { return Data() } // no key yet: the core makes one
        guard status == errSecSuccess, let data = out as? Data else { throw NSError(domain: NSOSStatusErrorDomain, code: Int(status)) }
        return data
    }

    func saveKey(_ account: String?, key: Data?) throws {
        let data = key ?? Data()
        let attrs: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        var status = SecItemUpdate(query(account) as CFDictionary, attrs as CFDictionary)
        if status == errSecItemNotFound {
            var q = query(account)
            q[kSecValueData as String] = data
            q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            status = SecItemAdd(q as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw NSError(domain: NSOSStatusErrorDomain, code: Int(status)) }
    }

    func deleteKey(_ account: String?) throws {
        let status = SecItemDelete(query(account) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw NSError(domain: NSOSStatusErrorDomain, code: Int(status)) }
    }

    func restart() {
        DispatchQueue.main.async { self.onRestart?() }
    }
}

/// The keyboard's target while an Android device is shown: a hidden native text field, so the system's own
/// keyboard and input methods (Chinese, Japanese, dictation) work as in any app, without a web form's keyboard bar.
private final class KeyProxy: UITextField {
    var onDeleteEmpty: (() -> Void)?
    var onMoveCursor: ((String, Bool) -> Void)?
    private static let cursorKeys = [
        UIKeyCommand.inputLeftArrow: "ArrowLeft", UIKeyCommand.inputRightArrow: "ArrowRight",
        UIKeyCommand.inputUpArrow: "ArrowUp", UIKeyCommand.inputDownArrow: "ArrowDown",
    ]

    override func deleteBackward() {
        if (text ?? "").isEmpty { onDeleteEmpty?() }
        super.deleteBackward()
    }

    override var inputAccessoryView: UIView? {
        get { nil }
        set {}
    }

    override var keyCommands: [UIKeyCommand]? {
        guard markedTextRange == nil else { return super.keyCommands }
        let commands = Self.cursorKeys.keys.flatMap { key in
            [UIKeyModifierFlags(), .shift].map { modifiers in
                let command = UIKeyCommand(input: key, modifierFlags: modifiers, action: #selector(moveRemoteCursor(_:)))
                command.wantsPriorityOverSystemBehavior = true
                return command
            }
        }
        return commands + (super.keyCommands ?? [])
    }

    @objc private func moveRemoteCursor(_ command: UIKeyCommand) {
        guard markedTextRange == nil, let input = command.input, let key = Self.cursorKeys[input] else { return }
        onMoveCursor?(key, command.modifierFlags.contains(.shift))
    }

    override func canPerformAction(_ action: Selector, withSender sender: Any?) -> Bool {
        if action == #selector(moveRemoteCursor(_:)) { return markedTextRange == nil }
        return action == #selector(paste(_:)) && super.canPerformAction(action, withSender: sender)
    }
}

final class ViewController: UIViewController, WKNavigationDelegate, WKScriptMessageHandler, WKUIDelegate, NetServiceBrowserDelegate, NetServiceDelegate, UITextFieldDelegate {
    private var web: WKWebView!
    private let quickUnlock = QuickUnlock()
    private let host = CoreHost()
    private let worker = DispatchQueue(label: "ddremote.core")
    /// iOS tells the core nothing when the phone moves to another network; this watches for it.
    private let pathMonitor = NWPathMonitor()
    private let networkQueue = DispatchQueue(label: "ddremote.network")
    private var networkInterface = ""
    private var shellURL: URL?
    private var tunnelPort: Int?
    private var lanBrowser: NetServiceBrowser?
    private var lanServices = [String: NetService]()
    private var lanAddresses = [String: String]()
    private var showingMessage = false
    private var safeEdges: [NSLayoutConstraint] = []
    private var fullEdges: [NSLayoutConstraint] = []
    private var keyboardBottom: NSLayoutConstraint!
    private var fullBottom: NSLayoutConstraint!
    private var keyboardInset: CGFloat = 0
    private var showingRemote = false
    private var extendingRemote = false
    private var darkStatusIcons = false
    private let cover = UIView()
    private let keyProxy = KeyProxy(frame: CGRect(x: 8, y: 8, width: 1, height: 1))
    private let tap = UIImpactFeedbackGenerator(style: .light)
    private var publishedSafeArea = UIEdgeInsets(top: -1, left: -1, bottom: -1, right: -1)
    private var publishedEdgeToEdge = false

    override func loadView() {
        let configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = .default()
        configuration.allowsInlineMediaPlayback = true
        configuration.mediaTypesRequiringUserActionForPlayback = []
        configuration.userContentController.add(self, name: "ddremote")
        configuration.userContentController.addUserScript(WKUserScript(
            source: "document.documentElement.dataset.ddremoteIos = ''",
            injectionTime: .atDocumentStart, forMainFrameOnly: true))
        configuration.preferences.isElementFullscreenEnabled = true
        web = WKWebView(frame: .zero, configuration: configuration)
        web.navigationDelegate = self
        web.uiDelegate = self
        web.isOpaque = false
        web.backgroundColor = canvasColor
        web.scrollView.backgroundColor = canvasColor
        web.scrollView.contentInsetAdjustmentBehavior = .never
        web.allowsBackForwardNavigationGestures = false
        // The home page handles refresh gestures; keep browser bounce and pinch out of remote sessions.
        web.allowsLinkPreview = false
        web.scrollView.bounces = false
        web.scrollView.alwaysBounceVertical = false
        web.scrollView.pinchGestureRecognizer?.isEnabled = false
        if #available(iOS 16.4, *) { web.isInspectable = false }
        let root = UIView()
        root.backgroundColor = canvasColor
        root.addSubview(web)
        // Keep the keyboard guide in the layout pass even while the web view fills the screen.
        let keyboardMarker = UIView()
        keyboardMarker.isHidden = true
        keyboardMarker.translatesAutoresizingMaskIntoConstraints = false
        root.addSubview(keyboardMarker)
        NSLayoutConstraint.activate([
            keyboardMarker.topAnchor.constraint(equalTo: root.keyboardLayoutGuide.topAnchor),
            keyboardMarker.leadingAnchor.constraint(equalTo: root.leadingAnchor),
            keyboardMarker.widthAnchor.constraint(equalToConstant: 0),
            keyboardMarker.heightAnchor.constraint(equalToConstant: 0),
        ])
        web.translatesAutoresizingMaskIntoConstraints = false
        keyboardBottom = web.bottomAnchor.constraint(equalTo: root.keyboardLayoutGuide.topAnchor)
        fullBottom = web.bottomAnchor.constraint(equalTo: root.bottomAnchor)
        safeEdges = [
            web.leadingAnchor.constraint(equalTo: root.safeAreaLayoutGuide.leadingAnchor),
            web.trailingAnchor.constraint(equalTo: root.safeAreaLayoutGuide.trailingAnchor),
            web.topAnchor.constraint(equalTo: root.safeAreaLayoutGuide.topAnchor),
        ]
        // Keep the remote viewport fixed through keyboard changes. Its background extends behind system chrome.
        fullEdges = [
            web.leadingAnchor.constraint(equalTo: root.leadingAnchor),
            web.trailingAnchor.constraint(equalTo: root.trailingAnchor),
            web.topAnchor.constraint(equalTo: root.topAnchor),
        ]
        NSLayoutConstraint.activate(safeEdges + [keyboardBottom])
        // UIKit requires an interactive field to become first responder. Keep it behind the web view
        // so it never intercepts taps or shows a second caret.
        keyProxy.textColor = .clear
        keyProxy.tintColor = .clear
        keyProxy.accessibilityElementsHidden = true
        keyProxy.autocorrectionType = .no
        keyProxy.autocapitalizationType = .none
        keyProxy.spellCheckingType = .no
        keyProxy.smartQuotesType = .no
        keyProxy.smartDashesType = .no
        keyProxy.smartInsertDeleteType = .no
        keyProxy.textContentType = nil
        keyProxy.returnKeyType = .default
        keyProxy.inputAssistantItem.leadingBarButtonGroups = []
        keyProxy.inputAssistantItem.trailingBarButtonGroups = []
        keyProxy.delegate = self
        keyProxy.addTarget(self, action: #selector(keyProxyChanged), for: .editingChanged)
        keyProxy.onDeleteEmpty = { [weak self] in self?.sendNativeInput(["key": "Backspace"]) }
        keyProxy.onMoveCursor = { [weak self] key, shift in self?.sendNativeInput(["key": key, "shift": shift]) }
        root.insertSubview(keyProxy, belowSubview: web)
        // Until the app's page has drawn, the app's name shows where the page will be, as a native app starts.
        root.addSubview(cover)
        cover.backgroundColor = canvasColor
        cover.translatesAutoresizingMaskIntoConstraints = false
        let name = UILabel()
        name.text = zh() ? "DD远程" : "DD-Remote"
        name.font = .systemFont(ofSize: 22, weight: .semibold)
        name.textColor = .label
        let spinner = UIActivityIndicatorView(style: .medium)
        spinner.startAnimating()
        let stack = UIStackView(arrangedSubviews: [name, spinner])
        stack.axis = .vertical
        stack.spacing = 14
        stack.alignment = .center
        stack.translatesAutoresizingMaskIntoConstraints = false
        cover.addSubview(stack)
        NSLayoutConstraint.activate([
            cover.leadingAnchor.constraint(equalTo: root.leadingAnchor), cover.trailingAnchor.constraint(equalTo: root.trailingAnchor),
            cover.topAnchor.constraint(equalTo: root.topAnchor), cover.bottomAnchor.constraint(equalTo: root.bottomAnchor),
            stack.centerXAnchor.constraint(equalTo: cover.centerXAnchor), stack.centerYAnchor.constraint(equalTo: cover.centerYAnchor),
        ])
        view = root
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        host.onRestart = { [weak self] in self?.startCore() }
        watchNetwork()
        startCore()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        // When the keyboard is closed, its guide rests at the safe area and does not cover the page.
        let safeBottomY = view.safeAreaLayoutGuide.layoutFrame.maxY
        let keyboardTop = view.keyboardLayoutGuide.layoutFrame.minY
        let bottom = showingRemote ? view.bounds.maxY : safeBottomY
        let overlap = keyboardTop < safeBottomY ? bottom - keyboardTop : 0
        if keyboardInset != overlap {
            keyboardInset = overlap
            publishKeyboardInset()
        }
        publishSafeArea()
    }

    /// How far the web view extends outside the safe area.
    private func publishSafeArea(force: Bool = false) {
        let safe = view.safeAreaLayoutGuide.layoutFrame, frame = web.frame
        let insets = UIEdgeInsets(top: max(0, safe.minY - frame.minY), left: max(0, safe.minX - frame.minX),
                                  bottom: max(0, frame.maxY - safe.maxY), right: max(0, frame.maxX - safe.maxX))
        if !force && insets == publishedSafeArea && publishedEdgeToEdge == extendingRemote { return }
        publishedSafeArea = insets
        publishedEdgeToEdge = extendingRemote
        eval("window.ddSafeArea?.({top:\(insets.top),left:\(insets.left),bottom:\(insets.bottom),right:\(insets.right),edgeToEdge:\(extendingRemote)})")
    }

    private func setShowingRemote(_ on: Bool, edgeToEdge: Bool = false) {
        let extend = on && edgeToEdge
        if showingRemote == on && extendingRemote == extend { return }
        showingRemote = on
        extendingRemote = extend
        if !extend { darkStatusIcons = false }
        view.backgroundColor = on ? .black : canvasColor
        // Set the media category natively so audio plays even when the hardware silent switch is on
        // (including iOS 16.0-16.3 where navigator.audioSession does not exist).
        if on {
            try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
            try? AVAudioSession.sharedInstance().setActive(true)
        } else {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
        // Set the media category on the app's page. WebKit blocks this API in the phone frame with no microphone access.
        eval("if (navigator.audioSession) navigator.audioSession.type = '\(on ? "playback" : "auto")'")
        NSLayoutConstraint.deactivate(safeEdges + fullEdges + [keyboardBottom, fullBottom])
        NSLayoutConstraint.activate((extend ? fullEdges : safeEdges) + [on ? fullBottom : keyboardBottom])
        // iOS shades a scroll view's edges under the status bar and Home indicator. The page paints those areas in the
        // app's own colours, so the shade would show as a dark fade over them.
        if #available(iOS 26.0, *) {
            web.scrollView.topEdgeEffect.isHidden = extend
            web.scrollView.bottomEdgeEffect.isHidden = extend
        }
        setNeedsStatusBarAppearanceUpdate()
        setNeedsUpdateOfHomeIndicatorAutoHidden()
        view.setNeedsLayout()
    }

    override var prefersHomeIndicatorAutoHidden: Bool { showingRemote }

    // MARK: core

    private var updatesDirectory: URL {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("updates", isDirectory: true)
    }

    /// Names the interface iOS now sends traffic through, so the core moves its connections to it at once.
    private func watchNetwork() {
        pathMonitor.pathUpdateHandler = { [weak self] path in
            let name: String
            if path.status == .satisfied {
                let preferredTypes: [NWInterface.InterfaceType] = [.wiredEthernet, .wifi, .cellular]
                let active = preferredTypes.first { path.usesInterfaceType($0) }
                    .flatMap { type in path.availableInterfaces.first { $0.type == type } }
                name = active?.name ?? path.availableInterfaces.first?.name ?? ""
            } else {
                name = ""
            }
            self?.networkInterface = name
            DdcoreSetNetwork("", name)
        }
        pathMonitor.start(queue: networkQueue)
    }

    private func startCore() {
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let dir = support.appendingPathComponent("DDRemote/tailnet", isDirectory: true)
        var noBackup = dir
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true // the sign-in and pinned keys stay on this device
        try? noBackup.setResourceValues(values)
        let version = Bundle.main.object(forInfoDictionaryKey: "DDRemoteVersion") as? String ?? ""
        let licenses = Bundle.main.resourceURL?.appendingPathComponent("licenses", isDirectory: true).path ?? ""
        let device = UIDevice.current
        let pad = device.userInterfaceIdiom == .pad
        let platform = pad ? "ipados" : "ios"
        let os = (pad ? "iPadOS " : "iOS ") + device.systemVersion
        let name = device.name
        let model = device.model
        let updates = updatesDirectory.path
        worker.async { [host] in
            var error: NSError?
            let url = DdcoreStart(dir.path, version, licenses, updates, name, platform, model, os, host, &error)
            DispatchQueue.main.async {
                if let error {
                    self.showText((zh() ? "无法启动网络组件：" : "Could not start the network component: ") + error.localizedDescription)
                } else if let u = URL(string: url), u.scheme == "http", u.host == "127.0.0.1", u.port != nil {
                    self.shellURL = u
                    self.showShell()
                } else {
                    self.showText(zh() ? "无法启动网络组件。" : "Could not start the network component.")
                }
            }
        }
    }

    private func showShell() {
        guard let url = shellURL else { return }
        tunnelPort = nil
        UIApplication.shared.isIdleTimerDisabled = false
        setShowingRemote(false)
        keyProxy.resignFirstResponder()
        showingMessage = false
        web.load(URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20))
    }

    private func showText(_ message: String) {
        showingMessage = true
        UIApplication.shared.isIdleTimerDisabled = false
        if cover.superview != nil { cover.removeFromSuperview() }
        let escaped = message
            .replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;")
        web.loadHTMLString(
            "<meta name='color-scheme' content='light'><meta name='viewport' content='width=device-width'>" +
            "<body style='margin:0;padding:24px;font:15px/1.5 -apple-system,system-ui;color:#7C8492;background:transparent;display:grid;place-items:center;text-align:center;height:100vh;box-sizing:border-box'><div>\(escaped)</div></body>",
            baseURL: nil)
    }

    /// Reopen the event stream after WebKit has been suspended, including while Safari completed sign-in.
    func didBecomeActive() {
        // The network may have changed while iOS kept the app suspended.
        networkQueue.async { [weak self] in
            guard let self else { return }
            DdcoreSetNetwork("", self.networkInterface)
        }
        guard let url = shellURL, let port = url.port else { return }
        var components = URLComponents()
        components.scheme = "http"
        components.host = "127.0.0.1"
        components.port = port
        components.path = "/logo.svg"
        guard let probeURL = components.url else { return }
        let request = URLRequest(url: probeURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 3)
        URLSession.shared.dataTask(with: request) { [weak self] _, response, err in
            DispatchQueue.main.async {
                guard let self, self.shellURL == url else { return }
                if (response as? HTTPURLResponse)?.statusCode == 200 {
                    self.eval("window.ddRefreshState?.()")
                } else if let nsErr = err as NSError?, nsErr.domain == NSURLErrorDomain,
                          nsErr.code == NSURLErrorCannotConnectToHost || nsErr.code == NSURLErrorNetworkConnectionLost {
                    self.startCore()
                }
            }
        }.resume()
    }

    // MARK: what may load

    private func isShell(_ url: URL?) -> Bool {
        guard let url, let port = shellURL?.port else { return false }
        return url.scheme == "http" && url.host == "127.0.0.1" && url.port == port
    }

    private func isAllowedExternal(_ url: URL) -> Bool {
        guard url.scheme?.lowercased() == "https",
              url.user == nil, url.password == nil,
              url.port == nil || url.port == 443,
              let host = url.host?.lowercased() else { return false }
        if host == "dd-remote.ybblab.com" { return true }
        if host == "github.com" {
            let raw = url.absoluteString.lowercased()
            if raw.contains("/..") || raw.contains("%2e") { return false }
            let path = url.standardized.path
            return path == "/ybblab/DD-Remote" || path.hasPrefix("/ybblab/DD-Remote/")
        }
        return host == "login.tailscale.com" || host.hasSuffix(".tailscale.com")
    }

    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let url = navigationAction.request.url else { return decisionHandler(.cancel) }
        if url.absoluteString == "about:blank" { return decisionHandler(.allow) }
        if navigationAction.targetFrame?.isMainFrame ?? true {
            decisionHandler(isShell(url) ? .allow : .cancel)
            return
        }
        // The embedded phone page may only load the loopback tunnels the core opens.
        if url.scheme == "http", url.host == "127.0.0.1", let port = tunnelPort, url.port == port {
            decisionHandler(.allow)
        } else {
            decisionHandler(.cancel)
        }
    }

    func webView(_ webView: WKWebView, decidePolicyFor navigationResponse: WKNavigationResponse,
                 decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
        decisionHandler(navigationResponse.canShowMIMEType ? .allow : .cancel)
    }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        guard frame.isMainFrame, isShell(frame.request.url), presentedViewController == nil else {
            completionHandler(false)
            return
        }
        let alert = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: zh() ? "取消" : "Cancel", style: .cancel) { _ in completionHandler(false) })
        alert.addAction(UIAlertAction(title: zh() ? "确定" : "OK", style: .default) { _ in completionHandler(true) })
        present(alert, animated: true)
    }

    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping () -> Void) {
        guard frame.isMainFrame, isShell(frame.request.url), presentedViewController == nil else {
            completionHandler()
            return
        }
        let alert = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: zh() ? "确定" : "OK", style: .default) { _ in completionHandler() })
        present(alert, animated: true)
    }

    func webView(_ webView: WKWebView, requestMediaCapturePermissionFor origin: WKSecurityOrigin,
                 initiatedByFrame frame: WKFrameInfo, type: WKMediaCaptureType,
                 decisionHandler: @escaping (WKPermissionDecision) -> Void) {
        let allowed = frame.isMainFrame && origin.protocol == "http" && origin.host == "127.0.0.1"
            && origin.port == shellURL?.port && type == .camera
        // Only this app's own page asks, so WebKit's own prompt (which names 127.0.0.1) is skipped; the system's
        // camera permission, which names DD-Remote, still decides.
        decisionHandler(allowed ? .grant : .deny)
    }

    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                 for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? { nil }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        webView.scrollView.pinchGestureRecognizer?.isEnabled = false
        eval("window.ddEnableNativeKeyboard?.()")
        if cover.superview != nil {
            UIView.animate(withDuration: 0.2, animations: { self.cover.alpha = 0 }, completion: { _ in self.cover.removeFromSuperview() })
        }
        publishKeyboardInset()
        publishSafeArea(force: true)
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        if (error as NSError).code == NSURLErrorCancelled { return }
        // A phone that went away: back to the list, which says why.
        if !showingMessage, !isShell(webView.url) { showShell() }
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        UIApplication.shared.isIdleTimerDisabled = false
        showShell()
    }

    // MARK: the pages' messages

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        // Only from the app's own pages, in the top frame, on the core's loopback port.
        let origin = message.frameInfo.securityOrigin
        guard message.frameInfo.isMainFrame, origin.protocol == "http", origin.host == "127.0.0.1",
              let port = shellURL?.port, origin.port == port,
              let body = message.body as? [String: Any] else { return }
        switch body["type"] as? String {
        case "tunnel":
            tunnelPort = nil
            if let requested = body["port"] as? Int, (1024...65535).contains(requested), requested != port {
                tunnelPort = requested
                eval("window.ddTunnelReady?.(\(requested))")
            }
        case "screen":
            UIApplication.shared.isIdleTimerDisabled = true // the screen stays on while a phone is shown
            setShowingRemote(true, edgeToEdge: body["edgeToEdge"] as? Bool == true)
        case "status_bar":
            if extendingRemote, let dark = body["darkIcons"] as? Bool, dark != darkStatusIcons {
                darkStatusIcons = dark
                setNeedsStatusBarAppearanceUpdate()
            }
        case "pair", "plain":
            UIApplication.shared.isIdleTimerDisabled = false
            setShowingRemote(false)
            keyProxy.resignFirstResponder()
        case "native_keyboard":
            if body["show"] as? Bool == true {
                view.layoutIfNeeded()
                keyProxy.becomeFirstResponder()
            } else {
                keyProxy.resignFirstResponder()
            }
        case "haptic":
            tap.impactOccurred()
        case "phones":
            showShell()
        case "lan_discover":
            browseLocalDevices()
        case "quick_unlock":
            quickUnlock.handle(body, web: web, port: port, reason: zh() ? "解锁 DD远程 的远程画面" : "Unlock the DD-Remote screen")
        case "unlock_request":
            unlockWithOwner()
        case "language":
            if let pref = body["pref"] as? String { UserDefaults.standard.set(pref, forKey: "ddremote.language") }
        case "open":
            if let value = body["url"] as? String, let url = URL(string: value), isAllowedExternal(url) {
                UIApplication.shared.open(url)
            }
        case "open_update":
            if let name = body["name"] as? String {
                shareUpdate(name)
            }
        case "copy":
            if let value = body["text"] as? String, value.count <= 8192 { UIPasteboard.general.string = value }
        default:
            break
        }
    }

    private func shareUpdate(_ name: String) {
        guard name.range(of: #"\ADD-Remote-Controller-[0-9]+\.[0-9]+\.[0-9]+-ios\.ipa\z"#, options: .regularExpression) != nil else {
            eval("window.ddUpdateOpened?.('open_failed')")
            return
        }
        let file = updatesDirectory.appendingPathComponent(name)
        guard FileManager.default.fileExists(atPath: file.path), presentedViewController == nil else {
            eval("window.ddUpdateOpened?.('open_failed')")
            return
        }
        let share = UIActivityViewController(activityItems: [file], applicationActivities: nil)
        share.popoverPresentationController?.sourceView = view
        share.popoverPresentationController?.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 1, height: 1)
        present(share, animated: true)
        eval("window.ddUpdateOpened?.('opened')")
    }

    private func browseLocalDevices() {
        if lanBrowser == nil {
            let browser = NetServiceBrowser()
            browser.delegate = self
            lanBrowser = browser
            browser.searchForServices(ofType: "_ddremote._tcp.", inDomain: "local.")
        }
        for ip in Set(lanAddresses.values) { reportLocalDevice(ip) }
    }

    func netServiceBrowser(_ browser: NetServiceBrowser, didFind service: NetService, moreComing: Bool) {
        guard lanServices.count < 48, lanServices[service.name] == nil else { return }
        lanServices[service.name] = service
        service.delegate = self
        service.resolve(withTimeout: 4)
    }

    func netServiceBrowser(_ browser: NetServiceBrowser, didRemove service: NetService, moreComing: Bool) {
        lanServices.removeValue(forKey: service.name)?.stop()
        lanAddresses.removeValue(forKey: service.name)
    }

    func netServiceBrowser(_ browser: NetServiceBrowser, didNotSearch errorDict: [String: NSNumber]) {
        browser.stop()
        lanBrowser = nil
    }

    func netServiceDidResolveAddress(_ service: NetService) {
        guard lanServices[service.name] === service, service.port == 47820 else { return }
        for address in service.addresses ?? [] {
            let ip: String? = address.withUnsafeBytes { data in
                guard data.count >= MemoryLayout<sockaddr_in>.size else { return nil }
                var raw = data.loadUnaligned(as: sockaddr_in.self)
                guard Int32(raw.sin_family) == AF_INET else { return nil }
                let addr = UInt32(bigEndian: raw.sin_addr.s_addr)
                let a = (addr >> 24) & 0xFF, b = (addr >> 16) & 0xFF
                let isPrivateLAN = a == 10 || (a == 172 && (16...31).contains(b)) || (a == 192 && b == 168)
                guard isPrivateLAN else { return nil }
                var buffer = [CChar](repeating: 0, count: Int(INET_ADDRSTRLEN))
                guard inet_ntop(AF_INET, &raw.sin_addr, &buffer, socklen_t(buffer.count)) != nil else { return nil }
                return String(cString: buffer)
            }
            if let ip {
                lanAddresses[service.name] = ip
                reportLocalDevice(ip)
                return
            }
        }
    }

    func netService(_ service: NetService, didNotResolve errorDict: [String: NSNumber]) {
        lanServices.removeValue(forKey: service.name)
    }

    private func reportLocalDevice(_ ip: String) {
        // inet_ntop returns only decimal IPv4 components, with no script metacharacters.
        eval("window.ddLanFound?.('\(ip)')")
    }

    // MARK: the app's own keyboard

    private func sendNativeInput(_ input: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: input),
              let json = String(data: data, encoding: .utf8) else { return }
        eval("window.ddNativeInput?.(\(json))")
    }

    @objc private func keyProxyChanged() {
        if let marked = keyProxy.markedTextRange {
            sendNativeInput(["compose": keyProxy.text(in: marked) ?? ""])
            return
        }
        let text = keyProxy.text ?? ""
        if text.isEmpty {
            sendNativeInput(["compose": ""])
        } else {
            sendNativeInput(["text": text])
            keyProxy.text = ""
        }
    }

    func textFieldShouldReturn(_ textField: UITextField) -> Bool {
        sendNativeInput(["key": "Enter"])
        return false
    }

    func textFieldDidBeginEditing(_ textField: UITextField) { sendNativeInput(["shown": true]) }

    func textFieldDidEndEditing(_ textField: UITextField) {
        textField.text = ""
        sendNativeInput(["shown": false])
    }

    private func eval(_ script: String) { web.evaluateJavaScript(script, completionHandler: nil) }

    private func publishKeyboardInset() {
        eval("window.ddKeyboardInset?.(\(keyboardInset))")
    }

    /// The page's lock asks for this device's owner: Face ID, Touch ID or the passcode.
    private func unlockWithOwner() {
        let context = LAContext()
        var error: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &error) else {
            eval("window.ddUnlockResult && window.ddUnlockResult(false)")
            return
        }
        context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: zh() ? "解锁 DD远程 的远程画面" : "Unlock DD-Remote's remote screen") { [weak self] ok, _ in
            DispatchQueue.main.async { self?.eval("window.ddUnlockResult && window.ddUnlockResult(\(ok ? "true" : "false"))") }
        }
    }

    override var preferredStatusBarStyle: UIStatusBarStyle {
        guard showingRemote else { return .darkContent }
        return darkStatusIcons ? .darkContent : .lightContent
    }
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    private let controller = ViewController()

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.rootViewController = controller
        window.backgroundColor = canvasColor
        window.makeKeyAndVisible()
        self.window = window
    }

    func sceneDidBecomeActive(_ scene: UIScene) { controller.didBecomeActive() }
}

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(_ application: UIApplication, configurationForConnecting session: UISceneSession,
                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let config = UISceneConfiguration(name: nil, sessionRole: session.role)
        config.delegateClass = SceneDelegate.self
        return config
    }

    func applicationWillTerminate(_ application: UIApplication) { DdcoreStop() }
}
