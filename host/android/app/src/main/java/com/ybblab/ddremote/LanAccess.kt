// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.ext.SdkExtensions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.nio.ByteBuffer
import java.util.UUID

/** IpPrefix has no public constructor on Android 12. Keep the link's exact IPv4 prefix. */
internal data class LanSubnet(val address: Inet4Address, val prefixLength: Int) {
    init { require(prefixLength in 1..32) }

    private val mask = -1 shl (32 - prefixLength)
    private val network = ByteBuffer.wrap(address.address).int and mask

    fun contains(other: Inet4Address) = (ByteBuffer.wrap(other.address).int and mask) == network

    override fun toString() = (24 downTo 0 step 8).joinToString(".") { ((network ushr it) and 255).toString() } + "/$prefixLength"
}

/** The owner's permission belongs to one selected network and is kept only for the current process. */
internal class LanAccess(private val context: Context) {
    data class State(val enabled: Boolean = false, val address: String? = null, val vpn: Boolean = false)

    internal data class Fingerprint(
        val subnet: String,
        val gateway: String?,
        val dhcpServer: String?,
        val dnsServers: Set<String> = emptySet(),
        val domains: String? = null,
    ) {
        /** True when two Wi-Fi link snapshots belong to the same local network. */
        fun sameNetwork(other: Fingerprint): Boolean {
            if (subnet != other.subnet) return false
            if (gateway != null && other.gateway != null && gateway != other.gateway) return false
            if (dhcpServer != null && other.dhcpServer != null && dhcpServer != other.dhcpServer) return false
            if (dnsServers.isNotEmpty() && other.dnsServers.isNotEmpty() && dnsServers != other.dnsServers) return false
            val d1 = domains?.trim()?.takeIf { it.isNotEmpty() }
            val d2 = other.domains?.trim()?.takeIf { it.isNotEmpty() }
            if (d1 != null && d2 != null && !d1.equals(d2, ignoreCase = true)) return false
            return gateway != null || dhcpServer != null || (other.gateway == null && other.dhcpServer == null)
        }
    }

    internal data class VpnIdentity(
        val address: String,
        val prefixLength: Int,
        val ownerUid: Int? = null,
        val dnsServers: Set<String> = emptySet(),
        val domains: String? = null,
        val interfaceName: String? = null,
    ) {
        private val normalizedDomains: String? get() = domains?.trim()?.takeIf { it.isNotEmpty() }

        private fun hasSpecificDns(): Boolean =
            dnsServers.any { it !in GENERIC_PUBLIC_DNS }

        /** True when the OS exposed enough identity metadata to safely reattach after a disconnect. */
        fun hasStrongIdentity(): Boolean =
            ownerUid != null || normalizedDomains != null || hasSpecificDns()

        /** True when an already-authorized live Android Network handle still matches the approved VPN. */
        fun sameActiveVpn(other: VpnIdentity): Boolean {
            if (address != other.address || prefixLength != other.prefixLength) return false
            if (ownerUid != null && other.ownerUid != null && ownerUid != other.ownerUid) return false
            if (interfaceName != null && other.interfaceName != null && interfaceName != other.interfaceName) return false
            if (dnsServers.isNotEmpty() && other.dnsServers.isNotEmpty() && dnsServers != other.dnsServers) return false
            val d1 = normalizedDomains
            val d2 = other.normalizedDomains
            if (d1 != null && d2 != null && !d1.equals(d2, ignoreCase = true)) return false
            return true
        }

        /** True when a recreated VPN Network handle shares mutually verifiable identity with the approved VPN. */
        fun sameVpn(other: VpnIdentity): Boolean {
            if (address != other.address || prefixLength != other.prefixLength) return false
            var matchedStrong = false
            if (ownerUid != null || other.ownerUid != null) {
                if (ownerUid == null || other.ownerUid == null || ownerUid != other.ownerUid) return false
                matchedStrong = true
            } else if (interfaceName != null && other.interfaceName != null && interfaceName != other.interfaceName) {
                return false
            }
            val d1 = normalizedDomains
            val d2 = other.normalizedDomains
            if (d1 != null || d2 != null) {
                if (d1 == null || d2 == null || !d1.equals(d2, ignoreCase = true)) return false
                matchedStrong = true
            }
            if (dnsServers.isNotEmpty() || other.dnsServers.isNotEmpty()) {
                if (dnsServers.isEmpty() || other.dnsServers.isEmpty() || dnsServers != other.dnsServers) return false
                if (hasSpecificDns()) matchedStrong = true
            }
            return matchedStrong
        }
    }

    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private val _vpnAddress = MutableStateFlow<String?>(null)
    val vpnAddress = _vpnAddress.asStateFlow()
    private fun isVpn(network: Network?) = network != null &&
        manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

