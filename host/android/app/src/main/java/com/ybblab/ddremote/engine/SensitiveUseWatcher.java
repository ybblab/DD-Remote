// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.engine;

import android.app.AppOpsManager;
import android.content.Context;
import android.os.Handler;
import android.util.Log;
import android.view.Display;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * Tells the owning app each time an app on the isolated virtual display starts or stops using the camera, the
 * microphone or location, so the phone's owner gets a notification and a log entry for every use.
 *
 * Android records these uses as app-op activity. The shell identity holds WATCH_APPOPS, so the engine sees them
 * for every app; it only reports an app that has a task on its own virtual display, which is what a controller
 * can operate. The two location ops count as one use.
 */
final class SensitiveUseWatcher {
    interface Listener {
        void onUse(String kind, String packageName, boolean active);
    }

    static final String CAMERA = "camera";
    static final String MICROPHONE = "microphone";
    static final String LOCATION = "location";

    private static final String TAG = "DDRemoteEngine";
    private static final String[] OPS = {
            AppOpsManager.OPSTR_CAMERA,
            AppOpsManager.OPSTR_RECORD_AUDIO,
            AppOpsManager.OPSTR_MONITOR_LOCATION,
            AppOpsManager.OPSTR_MONITOR_HIGH_POWER_LOCATION,
    };

    private final Handler handler;
    private final IntSupplier displayId;
    private final int ownerUid;
    private final Listener listener;
    /** Active ops per reported use ("kind|uid|package"), so a use ends only when its last op does. */
    private final Map<String, Integer> active = new HashMap<>();
    private AppOpsManager.OnOpActiveChangedListener callback;
    private AppOpsManager appOps;

    SensitiveUseWatcher(Handler handler, IntSupplier displayId, int ownerUid, Listener listener) {
        this.handler = handler;
        this.displayId = displayId;
        this.ownerUid = ownerUid;
        this.listener = listener;
    }

    void start(Context context) {
        try {
            appOps = context.getSystemService(AppOpsManager.class);
            callback = this::onOpActiveChanged;
            appOps.startWatchingActive(OPS, handler::post, callback);
        } catch (Throwable error) {
            Log.w(TAG, "sensitive use watching unavailable", error);
            appOps = null;
            callback = null;
        }
    }

    void stop() {
        if (appOps != null && callback != null) {
            try {
                appOps.stopWatchingActive(callback);
            } catch (Throwable ignored) {
            }
        }
        appOps = null;
        callback = null;
    }

    private void onOpActiveChanged(String op, int uid, String packageName, boolean nowActive) {
        if (packageName == null || uid == ownerUid || !DisplayContentInspector.isEngineUserUid(uid)) {
            return;
        }
        String kind = kindOf(op);
        if (kind == null) return;
        String key = kind + "|" + uid + "|" + packageName;
        Integer count = active.get(key);
        if (nowActive) {
            if (count == null) {
                if (!onVirtualDisplay(packageName)) return;
                active.put(key, 1);
                listener.onUse(kind, packageName, true);
            } else {
                active.put(key, count + 1);
            }
        } else if (count != null) {
            if (count > 1) {
                active.put(key, count - 1);
            } else {
                active.remove(key);
                listener.onUse(kind, packageName, false);
            }
        }
    }

    private boolean onVirtualDisplay(String packageName) {
        int id = displayId.getAsInt();
        return id > Display.DEFAULT_DISPLAY && DisplayContentInspector.findRootTaskForPackage(id, packageName) >= 0;
    }

    private static String kindOf(String op) {
        if (AppOpsManager.OPSTR_CAMERA.equals(op)) return CAMERA;
        if (AppOpsManager.OPSTR_RECORD_AUDIO.equals(op)) return MICROPHONE;
        if (AppOpsManager.OPSTR_MONITOR_LOCATION.equals(op) || AppOpsManager.OPSTR_MONITOR_HIGH_POWER_LOCATION.equals(op)) {
            return LOCATION;
        }
        return null;
    }
}
