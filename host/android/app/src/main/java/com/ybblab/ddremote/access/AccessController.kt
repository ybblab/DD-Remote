// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.access

import com.ybblab.ddremote.adb.AirModePairingManager
import com.ybblab.ddremote.adb.AirModePairingManager.PairingInput
import com.ybblab.ddremote.adb.AirModePairingManager.PairingState
import com.ybblab.ddremote.adb.AirModePairingManager.PairingTrustState
import com.ybblab.ddremote.adb.AirPairingFailure
import com.ybblab.ddremote.adb.NetworkAdb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * How the phone gets the shell identity the engine runs as, for the setup and settings pages: the chosen way,
 * whether it is ready, and the actions each way needs.
 */
class AccessController(
    val access: Access,
    private val pairing: AirModePairingManager,
    private val networkAdb: NetworkAdb,
    private val scope: CoroutineScope,
) {
    enum class Problem { SHIZUKU }

    data class UiState(
        val pairingState: PairingState = PairingState.IDLE,
        val trust: PairingTrustState = PairingTrustState.UNPAIRED,
        val pairingFailure: AirPairingFailure? = null,
        val problem: Problem? = null,
        val method: AccessMethod = AccessMethod.WIRELESS,
        /** The chosen way can start the engine. Stored wireless trust alone does not imply a live shell. */
        val ready: Boolean = false,
        val shizuku: ShizukuState = ShizukuState(),
        val root: RootShell.State = RootShell.State.UNCHECKED,
    )

    data class NetworkCheck(val pending: Boolean = false, val result: NetworkAdb.Result? = null)

    private val _networkCheck = MutableStateFlow(NetworkCheck())
    val networkCheck: StateFlow<NetworkCheck> = _networkCheck.asStateFlow()
    val networkAdbPort: StateFlow<Int?> get() = networkAdb.savedPort
    private var networkCheckJob: Job? = null
    private val problem = MutableStateFlow<Problem?>(null)
    private val askingRoot = AtomicBoolean(false)
    private val askingShizuku = AtomicBoolean(false)

    private data class Env(val method: AccessMethod, val trust: PairingTrustState, val root: RootShell.State, val shizuku: ShizukuState)
    private val env = combine(access.method, pairing.pairingTrustState, access.root.state, access.shizuku.state, ::Env)

    val state: StateFlow<UiState> = combine(
        env, pairing.state, pairing.failure, problem, combine(networkAdb.savedPort, networkCheck, ::Pair),
    ) { e, pairingState, failure, p, (port, check) ->
        val ready = when (e.method) {
            AccessMethod.WIRELESS -> wirelessReady(e.trust, pairingState)
            AccessMethod.NETWORK -> !check.pending && (check.result is NetworkAdb.Result.Ready || (check.result == null && port != null))
            AccessMethod.ROOT -> e.root == RootShell.State.READY || (e.root == RootShell.State.UNCHECKED && access.root.wasReady)
            AccessMethod.SHIZUKU -> e.shizuku.ready
        }
        UiState(pairingState, e.trust, failure, p.takeUnless { ready }, e.method, ready, e.shizuku, e.root)
    }.stateIn(scope, SharingStarted.Eagerly, UiState())

    val isPaired: Boolean get() = pairing.pairingTrustState.value == PairingTrustState.PAIRED

    fun selectAccess(method: AccessMethod) {
        val changed = access.method.value != method
        access.select(method)
        problem.value = null
        if (changed && method != AccessMethod.NETWORK) {
            networkCheckJob?.cancel()
            _networkCheck.value = NetworkCheck()
        }
        when (method) {
            AccessMethod.WIRELESS -> refresh()
            AccessMethod.NETWORK -> checkNetworkAdb()
            AccessMethod.ROOT -> if (changed || !access.root.ready) authorizeRoot()
            AccessMethod.SHIZUKU -> scope.launch {
                val shizuku = withContext(Dispatchers.IO) { access.shizuku.refresh() }
                if (shizuku.canRequestPermission) authorizeShizuku()
            }
        }
    }

    fun startPairing(input: PairingInput): Boolean {
        problem.value = null
        return pairing.startRequiredPairing(input)
    }

    fun cancelPairing() = pairing.stopDiscovery()
    fun preparePairingSettings() = pairing.preparePairingSettings()
    fun cancelInAppPairing() = pairing.stopInAppPairing()
    fun submitInAppPairingCode(code: String): Boolean = pairing.submitInAppPairingCode(code)

    fun ensureNetworkAdbChecked() {
        if (networkCheck.value.result == null) checkNetworkAdb()
    }

    /** Checks the phone's own ADB port; [authorize] lets Android show its "Allow USB debugging?" prompt. */
    fun checkNetworkAdb(port: Int? = null, authorize: Boolean = false) {
        if (access.method.value != AccessMethod.NETWORK || networkCheck.value.pending) return
        _networkCheck.value = NetworkCheck(pending = true)
        networkCheckJob = scope.launch(Dispatchers.Main.immediate) {
            val result = try {
                networkAdb.use(port, allowAuthorization = authorize)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                NetworkAdb.Result.Unavailable
            }
            if (result is NetworkAdb.Result.Ready) networkAdb.rememberPort(result.port)
            _networkCheck.value = NetworkCheck(result = result)
        }
    }

    /** Asks the root manager for root (its own dialog, where supported). */
    fun authorizeRoot() {
        if (!askingRoot.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            try { access.root.authorize() } finally { askingRoot.set(false) }
        }
    }

    /** Asks Shizuku to let this app use it (Shizuku's own dialog). */
    fun authorizeShizuku() {
        if (!askingShizuku.compareAndSet(false, true)) return
        scope.launch {
            try {
                val ok = access.shizuku.requestAuthorization()
                problem.update { if (ok || access.method.value != AccessMethod.SHIZUKU) null else Problem.SHIZUKU }
            } finally {
                askingShizuku.set(false)
            }
        }
    }

    /** Coming back to the app: Shizuku and root may have changed in their own apps. */
    fun refresh() {
        scope.launch(Dispatchers.IO) {
            when (access.method.value) {
                AccessMethod.WIRELESS -> if (pairing.isPreviouslyPaired && !pairing.isShellReady) pairing.reconnect(false)
                AccessMethod.SHIZUKU -> access.shizuku.refresh()
                AccessMethod.NETWORK -> withContext(Dispatchers.Main) { if (!networkCheck.value.pending) checkNetworkAdb() }
                else -> Unit
            }
        }
    }
}

internal fun wirelessReady(trust: PairingTrustState, state: PairingState): Boolean =
    trust == PairingTrustState.PAIRED && state == PairingState.CONNECTED
