// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.rtc

import android.content.Context
import org.json.JSONObject
import org.webrtc.PeerConnectionFactory
import java.util.concurrent.Executors

/**
 * Owns the WebRTC runtime and chooses ICE servers automatically: same-Wi-Fi sessions need no external STUN,
 * while cross-network sessions over Tailscale automatically probe public STUN to upgrade to direct UDP when
 * the NAT allows it (falling back silently to Tailscale otherwise).
 */
class RtcTransport(private val context: Context) {
    fun iceServers(crossNetwork: Boolean): List<String> = if (crossNetwork) STUN_SERVERS else emptyList()

    private val teardown = Executors.newSingleThreadExecutor { task ->
        Thread(task, "remote-rtc-close").apply { isDaemon = true }
    }

    private val factory: PeerConnectionFactory by lazy {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions(),
        )
        PeerConnectionFactory.builder().createPeerConnectionFactory()
    }

    internal fun newLink(
        iceServers: List<String>,
        signal: (JSONObject) -> Unit,
        authenticate: (String) -> Boolean,
        onControl: (String) -> Unit,
        onReadyChanged: (Boolean) -> Unit,
    ): RtcLink = RtcLink(factory, iceServers, signal, authenticate, onControl, onReadyChanged, teardown)

    companion object {
        val STUN_SERVERS = listOf(
            "stun:stun.chat.bilibili.com:3478",
            "stun:stun.cloudflare.com:3478",
            "stun:stun.nextcloud.com:3478",
            "stun:stun.l.google.com:19302",
        )
    }
}
