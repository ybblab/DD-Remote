// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.tailnet

import android.os.SystemClock
import com.ybblab.ddremote.PairingRegistry
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One in-memory, owner-approved request admitted through the pairing-only WireGuard listener. */
internal class TailcatInvitations(
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val random: SecureRandom = SecureRandom(),
) {
    enum class Phase { IDLE, STARTING, READY, PENDING, APPROVED, COMPLETE, UNAVAILABLE, EXPIRED }
    enum class PrepareStage { NONE, FETCHING_RELAYS, SELECTING_RELAY, STARTING_RELAY }
    enum class CancelReason { NONE, FAILED, NETWORK_CHANGED }
    data class View(
        val phase: Phase = Phase.IDLE,
        val invitation: String = "",
        val verification: String = "",
        val requestId: String = "",
        val controller: String = "",
        val stage: PrepareStage = PrepareStage.NONE,
        val reason: CancelReason = CancelReason.NONE,
    ) {
        override fun toString() = "Tailcat invitation: $phase"
    }
    enum class ResultKind { WAITING, PAIRED, UNAVAILABLE }
    class Result(val kind: ResultKind, val token: String? = null)

    private class Request(
        val peer: String, val nonce: String, val device: PairingRegistry.DeviceInfo, val via: PairingRegistry.Via,
    ) {
        var token: String? = null
    }

    private val _view = MutableStateFlow(View())
    val view = _view.asStateFlow()
    private var id = ""
    private var pin = ""
    private var expires = 0L
    private var request: Request? = null

    @Synchronized
    fun begin(pin: String): String {
        require(FINGERPRINT.matches(pin))
        this.pin = pin
        id = hex(ByteArray(16).also(random::nextBytes))
        expires = now() + LIFETIME_MS
        request = null
        _view.value = View(Phase.STARTING)
        return id
    }

    @Synchronized
    fun stage(id: String, rawStage: String) {
        if (!isCurrent(id) || _view.value.phase != Phase.STARTING) return
        val next = when (rawStage) {
            "fetching_relays" -> PrepareStage.FETCHING_RELAYS
            "selecting_relay" -> PrepareStage.SELECTING_RELAY
            "starting_relay" -> PrepareStage.STARTING_RELAY
            else -> return
        }
        if (_view.value.stage != next) _view.value = _view.value.copy(stage = next)
    }

    @Synchronized
    fun ready(id: String, address: String, altRegion: Long = 0L) {
        if (!isCurrent(id) || _view.value.phase != Phase.STARTING) return
        if (!ADDRESS.matches(address)) {
            cancel(Phase.UNAVAILABLE, CancelReason.FAILED)
            return
        }
        val alt = if (altRegion in 1L..999_999_999L) "&alt=$altRegion" else ""
        _view.value = View(Phase.READY, invitation = "ddremote://tailcat?v=1&addr=$address&pin=$pin&id=$id$alt")
    }

    @Synchronized
    fun fail(id: String, reason: CancelReason = CancelReason.FAILED) {
        if (isCurrent(id)) cancel(Phase.UNAVAILABLE, reason)
    }

    @Synchronized
    fun cancel(phase: Phase = Phase.IDLE, reason: CancelReason = CancelReason.NONE) {
        id = ""
        pin = ""
        expires = 0
        request = null
        _view.value = View(phase, reason = reason)
    }

    @Synchronized
    fun approve(requestId: String) {
        if (isCurrent(id) && _view.value.phase == Phase.PENDING && _view.value.requestId == requestId) {
            _view.value = _view.value.copy(phase = Phase.APPROVED)
        }
    }

    @Synchronized
    fun submit(
        id: String,
        peer: String,
        nonce: String,
        device: PairingRegistry.DeviceInfo,
        via: PairingRegistry.Via,
        grant: (PairingRegistry.DeviceInfo, PairingRegistry.Via, String) -> String,
    ): Result {
        val unavailable = Result(ResultKind.UNAVAILABLE)
        if (!isCurrent(id) || !PEER.matches(peer) || !NONCE.matches(nonce)) return unavailable
        val phase = _view.value.phase
        if (phase == Phase.READY) {
            request = Request(peer, nonce, device, via)
            _view.value = _view.value.copy(
                phase = Phase.PENDING,
                invitation = "",
                verification = verificationCode(id, pin, peer, nonce),
                requestId = "$id:$nonce",
                controller = PairingRegistry.sanitizeField(device.name),
            )
        }
        val active = request?.takeIf { it.peer == peer && it.nonce == nonce } ?: return unavailable
        active.token?.let { return Result(ResultKind.PAIRED, it) }
        if (phase != Phase.APPROVED) return Result(ResultKind.WAITING)
        val token = grant(active.device, active.via, peer)
        active.token = token
        _view.value = View(Phase.COMPLETE)
        return Result(ResultKind.PAIRED, token)
    }

    private fun isCurrent(id: String): Boolean = id.isNotEmpty() && this.id == id && now() < expires

    companion object {
        const val LIFETIME_MS = 180_000L
        const val BRIDGE_ID_BYTES = 32
        const val BRIDGE_KEY_BYTES = 72
        private val FINGERPRINT = Regex("[0-9a-f]{64}")
        private val ADDRESS = Regex("tc[A-Za-z0-9_-]{30,2048}")
        private val PEER = Regex("nodekey:[0-9a-f]{64}")
        private val NONCE = Regex("[0-9a-f]{32}")

        private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

        // Both ends compute this independently, using the controller key authenticated by WireGuard on Android.
        internal fun verificationCode(id: String, pin: String, peer: String, nonce: String): String {
            val transcript = "ddremote-tailcat-pair-v1\n$id\n$pin\n$peer\n$nonce"
            val digest = MessageDigest.getInstance("SHA-256").digest(transcript.toByteArray(Charsets.US_ASCII))
            return hex(digest.copyOf(6)).uppercase().chunked(4).joinToString("-")
        }
    }
}