    @Suppress("DEPRECATION")
    private fun vpnNetwork(exclude: Network? = null) = manager.allNetworks.firstOrNull {
        it != exclude && isVpn(it) && address(manager.getLinkProperties(it), true) != null
    }

    private val _wifiAddress = MutableStateFlow<String?>(null)
    val wifiAddress = _wifiAddress.asStateFlow()

    @Suppress("DEPRECATION")
    private fun wifiNetwork(exclude: Network? = null) = manager.allNetworks.firstOrNull { network ->
        network != exclude && manager.getNetworkCapabilities(network)?.let {
            it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        } == true && address(manager.getLinkProperties(network)) != null
    }

    private fun refreshChoices(exclude: Network? = null) {
        _wifiAddress.value = wifiNetwork(exclude)?.let { address(manager.getLinkProperties(it))?.first?.hostAddress }
        _vpnAddress.value = vpnNetwork(exclude)?.let { address(manager.getLinkProperties(it), true)?.first?.hostAddress }
    }

    private var chosen: Network? = null
    private var approvedNetwork: Fingerprint? = null
    private var approvedVpn: VpnIdentity? = null
    private var blocked = false
    private var server: RemoteHttpServer? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var binding: Pair<Inet4Address, LanSubnet>? = null
    private val expirePending = Runnable { setEnabled(false) }

