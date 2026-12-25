// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.engine;

import android.app.AppOpsManager;
import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * Tells the owning app which permissions the apps on the isolated virtual display used: contacts, messages, call
 * log, phone, calendar, photos and media, clipboard, accounts, location and screen recording. Unlike the camera,
 * microphone and ongoing location ([SensitiveUseWatcher]) these are single accesses, which Android notes as
 * app ops; the shell identity holds WATCH_APPOPS and so hears them for every app.
 *
 * Only granted accesses count, and only by an app with a task on the virtual display. Accesses of one kind by one
 * app are folded for [WINDOW_MS] and reported once with how many there were and when the first and last were, so a
 * chatty app costs one report a minute.
 */
final class AppAccessWatcher {
    interface Listener {
        void onAccess(String kind, String packageName, int count, long firstMs, long lastMs);
    }

    private static final String TAG = "DDRemoteEngine";
    static final long WINDOW_MS = 60_000L;
    private static final long DISPLAY_CHECK_MS = 3_000L;

    /** App op → the kind the owner sees. Ops this Android release does not know are skipped. */
    private static final Map<String, String> KINDS = new LinkedHashMap<>();
    static {
        KINDS.put("android:read_contacts", "contacts");
        KINDS.put("android:write_contacts", "contacts");
        KINDS.put("android:get_accounts", "accounts");
        KINDS.put("android:read_sms", "sms");
        KINDS.put("android:write_sms", "sms");
        KINDS.put("android:send_sms", "sms");
        KINDS.put("android:read_icc_sms", "sms");
        KINDS.put("android:read_call_log", "call_log");
        KINDS.put("android:write_call_log", "call_log");
        KINDS.put("android:call_phone", "phone");
        KINDS.put("android:read_phone_numbers", "phone");
        KINDS.put("android:read_phone_state", "phone");
        KINDS.put("android:read_calendar", "calendar");
        KINDS.put("android:write_calendar", "calendar");
        KINDS.put("android:read_media_images", "media");
        KINDS.put("android:read_media_video", "media");
        KINDS.put("android:read_media_audio", "media");
        KINDS.put("android:read_media_visual_user_selected", "media");
        KINDS.put("android:access_media_location", "media");
        KINDS.put("android:read_external_storage", "media");
        KINDS.put("android:write_external_storage", "media");
        KINDS.put("android:manage_external_storage", "media");
        KINDS.put("android:read_clipboard", "clipboard");
        KINDS.put("android:write_clipboard", "clipboard");
        KINDS.put("android:fine_location", "location");
        KINDS.put("android:coarse_location", "location");
        KINDS.put("android:project_media", "screen_capture");
    }

    private static final class Bucket {
        final String kind;
        final String packageName;
        final long firstMs;
        long lastMs;
        int count;

        Bucket(String kind, String packageName, long time) {
            this.kind = kind;
            this.packageName = packageName;
            this.firstMs = time;
            this.lastMs = time;
            this.count = 1;
        }
    }

    private final Handler handler;
    private final IntSupplier displayId;
    private final int ownerUid;
    private final Listener listener;
    private final Map<String, Bucket> buckets = new LinkedHashMap<>();
    /** Whether a package was on the virtual display, and when that was checked (elapsed ms). */
    private final Map<String, long[]> onDisplay = new HashMap<>();
    private AppOpsManager appOps;
    private Object callback;
    private final Runnable flush = () -> flush(false);

    AppAccessWatcher(Handler handler, IntSupplier displayId, int ownerUid, Listener listener) {
        this.handler = handler;
        this.displayId = displayId;
        this.ownerUid = ownerUid;
        this.listener = listener;
    }

