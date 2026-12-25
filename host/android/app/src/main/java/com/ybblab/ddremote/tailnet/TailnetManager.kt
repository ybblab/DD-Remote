// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.tailnet

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.ybblab.ddremote.vault.KeystoreVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.net.NetworkInterface
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import kotlin.concurrent.thread

/** What the embedded Tailscale node is doing, as the app shows it. */
data class TailnetState(
    val status: Status = Status.OFF,
    val loginUrl: String? = null,
    val addresses: List<String> = emptyList(),
    val dnsName: String = "",
    val account: String = "",
    val tailnet: String = "",
    val online: Boolean = false,
    val tagged: Boolean = false,
    val message: String = "",
    val connection: String? = null,
) {
    enum class Status { OFF, UNAVAILABLE, STARTING, NEEDS_LOGIN, NEEDS_APPROVAL, RUNNING, ERROR }
    val address: String? get() = addresses.firstOrNull { it.startsWith("100.") }
    val accountSummary: String
        get() = when {
            account.isNotEmpty() && tailnet.isNotEmpty() && !account.equals(tailnet, ignoreCase = true) -> "$account · $tailnet"
            account.isNotEmpty() -> account
            else -> tailnet
        }
}

/** Turns one line of the helper's output into the next state. Unknown or broken lines change nothing. */
internal fun TailnetState.after(line: String): TailnetState {
    val event = runCatching { JSONObject(line) }.getOrNull() ?: return this
    return when (event.optString("type")) {
        "state" -> when (event.optString("state")) {
            "NeedsLogin" -> copy(status = TailnetState.Status.NEEDS_LOGIN, message = "")
            "NeedsMachineAuth" -> copy(status = TailnetState.Status.NEEDS_APPROVAL, loginUrl = null, message = "")
            "Running" -> if (status == TailnetState.Status.RUNNING) this else copy(status = TailnetState.Status.STARTING, loginUrl = null)
            "Starting", "NoState" -> if (status == TailnetState.Status.RUNNING) this else copy(status = TailnetState.Status.STARTING)
            else -> this
        }
        "login" -> copy(status = TailnetState.Status.NEEDS_LOGIN, loginUrl = event.optString("url").takeIf { it.startsWith("https://") })
        "up" -> {
            val ips = event.optJSONArray("ips")
            copy(
                status = TailnetState.Status.RUNNING,
                loginUrl = null,
                addresses = List(ips?.length() ?: 0) { ips!!.getString(it) },
                dnsName = event.optString("dns").trimEnd('.'),
                account = event.optString("account").trim(),
                tailnet = event.optString("tailnet").trim(),
                online = if (event.has("online")) event.optBoolean("online", true) else true,
                tagged = event.optBoolean("tagged", false),
                message = "",
                connection = event.optString("connection").takeIf { it.startsWith("tc") },
            )
        }
        "status" -> {
            if (status != TailnetState.Status.RUNNING) return this
            val ips = event.optJSONArray("ips")
            copy(
                addresses = if (ips != null) List(ips.length()) { ips.getString(it) } else addresses,
                dnsName = event.optString("dns").trimEnd('.').ifEmpty { dnsName },
                account = event.optString("account").trim().ifEmpty { account },
                tailnet = event.optString("tailnet").trim().ifEmpty { tailnet },
                online = if (event.has("online")) event.optBoolean("online", online) else online,
                tagged = if (event.has("tagged")) event.optBoolean("tagged", tagged) else tagged,
            )
        }
        "error" -> copy(status = TailnetState.Status.ERROR, message = event.optString("message").take(200))
        else -> this
    }
}

/**
 * Runs Tailscale inside the app, in user space: no VPN permission, no Tailscale app. The helper is a small
 * native program we ship (see tsnet-helper); it joins the owner's tailnet and forwards the tailnet port to this
 * app's server, which still wants the pairing token. Signing in is a link the owner opens once.
 */
