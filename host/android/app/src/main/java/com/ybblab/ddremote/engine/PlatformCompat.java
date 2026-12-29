// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.engine;

import android.hardware.display.DisplayManager;
import android.os.Build;

/** Framework virtual display flags and capability checks across Android 12+. */
final class PlatformCompat {
    private static final int OWN_CONTENT_ONLY = 1 << 3;
    private static final int SUPPORTS_TOUCH = 1 << 6;
    private static final int DESTROY_CONTENT_ON_REMOVAL = 1 << 8;
    private static final int TRUSTED = 1 << 10;
    static final int OWN_DISPLAY_GROUP = 1 << 11;
    private static final int ALWAYS_UNLOCKED = 1 << 12;
    private static final int OWN_FOCUS = 1 << 14;

    static final String INPUT_INJECTION_DENIED = "INPUT_INJECTION_DENIED: Android refused input on this display";

    private PlatformCompat() {}

    static boolean hasOwnDisplayFocus(int sdk) {
        return sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
    }

    static int virtualDisplayFlags(int sdk) {
        // OWN_CONTENT_ONLY blocks physical-screen mirroring; DESTROY_CONTENT_ON_REMOVAL keeps tasks from moving to display 0.
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC | OWN_CONTENT_ONLY | SUPPORTS_TOUCH
                | DESTROY_CONTENT_ON_REMOVAL;
        // Android 12 shell may lack ADD_TRUSTED_DISPLAY. Use a normal secondary display
        // in the phone's power group, subject to the device's lock screen.
        if (sdk >= Build.VERSION_CODES.TIRAMISU) flags |= TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED;
        // Android binds a keyboard only to the globally focused display, so a tap here may take the focus.
        if (hasOwnDisplayFocus(sdk)) flags |= OWN_FOCUS;
        return flags;
    }

    /**
     * Flags for a VirtualDisplay hosted inside a VirtualDeviceManager VirtualDevice.
     * Omits OWN_DISPLAY_GROUP so Android 17's LogicalDisplayMapper assigns the VirtualDevice's own
     * non-default display group instead of falling back to Group 0 via DisplayGroupAllocator.
     */
    static int virtualDeviceDisplayFlags(int sdk) {
        return virtualDisplayFlags(sdk) & ~OWN_DISPLAY_GROUP;
    }
}
