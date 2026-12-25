// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.IpPrefix
import android.os.SystemClock
import android.util.Log
import android.view.Display
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.Semaphore
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import com.ybblab.ddremote.tailnet.TailcatInvitations
import javax.net.ssl.SSLSocket
import com.ybblab.ddremote.rtc.RtcLink
import com.ybblab.ddremote.rtc.RtcTransport

/**
 * TLS-only HTTP/1.1 Keep-Alive + WebSocket server.
 * Supports low-latency scrcpy-style H.264 streaming (0x02) with automatic JPEG fallback (0x01).
 */
class RemoteHttpServer(
    private val context: Context,
    private val bridge: EngineBridge,
    private val trust: TrustStore,
    private val lock: AccessLock,
    private val log: ConnectionLog,
    private val appPolicy: AppPolicyStore,
    private val rtcTransport: RtcTransport,
    private val port: Int = PORT,
    private val bridgeSecret: ByteArray? = null,
    private val accountless: com.ybblab.ddremote.tailnet.TailnetManager? = null,
    /** True while the phone has no way to start its engine (wireless debugging off, Shizuku stopped...). */
    private val engineNeedsAccess: () -> Boolean = { false },
    private val engineFailure: () -> String? = { null },
    private val onActiveControllersChanged: (List<String>) -> Unit = {},
    private val onInputDenied: (operation: String, screenInteractive: Boolean) -> Unit = { _, _ -> },
    private val onInputAccepted: () -> Unit = {},
    idleDisplayReleaseMs: Long = DEFAULT_IDLE_DISPLAY_RELEASE_MS,
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
) : AutoCloseable {
    private val displaySettings = DisplaySettings(context)
    private val displayLock = Any()
    private val unlockAttemptLock = Any()
    private val assetCache = ConcurrentHashMap<String, CachedAsset>()
    @Volatile private var appliedPackages: Set<String>? = null

    private class CachedAsset(val raw: ByteArray, val gzip: ByteArray, val etag: String)

    private fun policyIsCurrent() = appliedPackages == appPolicy.allowedPackages()

    /** Called under displayLock so concurrent requests cannot install an older allowlist afterward. */
    private fun syncAppPolicy(): Boolean {
        val packages = appPolicy.allowedPackages()
        if (packages == appliedPackages) return true
        val response = runCatching {
            bridge.call(JSONObject().put("op", "app_policy").put("packages", JSONArray(packages))).json
        }.getOrNull()
        if (response?.optBoolean("ok") != true) return false
        if (response.optBoolean("released")) displayActive = false
        appliedPackages = packages
        return policyIsCurrent()
    }
    private val idleTracker = DisplayIdleTracker(idleDisplayReleaseMs)
    @Volatile private var displayActive = false
    @Volatile private var activeDisplayId = android.view.Display.INVALID_DISPLAY
    @Volatile private var displayDensity = 320
    private val uiPrefs by lazy { context.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    private val customWallpapers: CustomWallpapers by lazy {
        (context.applicationContext as? RemoteApp)?.customWallpapers ?: CustomWallpapers(context)
    }
    private val appIconCache = ConcurrentHashMap<String, ByteArray>()
    private val workers = ThreadPoolExecutor(4, 24, 60, TimeUnit.SECONDS, SynchronousQueue())
    private val socketWorkers = ThreadPoolExecutor(0, 64, 60, TimeUnit.SECONDS, SynchronousQueue())
    private val handshakeSlots = Semaphore(MAX_PENDING_HANDSHAKES)
    private val handshakeDeadlines = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
    private val qualityUpdates = Executors.newSingleThreadExecutor { task ->
        Thread(task, "remote-quality-settings").apply { isDaemon = true }
    }
    private val qualityQueued = AtomicBoolean(false)
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private val connectionsByIp = ConcurrentHashMap<String, Int>()
    private val pairAttemptsByIp = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val wsSessions = ConcurrentHashMap.newKeySet<WsSession>()
    @Volatile private var lastAuthFailLogAt = 0L
    @Volatile private var lastLeakLogAt = 0L
    private var listener: ServerSocket? = null
    @Volatile private var sslContext: SSLContext? = null
    private val lan = AtomicReference<LanListener?>()
    private val lanHandshakeSlots = Semaphore(8)
    private class LanListener(val socket: SSLServerSocket, val subnet: IpPrefix) {
        val clients = ConcurrentHashMap.newKeySet<Socket>()
    }
    @Volatile private var running = false
    private val engineRecovering = AtomicBoolean(false)
    // Owns admission and detachment. Never perform socket, Binder or WebRTC calls under this lock.
    private val sessionLock = Any()
    private val sessionEvents = Executors.newSingleThreadExecutor { task ->
        Thread(task, "remote-session-events").apply { isDaemon = true }
    }

    private val lastPolicySyncAttempt = AtomicLong(0L)

    /** Retries app_policy sync if a background package change invalidated the cached set. */
    private fun ensurePolicyCurrentAsync() {
        if (!running || engineRecovering.get()) return
        val now = SystemClock.elapsedRealtime()
        val last = lastPolicySyncAttempt.get()
        if (now - last < 1_500L || !lastPolicySyncAttempt.compareAndSet(last, now)) return
        runCatching { workers.execute { synchronized(displayLock) { if (running) syncAppPolicy() } } }
    }

    private val frameListener = EngineBridge.FrameListener { frameAtMs, jpeg ->
        if (!running || wsSessions.none { !it.wantsH264 }) return@FrameListener
        if (!policyIsCurrent()) {
            ensurePolicyCurrentAsync()
            return@FrameListener
        }
        val packet = ByteArray(9 + jpeg.size)
        packet[0] = 0x01
        ByteBuffer.wrap(packet, 1, 8).putLong(frameAtMs)
        System.arraycopy(jpeg, 0, packet, 9, jpeg.size)
        wsSessions.forEach { session ->
            if (!session.wantsH264) session.offerJpeg(packet)
        }
    }

    private val h264Listener = EngineBridge.H264Listener { streamId, ptsUs, flags, data ->
        if (!running || wsSessions.none { it.wantsH264 }) return@H264Listener
        if (!policyIsCurrent()) {
            ensurePolicyCurrentAsync()
            return@H264Listener
        }
        val isKey = (flags and 1) != 0
        var wsPacket: ByteArray? = null
        val homeShown = VirtualHomeState.visible
        wsSessions.forEach { session ->
            if (!session.canUseSession() || !session.wantsH264 || (homeShown && session.localHome)) return@forEach
            val link = session.rtc
            val direct = link?.ready == true && session.directVideo
            // During a probe the fallback is still sending every frame. A key frame is enough to try the direct path.
            val trial = isKey && SystemClock.elapsedRealtime() < session.probeVideoUntil
            val rtcResult = if (link?.ready == true && (direct || trial)) link.sendVideo(streamId, ptsUs, isKey, data, videoBitrate)
                else OutboundQueue.Offer.DROPPED
            val result = if (direct) rtcResult else {
                val packet = wsPacket ?: ByteArray(14 + data.size).also {
                    it[0] = 0x02
                    it[1] = (flags and 0xFF).toByte()
                    ByteBuffer.wrap(it, 2, 12).putInt(streamId).putLong(ptsUs)
                    System.arraycopy(data, 0, it, 14, data.size)
                    wsPacket = it
                }
                session.offerH264(packet, isKey).also {
                    if (isKey && it != OutboundQueue.Offer.DROPPED) session.pictureShown = true
                }
            }
            if (rtcResult == OutboundQueue.Offer.RESYNC) scheduleRtcResync()
            else if (result == OutboundQueue.Offer.RESYNC) requestResyncKeyFrame()
            if (result == OutboundQueue.Offer.RESYNC && quality.onCongestion()) applyQuality()
        }
    }

    private val quality = QualityController { System.nanoTime() / 1_000_000L }
    private data class Preset(val scalePermille: Int, val bitrate: Int)
    private val presets = mapOf(
        "original" to Preset(1000, 10_000_000),
        "ultra" to Preset(800, 6_000_000),
        "high" to Preset(667, 3_500_000),
        "smooth" to Preset(500, 1_800_000),
    )
    @Volatile private var presetName = "ultra"
    @Volatile private var bitrateCap = Int.MAX_VALUE
    @Volatile private var videoBitrate = presets.getValue(presetName).bitrate
    private var qualityThread: Thread? = null

    /** Apply the latest requested limits in order so an old resize cannot overwrite the new preset. */
    private fun applyQuality() {
        if (!qualityQueued.compareAndSet(false, true)) return
        runCatching {
            qualityUpdates.execute {
                qualityQueued.set(false)
                if (!running) return@execute
                val level = quality.current()
                val name = presetName
                val preset = presets.getValue(name)
                val bitrate = minOf(bitrateCap, (preset.bitrate * level.bitrateScale).toInt())
                runCatching {
                    bridge.call(JSONObject().put("op", "quality").put("fps", level.fps)
                        .put("bitrate", bitrate).put("scale", preset.scalePermille))
                }
                videoBitrate = bitrate
                val msg = JSONObject().put("type", "quality").put("fps", level.fps).put("kbps", bitrate / 1000)
                    .put("preset", name).toString()
                wsSessions.forEach { it.enqueueText(msg) }
            }
        }.onFailure { qualityQueued.set(false) }
    }

    @Volatile private var displayWidth = 720
    @Volatile private var displayHeight = 1280

    /** A preset id, or a saved picture's id while that picture exists. */
    private fun currentWallpaper(): String {
        val id = uiPrefs.getString("virtual_wallpaper", null)
        return if (CustomWallpapers.isId(id) && customWallpapers.exists(id!!)) id else VirtualWallpaper.fromId(id).id
    }

    private fun isWallpaper(id: String): Boolean =
        VirtualWallpaper.entries.any { it.id == id } || customWallpapers.exists(id)

    private fun setWallpaper(id: String) {
        uiPrefs.edit().putString("virtual_wallpaper", id).apply()
    }

    private fun putWallpaperInfo(target: JSONObject): JSONObject =
        target.put("wallpaper", currentWallpaper()).put("customWallpapers", JSONArray(customWallpapers.list()))

    private fun broadcastWallpaper() {
        val reply = putWallpaperInfo(JSONObject().put("type", "wallpaper_result").put("ok", true)).toString()
        wsSessions.forEach { it.enqueueText(reply) }
    }

    private fun filterEngineStatus(status: JSONObject) {
        val component = ComponentName.unflattenFromString(status.optString("topComponent")) ?: return
        if (component.className != VirtualHomeActivity::class.java.name && !appPolicy.isPackageAllowed(component.packageName)) {
            status.remove("topComponent")
        }
    }

    private fun isVirtualHomeActive(status: JSONObject): Boolean {
        val raw = status.optString("topComponent")
        if (raw.isNotEmpty()) {
            val component = ComponentName.unflattenFromString(raw)
            if (component != null) {
                val isHome = component.packageName == context.packageName &&
                    component.className == VirtualHomeActivity::class.java.name
                if (!isHome && VirtualHomeState.visible) VirtualHomeState.set(false)
                return isHome
            }
        }
        return VirtualHomeState.visible
    }

    private fun putDisplayInfo(status: JSONObject) {
        val homeVisible = isVirtualHomeActive(status)
        filterEngineStatus(status)
        status.put("custom", displaySettings.saved() != null)
            .put("home", homeVisible)
        putPhoneIdentity(status)
        putWallpaperInfo(status)
    }

    /** The name the owner gave the phone in its settings, or its model. */
    private fun putPhoneIdentity(json: JSONObject): JSONObject {
        val buildModel = android.os.Build.MODEL
        val name = runCatching {
            android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: buildModel
        val model = DeviceNames.phoneMarketName.ifBlank {
            val manufacturer = DeviceNames.manufacturer
            if (name.contains(buildModel, ignoreCase = true)) manufacturer else "$manufacturer $buildModel".trim()
        }
        return json.put("phoneName", name.take(80))
            .put("phoneModel", DeviceNames.modelSuffix(name, model).take(80))
    }

    /** The saved virtual screen size, or the phone's own screen when none was chosen. */
    private fun startDisplayCommand(): JSONObject {
        val command = JSONObject().put("op", "start")
        displaySettings.saved()?.let {
            command.put("width", it.width).put("height", it.height).put("density", it.density)
        }
        return command
    }

    internal fun hasActiveControllers(): Boolean = synchronized(sessionLock) {
        wsSessions.any { it.acceptsTraffic }
    }

    internal fun isDisplayActive(): Boolean = synchronized(displayLock) { displayActive }

    /**
     * Brings up the isolated virtual display lazily when an authorized, unlocked controller connects
     * or runs a display action. Keeps standby free of any active VirtualDisplay while idle.
     */
    internal fun ensureDisplayReady(launchHome: Boolean = true, allowDuringRecovery: Boolean = false): Boolean =
        synchronized(displayLock) {
            if (!running || (!allowDuringRecovery && engineRecovering.get())) return false
            if (!syncAppPolicy()) return false
            val wasActive = displayActive
            idleTracker.markActive()
            val health = runCatching { bridge.call("display_health").json }.getOrNull() ?: return false
            val existingId = health.optInt("display", -1)
            if (existingId > 0 && health.optBoolean("ok")) {
                if (launchHome && !wasActive) {
                    val status = runCatching { bridge.call("status").json }.getOrNull()
                    if (status?.optString("topComponent").isNullOrEmpty() && !launchDisplayHome()) return false
                }
                activeDisplayId = existingId
                displayActive = true
                readDisplaySize()
                return true
            }
            if (existingId > 0) {
                runCatching { bridge.call("release_display") }
            }
            val started = runCatching { bridge.call(startDisplayCommand()).json }.getOrNull()
            if (started?.optBoolean("ok") != true || started.optInt("display", -1) <= 0) {
                displayActive = false
                return false
            }
            if (launchHome && !launchDisplayHome()) return false
            activeDisplayId = started.getInt("display")
            displayActive = true
            readDisplaySize()
            true
        }

    private fun launchDisplayHome(): Boolean {
        if (runCatching { bridge.call("home").json.optBoolean("ok") }.getOrDefault(false)) return true
        Log.w("DDRemote", "Virtual desktop failed to start")
        displayActive = false
        activeDisplayId = android.view.Display.INVALID_DISPLAY
        return false
    }

    /** Releases the virtual display when no controllers remain after the grace period (or immediately if forced). */
    internal fun releaseDisplayIfIdle(force: Boolean = false): Boolean = synchronized(displayLock) {
        if (!idleTracker.shouldRelease(clockMs(), wsSessions.isNotEmpty(), force)) return false
        val hadDisplay = displayActive ||
            runCatching { bridge.call("status").json.optInt("display", -1) > 0 }.getOrDefault(false)
        if (!hadDisplay) {
            displayActive = false
            idleTracker.markReleased()
            return false
        }
        runCatching {
            context.sendBroadcast(Intent(VirtualHomeActivity.ACTION_CLOSE).setPackage(context.packageName))
        }
        val released = runCatching { bridge.call("release_display").json.optBoolean("ok") }.getOrDefault(false)
        if (released) {
            displayActive = false
            foreground = null
            idleTracker.markReleased()
        }
        released
    }

    /** Resizes the running virtual screen at a controller's request and remembers the choice. */
    private fun applyDisplay(session: WsSession, msg: JSONObject) {
        val reset = msg.optBoolean("reset")
        val size = if (reset) null else displaySettings.validate(msg.optInt("width"), msg.optInt("height"), msg.optInt("dpi"))
        if (!reset && size == null) {
            session.enqueueText(JSONObject().put("type", "display_result").put("ok", false).put("error", "unsupported_size").toString())
            return
        }
        val reply: JSONObject?
        val ok: Boolean
        synchronized(displayLock) {
            if (!session.canUseSession()) return
            if (!displayActive) {
                if (size == null) displaySettings.reset() else displaySettings.save(size)
                ok = ensureDisplayReady()
                reply = runCatching { bridge.call("status").json }.getOrNull()
            } else {
                val command = JSONObject().put("op", "resize")
                if (size != null) {
                    command.put("width", size.width).put("height", size.height)
                    if (size.density > 0) command.put("density", size.density)
                }
                reply = runCatching { bridge.call(command).json }.getOrNull()
                ok = reply?.optBoolean("ok") == true
                if (ok) {
                    if (size == null) displaySettings.reset() else displaySettings.save(size)
                    readDisplaySize()
                }
            }
        }
        val result = (reply ?: JSONObject()).put("type", "display_result").put("ok", ok)
        if (!ok && !result.has("error")) result.put("error", "resize_failed")
        putDisplayInfo(result)
        result.put("width", displayWidth).put("height", displayHeight).put("density", displayDensity)
        wsSessions.forEach { it.enqueueText(result.toString()) }
    }

    private fun readDisplaySize() {
        runCatching {
            val status = bridge.call("status").json
            val w = status.optInt("width", 0)
            val h = status.optInt("height", 0)
            val d = status.optInt("density", 0)
            if (w > 0) displayWidth = w
            if (h > 0) displayHeight = h
            if (d > 0) displayDensity = d
        }
    }

    private val keyFrameRequested = java.util.concurrent.atomic.AtomicBoolean(false)
    private val lastResyncKeyFrameMs = java.util.concurrent.atomic.AtomicLong(0L)

    // Let the data channel drain and rate-limit recovery keyframes so large I-frames do not amplify congestion.
    private val rtcResyncPending = AtomicBoolean(false)
    private fun scheduleRtcResync() {
        if (!rtcResyncPending.compareAndSet(false, true)) return
        val remaining = (RESYNC_KEYFRAME_COOLDOWN_MS - (SystemClock.elapsedRealtime() - lastResyncKeyFrameMs.get())).coerceAtLeast(0L)
        val delay = maxOf(RtcLink.VIDEO_QUEUE_MS * 2, remaining)
        networkHandler.postDelayed({
            rtcResyncPending.set(false)
            if (running && wsSessions.any { it.acceptsTraffic && it.wantsH264 && it.rtc?.ready == true }) requestResyncKeyFrame()
        }, delay)
    }

    private fun requestResyncKeyFrame() {
        val now = SystemClock.elapsedRealtime()
        val prev = lastResyncKeyFrameMs.get()
        if (now - prev < RESYNC_KEYFRAME_COOLDOWN_MS) return
        if (!lastResyncKeyFrameMs.compareAndSet(prev, now)) return
        requestKeyFrame()
    }

    /** A slow viewer dropped video; ask the encoder for a fresh key frame, at most one request in flight. */
    private fun requestKeyFrame() {
        if (engineRecovering.get() || !keyFrameRequested.compareAndSet(false, true)) return
        runCatching {
            workers.execute {
                try { bridge.call("keyframe") } catch (_: Exception) {} finally { keyFrameRequested.set(false) }
            }
        }.onFailure { keyFrameRequested.set(false) }
    }

    // ---- sound: playback from allowed apps in the virtual space goes to controllers that asked for it.
    private val audioSeq = java.util.concurrent.atomic.AtomicInteger()
    private val audioConfigLock = Any()
    @Volatile private var lastAudioState: JSONObject? = null

    private val audioListener = EngineBridge.AudioListener { streamId, ptsUs, flags, data ->
        if (!running || !policyIsCurrent() || wsSessions.none { it.wantsAudio && it.canUseSession() }) return@AudioListener
        val seq = audioSeq.incrementAndGet()
        val packet = ByteArray(18 + data.size).also {
            it[0] = 0x03
            it[1] = (flags and 0xFF).toByte()
            java.nio.ByteBuffer.wrap(it, 2, 16).putInt(streamId).putInt(seq).putLong(ptsUs)
            System.arraycopy(data, 0, it, 18, data.size)
        }
        wsSessions.forEach { session ->
            if (!session.wantsAudio || !session.canUseSession()) return@forEach
            val link = session.rtc
            val sentDirect = link?.ready == true && session.directVideo && link.sendAudio(packet)
            if (!sentDirect) session.offerAudio(packet)
        }
    }

    /** Enables virtual-space audio while any unlocked controller wants sound. */
    private fun syncAudioConfig() {
        synchronized(audioConfigLock) {
            if (!running || engineRecovering.get()) return
            val listeners = wsSessions.filter { it.wantsAudio && it.canUseSession() }
            val command = JSONObject().put("op", "audio").put("enabled", listeners.isNotEmpty())
            if (listeners.isNotEmpty()) {
                command.put("codec", if (listeners.any { it.audioCodec == "adpcm" }) "adpcm" else "opus")
            }
            val reply = runCatching { bridge.call(command).json }.getOrNull() ?: return
            val state = reply.put("type", "audio_state")
            lastAudioState = state
            val raw = state.toString()
            wsSessions.forEach { if (it.canUseSession()) it.enqueueText(raw) }
        }
    }

    private fun currentAudioStateJson(): JSONObject = lastAudioState?.let { JSONObject(it.toString()) }
        ?: JSONObject().put("type", "audio_state").put("ok", true).put("running", false).put("codec", "opus")
            .put("sampleRate", 48_000).put("channels", 2).put("backend", "none").put("error", "")

    private val stateListener = EngineBridge.StateListener { json ->
        val state = controllerStreamState(json) ?: return@StateListener
        val videoOnly = state.optString("type") == "video_config"
        if (!videoOnly) lastAudioState = state
        wsSessions.forEach { session ->
            if (session.canUseSession() && (!videoOnly || session.wantsH264)) session.enqueueText(json)
        }
    }

    private val revocationListener = TrustStore.RevocationListener { revokedId ->
        endSessions(wsSessions.filter { revokedId == null || it.deviceId == revokedId }, 4001, "revoked")
    }

    private val lockListener: () -> Unit = {
        endSessions(wsSessions.toList(), CLOSE_LOCKED, "locked")
    }

    private fun endSessions(victims: List<WsSession>, code: Int, reason: String) {
        if (victims.isEmpty()) return
        // Cut off media and queued input immediately. Peer messages and bookkeeping are best effort.
        victims.forEach { it.stopTraffic() }
        runCatching {
            workers.execute {
                victims.forEach { it.closeWithCode(code, reason) }
                syncStreamConfig(null)
                notifyActiveControllers()
                if (wsSessions.isEmpty()) releaseDisplayIfIdle(force = true)
            }
        }.onFailure { victims.forEach { it.close() } }
    }

    /**
     * Ends the sessions a new controller takes over from. Unlike [endSessions] it keeps the virtual display and its
     * apps: the screen passes to the new controller as it is.
     */
    private fun handOver(victims: List<WsSession>, reason: String) {
        runCatching {
            workers.execute {
                victims.forEach { it.closeWithCode(CLOSE_TAKEN_OVER, reason) }
                notifyActiveControllers()
            }
        }.onFailure { victims.forEach { it.close() } }
    }

    private val policyListener = AppPolicyStore.PolicyListener {
        cachedApps = null
        val previous = appliedPackages
        if (previous != null && !appPolicy.allowedPackages().containsAll(previous)) {
            endSessions(wsSessions.toList(), CLOSE_LOCKED, "locked")
        }
        runCatching { workers.execute { synchronized(displayLock) { if (running) syncAppPolicy() }; syncAudioConfig() } }
        announceAppsChanged()
    }

    private fun announceAppsChanged() {
        val msg = JSONObject().put("type", "apps_changed").toString()
        wsSessions.forEach { it.enqueueText(msg) }
    }

    // Installing, removing or updating an app changes what the desktop shows; controllers then fetch the list once.
    private val appsChangedNotice = Runnable {
        cachedApps = null
        appIconCache.clear()
        announceAppsChanged()
    }
    private val packageReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            networkHandler.removeCallbacks(appsChangedNotice)
            networkHandler.postDelayed(appsChangedNotice, 600)
        }
    }
    private var packageReceiverRegistered = false

    /** A controller drawing the desktop itself is told at once when the virtual home comes and goes. */
    private val homeListener = VirtualHomeState.Listener { visible ->
        val msg = JSONObject().put("type", "home").put("visible", visible).toString()
        wsSessions.forEach { it.enqueueText(msg) }
        // An app is coming to the front: its first picture must not wait for the next key frame.
        if (!visible && wsSessions.any { it.localHome }) requestKeyFrame()
    }

    private val keyboardListener = RemoteInputMethod.ShowListener { displayId, packageName ->
        if (!running || engineRecovering.get() || !displayActive || activeDisplayId != displayId ||
            !policyIsCurrent() || packageName !in appPolicy.allowedPackages()
        ) return@ShowListener
        wsSessions.forEach { session ->
            if (session.canUseSession()) session.sendReliable("""{"type":"keyboard_requested"}""")
        }
    }

    /** Notify viewers after a network switch or an address change, including IPv6 arriving after link-up. */
    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null
    private val networkNotice = Runnable {
        val msg = JSONObject().put("type", "network_changed").toString()
        wsSessions.forEach { it.enqueueText(msg) }
    }
    private val networkHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun watchNetwork() {
        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            private var lastLink: Pair<android.net.Network, Set<String>>? = null

            override fun onLinkPropertiesChanged(network: android.net.Network, properties: android.net.LinkProperties) {
                val link = network to properties.linkAddresses.map { "${it.address.hostAddress}/${it.prefixLength}" }.toSet()
                val previous = lastLink
                lastLink = link
                if (previous == null || previous == link) return
                networkHandler.removeCallbacks(networkNotice)
                networkHandler.postDelayed(networkNotice, NETWORK_SETTLE_MS)
            }
        }
        if (runCatching { connectivity.registerDefaultNetworkCallback(callback) }.isSuccess) networkCallback = callback
    }

    private fun unwatchNetwork() {
        networkHandler.removeCallbacks(networkNotice)
        val callback = networkCallback ?: return
        networkCallback = null
        runCatching { context.getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(callback) }
    }

    fun start() {
        check(!running)
        // Bind strictly to loopback so neither LAN peers nor internet scanners can reach this port;
        // when bridgeSecret is set (production), only tsnet-helper can pass the 48-byte bridge preamble,
        // blocking all other apps on the phone before TLS handshake and reporting the real tailnet peer IP.
        val address = InetAddress.getByName("127.0.0.1")
        val tls = TlsIdentity.context(context)
        sslContext = tls
        val socket: ServerSocket = if (bridgeSecret != null) {
            ServerSocket(port, 16, address)
        } else {
            (tls.serverSocketFactory.createServerSocket(port, 16, address) as SSLServerSocket).apply {
                enabledProtocols = supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
            }
        }
        listener = socket
        running = true
        bridge.addFrameListener(frameListener)
        bridge.addH264Listener(h264Listener)
        bridge.addAudioListener(audioListener)
        bridge.addStateListener(stateListener)
        trust.addRevocationListener(revocationListener)
        lock.addChangeListener(lockListener)
        appPolicy.addListener(policyListener)
        VirtualHomeState.addListener(homeListener)
        RemoteInputMethod.addShowListener(keyboardListener)
        packageReceiverRegistered = runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                context, packageReceiver,
                android.content.IntentFilter().apply {
                    addAction(Intent.ACTION_PACKAGE_ADDED)
                    addAction(Intent.ACTION_PACKAGE_REMOVED)
                    addAction(Intent.ACTION_PACKAGE_CHANGED)
                    addAction(Intent.ACTION_PACKAGE_REPLACED)
                    addDataScheme("package")
                },
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.isSuccess
        watchNetwork()
        qualityThread = Thread({
            while (running) {
                try { Thread.sleep(2_000L) } catch (_: InterruptedException) { break }
                val expiredLock = wsSessions.filter { !it.closed && !lock.isActive(it.deviceId, it.unlockGrant) }
                if (expiredLock.isNotEmpty()) {
                    expiredLock.forEach { it.closeWithCode(CLOSE_LOCKED, "locked") }
                    syncStreamConfig(null)
                    notifyActiveControllers()
                    if (wsSessions.isEmpty()) releaseDisplayIfIdle(force = true)
                }
                if (wsSessions.count { it.expireIfIdle() } > 0) {
                    syncStreamConfig(null)
                    notifyActiveControllers()
                    if (wsSessions.isEmpty()) idleTracker.markIdle(clockMs())
                }
                if (wsSessions.isEmpty()) {
                    releaseDisplayIfIdle(force = false)
                }
                if (wsSessions.isNotEmpty() && quality.tick()) applyQuality()
                logRouteChanges()
                trackForegroundApp()
            }
        }, "remote-quality").apply { isDaemon = true; start() }
        acceptConnections(socket)
    }

    internal fun isRunning() = running

    @Synchronized internal fun openLan(address: Inet4Address, subnet: IpPrefix): Boolean {
        if (!running || !(LanAccess.isPrivateLanAddress(address) || LanAccess.isVirtualAddress(address)) || !subnet.contains(address)) return false
        closeLan()
        val tls = sslContext ?: return false
        val socket = runCatching {
            (tls.serverSocketFactory.createServerSocket(port, 8, address) as SSLServerSocket).apply {
                enabledProtocols = supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
            }
        }.getOrNull() ?: return false
        val entry = LanListener(socket, subnet)
        lan.set(entry)
        acceptConnections(socket, entry)
        return true
    }

    @Synchronized internal fun closeLan() {
        // Serialize disabling the listener with an authenticated control handoff.
        val (entry, victims) = synchronized(sessionLock) {
            val entry = lan.getAndSet(null) ?: return
            val victims = wsSessions.filter { it.lanEntry === entry }
            victims.forEach { it.stopTraffic() }
            entry to victims
        }
        runCatching { entry.socket.close() }
        entry.clients.forEach { runCatching { it.close() } }
        if (victims.isNotEmpty()) {
            val finish = {
                victims.forEach { it.close() }
                notifyActiveControllers()
                if (wsSessions.isEmpty()) idleTracker.markIdle(clockMs())
            }
            runCatching { workers.execute { finish() } }.onFailure { finish() }
        }
    }

    private fun acceptConnections(socket: ServerSocket, lanEntry: LanListener? = null) {
        Thread({
            while (running) {
                val raw = try {
                    socket.accept()
                } catch (_: SocketException) {
                    break
                }
                val peer = raw.inetAddress
                if (lanEntry != null && (lan.get() !== lanEntry || peer !is Inet4Address ||
                        !(LanAccess.isPrivateLanAddress(peer) ||
                            (LanAccess.isVirtualAddress(lanEntry.socket.inetAddress as Inet4Address) && LanAccess.isVirtualAddress(peer))))) {
                    runCatching { raw.close() }
                    continue
                }
                val slots = if (lanEntry == null) handshakeSlots else lanHandshakeSlots
                if (!slots.tryAcquire()) {
                    runCatching { raw.close() }
                    continue
                }
                clients.add(raw)
                lanEntry?.clients?.add(raw)
                var admission: ConnectionAdmission? = null
                try {
                    val pending = ConnectionAdmission(raw, slots)
                    admission = pending
                    socketWorkers.execute { acceptAndHandle(raw, pending, lanEntry) }
                } catch (_: Exception) {
                    if (admission == null) slots.release() else admission.release()
                    clients.remove(raw)
                    lanEntry?.clients?.remove(raw)
                    runCatching { raw.close() }
                }
            }
        }, "remote-https-accept").apply { isDaemon = true; start() }
    }

    private inner class ConnectionAdmission(raw: Socket, private val slots: Semaphore) {
        private val pending = AtomicBoolean(true)
        val accepted: Boolean get() = !pending.get()

        private val deadline = handshakeDeadlines.schedule({
            if (pending.compareAndSet(true, false)) {
                slots.release()
                runCatching { raw.close() }
            }
        }, HANDSHAKE_TIMEOUT_SECONDS, TimeUnit.SECONDS)

        fun release() {
            if (pending.compareAndSet(true, false)) slots.release()
            deadline.cancel(false)
        }
    }

    private fun acceptAndHandle(raw: Socket, admission: ConnectionAdmission, lanEntry: LanListener?) {
        var ssl: SSLSocket? = null
        var peerIp = ""
        var counted = false
        try {
            val peerAddress: InetAddress
            val viaTailnet: Boolean
            val secret = bridgeSecret
            if (lanEntry != null) {
                if (lan.get() !== lanEntry) return
                ssl = raw as SSLSocket
                peerAddress = raw.inetAddress
                viaTailnet = false
            } else if (secret != null) {
                raw.soTimeout = BRIDGE_AUTH_TIMEOUT_MS
                val header = ByteArray(BRIDGE_HEADER_BYTES)
                if (!readFully(raw.inputStream, header)) return
                if (!MessageDigest.isEqual(header.copyOfRange(0, 32), secret)) return
                val peer = header.copyOfRange(32, 48)
                val pairingFields = if (peer.all { it == 0.toByte() }) {
                    if (accountless == null) return
                    val metadata = ByteArray(TailcatInvitations.BRIDGE_ID_BYTES + TailcatInvitations.BRIDGE_KEY_BYTES)
                    if (!readFully(raw.inputStream, metadata)) return
                    metadata.toString(Charsets.US_ASCII)
                } else null
                val tls = sslContext ?: return
                ssl = (tls.socketFactory.createSocket(raw, null, raw.port, true) as SSLSocket).apply {
                    useClientMode = false
                    enabledProtocols = supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
                }
                if (pairingFields != null) {
                    handleTailcatPairing(ssl, pairingFields.take(TailcatInvitations.BRIDGE_ID_BYTES),
                        pairingFields.drop(TailcatInvitations.BRIDGE_ID_BYTES))
                    return
                }
                peerAddress = InetAddress.getByAddress(peer)
                viaTailnet = true
            } else {
                ssl = raw as SSLSocket
                peerAddress = raw.inetAddress
                viaTailnet = peerAddress.isLoopbackAddress
            }
            peerIp = peerAddress.hostAddress.orEmpty()
            val limit = if (peerAddress.isLoopbackAddress) MAX_CONNECTIONS_LOOPBACK else MAX_CONNECTIONS_PER_IP
            connectionsByIp.compute(peerIp) { _, current ->
                val count = current ?: 0
                if (count >= limit) current else (count + 1).also { counted = true }
            }
            if (!counted) return
            handle(ssl, peerAddress, viaTailnet, admission, lanEntry)
        } catch (error: Exception) {
            Log.d("DDRemote", "Bridge/HTTPS connection rejected: ${error.javaClass.simpleName}")
        } finally {
            admission.release()
            clients.remove(raw)
            lanEntry?.clients?.remove(raw)
            if (counted) connectionsByIp.computeIfPresent(peerIp) { _, count -> (count - 1).takeIf { it > 0 } }
            runCatching { ssl?.close() }
            runCatching { raw.close() }
        }
    }

    private data class Request(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray)
    private data class Response(
        val status: Int,
        val mime: String,
        val bytes: ByteArray,
        val headers: Map<String, String> = emptyMap(),
        val preAuthKeepAlive: Boolean = false,
    )

    private fun handleTailcatPairing(socket: SSLSocket, id: String, peer: String) {
        val manager = accountless ?: return
        socket.soTimeout = 12_000
        socket.startHandshake()
        val request = readRequest(BufferedInputStream(socket.inputStream))
        if (request.method != "POST" || request.path != "/api/tailcat/pair") return
        val available = manager.state.value.connection?.takeIf { running && manager.enabled && lock.isSet.value }
        val response = if (available == null) {
            json(403, JSONObject().put("error", "invite_unavailable"))
        } else {
            val payload = bodyJson(request)
            val device = payload.optJSONObject("device") ?: JSONObject()
            val info = PairingRegistry.DeviceInfo(
                name = device.optString("name"), platform = device.optString("platform"),
                model = device.optString("model"), os = device.optString("os"), client = device.optString("client"),
            )
            val result = manager.invitations.submit(id, peer, payload.optString("nonce"), info,
                PairingRegistry.Via.of(payload.optString("via")), trust::pairApprovedController)
            when (result.kind) {
                TailcatInvitations.ResultKind.WAITING -> json(200, JSONObject().put("state", "waiting"))
                TailcatInvitations.ResultKind.PAIRED -> {
                    manager.syncAllowedControllers()
                    json(200, putPhoneIdentity(JSONObject().put("state", "paired")
                        .put("token", result.token).put("connection", available)))
                }
                TailcatInvitations.ResultKind.UNAVAILABLE -> json(403, JSONObject().put("error", "invite_unavailable"))
            }
        }
        writeResponse(BufferedOutputStream(socket.outputStream), response, keepAlive = false)
    }

    private fun handle(socket: SSLSocket, peerAddress: InetAddress, viaTailnet: Boolean, admission: ConnectionAdmission, lanEntry: LanListener?) {
        socket.use { client ->
            // Slow cross-network relays can need longer than the idle keep-alive window just to finish TLS.
            client.soTimeout = TLS_HANDSHAKE_TIMEOUT_MS
            client.tcpNoDelay = true
            try {
                client.startHandshake()
                client.soTimeout = UNAUTH_KEEPALIVE_TIMEOUT_MS
                val input = BufferedInputStream(client.inputStream)
                val output = BufferedOutputStream(client.outputStream)
                var preAuthRequests = 0
                while (running) {
                    val request = try {
                        readRequest(input)
                    } catch (_: EOFException) {
                        break
                    }
                    if (!running) break
                    if (lanEntry != null && (lan.get() !== lanEntry ||
                            request.headers["host"] != "${lanEntry.socket.inetAddress.hostAddress}:$port")) break
                    if (isWebSocketUpgrade(request)) {
                        handleWebSocket(client, input, output, request, viaTailnet, admission, lanEntry)
                        return
                    }
                    val response = try {
                        route(request, peerAddress, admission, viaTailnet, lanEntry)
                    } catch (_: IllegalArgumentException) {
                        json(400, JSONObject().put("error", "invalid_request"))
                    } catch (_: Exception) {
                        json(503, JSONObject().put("error", "engine_unavailable"))
                    }
                    val closeRequested = request.headers["connection"].equals("close", ignoreCase = true)
                    val keepAlive = if (admission.accepted) {
                        client.soTimeout = 30_000
                        !closeRequested
                    } else {
                        preAuthRequests++
                        response.preAuthKeepAlive && preAuthRequests < MAX_PREAUTH_KEEPALIVE_REQUESTS && !closeRequested
                    }
                    writeResponse(output, response, keepAlive)
                    if (!keepAlive) break
                }
            } catch (error: Exception) {
                Log.d("DDRemote", "HTTPS connection closed: ${error.javaClass.simpleName}")
            }
        }
    }

    private fun isWebSocketUpgrade(request: Request): Boolean =
        request.method == "GET" &&
            (request.path == "/ws" || request.path == "/ws/video") &&
            request.headers["upgrade"]?.equals("websocket", ignoreCase = true) == true &&
            request.headers["connection"]?.split(',')?.any { it.trim().equals("upgrade", ignoreCase = true) } == true &&
            request.headers["sec-websocket-version"] == "13" &&
            request.headers["sec-websocket-key"]?.let { key ->
                runCatching { Base64.getDecoder().decode(key).size == 16 }.getOrDefault(false)
            } == true

    private fun handleWebSocket(
        socket: SSLSocket,
        input: BufferedInputStream,
        output: BufferedOutputStream,
        request: Request,
        viaTailnet: Boolean,
        admission: ConnectionAdmission,
        lanEntry: LanListener?,
    ) {
        val key = request.headers["sec-websocket-key"]?.trim() ?: return
        val accept = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-1").digest((key + WS_GUID).toByteArray(StandardCharsets.US_ASCII))
        )
        val upgradeResponse = buildString {
            append("HTTP/1.1 101 Switching Protocols\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Accept: $accept\r\n")
            append("\r\n")
        }
        output.write(upgradeResponse.toByteArray(StandardCharsets.US_ASCII))
        output.flush()

        socket.soTimeout = WS_AUTH_TIMEOUT_MS
        val reader = WebSocketReader(input)
        val firstFrame = reader.read() ?: return
        if (firstFrame.opcode != WS_OP_TEXT) return
        val auth = JSONObject(firstFrame.payload.toString(Charsets.UTF_8))
        if (auth.optString("type") != "auth") return
        val token = auth.optString("token")
        val device = trust.authenticate(token)
        if (device == null) {
            if (!trust.storageAvailable()) {
                WsConnection(socket, output).closeWithCode(1013, "pairing_storage_unavailable")
                return
            }
            recordAuthFailure("ws")
            WsConnection(socket, output).closeWithCode(4001, "not_authorized")
            return
        }
        if (request.path == "/ws/video") {
            handleVideoSocket(socket, reader, output, token, auth.optString("session"), admission, lanEntry)
            return
        }
        val grant = auth.optString("unlock")
        if (!lock.isActive(device.id, grant)) {
            WsConnection(socket, output).closeWithCode(CLOSE_LOCKED, "locked")
            return
        }

        admission.release()
        socket.soTimeout = 60_000
        val control = WsConnection(socket, output)
        val resume = auth.optString("resumeSession")
        var replaced = emptyList<WsSession>()
        var replacedControl: WsConnection? = null
        var replacedVideo: WsConnection? = null
        var refusedBy: String? = null
        var reused = false
        val session = synchronized(sessionLock) {
            if (!running || (lanEntry != null && lan.get() !== lanEntry)) return
            val live = wsSessions.filter { it.acceptsTraffic }
            val now = SystemClock.elapsedRealtime()
            val resuming = live.firstOrNull {
                // Only an explicit resume can carry the authenticated RTC peer to a new listener.
                // HTTP promotion remains scoped to its original route.
                it.deviceId == device.id && it.token == token && it.unlockGrant == grant &&
                    ((it.id == resume && it.canResume(now)) ||
                        (it.isHttpOnly() && it.sameRoute(viaTailnet, lanEntry)))
            }
            if (resuming != null) {
                if (resuming.isHttpOnly()) resuming.wantsH264 = auth.optString("video") == "h264"
                val migrated = !resuming.sameRoute(viaTailnet, lanEntry)
                if (migrated) replacedVideo = resuming.moveRoute(viaTailnet, lanEntry)
                replacedControl = resuming.replaceControl(control, migrated)
                reused = true
                resuming
            } else {
                val other = live.firstOrNull { it.deviceId != device.id && it.hasLiveConnection(now) }
                if (other != null && !auth.optBoolean("takeover")) {
                    refusedBy = other.deviceName
                    null
                } else {
                    // Replacing the owner and disabling the old session are one transition.
                    replaced = live
                    replaced.forEach { it.stopTraffic() }
                    WsSession(token, grant, device.id, device.name, auth.optString("video") == "h264",
                        viaTailnet, control, lanEntry).also {
                        control.enqueueText(it.authReply())
                        registerSession(it, device)
                    }
                }
            }
        }
        if (session == null) {
            control.closeWithCode(CLOSE_IN_USE, closeReason("in_use", requireNotNull(refusedBy)))
            return
        }
        var reconnecting = true
        try {
            replacedVideo?.close()
            replacedControl?.close()
            if (replaced.isNotEmpty()) handOver(replaced, closeReason("taken_over", device.name))
            session.startAudit.get()
            if (!trust.accepts(token) || !session.canUseSession()) {
                session.closeWithCode(4001, "revoked")
                return
            }
            if (!session.ownsControl(control)) return
            control.startWriter("remote-ws-control")
            if (reused && session.wantsH264) requestKeyFrame()
            idleTracker.markActive()
            notifyActiveControllers()
            workers.execute {
                if (session.canUseSession() && ensureDisplayReady()) {
                    runCatching { bridge.call("status").json }.getOrNull()?.let { reply ->
                        session.enqueueText(reply.put("type", "status").also(::putDisplayInfo).toString())
                    }
                    session.enqueueText(currentAudioStateJson().toString())
                    syncStreamConfig(session)
                }
            }

            while (running && session.ownsControl(control) && !control.closed) {
                val frame = reader.read() ?: break
                if (control.closed) break
                if (!session.ownsControl(control) || !session.acceptsTraffic) continue
                when (frame.opcode) {
                    WS_OP_CLOSE -> {
                        reconnecting = frame.payload.size >= 2 &&
                            (ByteBuffer.wrap(frame.payload).short.toInt() and 0xFFFF) == CLOSE_RECONNECTING
                        break
                    }
                    WS_OP_PING -> control.enqueuePong(frame.payload)
                    WS_OP_TEXT -> {
                        if (!trust.accepts(token)) {
                            session.closeWithCode(4001, "revoked")
                            break
                        }
                        if (!lock.isActive(device.id, session.unlockGrant)) {
                            session.closeWithCode(CLOSE_LOCKED, "locked")
                            break
                        }
                        trust.touch(device.id)
                        handleWsCommand(session, frame.payload.toString(Charsets.UTF_8), viaWebSocket = true)
                    }
                }
            }
        } catch (_: Exception) {
            // Disconnected or malformed frame.
        } finally {
            control.close()
            if (session.closed || session.detachControl(control, reconnecting)) {
                syncStreamConfig(null)
                notifyActiveControllers()
                if (wsSessions.isEmpty()) idleTracker.markIdle(clockMs())
            }
        }
    }

    private fun handleVideoSocket(
        socket: SSLSocket,
        reader: WebSocketReader,
        output: BufferedOutputStream,
        token: String,
        id: String,
        admission: ConnectionAdmission,
        lanEntry: LanListener?,
    ) {
        val connection = WsConnection(socket, output)
        val session = wsSessions.firstOrNull { it.id == id && it.token == token && it.lanEntry === lanEntry && !it.closed }
        if (session == null || !session.acceptsTraffic) {
            connection.closeWithCode(4002, "session_unavailable")
            return
        }
        if (!lock.isActive(session.deviceId, session.unlockGrant)) {
            connection.closeWithCode(CLOSE_LOCKED, "locked")
            return
        }
        admission.release()
        socket.soTimeout = VIDEO_IDLE_TIMEOUT_MS
        socket.sendBufferSize = 64 * 1024
        if (!session.attachVideo(connection, lanEntry)) return
        try {
            connection.enqueueText("{\"type\":\"media_ok\"}")
            connection.startWriter("remote-ws-video")
            if (!displayActive) ensureDisplayReady()
            if (session.wantsH264) requestKeyFrame() else sendInitialJpeg(session)
            // This socket belongs to the viewer and can survive replacement of the signaling WebSocket.
            while (!connection.closed) {
                val frame = reader.read() ?: break
                when (frame.opcode) {
                    WS_OP_CLOSE -> break
                    WS_OP_PING -> connection.enqueuePong(frame.payload)
                    WS_OP_TEXT -> if (frame.payload.contentEquals(MEDIA_PING)) connection.enqueueText("{\"type\":\"pong\"}")
                }
            }
        } finally {
            session.detachVideo(connection)
            connection.close()
        }
    }

    private fun handleRtcSignal(session: WsSession, type: String, msg: JSONObject) {
        val id = msg.optInt("rtcId")
        if (type == "rtc_offer") {
            val offer = msg.optString("sdp")
            if (offer.isBlank() || offer.length > 100_000) return
            val (attempt, previousLink) = synchronized(sessionLock) {
                if (!running || !session.acceptsTraffic || id <= session.lastRtcId) return
                session.lastRtcId = id
                val previousLink = session.rtc
                val attempt = RtcAttempt(id)
                session.rtcAttempt = attempt
                attempt to previousLink
            }
            session.setVideoRoute("ws")
            previousLink?.close()
            startRtc(session, attempt, offer)
            return
        }
        val attempt = session.rtcAttempt?.takeIf { it.id == id } ?: return
        when (type) {
            // An ICE restart renegotiates the same authenticated link after a network change, keeping its channels.
            "rtc_restart" -> {
                val offer = msg.optString("sdp")
                if (offer.isNotBlank() && offer.length <= 100_000) attempt.link?.handleOffer(offer, session.iceServers)
            }
            "rtc_ice" -> attempt.link?.addIce(msg)
            "rtc_cancel" -> session.clearRtc(attempt)
        }
    }

    private fun startRtc(session: WsSession, attempt: RtcAttempt, offer: String) {
        if (!session.acceptsTraffic) return
        val signal: (JSONObject) -> Unit = { message ->
            if (session.rtcAttempt === attempt) session.enqueueText(message.put("rtcId", attempt.id).toString())
        }
        runCatching {
            val link = rtcTransport.newLink(
                iceServers = session.iceServers,
                signal = signal,
                // The data channel proves the same pairing token again, so signaling needs no trust.
                authenticate = { token -> trust.authenticate(token)?.id == session.deviceId },
                onControl = { text ->
                    if (session.rtcAttempt === attempt && session.canUseSession()) {
                        if (trust.accepts(session.token)) {
                            trust.touch(session.deviceId)
                            session.lastDirectActivity = SystemClock.elapsedRealtime()
                            handleWsCommand(session, text)
                        }
                        else session.closeWithCode(4001, "revoked")
                    }
                },
                onReadyChanged = { ready ->
                    if (session.rtcAttempt === attempt) {
                        // The frame sender already uses the WebSocket while ICE is down. Keep the direct
                        // selection during a brief interruption, until the viewer asks to change it.
                        signal(JSONObject().put("type", "rtc_state").put("ready", ready))
                        if (session.wantsH264) requestKeyFrame()
                        notifyActiveControllers()
                    }
                },
            )
            val current = synchronized(sessionLock) {
                if (!running || !session.acceptsTraffic || session.rtcAttempt !== attempt) false
                else {
                    attempt.link = link
                    true
                }
            }
            if (current) link.handleOffer(offer, session.iceServers) else link.close()
        }.onFailure {
            Log.w("DDRemote", "WebRTC unavailable: ${it.javaClass.simpleName}")
            signal(JSONObject().put("type", "rtc_error").put("reason", "phone could not start WebRTC"))
        }
    }

    @Synchronized private fun syncStreamConfig(joiningSession: WsSession?) {
        if (!running || engineRecovering.get() || joiningSession?.closed == true) return
        if (joiningSession != null) {
            if (!displayActive && !ensureDisplayReady()) return
            readDisplaySize()
        }
        syncAudioConfig()
        if (wsSessions.isEmpty()) {
            if (displayActive) bridge.setStreamConfig(jpeg = false, h264 = false)
            return
        }
        val needH264 = wsSessions.any { it.wantsH264 }
        val needJpeg = wsSessions.any { !it.wantsH264 }
        val info = bridge.setStreamConfig(jpeg = needJpeg, h264 = needH264, requestKeyFrame = joiningSession != null)
        if (needH264 && joiningSession != null) applyQuality()
        if (joiningSession != null) {
            if (joiningSession.wantsH264) {
                if (info?.optBoolean("h264Active", false) == true) {
                    val cfg = JSONObject()
                        .put("type", "video_config")
                        .put("streamId", info.optInt("streamId"))
                        .put("provisional", true)
                        .put("codec", info.optString("codec", "avc1.42E01F"))
                        .put("width", info.optInt("streamWidth", displayWidth))
                        .put("height", info.optInt("streamHeight", displayHeight))
                        .put("displayWidth", displayWidth)
                        .put("displayHeight", displayHeight)
                        .toString()
                    joiningSession.enqueueText(cfg)
                } else {
                    joiningSession.wantsH264 = false
                    bridge.setStreamConfig(jpeg = true, h264 = wsSessions.any { it.wantsH264 })
                    sendInitialJpeg(joiningSession)
                }
            } else {
                sendInitialJpeg(joiningSession)
            }
        }
    }

    private fun engineRecoveryReason(): String? =
        if (runCatching(engineNeedsAccess).getOrDefault(false)) "access" else engineFailure()

    private fun engineStatus(): JSONObject = JSONObject().put("type", "engine_recovering")
        .apply { engineRecoveryReason()?.let { put("reason", it) } }

    @Volatile private var lastEngineStatus = ""

    /** Called again while the engine stays away: controllers hear only when the reason changes. */
    internal fun reportEngineRecovery() {
        val status = engineStatus().toString()
        val sessions = synchronized(sessionLock) {
            if (!engineRecovering.compareAndSet(false, true) && status == lastEngineStatus) return
            lastEngineStatus = status
            appliedPackages = null
            wsSessions.toList()
        }
        sessions.forEach { it.enqueueText(status) }
    }

    internal fun resumeAfterEngineRecovery() {
        // A replacement engine may start its frame and encoder counters from the beginning.
        // Re-authenticate the existing viewers on fresh sockets to discard any queued old frames.
        val previous = synchronized(sessionLock) {
            val previous = wsSessions.toList()
            previous.forEach { it.stopTraffic() }
            if (previous.isEmpty()) {
                displayActive = false
                idleTracker.markReleased()
            }
            engineRecovering.set(false)
            previous
        }
        previous.forEach { it.close() }
        if (previous.isNotEmpty() && wsSessions.isEmpty()) idleTracker.markIdle(clockMs())
    }

    private fun sendInitialJpeg(session: WsSession) {
        runCatching { bridge.call("frame") }.getOrNull()?.let { first ->
            val jpeg = first.payload
            if (first.json.optBoolean("ok") && jpeg != null) {
                val packet = ByteArray(9 + jpeg.size)
                packet[0] = 0x01
                ByteBuffer.wrap(packet, 1, 8).putLong(first.json.optLong("frameAt"))
                System.arraycopy(jpeg, 0, packet, 9, jpeg.size)
                session.offerJpeg(packet)
            }
        }
    }

    private fun handleWsCommand(session: WsSession, raw: String, viaWebSocket: Boolean = false) {
        if (!session.acceptsTraffic || !running) return
        if (!session.canUseSession()) {
            session.closeWithCode(CLOSE_LOCKED, "locked")
            return
        }
        val msg = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val type = msg.optString("type")
        if (type in USER_ACTIVITY_WS_TYPES) {
            if (!session.touchLock()) {
                session.closeWithCode(CLOSE_LOCKED, "locked")
                return
            }
        }
        when (type) {
            "ping" -> {
                val reply = JSONObject().put("type", "pong").put("t", msg.optDouble("t", 0.0)).toString()
                if (viaWebSocket) session.enqueueText(reply) else session.sendReliable(reply)
            }
            "rtc_offer", "rtc_restart", "rtc_ice", "rtc_cancel" -> if (viaWebSocket) handleRtcSignal(session, type, msg)
            "video_route" -> session.setVideoRoute(msg.optString("route"))
            "session_end" -> {
                session.close()
                runCatching { workers.execute {
                    syncStreamConfig(null)
                    notifyActiveControllers()
                    if (wsSessions.isEmpty()) idleTracker.markIdle(clockMs())
                } }
            }
            "video" -> {
                val h264 = msg.optString("mode") == "h264"
                val routeChanged = session.wantsH264 != h264 && session.rtc?.ready == true
                session.wantsH264 = h264
                if (routeChanged) notifyActiveControllers()
                runCatching { workers.execute { syncStreamConfig(session) } }
            }
            "keyframe" -> {
                // A home link can drop video packets before the sender's queue backs up.
                if (session.directVideo && msg.optBoolean("loss") && quality.onCongestion()) applyQuality()
                requestKeyFrame()
            }
            "display" -> runCatching { workers.execute { applyDisplay(session, msg) } }
            "wallpaper" -> {
                val id = msg.optString("id")
                if (isWallpaper(id)) {
                    setWallpaper(id)
                    broadcastWallpaper()
                }
            }
            "local_home" -> {
                val on = msg.optBoolean("on")
                if (session.localHome != on) {
                    session.localHome = on
                    if (!on) requestKeyFrame()
                }
            }
            "wallpaper_remove" -> {
                val id = msg.optString("id")
                if (CustomWallpapers.isId(id) && customWallpapers.remove(id)) {
                    if (uiPrefs.getString("virtual_wallpaper", null) == id) setWallpaper(VirtualWallpaper.COBALT.id)
                    broadcastWallpaper()
                }
            }
            "audio" -> {
                if (msg.has("enabled")) session.wantsAudio = msg.optBoolean("enabled", false)
                val codec = msg.optString("codec")
                if (codec == "opus" || codec == "adpcm") session.audioCodec = codec
                runCatching { workers.execute { syncAudioConfig() } }
            }
            "quality" -> {
                val wanted = msg.optString("preset")
                val presetChanged = wanted in presets && wanted != presetName
                if (presetChanged) presetName = wanted
                val limit = msg.optInt("maxKbps")
                val nextCap = if (limit > 0) limit.coerceIn(250, 12_000) * 1000 else Int.MAX_VALUE
                val bitrateChanged = bitrateCap != nextCap
                bitrateCap = nextCap
                val capChanged = quality.setCap(msg.optInt("maxFps", 60))
                if (presetChanged || capChanged || bitrateChanged) applyQuality()
            }
            "touch", "tap", "swipe", "scroll", "text", "compose", "key", "keyev" -> session.submitInput(type, msg)
            "status", "launch" -> {
                runCatching {
                    workers.execute {
                        if (!session.canUseSession()) return@execute
                        val reply = executeAsyncWsCommand(type, msg)
                        if (reply != null) {
                            if (viaWebSocket) session.enqueueText(reply.toString()) else session.sendReliable(reply.toString())
                            if (type == "launch" && reply.optBoolean("leakedToDefaultDisplay")) {
                                recordScreenLeak(trust.device(session.deviceId), msg.optString("component"))
                            }
                        }
                    }
                }
            }
        }
    }

    /** Runs one input message, in the order the viewer sent it. */
    private fun runInput(session: WsSession, type: String, msg: JSONObject) {
        if (!session.canUseSession() || !policyIsCurrent() || engineRecovering.get()) return
        val command = when (type) {
            "scroll" -> {
                // Hands over wheel notches; the engine injects a real scroll event.
                JSONObject().put("op", "scroll")
                    .put("x", msg.optInt("x", displayWidth / 2).coerceIn(0, displayWidth - 1))
                    .put("y", msg.optInt("y", displayHeight / 2).coerceIn(0, displayHeight - 1))
                    .put("dx", msg.optDouble("dx", 0.0).coerceIn(-12.0, 12.0))
                    .put("dy", msg.optDouble("dy", 0.0).coerceIn(-12.0, 12.0))
            }
            else -> msg.put("op", type)
        }
        val reply = try {
            bridge.call(command).json
        } catch (_: Exception) {
            JSONObject().put("ok", false).put("error", "engine_unavailable")
        }
        observeInputResult(command, reply)
        if (!reply.optBoolean("ok", true)) {
            session.enqueueText(reply.put("type", "ack").put("op", type).toString())
        }
    }

    private val lastInputFailureLog = AtomicLong(-1_000L)

    private fun observeInputResult(command: JSONObject, reply: JSONObject) {
        if (reply.optBoolean("ok")) {
            if (InputDiagnostics.confirmsInjection(command)) onInputAccepted()
            return
        }
        val error = reply.optString("error")
        if (error.startsWith("INPUT_INJECTION_DENIED:")) {
            val operation = command.optString("op")
            // Global interactivity can stay true while only the virtual screen is on.
            val physicalScreenOn = runCatching {
                context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON
            }.getOrDefault(false)
            Log.w("DDRemote", "Android denied remote input (op=$operation, physicalScreenOn=$physicalScreenOn)")
            onInputDenied(operation, physicalScreenOn)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val last = lastInputFailureLog.get()
        if (now - last < 1_000 || !lastInputFailureLog.compareAndSet(last, now)) return
        val reason = when (error) {
            "app_not_allowed", "engine_unavailable", "text_commit_failed" -> error
            "virtual display is not interactive", "virtual display unavailable" -> "display_unavailable"
            "touch injection refused", "key injection refused", "scroll injection refused",
            "injectInputEvent returned false" -> "injection_refused"
            else -> "engine_rejected"
        }
        // Record the failure category without logging input text, coordinates, window names or credentials.
        Log.w("DDRemote", "Remote input failed (op=${command.optString("op")}, reason=$reason)")
    }

    private fun executeAsyncWsCommand(type: String, msg: JSONObject): JSONObject? = when (type) {
        "status" -> runCatching { bridge.call("status").json.put("type", "status").also(::putDisplayInfo) }
            .getOrElse { JSONObject().put("type", "error").put("error", "engine_unavailable") }
        "launch" -> {
            val component = msg.optString("component")
            val reply = if (!allowedComponents().contains(component)) {
                JSONObject().put("ok", false).put("error", "app_not_allowed")
            } else {
                var stage = "display"
                runCatching {
                    check(ensureDisplayReady(launchHome = false))
                    stage = "activity"
                    bridge.call(JSONObject().put("op", "launch").put("component", component)).json
                        .also(::filterEngineStatus)
                }.getOrElse {
                    android.util.Log.w("DDRemote", "Remote app launch failed at $stage: ${it.javaClass.simpleName}")
                    JSONObject().put("ok", false).put("error", if (stage == "display") "launch_display_unavailable" else "engine_unavailable")
                }
            }
            if (reply.optBoolean("ok")) onAppOpening()
            reply.put("type", "launch_result")
            if (msg.has("requestId")) reply.put("requestId", msg.optLong("requestId"))
            reply
        }
        else -> null
    }

    /** An app was launched or brought forward: resume video immediately instead of waiting for home pause. */
    private fun onAppOpening() {
        wsSessions.forEach { it.localHome = false }
        requestKeyFrame()
        networkHandler.postDelayed({ if (running) requestKeyFrame() }, 450L)
    }

    /** A controller connected now, for the phone's own screen, with the app it has open, if any. */
    data class Viewer(val session: String, val deviceId: String, val name: String, val route: Route, val sinceMs: Long,
                      val app: String?, val appPackage: String?)

    /** How a controller reaches the phone: straight over WebRTC, through Tailscale, or over the local network. */
    enum class Route(val wire: String) {
        DIRECT("direct"), TAILSCALE("tailscale"), LAN("lan");

        companion object {
            fun of(wire: String?): Route? = entries.firstOrNull { it.wire == wire }
        }
    }

    private fun routeOf(session: WsSession): Route = when {
        session.wantsH264 && session.directVideo && session.rtc?.ready == true -> Route.DIRECT
        // The Tailscale helper hands its connections over on the phone's own loopback address.
        session.remoteLoopback -> Route.TAILSCALE
        else -> Route.LAN
    }

    fun viewers(): List<Viewer> = activeSessions().map { session ->
        val app = foreground
        Viewer(session.id, session.deviceId, session.deviceName, routeOf(session), session.connectedAtMs,
            app?.second, app?.first?.substringBefore('/'))
    }.sortedBy { it.sinceMs }

    /** Ends one controller's connection from the phone. It stays paired and can connect again when its owner chooses. */
    fun disconnect(sessionId: String) {
        val session = synchronized(sessionLock) {
            wsSessions.firstOrNull { it.id == sessionId && !it.closed }?.also { it.stopTraffic() }
        } ?: return
        lock.endGrants(session.deviceId)
        session.closeWithCode(CLOSE_ENDED_BY_PHONE, "ended_by_phone")
        runCatching { workers.execute {
            syncStreamConfig(null)
            notifyActiveControllers()
            if (wsSessions.isEmpty()) releaseDisplayIfIdle(force = true)
        } }
    }

    /** Writes a route change for each controller whose route is not the one last written. */
    private fun logRouteChanges() {
        wsSessions.forEach { session ->
            if (session.closed) return@forEach
            val route = routeOf(session)
            if (route != session.loggedRoute) {
                session.loggedRoute = route
                log.append(ConnectionLog.Type.ROUTE, JSONObject().put("session", session.id).put("route", route.wire))
            }
        }
    }

    /** The app in front on the virtual screen, as component and name; null on the virtual home. */
    @Volatile private var foreground: Pair<String, String>? = null
    private val checkingForeground = AtomicBoolean(false)

    /** Notes each app that comes to the front on the virtual screen while controllers are connected. */
    private fun trackForegroundApp() {
        if (wsSessions.isEmpty() || engineRecovering.get() || !checkingForeground.compareAndSet(false, true)) return
        runCatching { workers.execute {
            try {
                val status = runCatching { bridge.call("tasks").json }.getOrNull() ?: return@execute
                if (!status.optBoolean("ok")) return@execute
                val tasks = status.getJSONArray("tasks")
                val component = (0 until tasks.length()).map { tasks.getJSONObject(it) }
                    .firstOrNull { it.optBoolean("active") }?.optString("component")?.takeIf { it.isNotEmpty() }
                if (component == foreground?.first) return@execute
                if (component == null) { foreground = null; return@execute }
                val label = appLabel(component)
                foreground = component to label
                val sessions = wsSessions.filterNot { it.closed }
                sessions.forEach { it.appsUsed.add(label) }
                log.append(ConnectionLog.Type.APP, JSONObject()
                    .put("sessions", JSONArray(sessions.map { it.id }))
                    .put("component", component).put("label", label))
            } finally {
                checkingForeground.set(false)
            }
        } }.onFailure { checkingForeground.set(false) }
    }

    private fun appLabel(component: String): String = runCatching {
        val name = requireNotNull(ComponentName.unflattenFromString(component))
        context.packageManager.getApplicationInfo(name.packageName, 0).loadLabel(context.packageManager).toString()
    }.getOrDefault(component.substringBefore('/'))

    private fun activeSessions(): List<WsSession> = synchronized(sessionLock) {
        wsSessions.filter { it.acceptsTraffic }
    }

    private fun notifyActiveControllers() {
        val names = activeSessions().map { it.deviceName }.distinct()
        runCatching { onActiveControllersChanged(names) }
    }

    /** Called under sessionLock. Transport may begin only after startAudit completes. */
    private fun registerSession(session: WsSession, device: PairingRegistry.TrustedDevice) {
        val route = session.loggedRoute
        session.startAudit = sessionEvents.submit {
            log.append(ConnectionLog.Type.SESSION_START, JSONObject().put("session", session.id)
                .put("device", ConnectionLog.device(device)).put("route", route.wire))
            SecurityAlerts.controllerConnected(context, session.id, device.name, route)
        }
        wsSessions.add(session)
        foreground = null
        // A controller is here: its text reaches the phone through the DD-Remote keyboard.
        runCatching { workers.execute { runCatching { bridge.call("select_keyboard") } } }
    }

    private fun readRequest(input: BufferedInputStream): Request {
        var headerBytes = 0
        fun line(): String {
            val bytes = ArrayList<Byte>()
            while (true) {
                val next = input.read()
                if (next < 0) {
                    if (bytes.isEmpty() && headerBytes == 0) throw EOFException()
                    throw EOFException()
                }
                headerBytes++
                if (headerBytes > 16_384 || bytes.size > 8192) throw IllegalArgumentException("headers too large")
                if (next == 10) break
                if (next != 13) bytes.add(next.toByte())
            }
            return bytes.toByteArray().toString(StandardCharsets.US_ASCII)
        }
        val first = line().split(' ')
        require(first.size == 3 && first[0] in setOf("GET", "POST") && first[2] == "HTTP/1.1")
        require(first[1].startsWith('/') && !first[1].contains('?') && first[1].length < 256)
        val headers = mutableMapOf<String, String>()
        while (true) {
            val value = line()
            if (value.isEmpty()) break
            val at = value.indexOf(':')
            require(at > 0)
            val key = value.substring(0, at).trim().lowercase()
            require(key.matches(Regex("[a-z0-9-]+")) && !headers.containsKey(key))
            headers[key] = value.substring(at + 1).trim()
        }
        require(headers["host"]?.matches(Regex("[A-Za-z0-9.\\-\\[\\]:]+")) == true)
        require(!headers.containsKey("transfer-encoding"))
        val rawLength = headers["content-length"]
        val length = if (rawLength == null) 0 else {
            require(rawLength.isNotEmpty() && rawLength.all { it in '0'..'9' })
            requireNotNull(rawLength.toIntOrNull())
        }
        require(length >= 0 && (first[0] != "GET" || length == 0))
        // Only a wallpaper upload from an unlocked paired controller may carry more than a small JSON body.
        val wallpaperDevice = if (first[0] == "POST" && first[1] == "/api/wallpaper" &&
            length <= CustomWallpapers.MAX_UPLOAD_BYTES
        ) {
            bearerDevice(headers["authorization"])
        } else {
            null
        }
        require(length <= 16_384 || (wallpaperDevice != null && lock.isActive(wallpaperDevice.id, headers["x-dd-unlock"])))
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) throw EOFException()
            read += n
        }
        val origin = headers["origin"]
        require(origin == null || origin.equals("https://${headers["host"]}", ignoreCase = true))
        return Request(first[0], first[1], headers, body)
    }

    private fun bearerDevice(auth: String?): PairingRegistry.TrustedDevice? =
        auth?.takeIf { it.startsWith("Bearer ") }?.removePrefix("Bearer ")?.let { trust.authenticate(it) }

    private fun allowPairAttempt(remoteAddress: InetAddress?): Boolean {
        val ip = remoteAddress?.hostAddress.orEmpty()
        val limit = if (remoteAddress?.isLoopbackAddress == true) MAX_PAIR_PER_MIN_LOOPBACK else MAX_PAIR_PER_MIN_LAN
        val now = SystemClock.elapsedRealtime()
        if (pairAttemptsByIp.size >= 256 && !pairAttemptsByIp.containsKey(ip)) {
            pairAttemptsByIp.entries.removeIf { (_, q) ->
                synchronized(q) {
                    while (q.isNotEmpty() && now - q.first() > PAIR_WINDOW_MS) q.removeFirst()
                    q.isEmpty()
                }
            }
            if (pairAttemptsByIp.size >= 256) return false
        }
        val window = pairAttemptsByIp.computeIfAbsent(ip) { ArrayDeque() }
        synchronized(window) {
            while (window.isNotEmpty() && now - window.first() > PAIR_WINDOW_MS) window.removeFirst()
            if (window.size >= limit) return false
            window.addLast(now)
            return true
        }
    }

    private fun recordAuthFailure(transport: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAuthFailLogAt >= AUTH_FAIL_LOG_INTERVAL_MS) {
            lastAuthFailLogAt = now
            log.append(ConnectionLog.Type.AUTH_FAILED, JSONObject().put("transport", transport))
        }
        SecurityAlerts.authFailed(context)
    }

    private fun recordScreenLeak(device: PairingRegistry.TrustedDevice?, component: String) {
        val now = SystemClock.elapsedRealtime()
        if (lastLeakLogAt == 0L || now - lastLeakLogAt >= LEAK_LOG_INTERVAL_MS) {
            lastLeakLogAt = now
            val fields = JSONObject().put("component", component)
            if (device != null) fields.put("device", ConnectionLog.device(device))
            log.append(ConnectionLog.Type.LEAK_DETECTED, fields)
        }
        SecurityAlerts.screenLeak(context, device?.name.orEmpty())
    }

    private fun route(
        request: Request,
        remoteAddress: InetAddress?,
        admission: ConnectionAdmission,
        viaTailnet: Boolean,
        lanEntry: LanListener?,
    ): Response {
        check(running) { "session stopped" }
        if (request.path == "/api/presence" && request.method == "GET") {
            // A presence check does not count as controller activity or unlock the session.
            if (bearerDevice(request.headers["authorization"]) == null) {
                return json(401, JSONObject().put("error", "not_authorized"))
            }
            return Response(204, "text/plain", ByteArray(0))
        }
        if (request.method == "GET") when (request.path) {
            "/" -> return asset("index.html", "text/html; charset=utf-8", request)
            "/app.js" -> return asset("app.js", "text/javascript; charset=utf-8", request)
            "/style.css" -> return asset("style.css", "text/css; charset=utf-8", request)
            "/audio-worklet.js" -> return asset("audio-worklet.js", "text/javascript; charset=utf-8", request)
            "/ui.css" -> return asset("ui.css", "text/css; charset=utf-8", request)
            "/logo.svg" -> return asset("logo.svg", "image/svg+xml", request)
        }
        if (request.path == "/api/pair" && request.method == "POST") {
            if (!lock.isSet.value) return json(503, JSONObject().put("error", "password_unavailable"))
            if (!allowPairAttempt(remoteAddress)) {
                return json(429, JSONObject().put("error", "too_many_requests"))
            }
            val payload = bodyJson(request)
            val about = payload.optJSONObject("device") ?: JSONObject()
            val info = PairingRegistry.DeviceInfo(
                name = about.optString("name").ifBlank { request.headers["user-agent"] ?: "" },
                platform = about.optString("platform"),
                model = about.optString("model"),
                os = about.optString("os"),
                client = about.optString("client"),
            )
            // Mandatory channel binding: the controller must send the exact 64-hex SHA-256 of this phone's
            // TLS public key (SPKI) that the owner verified, blocking MITM relay attacks during pairing.
            val expectedKey = payload.optString("expectedKey").trim().lowercase()
            val actualKey = TlsIdentity.publicKeySha256(context).lowercase()
            if (expectedKey.length != 64 ||
                !MessageDigest.isEqual(expectedKey.toByteArray(Charsets.US_ASCII), actualKey.toByteArray(Charsets.US_ASCII))
            ) {
                trust.recordKeyMismatch(info)
                return json(
                    403,
                    JSONObject().put("error", "pairing_rejected")
                        .put("reason", "key_mismatch").put("triesLeft", 0),
                )
            }
            val controllerKey = payload.optString("accountlessKey")
            val connection = if (controllerKey.isEmpty()) null else {
                if (lanEntry == null || !ACCOUNTLESS_KEY.matches(controllerKey)) {
                    return json(403, JSONObject().put("error", "accountless_requires_lan"))
                }
                accountless?.state?.value?.takeIf { it.status == com.ybblab.ddremote.tailnet.TailnetState.Status.RUNNING }
                    ?.connection
            }
            return when (val outcome = trust.redeem(
                payload.optString("code"), info, PairingRegistry.Via.of(payload.optString("via")),
                if (connection != null) controllerKey else "",
            )) {
                is PairingRegistry.Redemption.Paired -> {
                    if (connection != null) accountless?.syncAllowedControllers()
                    json(200, putPhoneIdentity(JSONObject()
                        .put("token", outcome.result.token)
                        .put("deviceId", outcome.result.id)
                        .put("deviceName", outcome.result.name)
                        .put("accountlessConnection", connection)))
                }
                is PairingRegistry.Redemption.Refused -> if (outcome.reason == PairingRegistry.Refusal.STORAGE_UNAVAILABLE) {
                    json(503, JSONObject().put("error", "pairing_storage_unavailable"))
                } else json(
                    403,
                    JSONObject().put("error", "pairing_rejected")
                        .put("reason", outcome.reason.name.lowercase()).put("triesLeft", outcome.triesLeft),
                )
            }
        }
        val auth = request.headers["authorization"]
        val token = auth?.takeIf { it.startsWith("Bearer ") }?.removePrefix("Bearer ")
        val device = token?.let { trust.authenticate(it) }
            ?: run {
                if (!token.isNullOrEmpty() && !trust.storageAvailable()) {
                    return json(503, JSONObject().put("error", "pairing_storage_unavailable"))
                }
                if (!token.isNullOrEmpty()) recordAuthFailure("http")
                return json(401, JSONObject().put("error", "not_authorized"))
            }
        trust.touch(device.id)
        if (request.path == "/api/lock" && request.method == "GET") {
            val status = lock.status(device.id)
            return json(200, JSONObject().put("required", true).put("numeric", status.numeric)
                .put("quickSupported", true).put("quickEnabled", lock.quickEnabled(device.id))
                .put("triesLeft", status.triesLeft).put("retryAfterMs", status.retryAfterMs))
                .copy(preAuthKeepAlive = true)
        }
        if (request.path == "/api/unlock" && request.method == "POST") {
            // The paired token checked out. Checking the password takes seconds on slow phones and may wait behind
            // another attempt, so the handshake deadline must not close the connection before the answer.
            admission.release()
            return unlock(device, bodyJson(request).optString("password"))
        }
        val unlockGrant = request.headers["x-dd-unlock"]
        if (request.method == "POST" && request.path.startsWith("/api/quick/")) {
            admission.release()
            return when (request.path) {
                "/api/quick/challenge" -> {
                    val challenge = lock.quickChallenge(device.id)
                        ?: return json(403, JSONObject().put("error", "quick_unavailable"))
                    json(200, JSONObject().put("challenge", challenge))
                }
                "/api/quick/unlock" -> {
                    val body = bodyJson(request)
                    val result = lock.quickUnlock(device.id, body.optString("challenge"), body.optString("signature"))
                        ?: return json(403, JSONObject().put("error", "quick_unavailable"))
                    unlocked(device, result)
                }
                "/api/quick/enable" -> {
                    val body = bodyJson(request)
                    if (lock.enableQuick(device.id, unlockGrant, body.optString("algorithm"), body.optString("publicKey"))) {
                        json(200, JSONObject().put("ok", true))
                    } else json(403, JSONObject().put("error", "password_required"))
                }
                "/api/quick/disable" -> {
                    if (lock.disableQuick(device.id, unlockGrant)) json(200, JSONObject().put("ok", true))
                    else json(403, JSONObject().put("error", "locked"))
                }
                else -> json(404, JSONObject().put("error", "not_found"))
            }
        }
        val backgroundPoll = request.method == "GET" && (request.path == "/api/status" || request.path == "/api/frame")
        val lockOk = if (backgroundPoll) lock.isActive(device.id, unlockGrant) else lock.allows(device.id, unlockGrant)
        if (!lockOk) return json(403, JSONObject().put("error", "locked"))
        admission.release()
        val session = if (request.path in SESSION_REQUIRED || request.path.startsWith("/api/tasks/")) {
            val grant = requireNotNull(unlockGrant)
            var started = false
            val accepted = synchronized(sessionLock) {
                if (!running || (lanEntry != null && lan.get() !== lanEntry)) return sessionUnavailable()
                val holder = wsSessions.firstOrNull { it.acceptsTraffic }
                if (holder != null && !holder.matches(token, grant, viaTailnet, lanEntry)) {
                    if (holder.deviceId == device.id) return sessionUnavailable()
                    return json(409, JSONObject().put("error", "in_use").put("by", holder.deviceName))
                }
                if (holder == null && wsSessions.any { it.deviceId == device.id }) return sessionUnavailable()
                val current = holder ?: WsSession(token, grant, device.id, device.name, false,
                    viaTailnet, null, lanEntry).also {
                    registerSession(it, device)
                    started = true
                }
                current.noteHttpActivity()
                current
            }
            try {
                accepted.startAudit.get()
            } catch (_: Exception) {
                accepted.close()
                notifyActiveControllers()
                return sessionUnavailable()
            }
            if (!trust.accepts(token) || !accepted.canUseSession()) {
                if (started) accepted.close()
                return sessionEnded(accepted)
            }
            if (started) {
                idleTracker.markActive()
                notifyActiveControllers()
            }
            accepted
        } else null
        return when {
            request.method == "GET" && request.path == "/api/status" -> engine(JSONObject().put("op", "status"), device)
            request.method == "GET" && request.path == "/api/apps" -> json(200, JSONObject().put("apps", apps()))
            request.method == "GET" && request.path == "/api/tasks" -> remoteTasks()
            request.method == "POST" && request.path == "/api/tasks/close" -> {
                val body = bodyJson(request)
                val component = body.getString("component")
                require(component in allowedComponents())
                val result = closeTask(body.getInt("id"), component)
                json(if (result.optBoolean("ok")) 200 else 409, result)
            }
            request.method == "POST" && request.path == "/api/tasks/close-all" -> closeAllRemoteTasks(requireNotNull(session))
            request.method == "POST" && request.path == "/api/tasks/open" -> {
                val body = bodyJson(request)
                val component = body.getString("component")
                require(component in allowedComponents())
                check(ensureDisplayReady(launchHome = false))
                if (!requireNotNull(session).canUseSession()) return sessionEnded(session)
                val result = bridge.call(JSONObject().put("op", "open_task").put("id", body.getInt("id")).put("component", component)).json
                if (result.optBoolean("ok")) onAppOpening()
                json(if (result.optBoolean("ok")) 200 else 409, result)
            }
            request.method == "GET" && request.path == "/api/frame" -> {
                if (!running || engineRecovering.get()) return json(503, JSONObject().put("error", "engine_unavailable"))
                check(ensureDisplayReady())
                if (!requireNotNull(session).canUseSession()) return sessionEnded(session)
                val result = bridge.call("frame")
                if (!running) return json(503, JSONObject().put("error", "engine_unavailable"))
                if (!trust.accepts(token)) return json(401, JSONObject().put("error", "not_authorized"))
                if (!session.canUseSession()) return sessionEnded(session)
                if (!policyIsCurrent()) return json(503, JSONObject().put("error", "frame_unavailable"))
                if (!result.json.optBoolean("ok") || result.payload == null) json(503, result.json)
                else Response(200, "image/jpeg", result.payload, mapOf("X-Frame-Time" to result.json.optLong("frameAt").toString()))
            }
            request.method == "POST" && request.path == "/api/wallpaper" -> when (val added = customWallpapers.add(request.body)) {
                is CustomWallpapers.Added.Ok -> {
                    setWallpaper(added.id)
                    broadcastWallpaper()
                    json(200, putWallpaperInfo(JSONObject().put("ok", true)))
                }
                CustomWallpapers.Added.Full -> json(409, JSONObject().put("error", "full"))
                CustomWallpapers.Added.BadImage -> json(400, JSONObject().put("error", "bad_image"))
            }
            request.method == "GET" && request.path.startsWith("/api/wallpaper/") && request.path.endsWith("/full") -> {
                val picture = customWallpapers.picture(request.path.removePrefix("/api/wallpaper/").removeSuffix("/full"))
                if (picture == null) json(404, JSONObject().put("error", "not_found"))
                else Response(200, "image/jpeg", picture, mapOf("Cache-Control" to "private, max-age=86400"))
            }
            request.method == "GET" && request.path.startsWith("/api/wallpaper/") -> {
                val thumb = customWallpapers.thumbnail(request.path.removePrefix("/api/wallpaper/"))
                if (thumb == null) json(404, JSONObject().put("error", "not_found"))
                else Response(200, "image/jpeg", thumb, mapOf("Cache-Control" to "private, max-age=86400"))
            }
            request.method == "GET" && request.path.startsWith("/api/icon/") -> {
                val pkg = request.path.removePrefix("/api/icon/")
                if (!pkg.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) || !appPolicy.isPackageAllowed(pkg)) {
                    json(404, JSONObject().put("error", "not_found"))
                } else {
                    val png = packageIconPng(pkg)
                    if (png == null) json(404, JSONObject().put("error", "not_found"))
                    else Response(200, "image/png", png, mapOf("Cache-Control" to "private, max-age=3600"))
                }
            }
            request.method == "POST" && request.path == "/api/launch" -> {
                val component = bodyJson(request).getString("component")
                require(allowedComponents().contains(component))
                check(ensureDisplayReady(launchHome = false))
                if (!requireNotNull(session).canUseSession()) return sessionEnded(session)
                engine(JSONObject().put("op", "launch").put("component", component), device, component).also {
                    if (it.status == 200) onAppOpening()
                }
            }
            request.method == "POST" && request.path in setOf("/api/tap", "/api/touch", "/api/swipe", "/api/key", "/api/text") -> {
                val body = bodyJson(request)
                body.put("op", request.path.substringAfterLast('/'))
                check(ensureDisplayReady(launchHome = false))
                if (!requireNotNull(session).canUseSession()) return sessionEnded(session)
                engine(body, device)
            }
            else -> json(404, JSONObject().put("error", "not_found"))
        }
    }

    private fun sessionUnavailable() = json(503, JSONObject().put("error", "engine_unavailable"))

    private fun sessionEnded(session: WsSession): Response = when {
        !trust.accepts(session.token) -> json(401, JSONObject().put("error", "not_authorized"))
        !lock.isActive(session.deviceId, session.unlockGrant) -> json(403, JSONObject().put("error", "locked"))
        else -> sessionUnavailable()
    }

    private fun allowedComponents(): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val allowed = context.packageManager.queryIntentActivities(intent, 0)
            .filter {
                it.activityInfo.packageName != context.packageName &&
                    appPolicy.isPackageAllowed(it.activityInfo.packageName)
            }
            .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToString() }
            .toMutableSet()
        if (appPolicy.isPackageAllowed(context.packageName)) {
            context.selfTestComponent()?.let { allowed.add(it.flattenToString()) }
        }
        return allowed
    }

    private fun remoteTasks(): Response {
        val status = bridge.call("tasks").json
        if (!status.optBoolean("ok")) return json(409, status)
        val apps = apps()
        val names = (0 until apps.length()).associate { index ->
            val app = apps.getJSONObject(index)
            app.getString("component") to app.getString("name")
        }
        val tasks = status.getJSONArray("tasks")
        val visible = JSONArray()
        for (i in 0 until tasks.length()) {
            val task = tasks.getJSONObject(i)
            val component = task.getString("component")
            val name = names[component] ?: continue
            visible.put(task.put("name", name).put("icon", taskIcon(component)))
        }
        return json(200, JSONObject().put("tasks", visible))
    }

    private fun closeTask(id: Int, component: String): JSONObject = bridge.call(
        JSONObject().put("op", "close_task").put("id", id).put("component", component),
    ).json

    private fun closeAllRemoteTasks(session: WsSession): Response {
        val status = bridge.call("tasks").json
        if (!status.optBoolean("ok")) return json(409, status)
        val allowed = allowedComponents()
        val tasks = status.getJSONArray("tasks")
        val closed = JSONArray()
        var failed = 0
        for (i in 0 until tasks.length()) {
            val task = tasks.getJSONObject(i)
            val component = task.getString("component")
            if (component !in allowed) continue
            if (!session.canUseSession()) return sessionEnded(session)
            // The engine rechecks the ID, component and display for every removal.
            val id = task.getInt("id")
            if (closeTask(id, component).optBoolean("ok")) {
                closed.put(id)
            } else {
                failed++
            }
        }
        return json(200, JSONObject().put("closed", closed).put("failed", failed))
    }

    private fun taskIcon(component: String): String? = runCatching {
        val icon = context.packageManager.getActivityIcon(requireNotNull(ComponentName.unflattenFromString(component)))
        val image = android.graphics.Bitmap.createBitmap(72, 72, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            icon.setBounds(0, 0, image.width, image.height)
            icon.draw(android.graphics.Canvas(image))
            val bytes = java.io.ByteArrayOutputStream()
            check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bytes))
            java.util.Base64.getEncoder().encodeToString(bytes.toByteArray())
        } finally {
            image.recycle()
        }
    }.getOrNull()

    private fun packageIconPng(packageName: String): ByteArray? {
        appIconCache[packageName]?.let { return it }
        val bytes = runCatching {
            val icon = context.packageManager.getApplicationIcon(packageName)
            val image = android.graphics.Bitmap.createBitmap(72, 72, android.graphics.Bitmap.Config.ARGB_8888)
            try {
                icon.setBounds(0, 0, image.width, image.height)
                icon.draw(android.graphics.Canvas(image))
                val out = java.io.ByteArrayOutputStream()
                check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out))
                out.toByteArray()
            } finally {
                image.recycle()
            }
        }.getOrNull() ?: return null
        if (appIconCache.size >= 400) appIconCache.clear()
        appIconCache[packageName] = bytes
        return bytes
    }

    private data class CachedApps(val packages: Set<String>, val locale: java.util.Locale, val payload: String)
    @Volatile private var cachedApps: CachedApps? = null

    private fun apps(): JSONArray {
        val allowed = appPolicy.allowedPackages()
        val locale = java.util.Locale.getDefault()
        cachedApps?.takeIf { it.packages == allowed && it.locale == locale }?.let {
            return JSONArray(it.payload)
        }
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val items = pm.queryIntentActivities(intent, 0)
            .filter {
                it.activityInfo.packageName != context.packageName &&
                    allowed.contains(it.activityInfo.packageName)
            }
            .map { Pair(it.loadLabel(pm).toString(), ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToString()) }
            .distinctBy { it.second }
            .sortedWith(compareBy(java.text.Collator.getInstance(locale)) { it.first })
            .toMutableList()
        if (allowed.contains(context.packageName)) {
            context.selfTestComponent()?.let {
                items.add(Pair(context.getString(R.string.self_test), it.flattenToString()))
            }
        }
        // "v" changes when the app is updated, so a controller can keep icons until then.
        return JSONArray().apply {
            items.forEach { (name, component) ->
                val pkg = component.substringBefore('/')
                val version = runCatching { pm.getPackageInfo(pkg, 0).lastUpdateTime }.getOrDefault(0L)
                put(JSONObject().put("name", name).put("component", component).put("pkg", pkg).put("v", version))
            }
        }.also {
            cachedApps = CachedApps(allowed, locale, it.toString())
        }
    }

    private fun bodyJson(request: Request): JSONObject {
        require(request.body.isNotEmpty())
        require(request.headers["content-type"]?.substringBefore(';')?.trim()?.lowercase() == "application/json")
        return JSONObject(request.body.toString(Charsets.UTF_8))
    }

    private fun engine(command: JSONObject, device: PairingRegistry.TrustedDevice? = null, component: String = ""): Response {
        val result = bridge.call(command).json
        val op = command.optString("op")
        if (op in setOf("touch", "tap", "swipe", "scroll", "text", "compose", "key", "keyev")) {
            observeInputResult(command, result)
        }
        filterEngineStatus(result)
        if (result.optBoolean("leakedToDefaultDisplay")) recordScreenLeak(device, component)
        return json(if (result.optBoolean("ok")) 200 else 409, result)
    }

    private fun loadAsset(name: String): CachedAsset = assetCache.computeIfAbsent(name) {
        val raw = context.assets.open("controller/$name").use { it.readBytes() }
        val gzipped = java.io.ByteArrayOutputStream().use { out ->
            java.util.zip.GZIPOutputStream(out).use { it.write(raw) }
            out.toByteArray()
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw)
        val etag = "\"" + digest.take(16).joinToString("") { "%02x".format(it) } + "\""
        CachedAsset(raw, gzipped, etag)
    }

    private fun asset(name: String, mime: String, request: Request): Response {
        val cached = loadAsset(name)
        val baseHeaders = mapOf(
            "ETag" to cached.etag,
            "Cache-Control" to "private, no-cache",
            "Vary" to "Accept-Encoding",
        )
        val ifNoneMatch = request.headers["if-none-match"]
        if (ifNoneMatch != null && ifNoneMatch.split(',').any { it.trim().removePrefix("W/") == cached.etag }) {
            return Response(304, mime, ByteArray(0), baseHeaders, preAuthKeepAlive = true)
        }
        val acceptsGzip = request.headers["accept-encoding"]
            ?.split(',')
            ?.any { it.substringBefore(';').trim().equals("gzip", ignoreCase = true) } == true
        return if (acceptsGzip && cached.gzip.size < cached.raw.size) {
            Response(200, mime, cached.gzip, baseHeaders + ("Content-Encoding" to "gzip"), preAuthKeepAlive = true)
        } else {
            Response(200, mime, cached.raw, baseHeaders, preAuthKeepAlive = true)
        }
    }

    private fun unlocked(device: PairingRegistry.TrustedDevice, outcome: AccessLock.Unlock.Granted): Response {
        if (trust.device(device.id) == null) return json(401, JSONObject().put("error", "not_authorized"))
        log.append(ConnectionLog.Type.UNLOCKED, JSONObject().put("device", ConnectionLog.device(device)))
        return json(200, JSONObject().put("grant", outcome.grant).put("quickOffer", outcome.quickOffer))
    }

    /** One password try. Wrong tries are logged and shown on the phone; the last one removes the device. */
    private fun unlock(device: PairingRegistry.TrustedDevice, password: String): Response {
        val who = ConnectionLog.device(device)
        // Serialize unlock + revocation without holding AccessLock's monitor during 600k PBKDF2, so lock.status/set/forget never stall.
        val outcome = synchronized(unlockAttemptLock) {
            // A queued request may have authenticated before the previous attempt revoked this device.
            if (trust.device(device.id) == null) return json(401, JSONObject().put("error", "not_authorized"))
            lock.unlock(device.id, password).also { if (it == AccessLock.Unlock.Removed) trust.revokeDevice(device.id) }
        }
        return when (outcome) {
            is AccessLock.Unlock.Granted -> unlocked(device, outcome)
            AccessLock.Unlock.Unavailable -> json(503, JSONObject().put("error", "password_unavailable"))
            is AccessLock.Unlock.Wrong -> {
                log.append(ConnectionLog.Type.UNLOCK_FAILED, JSONObject().put("device", who).put("triesLeft", outcome.triesLeft))
                SecurityAlerts.wrongPassword(context, device.name, outcome.triesLeft)
                json(403, JSONObject().put("error", "wrong_password").put("triesLeft", outcome.triesLeft)
                    .put("retryAfterMs", outcome.retryAfterMs))
            }
            is AccessLock.Unlock.Wait -> json(429, JSONObject().put("error", "try_later")
                .put("triesLeft", outcome.triesLeft).put("retryAfterMs", outcome.retryAfterMs))
            AccessLock.Unlock.Removed -> {
                log.append(ConnectionLog.Type.UNLOCK_FAILED, JSONObject().put("device", who).put("triesLeft", 0))
                SecurityAlerts.wrongPassword(context, device.name, 0)
                json(401, JSONObject().put("error", "not_authorized").put("reason", "too_many_tries"))
            }
        }
    }

    private fun json(code: Int, value: JSONObject) = Response(code, "application/json; charset=utf-8", value.toString().toByteArray())

    private fun writeResponse(out: BufferedOutputStream, response: Response, keepAlive: Boolean) {
        val reason = when (response.status) {
            200 -> "OK"
            204 -> "No Content"
            304 -> "Not Modified"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            409 -> "Conflict"
            429 -> "Too Many Requests"
            else -> "Service Unavailable"
        }
        val headers = linkedMapOf(
            "Content-Type" to response.mime,
            "Cache-Control" to "no-store",
            "Connection" to if (keepAlive) "keep-alive" else "close",
            "X-Content-Type-Options" to "nosniff",
            "Referrer-Policy" to "no-referrer",
            "Content-Security-Policy" to "default-src 'self'; img-src 'self' blob:; style-src 'self'; script-src 'self'; connect-src 'self' ws: wss:; base-uri 'none'; frame-ancestors http://127.0.0.1:* http://localhost:*; form-action 'none'",
        ).apply {
            if (response.status != 304) put("Content-Length", response.bytes.size.toString())
        } + response.headers
        out.write("HTTP/1.1 ${response.status} $reason\r\n".toByteArray(StandardCharsets.US_ASCII))
        headers.forEach { (name, value) -> out.write("$name: $value\r\n".toByteArray(StandardCharsets.US_ASCII)) }
        out.write("\r\n".toByteArray(StandardCharsets.US_ASCII))
        if (response.status != 304 && response.bytes.isNotEmpty()) out.write(response.bytes)
        out.flush()
    }

    internal fun stopAccepting() {
        synchronized(sessionLock) {
            if (!running) return
            running = false
            wsSessions.forEach { it.stopTraffic() }
        }
    }

    @Synchronized override fun close() {
        stopAccepting()
        closeLan()
        unwatchNetwork()
        bridge.removeFrameListener(frameListener)
        bridge.removeH264Listener(h264Listener)
        bridge.removeAudioListener(audioListener)
        bridge.removeStateListener(stateListener)
        bridge.setStreamConfig(jpeg = false, h264 = false)
        runCatching { bridge.call(JSONObject().put("op", "audio").put("enabled", false)) }
        trust.removeRevocationListener(revocationListener)
        lock.removeChangeListener(lockListener)
        appPolicy.removeListener(policyListener)
        VirtualHomeState.removeListener(homeListener)
        RemoteInputMethod.removeShowListener(keyboardListener)
        if (packageReceiverRegistered) runCatching { context.unregisterReceiver(packageReceiver) }
        packageReceiverRegistered = false
        networkHandler.removeCallbacks(appsChangedNotice)
        wsSessions.forEach { it.close() }
        sessionEvents.shutdown()
        runCatching { listener?.close() }
        qualityThread?.interrupt()
        clients.forEach { runCatching { it.close() } }
        qualityUpdates.shutdownNow()
        handshakeDeadlines.shutdownNow()
        socketWorkers.shutdownNow()
        workers.shutdownNow()
    }

    private fun readFully(input: InputStream, target: ByteArray): Boolean {
        var offset = 0
        while (offset < target.size) {
            val n = input.read(target, offset, target.size - offset)
            if (n < 0) return false
            offset += n
        }
        return true
    }

    private class RtcAttempt(val id: Int) {
        @Volatile var link: RtcLink? = null
    }

    private inner class WsSession(
        val token: String,
        val unlockGrant: String,
        val deviceId: String,
        val deviceName: String,
        @Volatile var wantsH264: Boolean,
        remoteLoopback: Boolean,
        @Volatile private var control: WsConnection?,
        lanEntry: LanListener?,
    ) : AutoCloseable {
        @Volatile var remoteLoopback = remoteLoopback
            private set
        @Volatile var lanEntry = lanEntry
            private set
        /** This controller draws the virtual desktop itself and needs no video while it shows. */
        @Volatile var localHome: Boolean = false
        @Volatile var wantsAudio: Boolean = false
        @Volatile var audioCodec: String = "opus"
        @Volatile private var lastLockTouch = SystemClock.elapsedRealtime()

        fun touchLock(): Boolean {
            if (unlockGrant.isEmpty()) return lock.isActive(deviceId, unlockGrant)
            val now = SystemClock.elapsedRealtime()
            if (now - lastLockTouch < LOCK_TOUCH_INTERVAL_MS) return lock.isActive(deviceId, unlockGrant)
            lastLockTouch = now
            return lock.touch(deviceId, unlockGrant)
        }
        val id = UUID.randomUUID().toString()
        lateinit var startAudit: Future<*>
        // Same-Wi-Fi sessions connect directly via local ICE host candidates; cross-network Tailscale
        // sessions automatically include public STUN to probe a direct UDP path in the background.
        val iceServers get() = rtcTransport.iceServers(crossNetwork = remoteLoopback)
        @Volatile var closed = false
            private set
        @Volatile private var trafficStopped = false
        val acceptsTraffic get() = !closed && !trafficStopped
        fun canUseSession() = running && acceptsTraffic &&
            (lanEntry?.let { lan.get() === it } != false) && lock.isActive(deviceId, unlockGrant)

        fun stopTraffic() {
            trafficStopped = true
            inputExecutor.shutdownNow()
            fallbackVideo.get()?.outbound?.close()
        }

        @Volatile var directVideo = false
            private set
        @Volatile var probeVideoUntil = 0L
            private set
        @Volatile var lastDirectActivity = 0L
        private var detachedAt = 0L
        private var lastHttpActivity: Long? = null // Guarded by sessionLock.
        var lastRtcId = 0 // Guarded by sessionLock.
        @Volatile var rtcAttempt: RtcAttempt? = null
        val rtc get() = rtcAttempt?.link
        val connectedAtMs = System.currentTimeMillis()
        @Volatile var loggedRoute = if (remoteLoopback) Route.TAILSCALE else Route.LAN
        /** The names of the apps that came to the front while this controller was connected, in order. */
        val appsUsed: MutableSet<String> = java.util.Collections.synchronizedSet(LinkedHashSet())
        private val fallbackVideo = AtomicReference<WsConnection?>()
        private val inputExecutor = ThreadPoolExecutor(
            1, 1, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(64),
            { task -> Thread(task, "remote-ws-input").apply { isDaemon = true } },
        )
        private val pendingMove = AtomicReference<JSONObject?>(null)

        // Called under sessionLock. The caller closes the replaced socket after releasing the lock.
        fun moveRoute(viaTailnet: Boolean, entry: LanListener?): WsConnection? {
            val previous = fallbackVideo.getAndSet(null)
            remoteLoopback = viaTailnet
            lanEntry = entry
            return previous
        }

        fun replaceControl(connection: WsConnection, migrated: Boolean): WsConnection? {
            connection.enqueueText(authReply(migrated))
            val previous = control
            control = connection
            detachedAt = 0
            lastHttpActivity = null
            return previous
        }

        fun sameRoute(viaTailnet: Boolean, entry: LanListener?) = remoteLoopback == viaTailnet && lanEntry === entry

        fun matches(token: String, grant: String, viaTailnet: Boolean, lanEntry: LanListener?) =
            this.token == token && unlockGrant == grant && sameRoute(viaTailnet, lanEntry)

        fun noteHttpActivity() {
            if (control == null) lastHttpActivity = SystemClock.elapsedRealtime()
        }

        fun isHttpOnly() = control == null && rtc?.ready != true && hasRecentHttpActivity(SystemClock.elapsedRealtime())

        private fun hasRecentHttpActivity(now: Long) = lastHttpActivity?.let { now - it < HTTP_SESSION_IDLE_MS } == true

        private fun hasRecentDirectActivity(now: Long) =
            rtc?.ready == true && now - maxOf(detachedAt, lastDirectActivity) < SESSION_RECONNECT_MS

        fun hasLiveConnection(now: Long) = control != null || hasRecentHttpActivity(now) || hasRecentDirectActivity(now)

        fun canResume(now: Long) = hasLiveConnection(now) || detachedAt != 0L && now - detachedAt < SESSION_RECONNECT_MS

        fun ownsControl(connection: WsConnection) = control === connection

        fun authReply(migrated: Boolean = false): String = JSONObject().put("type", "auth_ok")
            .apply { if (migrated) put("mediaRebind", true) }
            .put("session", id)
            .put("engineRecovering", engineRecovering.get())
            .apply { if (engineRecovering.get()) engineRecoveryReason()?.let { put("engineReason", it) } }
            .put("iceServers", JSONArray(iceServers)).toString()

        fun detachControl(connection: WsConnection, reconnecting: Boolean): Boolean {
            val detached = synchronized(sessionLock) {
                if (control !== connection) return false
                control = null
                if (acceptsTraffic && (reconnecting || rtc?.ready == true)) {
                    detachedAt = SystemClock.elapsedRealtime()
                    return false
                }
                detachResources()
            } ?: return false
            closeResources(detached)
            return true
        }

        fun expireIfIdle(): Boolean {
            val detached = synchronized(sessionLock) {
                val now = SystemClock.elapsedRealtime()
                if (canResume(now)) return false
                detachResources()
            } ?: return false
            closeResources(detached)
            return true
        }

        fun enqueueText(text: String) {
            if (!acceptsTraffic) return
            val socket = control
            if (socket != null && !socket.closed) socket.enqueueText(text)
            else rtc?.sendControl(text)
        }

        fun setVideoRoute(route: String) {
            when (route) {
                "ws" -> {
                    if (!directVideo && probeVideoUntil == 0L) return
                    directVideo = false
                    probeVideoUntil = 0
                }
                "probe" -> {
                    if (rtc?.ready != true || directVideo) return
                    probeVideoUntil = SystemClock.elapsedRealtime() + VIDEO_PROBE_MS
                }
                "rtc" -> {
                    if (rtc?.ready != true || probeVideoUntil == 0L) return
                    directVideo = true
                    probeVideoUntil = 0
                }
                else -> return
            }
            requestKeyFrame()
            notifyActiveControllers()
        }

        /** Whether this viewer has a picture of the screen; until then it gets the latest frame as one. */
        @Volatile var pictureShown = false

        fun attachVideo(connection: WsConnection, entry: LanListener?): Boolean {
            val previous = synchronized(sessionLock) {
                // A migration may have finished after the token and session lookup.
                if (!running || !acceptsTraffic || lanEntry !== entry) return false
                fallbackVideo.getAndSet(connection)
            }
            previous?.close()
            if (wantsH264 && !pictureShown) sendLatestPicture(connection)
            return true
        }

        /** The video encoder can take half a second to start: show what the screen looks like meanwhile. */
        private fun sendLatestPicture(connection: WsConnection) {
            runCatching {
                workers.execute {
                    if (pictureShown || fallbackVideo.get() !== connection || !canUseSession()) return@execute
                    val frame = runCatching { bridge.call(JSONObject().put("op", "frame").put("captured", true)) }.getOrNull() ?: return@execute
                    val jpeg = frame.payload
                    if (jpeg == null || !frame.json.optBoolean("ok") || !policyIsCurrent() ||
                        pictureShown || fallbackVideo.get() !== connection || !canUseSession()) return@execute
                    val packet = ByteArray(9 + jpeg.size)
                    packet[0] = 0x01
                    ByteBuffer.wrap(packet, 1, 8).putLong(frame.json.optLong("frameAt"))
                    System.arraycopy(jpeg, 0, packet, 9, jpeg.size)
                    connection.outbound.offerJpeg(packet)
                }
            }
        }

        fun detachVideo(connection: WsConnection) {
            fallbackVideo.compareAndSet(connection, null)
        }

        fun offerJpeg(bytes: ByteArray) {
            if (canUseSession()) fallbackVideo.get()?.outbound?.offerJpeg(bytes)
        }

        fun offerH264(bytes: ByteArray, keyFrame: Boolean): OutboundQueue.Offer =
            fallbackVideo.get()?.outbound?.offerH264(bytes, keyFrame) ?: OutboundQueue.Offer.DROPPED

        fun offerAudio(bytes: ByteArray): OutboundQueue.Offer =
            fallbackVideo.get()?.outbound?.offerAudio(bytes) ?: OutboundQueue.Offer.DROPPED

        /** Input from one viewer runs on one thread, so presses, keys and text keep their order. */
        fun submitInput(type: String, msg: JSONObject) {
            if (!canUseSession()) return
            val isMove = type == "touch" && msg.optInt("action", -1) == 2
            if (isMove && pendingMove.getAndSet(msg) != null) return // newest move wins
            runCatching {
                inputExecutor.execute {
                    if (isMove) {
                        val latest = pendingMove.getAndSet(null) ?: return@execute
                        runInput(this, type, latest)
                    } else {
                        runInput(this, type, msg)
                    }
                }
            }.onFailure { if (isMove) pendingMove.set(null) }
        }

        fun clearRtc(expected: RtcAttempt) {
            val link = synchronized(sessionLock) {
                if (rtcAttempt !== expected) return
                rtc.also { rtcAttempt = null }
            }
            setVideoRoute("ws")
            if (link != null) {
                link.close()
                if (wantsH264) requestKeyFrame()
                notifyActiveControllers()
            }
        }

        /** Small replies go over the direct channel when there is one, which keeps round-trip times honest. */
        fun sendReliable(text: String) {
            val link = rtc
            if (link != null && link.ready) link.sendControl(text) else enqueueText(text)
        }

        fun closeWithCode(code: Int, reason: String) {
            val detached = synchronized(sessionLock) { detachResources() } ?: return
            closeResources(detached, code, reason)
        }

        override fun close() {
            val detached = synchronized(sessionLock) { detachResources() } ?: return
            closeResources(detached)
        }

        // Called under sessionLock. Neither native teardown nor audit I/O may hold the admission lock.
        private fun detachResources(): SessionResources? {
            if (closed) return null
            stopTraffic()
            closed = true
            val detached = SessionResources(control, fallbackVideo.getAndSet(null), rtc)
            control = null
            rtcAttempt = null
            if (wsSessions.remove(this)) {
                if (wsSessions.isEmpty()) {
                    quality.reset()
                    // The owner gets their own keyboard back as soon as no controller types on the phone.
                    sessionEvents.execute {
                        if (wsSessions.isEmpty()) runCatching { bridge.call("release_keyboard") }
                    }
                }
                val durationMs = (System.currentTimeMillis() - connectedAtMs).coerceAtLeast(0L)
                sessionEvents.execute {
                    val apps = synchronized(appsUsed) { appsUsed.toList() }
                    runCatching {
                        log.append(ConnectionLog.Type.SESSION_END, JSONObject().put("session", id)
                            .put("device", JSONObject().put("id", deviceId).put("name", deviceName))
                            .put("startedAt", connectedAtMs).put("durationMs", durationMs)
                            .put("apps", JSONArray(apps)))
                    }.onFailure { Log.w("DDRemote", "Could not record the end of the controller session", it) }
                    SecurityAlerts.controllerDisconnected(context, id, deviceName, durationMs, apps)
                }
            }
            return detached
        }

        private fun closeResources(detached: SessionResources, code: Int? = null, reason: String = "") {
            detached.video?.close()
            if (code != null) {
                // A detached viewer may have only the RTC channel available to receive the reason.
                runCatching { detached.rtc?.sendControl(when (code) {
                    CLOSE_ENDED_BY_PHONE -> """{"type":"ended_by_phone"}"""
                    CLOSE_LOCKED -> """{"type":"locked"}"""
                    CLOSE_TAKEN_OVER -> JSONObject().put("type", "taken_over").put("by", reason.substringAfter('|', "")).toString()
                    else -> """{"type":"error","error":"not_authorized"}"""
                }) }
                detached.rtc?.close()
                detached.control?.let { connection ->
                    networkHandler.postDelayed({ connection.close() }, 500L)
                    connection.closeWithCode(code, reason)
                }
            } else {
                detached.rtc?.close()
                detached.control?.close()
            }
        }
    }

    private class SessionResources(val control: WsConnection?, val video: WsConnection?, val rtc: RtcLink?)

    private inner class WsConnection(
        private val socket: SSLSocket,
        private val output: BufferedOutputStream,
    ) : AutoCloseable {
        private val stopped = AtomicBoolean(false)
        val closed get() = stopped.get()
        val outbound = OutboundQueue()

        fun startWriter(name: String) {
            Thread({
                try {
                    while (!closed) {
                        val next = outbound.take() ?: break
                        writeFrame(next.opcode, next.payload)
                    }
                } catch (_: Exception) {
                    // The connection is closed below, also when a stalled queue is cleared.
                } finally {
                    close()
                }
            }, name).apply { isDaemon = true; start() }
        }

        fun enqueueText(text: String) {
            enqueueControl(WS_OP_TEXT, text.toByteArray(Charsets.UTF_8))
        }

        fun enqueuePong(payload: ByteArray) {
            enqueueControl(WS_OP_PONG, payload)
        }

        private fun enqueueControl(opcode: Int, payload: ByteArray) {
            if (outbound.offerControl(opcode, payload) == OutboundQueue.Offer.OVERFLOW) {
                runCatching { handshakeDeadlines.execute { close() } }
                    .onFailure { close() }
            }
        }

        fun closeWithCode(code: Int, reason: String) {
            if (closed) return
            val reasonBytes = reason.toByteArray(Charsets.UTF_8)
            val payload = ByteArray(2 + reasonBytes.size)
            payload[0] = ((code ushr 8) and 0xFF).toByte()
            payload[1] = (code and 0xFF).toByte()
            System.arraycopy(reasonBytes, 0, payload, 2, reasonBytes.size)
            runCatching { writeFrame(WS_OP_CLOSE, payload) }
            close()
        }

        @Synchronized
        private fun writeFrame(opcode: Int, payload: ByteArray) {
            if (closed) return
            output.write(0x80 or (opcode and 0x0F))
            when {
                payload.size < 126 -> output.write(payload.size)
                payload.size <= 65_535 -> {
                    output.write(126)
                    output.write((payload.size ushr 8) and 0xFF)
                    output.write(payload.size and 0xFF)
                }
                else -> {
                    output.write(127)
                    val lenBytes = ByteArray(8)
                    ByteBuffer.wrap(lenBytes).putLong(payload.size.toLong())
                    output.write(lenBytes)
                }
            }
            output.write(payload)
            output.flush()
        }

        override fun close() {
            if (!stopped.compareAndSet(false, true)) return
            outbound.close()
            runCatching { socket.close() }
        }
    }

    companion object {
        /** The rest of the shell engine's diagnostic events belong to the phone owner. */
        internal fun controllerStreamState(raw: String): JSONObject? =
            runCatching { JSONObject(raw) }.getOrNull()?.takeIf {
                it.optString("type") == "audio_state" || it.optString("type") == "video_config"
            }

        /** The WebSocket close code for a connection the phone's owner ended; the controller does not reconnect by itself. */
        const val CLOSE_ENDED_BY_PHONE = 4003
        /** The phone has an access password and this controller has not given it, or it was just changed. */
        const val CLOSE_LOCKED = 4004
        /** Another controller is using the phone; this one may take over when its owner chooses to. */
        const val CLOSE_IN_USE = 4005
        /** Another controller took over the phone; this one does not reconnect by itself. */
        const val CLOSE_TAKEN_OVER = 4006
        private const val CLOSE_RECONNECTING = 4010
        /** Screen access and shared session state must belong to the controller shown to the phone owner. */
        private val ACCOUNTLESS_KEY = Regex("nodekey:[0-9a-f]{64}")
        private val SESSION_REQUIRED = setOf("/api/frame", "/api/tasks", "/api/launch", "/api/tap", "/api/touch",
            "/api/swipe", "/api/key", "/api/text", "/api/wallpaper")
        private const val HTTP_SESSION_IDLE_MS = 6_000L
        private const val SESSION_RECONNECT_MS = 20_000L

        /** A close reason carrying a device name after `|`, cut to fit the WebSocket's 123-byte limit. */
        internal fun closeReason(kind: String, name: String): String {
            val out = StringBuilder(kind).append('|')
            var bytes = out.length
            var i = 0
            while (i < name.length) {
                val cp = name.codePointAt(i)
                val chars = Character.toChars(cp)
                val size = String(chars).toByteArray(Charsets.UTF_8).size
                if (bytes + size > 120) break
                out.append(chars)
                bytes += size
                i += Character.charCount(cp)
            }
            return out.toString()
        }
        /** Grace window before releasing an idle virtual display after the last controller disconnects. */
        const val DEFAULT_IDLE_DISPLAY_RELEASE_MS = 30_000L
        private const val NETWORK_SETTLE_MS = 500L
        private const val VIDEO_PROBE_MS = 6_000L
        private const val WS_AUTH_TIMEOUT_MS = 10_000
        private const val BRIDGE_HEADER_BYTES = 48
        private const val BRIDGE_AUTH_TIMEOUT_MS = 500
        private const val MAX_PENDING_HANDSHAKES = 16
        private const val HANDSHAKE_TIMEOUT_SECONDS = 10L
        private const val TLS_HANDSHAKE_TIMEOUT_MS = 12_000
        private const val UNAUTH_KEEPALIVE_TIMEOUT_MS = 6_000
        private const val MAX_PREAUTH_KEEPALIVE_REQUESTS = 16
        private const val VIDEO_IDLE_TIMEOUT_MS = 30_000
        private const val RESYNC_KEYFRAME_COOLDOWN_MS = 850L
        private const val LOCK_TOUCH_INTERVAL_MS = 30_000L
        private val USER_ACTIVITY_WS_TYPES = setOf(
            "touch", "tap", "swipe", "scroll", "text", "compose", "key", "keyev", "launch", "display", "wallpaper", "wallpaper_remove",
            "audio",
        )
        private const val AUTH_FAIL_LOG_INTERVAL_MS = 10_000L
        private const val LEAK_LOG_INTERVAL_MS = 15_000L
        private const val MAX_CONNECTIONS_PER_IP = 16
        private const val MAX_CONNECTIONS_LOOPBACK = 48
        private const val PAIR_WINDOW_MS = 60_000L
        private const val MAX_PAIR_PER_MIN_LAN = 12
        private const val MAX_PAIR_PER_MIN_LOOPBACK = 24
        const val PORT = 47820
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        private const val WS_OP_TEXT = 0x1
        private val MEDIA_PING = "ping".toByteArray(Charsets.UTF_8)
        private const val WS_OP_CLOSE = 0x8
        private const val WS_OP_PING = 0x9
        private const val WS_OP_PONG = 0xA
    }
}