class TailnetManager(
    private val context: Context,
    private val bridgeSecret: ByteArray,
    private val accountlessKeys: (() -> List<String>)? = null,
) {
    private val accountless = accountlessKeys != null
    private val setting = if (accountless) "accountless_enabled" else KEY_ENABLED
    private val stateDir = if (accountless) "accountless" else "tailnet"
    private val prefs = context.getSharedPreferences("remote_settings", Context.MODE_PRIVATE)
    private val helper get() = File(context.applicationInfo.nativeLibraryDir, "libtsnet.so")
    private val _state = MutableStateFlow(TailnetState(if (helper.canExecute()) TailnetState.Status.OFF else TailnetState.Status.UNAVAILABLE))
    val state: StateFlow<TailnetState> = _state.asStateFlow()
    internal val invitations = TailcatInvitations()
    private val invitationClock = Handler(Looper.getMainLooper())
    private val expireInvitation = Runnable { cancelPairingInvitation(expired = true) }
    @Volatile private var process: Process? = null
    @Volatile private var wanted = false
    private var nextStartAt = 0L

    /** The owner's choice; the node runs only while this is on. */
    var enabled: Boolean
        get() = prefs.getBoolean(setting, false)
        set(value) {
            prefs.edit().putBoolean(setting, value).apply()
            if (!value) stop() else if (!accountless) start()
        }

    val available: Boolean get() = helper.canExecute()

    /** Called when someone else's device in the tailnet (or a tagged server) reached the port and was turned away. */
    @Volatile var onPeerRejected: (() -> Unit)? = null

    /**
     * The 32-byte key the helper seals its Tailscale state (node and machine keys, login) with. It is kept on disk
     * only sealed by [KeystoreVault]; when that cannot be opened (the app was reinstalled, the files came from
     * another phone) a new key replaces it and the helper, unable to read the old state, signs in again.
     */
    private val stateKey: ByteArray by lazy {
        val vaultDir = File(context.noBackupFilesDir, "vault")
        val keyName = if (accountless) "accountless-state" else STATE_KEY_NAME
        val vault = KeystoreVault(vaultDir, keyName)
        val file = File(vaultDir, "$keyName.sealed")
        runCatching { vault.open(file.readBytes()).takeIf { it.size == 32 } }.getOrNull() ?: ByteArray(32).also { raw ->
            SecureRandom().nextBytes(raw)
            vaultDir.mkdirs()
            val temporary = File.createTempFile("$keyName-", ".tmp", vaultDir)
            try {
                temporary.writeBytes(vault.seal(raw))
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temporary.delete()
            }
        }
    }

    @Synchronized fun start(localServer: String = "127.0.0.1:47820") {
        if (!available) { _state.value = TailnetState(TailnetState.Status.UNAVAILABLE); return }
        if (!enabled || process?.isAlive == true) return
        val stateKey = try {
            stateKey
        } catch (error: Exception) {
            Log.w(TAG, "could not open the state key", error)
            _state.value = TailnetState(TailnetState.Status.ERROR, message = error.javaClass.simpleName)
            return
        }
        wanted = true
        nextStartAt = SystemClock.elapsedRealtime() + RESTART_DELAY_MS
        _state.value = TailnetState(TailnetState.Status.STARTING)
        val dir = File(context.filesDir, stateDir).apply { mkdirs() }
        publishInterfaces(dir) // the helper reads this file as soon as it starts
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val defaultRoute = connectivity?.activeNetwork?.let { connectivity.getLinkProperties(it)?.interfaceName }.orEmpty()
        val child = try {
            val command = mutableListOf(
                helper.absolutePath, "-dir", dir.absolutePath, "-hostname", deviceName(), "-forward", localServer,
                "-default-interface", defaultRoute,
            )
            if (accountless) command.add("-accountless")
            ProcessBuilder(command)
                .redirectError(File("/dev/null"))
                .start()
        } catch (error: Exception) {
            Log.w(TAG, "could not start the helper", error)
            _state.value = TailnetState(TailnetState.Status.ERROR, message = error.javaClass.simpleName)
            return
        }
        // An existing network callback must not send a network command before init.
        synchronized(publishLock) {
            process = child
            rebindRequest.started(SystemClock.elapsedRealtime())
            // The first line, over stdin (never argv): the key that seals the helper's Tailscale state, and the
            // per-process bridge secret so RemoteHttpServer rejects other local apps.
            tellHelper(
                JSONObject().put("cmd", "init")
                    .put("stateKey", stateKey.hex())
                    .put("secret", bridgeSecret.hex())
                    .toString(),
            )
        }
        syncAllowedControllers()
        // Re-read after spawning in case a registered callback ran while there was no helper.
        refreshNetwork(dir, connectivity)
        watchNetwork(dir)
        thread(name = "tailnet-interfaces", isDaemon = true) {
            while (process === child && child.isAlive) {
                Thread.sleep(INTERFACE_POLL_MS)
                if (process !== child || !child.isAlive) break
                if (synchronized(publishLock) { rebindRequest.pending }) {
                    // A Doze exit may precede the route callback, or the callback may never arrive.
                    refreshNetwork(dir, connectivity)
                } else {
                    publishInterfaces(dir)
                }
            }
        }
        thread(name = "tailnet-reader", isDaemon = true) {
            var rebinding = false
            var rebindReason = ""
            try {
                child.inputStream.bufferedReader().forEachLine { line ->
                    synchronized(this) {
                        if (process !== child) return@forEachLine
                        if (accountless && line.contains("\"rebind\"")) {
                            val event = runCatching { JSONObject(line) }.getOrNull()
                            if (event?.optString("type") == "rebind") {
                                rebinding = true
                                rebindReason = event.optString("reason")
                                return@forEachLine
                            }
                        }
                        if (accountless && line.contains("\"invite_")) {
                            val event = runCatching { JSONObject(line) }.getOrNull()
                            when (event?.optString("type")) {
                                "invite_stage" -> invitations.stage(event.optString("id"), event.optString("stage"))
                                "invite_ready" -> {
                                    invitations.ready(
                                        event.optString("id"),
                                        event.optString("connection"),
                                        event.optLong("altRegion", 0L),
                                    )
                                    Log.i(TAG, "invite ready ${formatInviteMetrics(event.optJSONObject("metrics"))}")
                                }
                                "invite_error" -> {
                                    invitations.fail(event.optString("id"))
                                    Log.w(TAG, "invite error reason=${event.optString("reason")} ${formatInviteMetrics(event.optJSONObject("metrics"))}")
                                }
                                "invite_alt_error" -> Log.w(
                                    TAG,
                                    "invite backup relay skipped region=${event.optLong("regionId")} reason=${event.optString("reason")}",
                                )
                                "invite_peer" -> Log.i(
                                    TAG,
                                    "invite peer region=${event.optLong("regionId")}(${event.optString("regionCode")}) " +
                                        "backup=${event.optBoolean("isBackup")} sinceReadyMs=${event.optLong("sinceReadyMs")}",
                                )
                            }
                            return@forEachLine
                        }
                        if (accountless && line.contains("\"diag\"")) {
                            val event = runCatching { JSONObject(line) }.getOrNull()
                            if (event?.optString("type") == "diag") {
                                Log.i(TAG, "tailcat: ${event.optString("msg").take(220)}")
                                return@forEachLine
                            }
                        }
                        if (line.contains("\"peer_rejected\"")) onPeerRejected?.invoke()
                        _state.value = _state.value.after(line)
                    }
                }
            } catch (error: Exception) {
                if (process === child) Log.w(TAG, "could not read from the helper", error)
            }
            val restartDelay = if (rebinding) 0L else RESTART_DELAY_MS
            synchronized(this) {
                if (process !== child) return@thread
                child.destroy()
                process = null
                val activeInvite = invitations.view.value.phase in ACTIVE_INVITE_PHASES
                if (activeInvite) {
                    val reason = if (rebinding && rebindReason == "network_changed") {
                        TailcatInvitations.CancelReason.NETWORK_CHANGED
                    } else TailcatInvitations.CancelReason.FAILED
                    invitations.cancel(TailcatInvitations.Phase.UNAVAILABLE, reason)
                }
                nextStartAt = SystemClock.elapsedRealtime() + restartDelay
                _state.value = if (rebinding) TailnetState(TailnetState.Status.STARTING)
                else TailnetState(TailnetState.Status.ERROR, message = "stopped")
            }
            if (restartDelay > 0) Thread.sleep(restartDelay)
            maintainConnection(localServer)
        }
    }

    @Synchronized internal fun syncAllowedControllers() {
        val keys = accountlessKeys?.invoke() ?: return
        tellHelper(JSONObject().put("cmd", "allow").put("keys", org.json.JSONArray(keys)).toString())
    }

    @Synchronized
    internal fun startPairingInvitation(pin: String) {
        if (!accountless || !enabled || _state.value.status != TailnetState.Status.RUNNING || pin.isEmpty()) {
            invitations.cancel(TailcatInvitations.Phase.UNAVAILABLE, TailcatInvitations.CancelReason.FAILED)
            return
        }
        val id = invitations.begin(pin)
        invitationClock.removeCallbacks(expireInvitation)
        invitationClock.postDelayed(expireInvitation, TailcatInvitations.LIFETIME_MS)
        tellHelper(JSONObject().put("cmd", "invite").put("invite", id).toString())
    }

    @Synchronized
    internal fun cancelPairingInvitation(keepReceipt: Boolean = false, expired: Boolean = false) {
        val current = invitations.view.value
        val phase = current.phase
        if (keepReceipt && phase == TailcatInvitations.Phase.COMPLETE) {
            // Stop the ephemeral WireGuard pairing listener immediately once pairing succeeded, while keeping UI receipt briefly.
            if (accountless) tellHelper(JSONObject().put("cmd", "cancel_invite").toString())
            return
        }
        invitationClock.removeCallbacks(expireInvitation)
        invitations.cancel(
            if (expired) when (phase) {
                TailcatInvitations.Phase.COMPLETE -> TailcatInvitations.Phase.IDLE
                TailcatInvitations.Phase.UNAVAILABLE -> phase
                else -> TailcatInvitations.Phase.EXPIRED
            } else TailcatInvitations.Phase.IDLE,
            reason = if (expired && phase == TailcatInvitations.Phase.UNAVAILABLE) current.reason
            else TailcatInvitations.CancelReason.NONE,
        )
        if (accountless) tellHelper(JSONObject().put("cmd", "cancel_invite").toString())
    }

    /** Also covers a helper that failed to spawn and never had a reader to schedule a restart. */
    @Synchronized internal fun maintainConnection(localServer: String = "127.0.0.1:47820") {
        if (wanted && enabled && process?.isAlive != true && SystemClock.elapsedRealtime() >= nextStartAt) start(localServer)
    }

    @Synchronized fun stop() {
        wanted = false
        invitationClock.removeCallbacks(expireInvitation)
        invitations.cancel()
        unwatchNetwork()
        val child = process ?: run {
            _state.value = TailnetState(if (available) TailnetState.Status.OFF else TailnetState.Status.UNAVAILABLE)
            return
        }
        process = null
        terminateProcess(child)
        _state.value = TailnetState(TailnetState.Status.OFF)
    }

    private fun terminateProcess(child: Process) {
        runCatching { child.outputStream.close() } // the helper exits when its stdin closes
        runCatching { child.destroy() }
        thread(name = "tailnet-reap", isDaemon = true) {
            if (runCatching { !child.waitFor(1_000L, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrDefault(false)) {
                runCatching { child.destroyForcibly() }
            }
        }
    }

    /**
     * Signs this phone out of its tailnet (it leaves the account) and starts again with a fresh login, so the
     * owner can sign in with the account the controllers use.
     */
    fun signOut() {
        val child: Process?
        synchronized(this) {
            wanted = false
            unwatchNetwork()
            child = process
            process = null
        }
        _state.value = TailnetState(TailnetState.Status.STARTING)
        thread(name = "tailnet-sign-out", isDaemon = true) {
            if (child != null) {
                runCatching {
                    child.outputStream.write("{\"cmd\":\"logout\"}\n".toByteArray())
                    child.outputStream.flush()
                }
                runCatching { child.waitFor(LOGOUT_WAIT_S, java.util.concurrent.TimeUnit.SECONDS) }
                runCatching { child.destroy() }
                if (runCatching { !child.waitFor(1_000L, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrDefault(false)) {
                    runCatching { child.destroyForcibly() }
                }
            }
            File(context.filesDir, stateDir).deleteRecursively()
            lastInterfaces = ""
            synchronized(this) {
                if (enabled) start() else _state.value = TailnetState(TailnetState.Status.OFF)
            }
        }
    }

    /**
     * Android hides the interface list from native code, so we write it for the helper: name, index, MTU, up,
     * and every address with its prefix length. Rewritten only when it changes.
     */
    private var lastInterfaces = ""
    private var defaultInterface = ""
    private val rebindRequest = RebindRequest()
    @Volatile private var networkBlocked = false
    private val publishLock = Any()
    private fun publishInterfaces(
        dir: File,
        route: String? = null,
        force: Boolean = false,
        forceRebind: Boolean = false,
    ): Unit = synchronized(publishLock) {
        val routeChanged = route != null && route != defaultInterface
        if (route != null) defaultInterface = route
        val interfacesChanged = runCatching {
            val entries = org.json.JSONArray()
            val all = NetworkInterface.getNetworkInterfaces() ?: return@runCatching false
            for (nif in all) {
                val addrs = org.json.JSONArray()
                nif.interfaceAddresses.forEach { a ->
                    val host = a.address.hostAddress?.substringBefore('%') ?: return@forEach
                    addrs.put("$host/${a.networkPrefixLength}")
                }
                entries.put(
                    JSONObject().put("name", nif.name).put("index", nif.index).put("mtu", nif.mtu.coerceAtLeast(576))
                        .put("up", nif.isUp).put("loopback", nif.isLoopback).put("addrs", addrs),
                )
            }
            val text = entries.toString()
            if (text == lastInterfaces) return@runCatching false
            val snapshot = File(dir, "interfaces.json.tmp").apply { writeText(text) }
            if (!snapshot.renameTo(File(dir, "interfaces.json"))) return@runCatching false
            lastInterfaces = text
            true
        }.getOrDefault(false)
        val now = SystemClock.elapsedRealtime()
        if (forceRebind) rebindRequest.request()
        val rebind = rebindRequest.ready(now, defaultInterface, networkBlocked)
        if (routeChanged || interfacesChanged || force || rebind) {
            val cmd = JSONObject().put("cmd", "network").put("defaultInterface", defaultInterface)
            if (rebind) cmd.put("rebind", true)
            if (tellHelper(cmd.toString()) && rebind) rebindRequest.sent(now)
        }
    }

    /** After Doze or a long sleep the helper's sockets can be stale although no network callback ran. */
    fun networkMayHaveChanged(forceRebind: Boolean = true) {
        if (process?.isAlive != true) return
        refreshNetwork(
            File(context.filesDir, stateDir),
            context.getSystemService(ConnectivityManager::class.java),
            forceRebind = forceRebind,
        )
    }

    private fun refreshNetwork(dir: File, connectivity: ConnectivityManager?, forceRebind: Boolean = false) {
        val route = runCatching {
            connectivity?.activeNetwork?.let { connectivity.getLinkProperties(it)?.interfaceName }
        }.getOrNull().orEmpty()
        publishInterfaces(dir, route, force = true, forceRebind = forceRebind)
    }

    private fun tellHelper(line: String): Boolean {
        val child = process ?: return false
        return synchronized(child) {
            runCatching {
                child.outputStream.write((line + "\n").toByteArray())
                child.outputStream.flush()
            }.isSuccess
        }
    }

    /**
     * Wi-Fi to mobile data and back: Android tells the app, not the helper, so publish the new interfaces and
     * tell the helper right away; otherwise it notices only on its own slow poll and the tunnel stalls meanwhile.
     */
    @Volatile private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private fun watchNetwork(dir: File) {
        if (networkCallback != null) return
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var lastNetwork: Network? = null

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                if (networkCallback !== this) return
                val switched = lastNetwork != network
                val routeHandoff = lastNetwork != null && lastNetwork != network
                if (switched) networkBlocked = false
                lastNetwork = network
                publishInterfaces(
                    dir,
                    linkProperties.interfaceName.orEmpty(),
                    force = switched,
                    forceRebind = routeHandoff && !accountless,
                )
                if (switched) thread(isDaemon = true) {
                    Thread.sleep(NETWORK_SETTLE_MS)
                    if (networkCallback === this) publishInterfaces(dir)
                }
            }

            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                if (networkCallback !== this || lastNetwork != network) return
                val wasBlocked = networkBlocked
                networkBlocked = blocked
                if (wasBlocked && !blocked) {
                    refreshNetwork(dir, connectivity, forceRebind = true)
                }
            }

            override fun onLost(network: Network) {
                if (networkCallback !== this || lastNetwork != network) return
                lastNetwork = null
                networkBlocked = false
                // Even a return to the same interface and IP can leave stale sockets.
                publishInterfaces(dir, "", force = true, forceRebind = true)
            }
        }
        networkCallback = callback
        if (runCatching { connectivity.registerDefaultNetworkCallback(callback) }.isFailure) networkCallback = null
    }

    private fun unwatchNetwork() {
        val callback = networkCallback ?: return
        networkCallback = null
        networkBlocked = false
        runCatching { context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback) }
    }

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

    private fun deviceName(): String {
        val model = Build.MODEL.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(30)
        return if (model.isEmpty()) "dd-remote-phone" else "dd-remote-$model"
    }

    private fun formatInviteMetrics(metrics: JSONObject?): String {
        if (metrics == null) return ""
        val parts = mutableListOf<String>()
        if (metrics.has("derpMs")) parts += "derpMs=${metrics.optLong("derpMs")}"
        if (metrics.has("derpCached")) parts += "cached=${metrics.optBoolean("derpCached")}"
        if (metrics.has("netcheckMs")) parts += "netcheckMs=${metrics.optLong("netcheckMs")}"
        if (metrics.has("regionsChecked")) parts += "regions=${metrics.optInt("regionsChecked")}"
        if (metrics.has("serverStartMs")) parts += "startMs=${metrics.optLong("serverStartMs")}"
        if (metrics.has("totalMs")) parts += "totalMs=${metrics.optLong("totalMs")}"
        if (metrics.has("regionId")) {
            val code = metrics.optString("regionCode")
            val rtt = if (metrics.has("primaryRttMs")) "@${metrics.optLong("primaryRttMs")}ms" else ""
            parts += "primary=${metrics.optLong("regionId")}${if (code.isNotEmpty()) "($code)" else ""}$rtt"
        }
        if (metrics.has("altRegionId")) {
            val code = metrics.optString("altRegionCode")
            val rtt = if (metrics.has("altRttMs")) "@${metrics.optLong("altRttMs")}ms" else ""
            parts += "alt=${metrics.optLong("altRegionId")}${if (code.isNotEmpty()) "($code)" else ""}$rtt"
        }
        return parts.joinToString(" ")
    }

    private companion object {
        private val ACTIVE_INVITE_PHASES = setOf(
            TailcatInvitations.Phase.STARTING,
            TailcatInvitations.Phase.READY,
            TailcatInvitations.Phase.PENDING,
            TailcatInvitations.Phase.APPROVED,
        )
        private const val NETWORK_SETTLE_MS = 1_500L
        private const val LOGOUT_WAIT_S = 12L
        const val TAG = "RemoteTailnet"
        const val STATE_KEY_NAME = "tailnet-state"
        const val KEY_ENABLED = "tailnet_enabled"
        const val RESTART_DELAY_MS = 5_000L
        const val INTERFACE_POLL_MS = 5_000L
    }
}
