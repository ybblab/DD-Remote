// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.engine;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PlatformCompatTest {
    // Public, own content only, touch, destroy content on removal.
    private static final int SECONDARY = 1 | (1 << 3) | (1 << 6) | (1 << 8);
    private static final int TRUSTED_GROUP = (1 << 10) | (1 << 11) | (1 << 12);
    private static final int OWN_FOCUS = 1 << 14;

    @Test public void android12And12LStayInThePhonePowerGroup() {
        assertEquals(SECONDARY, PlatformCompat.virtualDisplayFlags(31));
        assertEquals(SECONDARY, PlatformCompat.virtualDisplayFlags(32));
    }

    @Test public void laterReleasesKeepTheirDisplayFlags() {
        int independent = SECONDARY | TRUSTED_GROUP;
        assertEquals(independent, PlatformCompat.virtualDisplayFlags(33));
        assertEquals(independent | OWN_FOCUS, PlatformCompat.virtualDisplayFlags(34));
        assertEquals((independent | OWN_FOCUS) & ~(1 << 11), PlatformCompat.virtualDeviceDisplayFlags(37));
    }
}