    void start(Context context) {
        try {
            appOps = context.getSystemService(AppOpsManager.class);
            Method toCode = AppOpsManager.class.getMethod("strOpToOp", String.class);
            List<String> ops = new ArrayList<>();
            for (String op : KINDS.keySet()) {
                try {
                    if ((int) toCode.invoke(null, op) >= 0) ops.add(op);
                } catch (Throwable unknown) {
                    // Not an op on this release.
                }
            }
            Class<?> type = Class.forName("android.app.AppOpsManager$OnOpNotedListener");
            Object proxy = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
                switch (method.getName()) {
                    case "equals": return self == args[0];
                    case "hashCode": return System.identityHashCode(self);
                    case "toString": return "AppAccessWatcher";
                    default:
                        if (args != null) onNoted(args);
                        return null;
                }
            });
            Method startWatching = null;
            for (Method m : AppOpsManager.class.getMethods()) {
                if (m.getName().equals("startWatchingNoted") && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[1] == type) {
                    startWatching = m;
                    break;
                }
            }
            if (startWatching == null) throw new NoSuchMethodException("startWatchingNoted");
            Object argument;
            if (startWatching.getParameterTypes()[0] == int[].class) {
                int[] codes = new int[ops.size()];
                for (int i = 0; i < codes.length; i++) codes[i] = (int) toCode.invoke(null, ops.get(i));
                argument = codes;
            } else {
                argument = ops.toArray(new String[0]);
            }
            startWatching.invoke(appOps, argument, proxy);
            callback = proxy;
        } catch (Throwable error) {
            Log.w(TAG, "app access watching unavailable", error);
            appOps = null;
            callback = null;
        }
    }

    void stop() {
        if (appOps != null && callback != null) {
            try {
                Class<?> type = Class.forName("android.app.AppOpsManager$OnOpNotedListener");
                AppOpsManager.class.getMethod("stopWatchingNoted", type).invoke(appOps, callback);
            } catch (Throwable ignored) {
            }
        }
        appOps = null;
        callback = null;
        handler.removeCallbacks(flush);
        flush(true);
    }

    /**
     * The listener's arguments by release: (code, uid, package, attributionTag, flags, result), later
     * (op, uid, package, attributionTag, flags, result) and on recent releases also a virtual device id before
     * the flags. The result is always last.
     */
    private void onNoted(Object[] args) {
        if (args.length < 4 || !(args[1] instanceof Integer)) return;
        Object last = args[args.length - 1];
        if (!(last instanceof Integer) || (int) last != AppOpsManager.MODE_ALLOWED) return;
        String op;
        try {
            op = args[0] instanceof String ? (String) args[0]
                    : (String) AppOpsManager.class.getMethod("opToPublicName", int.class).invoke(null, args[0]);
        } catch (Throwable unknown) {
            return;
        }
        int uid = (int) args[1];
        String packageName = args[2] instanceof String ? (String) args[2] : null;
        String kind = KINDS.get(op);
        if (kind == null || packageName == null || uid == ownerUid || !DisplayContentInspector.isEngineUserUid(uid)) {
            return;
        }
        long now = System.currentTimeMillis();
        handler.post(() -> record(kind, packageName, now));
    }

    private void record(String kind, String packageName, long time) {
        String key = kind + "|" + packageName;
        Bucket bucket = buckets.get(key);
        if (bucket != null) {
            bucket.count++;
            bucket.lastMs = time;
            return;
        }
        if (!onVirtualDisplay(packageName)) return;
        if (buckets.isEmpty()) handler.postDelayed(flush, WINDOW_MS);
        buckets.put(key, new Bucket(kind, packageName, time));
    }

    private void flush(boolean all) {
        long now = System.currentTimeMillis();
        long next = Long.MAX_VALUE;
        Iterator<Bucket> iterator = buckets.values().iterator();
        while (iterator.hasNext()) {
            Bucket bucket = iterator.next();
            if (!all && now - bucket.firstMs < WINDOW_MS) {
                next = Math.min(next, bucket.firstMs + WINDOW_MS);
                continue;
            }
            iterator.remove();
            try {
                listener.onAccess(bucket.kind, bucket.packageName, bucket.count, bucket.firstMs, bucket.lastMs);
            } catch (Throwable error) {
                Log.w(TAG, "app access report failed", error);
            }
        }
        if (!all && next != Long.MAX_VALUE) handler.postDelayed(flush, Math.max(0L, next - now));
    }

    private boolean onVirtualDisplay(String packageName) {
        long now = SystemClock.elapsedRealtime();
        long[] cached = onDisplay.get(packageName);
        // Only cache positive display hits so an app opened immediately after a background op is never missed.
        if (cached != null && cached[0] == 1L && now - cached[1] < DISPLAY_CHECK_MS) return true;
        int id = displayId.getAsInt();
        boolean on = id > Display.DEFAULT_DISPLAY && DisplayContentInspector.findRootTaskForPackage(id, packageName) >= 0;
        if (onDisplay.size() > 256) onDisplay.clear();
        if (on) onDisplay.put(packageName, new long[]{1L, now});
        else onDisplay.remove(packageName);
        return on;
    }
}
