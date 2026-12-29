// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote

import java.io.ByteArrayInputStream
import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Android12CompatTest {
    private fun ip(value: String) = InetAddress.getByName(value) as Inet4Address

    @Test fun subnetUsesOnlyTheNetworkBitsForDiscoveryAndAdmission() {
        val subnet = LanSubnet(ip("192.168.11.12"), 23)
        assertEquals("192.168.10.0/23", subnet.toString())
        assertTrue(subnet.contains(ip("192.168.10.254")))
        assertFalse(subnet.contains(ip("192.168.12.1")))
        assertFalse(subnet.contains(ip("192.168.9.255")))
    }

    @Test fun hostRouteDoesNotAcceptAnotherAddress() {
        val subnet = LanSubnet(ip("10.0.0.7"), 32)
        assertTrue(subnet.contains(ip("10.0.0.7")))
        assertFalse(subnet.contains(ip("10.0.0.6")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectDefaultRoute() {
        LanSubnet(ip("10.0.0.7"), 0)
    }

    @Test fun boundedReadHandlesShortReadsAndLeavesExcessData() {
        val input = object : ByteArrayInputStream(byteArrayOf(1, 2, 3)) {
            override fun read(bytes: ByteArray, offset: Int, length: Int) =
                super.read(bytes, offset, minOf(1, length))
        }
        assertArrayEquals(byteArrayOf(1, 2), BoundedInput.readAtMost(input, 2))
        assertArrayEquals(byteArrayOf(3), BoundedInput.readAtMost(input, 2))
        assertArrayEquals(byteArrayOf(), BoundedInput.readAtMost(input, 2))
    }
}
