// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.rtc

import android.util.Log
import com.ybblab.ddremote.OutboundQueue
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * One viewer's WebRTC connection to the phone. The viewer makes the offer and opens two data channels:
 * `ctl` (ordered and reliable) and `video` (unordered, with a short lifetime for each message).
 * WebRTC gives a direct UDP path with NAT traversal, so a slow or lossy link drops a frame instead of
 * stalling everything behind it, as TCP does.
 *
 * Signaling is whatever carries [signal] messages to the viewer; today that is the authenticated WebSocket,
 * later it can be a relay. Because a relay is not trusted, the first message on `ctl` must carry the pairing
 * token again ([authenticate]); until then nothing the viewer sends is acted on.
 */
internal class RtcLink(
    private val factory: PeerConnectionFactory,
    iceServers: List<String>,
    private val signal: (JSONObject) -> Unit,
    private val authenticate: (String) -> Boolean,
    private val onControl: (String) -> Unit,
    private val onReadyChanged: (Boolean) -> Unit,
    private val teardown: Executor,
) {
    @Volatile private var control: DataChannel? = null
    @Volatile private var video: DataChannel? = null
    @Volatile private var audio: DataChannel? = null
    private val channelLock = Any()
    @Volatile private var authed = false
    private val closed = AtomicBoolean(false)
    @Volatile private var iceUp = false
    private val frameIds = AtomicInteger()
    @Volatile private var awaitingKey = true
    private val lastReady = AtomicBoolean(false)
    private val signalingLock = Any()
    private val pendingRemoteIce = ArrayList<IceCandidate>()
    private val pendingLocalIce = ArrayList<IceCandidate>()
    private val localCandCounts = LinkedHashMap<String, Int>()
    private val remoteCandCounts = LinkedHashMap<String, Int>()
    private var localCandLogged = 0
    private var remoteCandLogged = 0
    private var remoteSet = false // Guarded by signalingLock.
    private var answerSent = false // Guarded by signalingLock.

    private var configuredServers = iceServers
    private fun configuration(servers: List<String>) =
        PeerConnection.RTCConfiguration(
            servers.map { PeerConnection.IceServer.builder(it).createIceServer() },
        ).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            iceCandidatePoolSize = 2
        }

    private val peer: PeerConnection = factory.createPeerConnection(
        configuration(iceServers),
        object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                when (state) {
                    PeerConnection.IceConnectionState.FAILED,
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        val summary = synchronized(signalingLock) {
                            "local=${formatCandCounts(localCandCounts)} remote=${formatCandCounts(remoteCandCounts)}"
                        }
                        Log.i(TAG, "ice $state $summary")
                    }
                    else -> Log.d(TAG, "ice $state")
                }
                // A lost path (the phone left Wi-Fi) shows as DISCONNECTED within seconds; FAILED comes much later.
                // Until it recovers, video goes over the WebSocket.
                iceUp = state == PeerConnection.IceConnectionState.CONNECTED ||
                    state == PeerConnection.IceConnectionState.COMPLETED
                if (iceUp) logSelectedPair()
                refreshReady()
                if (state == PeerConnection.IceConnectionState.FAILED) reportFailure("phone ICE failed")
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
                if (state == PeerConnection.IceGatheringState.COMPLETE) {
                    val summary = synchronized(signalingLock) { formatCandCounts(localCandCounts) }
                    Log.i(TAG, "ice gathering COMPLETE local=$summary")
                }
            }
            override fun onIceCandidate(candidate: IceCandidate) {
                val desc = describeCandidate(candidate.sdp)
                synchronized(signalingLock) {
                    localCandCounts[desc] = (localCandCounts[desc] ?: 0) + 1
                    if (localCandLogged < MAX_CANDIDATE_LOGS) {
                        localCandLogged++
                        Log.d(TAG, "ice local +$desc")
                    }
                    if (answerSent) signalIce(candidate)
                    else if (pendingLocalIce.size < MAX_PENDING_ICE) pendingLocalIce.add(candidate)
                }
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
            override fun onDataChannel(channel: DataChannel) { attach(channel) }
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
        },
    ) ?: throw IllegalStateException("peer connection unavailable")

    // Reading readiness from a session or encoder must not call into the WebRTC signaling thread.
    val ready: Boolean get() = !closed.get() && lastReady.get()

    private fun attach(channel: DataChannel) {
        if (closed.get()) {
            runCatching { channel.close() }
            runCatching { channel.dispose() }
            return
        }
        val accepted = synchronized(channelLock) {
            if (closed.get()) {
                false
            } else when (channel.label()) {
                "ctl" -> if (control == null) { control = channel; true } else false
                "video" -> if (video == null) { video = channel; true } else false
                "audio" -> if (audio == null) { audio = channel; true } else false
                else -> false
            }
        }
        if (!accepted) {
            runCatching { channel.close() }
            runCatching { channel.dispose() }
            return
        }
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previous: Long) {}
            override fun onStateChange() { refreshReady() }
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (channel.label() != "ctl" || buffer.binary) return
                val size = buffer.data.remaining()
                if (size <= 0 || size > MAX_CONTROL_BYTES) {
                    Log.w(TAG, "data channel control message rejected: size=$size")
                    close()
                    return
                }
                val bytes = ByteArray(size).also { buffer.data.get(it) }
                handleControl(String(bytes, Charsets.UTF_8))
            }
        })
        refreshReady()
    }

    private fun handleControl(text: String) {
        if (closed.get()) return
        if (!authed) {
            val token = runCatching { JSONObject(text) }.getOrNull()
                ?.takeIf { it.optString("type") == "auth" }?.optString("token")
            if (token != null && authenticate(token)) {
                authed = true
                sendControl(JSONObject().put("type", "auth_ok").toString())
                refreshReady()
            } else {
                Log.w(TAG, "data channel auth rejected")
                close()
            }
            return
        }
        onControl(text)
    }

    private fun refreshReady() {
        val now = !closed.get() && authed && iceUp &&
            control?.state() == DataChannel.State.OPEN && video?.state() == DataChannel.State.OPEN
        if (lastReady.getAndSet(now) == now) return
        Log.i(TAG, "link ready=$now")
        awaitingKey = true
        onReadyChanged(now)
    }

    fun handleOffer(sdp: String, iceServers: List<String>) {
        if (closed.get()) return
        // A route change should leave a healthy peer alone. Apply new STUN settings at its next ICE restart.
        if (configuredServers != iceServers) {
            if (!peer.setConfiguration(configuration(iceServers))) {
                reportFailure("phone could not update ICE servers")
                return
            }
            configuredServers = iceServers
        }
        synchronized(signalingLock) {
            remoteSet = false
            answerSent = false
            pendingRemoteIce.clear()
            pendingLocalIce.clear()
        }
        peer.setRemoteDescription(object : SimpleSdp() {
            override fun onSetSuccess() {
                if (closed.get()) return
                val queued = synchronized(signalingLock) {
                    remoteSet = true
                    pendingRemoteIce.toList().also { pendingRemoteIce.clear() }
                }
                queued.forEach(::applyIce)
                peer.createAnswer(object : SimpleSdp() {
                    override fun onCreateSuccess(description: SessionDescription) {
                        if (closed.get()) return
                        peer.setLocalDescription(object : SimpleSdp() {
                            override fun onSetSuccess() {
                                if (closed.get()) return
                                synchronized(signalingLock) {
                                    // Gathering may have started before this callback. The controller needs
                                    // the answer before candidates belonging to its new remote description.
                                    signal(JSONObject().put("type", "rtc_answer").put("sdp", description.description))
                                    answerSent = true
                                    pendingLocalIce.forEach(::signalIce)
                                    pendingLocalIce.clear()
                                }
                            }
                        }, description)
                    }
                }, MediaConstraints())
            }
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    fun addIce(message: JSONObject) {
        val sdp = message.optString("candidate")
        val desc = describeCandidate(sdp)
        val candidate = IceCandidate(
            message.optString("sdpMid"), message.optInt("sdpMLineIndex"), sdp,
        )
        synchronized(signalingLock) {
            remoteCandCounts[desc] = (remoteCandCounts[desc] ?: 0) + 1
            if (remoteCandLogged < MAX_CANDIDATE_LOGS) {
                remoteCandLogged++
                Log.d(TAG, "ice remote +$desc")
            }
            if (!remoteSet) {
                if (pendingRemoteIce.size < MAX_PENDING_ICE) pendingRemoteIce.add(candidate)
                return
            }
        }
        applyIce(candidate)
    }

    private fun logSelectedPair() {
        runCatching {
            peer.getStats { report ->
                val map = report.statsMap
                val pairId = map.values.firstOrNull { it.type == "transport" }
                    ?.members?.get("selectedCandidatePairId") as? String
                val pair = pairId?.let { map[it] } ?: map.values.firstOrNull {
                    it.type == "candidate-pair" && it.members["state"] == "succeeded" &&
                        (it.members["nominated"] == true || it.members["selected"] == true)
                } ?: return@getStats
                val local = map[pair.members["localCandidateId"] as? String]
                val remote = map[pair.members["remoteCandidateId"] as? String]
                val rttMs = ((pair.members["currentRoundTripTime"] as? Number)?.toDouble()?.times(1000.0))?.toInt()
                Log.i(TAG, "ice selected local=${describeStatsCandidate(local?.members)} remote=${describeStatsCandidate(remote?.members)} rttMs=${rttMs ?: -1}")
            }
        }
    }

    private fun signalIce(candidate: IceCandidate) {
        signal(JSONObject().put("type", "rtc_ice").put("candidate", candidate.sdp)
            .put("sdpMid", candidate.sdpMid).put("sdpMLineIndex", candidate.sdpMLineIndex))
    }

    private fun applyIce(candidate: IceCandidate) {
        if (!closed.get() && !peer.addIceCandidate(candidate)) Log.d(TAG, "remote ICE candidate rejected")
    }

    fun sendControl(text: String) {
        synchronized(channelLock) {
            if (closed.get()) return
            val channel = control?.takeIf { it.state() == DataChannel.State.OPEN } ?: return
            channel.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray(Charsets.UTF_8)), false))
        }
    }

    /** Sends one video frame. RESYNC means the link is behind: frames were dropped, ask for a key frame. */
    fun sendVideo(streamId: Int, ptsUs: Long, key: Boolean, data: ByteArray, bitrate: Int): OutboundQueue.Offer {
        synchronized(channelLock) {
            val channel = video?.takeIf { ready && it.state() == DataChannel.State.OPEN }
                ?: return OutboundQueue.Offer.DROPPED
            val id = frameIds.incrementAndGet()
            if (key) awaitingKey = false
            else if (awaitingKey) return OutboundQueue.Offer.DROPPED
            if (channel.bufferedAmount() > videoQueueBytes(bitrate)) {
                // The link cannot keep up: drop this frame and everything that depends on it.
                awaitingKey = true
                return OutboundQueue.Offer.RESYNC
            }
            for (chunk in VideoChunker.chunk(id, streamId, ptsUs, key, data)) {
                if (!channel.send(DataChannel.Buffer(chunk, true))) {
                    awaitingKey = true
                    return OutboundQueue.Offer.RESYNC
                }
            }
            if (id % 300 == 0) Log.i(TAG, "sent frame $id, buffered ${channel.bufferedAmount()}")
            return OutboundQueue.Offer.QUEUED
        }
    }

    /** Sends one pre-framed audio packet over the direct `audio` data channel when open and unbacked. */
    fun sendAudio(packet: ByteArray): Boolean {
        synchronized(channelLock) {
            val channel = audio?.takeIf { ready && it.state() == DataChannel.State.OPEN } ?: return false
            if (channel.bufferedAmount() > MAX_AUDIO_BUFFERED_BYTES) return false
            return channel.send(DataChannel.Buffer(ByteBuffer.wrap(packet), true))
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        // Native close may wait for a signaling callback already in flight, including one that called close().
        teardown.execute {
            val ctl: DataChannel?
            val vid: DataChannel?
            val aud: DataChannel?
            synchronized(channelLock) {
                ctl = control; control = null
                vid = video; video = null
                aud = audio; audio = null
            }
            for (ch in listOfNotNull(ctl, vid, aud)) {
                runCatching { ch.unregisterObserver() }
                runCatching { ch.close() }
                runCatching { ch.dispose() }
            }
            runCatching { peer.close() }.onFailure { Log.w(TAG, "Could not close peer connection", it) }
            runCatching { peer.dispose() }.onFailure { Log.w(TAG, "Could not dispose peer connection", it) }
            refreshReady()
        }
    }

    private fun reportFailure(reason: String) {
        if (!closed.get()) signal(JSONObject().put("type", "rtc_error").put("reason", reason))
    }

    private open inner class SimpleSdp : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) { reportFailure("phone could not create SDP") }
        override fun onSetFailure(error: String?) { reportFailure("phone could not apply SDP") }
    }

    companion object {
        private const val TAG = "RemoteRtc"
        private const val MAX_PENDING_ICE = 256
        private const val MAX_CANDIDATE_LOGS = 20
        private const val MAX_CONTROL_BYTES = 512 * 1024
        const val VIDEO_QUEUE_MS = 150L
        fun videoQueueBytes(bitrate: Int) = (bitrate * VIDEO_QUEUE_MS / 8_000).coerceIn(32 * 1024L, 256 * 1024L)
        const val MAX_AUDIO_BUFFERED_BYTES = 32 * 1024L

        private fun formatCandCounts(counts: Map<String, Int>): String =
            if (counts.isEmpty()) "none" else counts.entries.joinToString(",") { "${it.key}=${it.value}" }

        private fun addressFamily(address: String): String = when {
            address.endsWith(".local", ignoreCase = true) -> "mdns"
            address.contains(':') -> "v6"
            address.isNotEmpty() -> "v4"
            else -> "unknown"
        }

        private fun describeStatsCandidate(members: Map<String, Any>?): String {
            if (members == null) return "unknown"
            val typ = members["candidateType"]?.toString() ?: "unknown"
            val proto = members["protocol"]?.toString()?.lowercase() ?: "unknown"
            val addr = (members["address"] ?: members["ip"])?.toString().orEmpty()
            return "$typ:${addressFamily(addr)}:$proto"
        }

        // Summarizes candidate metadata without logging raw IP addresses.
        internal fun describeCandidate(sdp: String): String {
            val tokens = sdp.trim().split(Regex("\\s+"))
            if (tokens.size < 8) return "malformed"
            val proto = tokens[2].lowercase()
            val addr = tokens[4]
            val typIdx = tokens.indexOf("typ")
            val typ = if (typIdx >= 0 && typIdx + 1 < tokens.size) tokens[typIdx + 1].lowercase() else "unknown"
            return "$typ:${addressFamily(addr)}:$proto"
        }
    }
}