    init {
        val wifiRequest = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                refreshChoices()
                if (chosen == null && (approvedNetwork != null || approvedVpn != null)) {
                    manager.getLinkProperties(network)?.let { tryReattach(network, it) }
                }
            }

            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                refreshChoices()
                if (network == chosen) {
                    if (isVpn(network)) {
                        val expected = approvedVpn
                        val current = vpnIdentity(network, properties)
                        if (expected != null && current != null) {
                            if (!expected.sameActiveVpn(current)) {
                                setEnabled(false)
                                return
                            }
                            // Preserve any previously known UID/DNS/domain metadata on the same live Network handle.
                            approvedVpn = VpnIdentity(
                                address = current.address,
                                prefixLength = current.prefixLength,
                                ownerUid = current.ownerUid ?: expected.ownerUid,
                                dnsServers = current.dnsServers.ifEmpty { expected.dnsServers },
                                domains = current.domains ?: expected.domains,
                                interfaceName = current.interfaceName ?: expected.interfaceName,
                            )
                        }
                    } else {
                        fingerprint(properties)?.let { approvedNetwork = it }
                    }
                    update(properties)
                } else if (chosen == null && (approvedNetwork != null || approvedVpn != null)) {
                    tryReattach(network, properties)
                }
            }

            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                if (network != chosen) return
                val wasBlocked = this@LanAccess.blocked
                this@LanAccess.blocked = blocked
                if (wasBlocked && !blocked) {
                    update(manager.getLinkProperties(network), force = true)
                }
            }

            override fun onLost(network: Network) {
                refreshChoices(network)
                if (network != chosen) return
                val wasVpn = _state.value.vpn
                chosen = null
                blocked = false
                closeEndpoint()
                if (approvedNetwork != null || (wasVpn && approvedVpn?.hasStrongIdentity() == true)) {
                    // Brief Wi-Fi sleep, AP roaming, subway/garage drops, or VPN TUN rebuilds replace the Network handle;
                    // keep permission for a grace window so the exact same network and VPN identity reattaches automatically.
                    _state.value = State(enabled = true, address = null, vpn = wasVpn)
                    handler.removeCallbacks(expirePending)
                    handler.postDelayed(expirePending, WIFI_REATTACH_GRACE_MS)
                } else {
                    setEnabled(false)
                }
            }
        }
        manager.registerNetworkCallback(wifiRequest, callback, handler)
        val vpnRequest = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
        runCatching { manager.registerNetworkCallback(vpnRequest, callback, handler) }
    }

    private fun tryReattach(network: Network, properties: LinkProperties) {
        if (isVpn(network)) {
            val expectedVpn = approvedVpn ?: return
            val candidateVpn = vpnIdentity(network, properties) ?: return
            if (!expectedVpn.sameVpn(candidateVpn)) return
            handler.removeCallbacks(expirePending)
            chosen = network
            blocked = false
            approvedVpn = candidateVpn
            update(properties, force = true)
            return
        }
        val expected = approvedNetwork ?: return
        val candidate = fingerprint(properties) ?: return
        if (!expected.sameNetwork(candidate)) {
            setEnabled(false)
            return
        }
        handler.removeCallbacks(expirePending)
        chosen = network
        blocked = false
        approvedNetwork = candidate
        update(properties)
    }

    @Suppress("DEPRECATION")
    fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            handler.removeCallbacks(expirePending)
            approvedNetwork = null
            approvedVpn = null
            chosen = null
            blocked = false
            closeEndpoint()
            _state.value = State()
            return
        }
        if (chosen != null) return
        refreshChoices()
        val ethernet = manager.allNetworks.firstOrNull {
            manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true &&
                address(manager.getLinkProperties(it)) != null
        }
        select(wifiNetwork() ?: ethernet ?: vpnNetwork() ?: return)
    }

    fun selectVpn(expectedAddress: String) {
        val network = vpnNetwork() ?: return
        if (address(manager.getLinkProperties(network), true)?.first?.hostAddress != expectedAddress) return
        select(network)
    }

    fun selectWifi(expectedAddress: String) {
        val network = wifiNetwork() ?: return
        if (address(manager.getLinkProperties(network))?.first?.hostAddress != expectedAddress) return
        select(network)
    }

    private fun select(selected: Network) {
        val properties = manager.getLinkProperties(selected)
        val vpn = isVpn(selected)
        handler.removeCallbacks(expirePending)
        chosen = selected
        blocked = false
        approvedNetwork = if (vpn) null else fingerprint(properties)
        approvedVpn = if (vpn) vpnIdentity(selected, properties) else null
        update(properties, force = true)
    }

    fun attach(next: RemoteHttpServer) {
        if (!next.isRunning()) return
        server?.let { if (it !== next) closeEndpoint() }
        server = next
        update(chosen?.let { manager.getLinkProperties(it) })
    }

    fun detach(previous: RemoteHttpServer) {
        if (server !== previous) return
        closeEndpoint()
        server = null
        val vpn = isVpn(chosen) || approvedVpn != null
        _state.value = State(enabled = chosen != null || approvedNetwork != null || approvedVpn != null, vpn = vpn)
    }

    private fun update(properties: LinkProperties?, force: Boolean = false) {
        val vpn = isVpn(chosen)
        val next = address(properties, vpn)
        if (!force && binding != null && binding == next) return
        closeEndpoint()
        val network = chosen
        val current = server
        if (network != null && current != null && next != null &&
            current.openLan(next.first, next.second)) {
            binding = next
            if (vpn) {
                // VPN pairing uses the displayed address and never advertises on Wi-Fi.
                _state.value = State(enabled = true, address = next.first.hostAddress, vpn = true)
                return
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(service: NsdServiceInfo) {}
                override fun onRegistrationFailed(service: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceUnregistered(service: NsdServiceInfo) {}
                override fun onUnregistrationFailed(service: NsdServiceInfo, errorCode: Int) {}
            }
            // Registering on one network needs Android 14, or Android 13 with SDK extension 3.
            val scoped = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 3)
            val service = NsdServiceInfo().apply {
                serviceName = "DD-Remote " + UUID.randomUUID().toString().take(6)
                serviceType = "_ddremote._tcp."
                if (scoped) setNetwork(network)
                port = RemoteHttpServer.PORT
            }
            val registered = runCatching {
                if (scoped) nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, context.mainExecutor, listener)
                else nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
            }.isSuccess
            if (registered) {
                registration = listener
            }
        }
        _state.value = State(enabled = network != null || approvedNetwork != null, address = binding?.first?.hostAddress, vpn = vpn)
    }

    private fun closeEndpoint() {
        server?.closeLan()
        registration?.let { runCatching { nsd.unregisterService(it) } }
        registration = null
        binding = null
    }

    private fun vpnIdentity(network: Network, properties: LinkProperties?): VpnIdentity? {
        val (ip, prefix) = address(properties, vpn = true) ?: return null
        val host = ip.hostAddress ?: return null
        val uid = manager.getNetworkCapabilities(network)?.ownerUid?.takeIf { it != Process.INVALID_UID }
        val dns = properties?.dnsServers?.mapNotNull { it.hostAddress?.substringBefore('%') }?.toSet().orEmpty()
        val domains = properties?.domains?.trim()?.takeIf { it.isNotEmpty() }
        val iface = properties?.interfaceName?.trim()?.takeIf { it.isNotEmpty() }
        return VpnIdentity(host, prefix.prefixLength, uid, dns, domains, iface)
    }

    private fun fingerprint(properties: LinkProperties?): Fingerprint? {
        val (_, prefix) = address(properties) ?: return null
        val gateway = properties?.routes?.firstOrNull { route ->
            route.isDefaultRoute && route.gateway is Inet4Address
        }?.gateway?.hostAddress
        val dhcp = properties?.dhcpServerAddress?.hostAddress
        val dns = properties?.dnsServers?.mapNotNull { it.hostAddress?.substringBefore('%') }?.toSet().orEmpty()
        val domains = properties?.domains?.trim()?.takeIf { it.isNotEmpty() }
        return Fingerprint(prefix.toString(), gateway, dhcp, dns, domains)
    }

    private fun address(properties: LinkProperties?, vpn: Boolean = false): Pair<Inet4Address, LanSubnet>? {
        val link = properties?.linkAddresses?.firstOrNull {
            val ip = it.address
            ip is Inet4Address && (isPrivateLanAddress(ip) || (vpn && isVirtualAddress(ip))) && it.prefixLength in 1..32
        } ?: return null
        val ip = link.address as Inet4Address
        return ip to LanSubnet(ip, link.prefixLength)
    }

    internal companion object {
        const val WIFI_REATTACH_GRACE_MS = 120_000L

        private val GENERIC_PUBLIC_DNS = setOf(
            "1.1.1.1", "1.0.0.1", "8.8.8.8", "8.8.4.4", "9.9.9.9",
            "114.114.114.114", "114.114.115.115", "223.5.5.5", "223.6.6.6", "119.29.29.29",
        )

        // Shared address space is accepted only on an explicitly bound VPN interface.
        fun isVirtualAddress(ip: Inet4Address): Boolean {
            val bytes = ip.address
            return bytes[0].toInt() == 100 && bytes[1].toInt() in 64..127 &&
                ip.hostAddress != "100.100.100.100" &&
                !(bytes[1].toInt() == 115 && bytes[2].toInt() in 92..93)
        }

        /** RFC1918 private IPv4 addresses used on local Wi-Fi, routed VLANs, and virtual LANs. */
        fun isPrivateLanAddress(ip: Inet4Address): Boolean =
            ip.isSiteLocalAddress && !ip.isLoopbackAddress
    }
}
