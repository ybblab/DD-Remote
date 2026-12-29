// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** InputStream.readNBytes(int) is not available until Android 13. */
public final class BoundedInput {
    private BoundedInput() {}

    public static byte[] readAtMost(InputStream input, int limit) throws IOException {
        byte[] bytes = new byte[limit];
        int offset = 0;
        while (offset < limit) {
            int count = input.read(bytes, offset, limit - offset);
            if (count < 0) return Arrays.copyOf(bytes, offset);
            offset += count;
        }
        return bytes;
    }
}
