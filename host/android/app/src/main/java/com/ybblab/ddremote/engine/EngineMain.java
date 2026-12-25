// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.engine;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.FileObserver;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.view.KeyEvent;

import org.json.JSONObject;

import java.io.File;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Shell-identity remote engine process. Owns one VirtualDisplay via {@link VirtualDisplayController}
 * and hands its protected Binder to the owning app only after verifying package identity.
 */
public final class EngineMain {
    public static final int PROTOCOL_VERSION = 22;
    private static final int MAX_FRAME = 512 * 1024;
    private static final int DEFAULT_WIDTH = 720, DEFAULT_HEIGHT = 1280, DEFAULT_DENSITY = 320;
    private static final int MIN_SIDE = 360, MAX_SIDE = 3840, MAX_PIXELS = 4_700_000;
    private static final String PACKAGE = "com.ybblab.ddremote";
    private static final String ACTION = "com.ybblab.ddremote.action.ENGINE_READY";
    static final File DIRECTORY = new File("/data/local/tmp/com.ybblab.ddremote");
    private static final Set<Integer> ALLOWED_KEYS = new HashSet<>(Arrays.asList(
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_ESCAPE
    ));

    private static volatile boolean running = true;
    private static FileChannel leaseChannel;
    private static FileLock lease;
    private static FileObserver watcher;
    private static volatile boolean appDebuggable;

    public static void main(String[] args) throws Exception {
        if (Process.myUid() != 2000 || args.length != 1) {
            throw new SecurityException("shell identity required");
        }
        int appUid = Integer.parseInt(args[0]);
        DIRECTORY.mkdirs();
        android.system.StructStat dirStat = android.system.Os.lstat(DIRECTORY.getAbsolutePath());
        if (!android.system.OsConstants.S_ISDIR(dirStat.st_mode) || dirStat.st_uid != 2000) {
            throw new SecurityException("invalid engine directory");
        }
        android.system.Os.chmod(DIRECTORY.getAbsolutePath(), 0700);
        leaseChannel = FileChannel.open(new File(DIRECTORY, "engine.lock").toPath(),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        lease = leaseChannel.tryLock();
        if (lease == null) {
            new File(DIRECTORY, "reoffer").createNewFile();
            for (int i = 0; i < 50 && lease == null; i++) {
                Thread.sleep(100L);
                lease = leaseChannel.tryLock();
            }
            if (lease == null) {
                leaseChannel.close();
                return;
            }
        }
        Looper.prepareMainLooper();
        VirtualDisplayController controller = new VirtualDisplayController();
        // An engine that stopped without cleaning up may have left the DD-Remote keyboard selected.
        controller.releaseKeyboardLater();
        Context context = controller.resolveContext();
        PackageInfo installed = context.getPackageManager().getPackageInfo(PACKAGE, 0);
        if (installed.applicationInfo == null || installed.applicationInfo.uid != appUid ||
                !installed.applicationInfo.sourceDir.equals(System.getProperty("java.class.path", ""))) {
            throw new SecurityException("application identity changed");
        }
        appDebuggable = (installed.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        String source = installed.applicationInfo.sourceDir;
        long updated = installed.lastUpdateTime;
        Handler handler = new Handler(Looper.getMainLooper());
        EngineBinder[] binderRef = new EngineBinder[1];
        android.app.ActivityManager activityManager = context.getSystemService(android.app.ActivityManager.class);
        AudioStreamer audio = new AudioStreamer(context, handler, () -> controller.audioPackages(activityManager),
                new AudioStreamer.PacketListener() {
            @Override
            public void onState(AudioStreamer.State state) {
                EngineBinder target = binderRef[0];
                if (target == null) return;
                try {
                    target.pushState(audioStateJson(state).put("type", "audio_state").toString());
                } catch (Exception ignored) {
                }
            }

            @Override
            public void onPacket(int streamId, long ptsUs, int flags, byte[] data) {
                EngineBinder target = binderRef[0];
                if (target != null) target.pushAudio(streamId, ptsUs, flags, data);
            }
        });
        EngineBinder binder = new EngineBinder(controller, audio, appUid, handler);
        binderRef[0] = binder;
        SensitiveUseWatcher sensitiveUse = new SensitiveUseWatcher(handler, controller::getDisplayId, appUid,
                (kind, packageName, active) -> {
                    try {
                        binder.pushState(new JSONObject()
                                .put("type", "sensitive_use")
                                .put("kind", kind)
                                .put("package", packageName)
                                .put("active", active)
                                .toString());
                    } catch (Exception ignored) {
                    }
                });
        sensitiveUse.start(context);
        AppAccessWatcher appAccess = new AppAccessWatcher(handler, controller::getDisplayId, appUid,
                (kind, packageName, count, firstMs, lastMs) -> {
                    try {
                        binder.pushState(new JSONObject()
                                .put("type", "app_access")
                                .put("kind", kind)
                                .put("package", packageName)
                                .put("count", count)
                                .put("firstMs", firstMs)
                                .put("lastMs", lastMs)
                                .toString());
                    } catch (Exception ignored) {
                    }
                });
        appAccess.start(context);
        binder.onCleanup = () -> {
            try { appAccess.stop(); } catch (Throwable ignored) {}
            try { sensitiveUse.stop(); } catch (Throwable ignored) {}
            try { if (watcher != null) watcher.stopWatching(); } catch (Throwable ignored) {}
            try { if (lease != null) lease.release(); } catch (Throwable ignored) {}
            try { if (leaseChannel != null) leaseChannel.close(); } catch (Throwable ignored) {}
        };
        controller.setFrameListener(new VirtualDisplayController.FrameListener() {
            @Override
            public void onFrame(long frameAtMs, byte[] jpeg) {
                binder.pushFrame(frameAtMs, jpeg);
            }

            @Override
            public void onH264Config(int streamId, String codec, int width, int height) {
                try {
                    binder.pushState(new JSONObject()
                            .put("type", "video_config")
                            .put("streamId", streamId)
                            .put("codec", codec)
                            .put("width", width)
                            .put("height", height)
                            .put("displayWidth", controller.getWidth())
                            .put("displayHeight", controller.getHeight())
                            .toString());
                } catch (Exception ignored) {
                }
            }

            @Override
            public void onH264Packet(int streamId, long ptsUs, int flags, byte[] data) {
                binder.pushH264(streamId, ptsUs, flags, data);
            }
        });

        Runnable offer = () -> {
            if (!running || binder.attached) return;
            try {
                Bundle extras = new Bundle();
                extras.putBinder("binder", binder);
                extras.putInt("uid", 2000);
                extras.putInt("protocol", PROTOCOL_VERSION);
                extras.putString("source", source);
                extras.putLong("updated", updated);
                Intent intent = new Intent(ACTION).setPackage(PACKAGE)
                        .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_REPLACE_PENDING)
                        .putExtras(extras);
                context.sendBroadcast(intent);
            } catch (Exception error) {
                android.util.Log.w("DDRemoteEngine", "binder offer failed", error);
            }
        };
        binder.offer = offer;
        watcher = new FileObserver(DIRECTORY.getAbsolutePath(),
                FileObserver.CREATE | FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO) {
            @Override
            public void onEvent(int event, String path) {
                if ("reoffer".equals(path)) {
                    new File(DIRECTORY, "reoffer").delete();
                    handler.post(() -> {
                        try {
                            PackageInfo current = context.getPackageManager().getPackageInfo(PACKAGE, 0);
                            if (current.applicationInfo == null || !source.equals(current.applicationInfo.sourceDir)
                                    || current.lastUpdateTime != updated) {
                                binder.shutdown();
                                return;
                            }
                            offer.run();
                        } catch (Exception missing) {
                            binder.shutdown();
                        }
                    });
                }
            }
        };
        watcher.startWatching();
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (!running) return;
                try {
                    PackageInfo current = context.getPackageManager().getPackageInfo(PACKAGE, 0);
                    if (current.applicationInfo == null || !source.equals(current.applicationInfo.sourceDir)
                            || current.lastUpdateTime != updated) {
                        binder.shutdown();
                        return;
                    }
                } catch (Exception missing) {
                    binder.shutdown();
                    return;
                }
                offer.run();
                long delay = android.os.SystemClock.elapsedRealtime() < binder.fastOfferUntilMs ? 1000L : 3000L;
                handler.postDelayed(this, delay);
            }
        });
        Looper.loop();
        appAccess.stop();
        sensitiveUse.stop();
        watcher.stopWatching();
        if (lease != null) lease.release();
        leaseChannel.close();
    }

    private static final class EngineBinder extends IRemoteEngine.Stub {
        final VirtualDisplayController controller;
        final AudioStreamer audio;
        final int ownerUid;
        final Handler handler;
        volatile boolean attached;
        volatile long fastOfferUntilMs = android.os.SystemClock.elapsedRealtime() + 15_000L;
        volatile IRemoteEngineListener listener;
        private volatile IRemoteTextInput textInput;
        volatile boolean waitingForKey;
        Runnable offer;
        Runnable onCleanup;
        IBinder owner;
        IBinder.DeathRecipient death;

        EngineBinder(VirtualDisplayController controller, AudioStreamer audio, int ownerUid, Handler handler) {
            this.controller = controller;
            this.audio = audio;
            this.ownerUid = ownerUid;
            this.handler = handler;
        }

        private void checkOwner() {
            if (Binder.getCallingUid() != ownerUid) {
                throw new SecurityException("caller is not the owning app");
            }
        }

        void pushFrame(long frameAtMs, byte[] jpeg) {
            IRemoteEngineListener target = listener;
            if (target == null || !attached || !running) return;
            try {
                target.onFrame(frameAtMs, jpeg);
            } catch (android.os.RemoteException ignored) {
                // The owner's death recipient handles a lost listener. A busy Binder can also reject a frame.
            }
        }

        void pushH264(int streamId, long ptsUs, int flags, byte[] data) {
            IRemoteEngineListener target = listener;
            if (target == null || !attached || !running) return;
            boolean key = (flags & H264Encoder.FLAG_KEY_FRAME) != 0;
            if (waitingForKey && !key) return;
            try {
                target.onH264(streamId, ptsUs, flags, data);
                waitingForKey = false;
            } catch (android.os.TransactionTooLargeException tooLarge) {
                waitingForKey = true;
                handler.post(controller::onH264DeliveryTooLarge);
            } catch (android.os.RemoteException ignored) {
                if (!waitingForKey) handler.post(controller::requestKeyFrame);
                waitingForKey = true;
            }
        }

        void pushAudio(int streamId, long ptsUs, int flags, byte[] data) {
            IRemoteEngineListener target = listener;
            if (target == null || !attached || !running) return;
            try {
                target.onAudio(streamId, ptsUs, flags, data);
            } catch (android.os.RemoteException ignored) {
            }
        }

        void pushState(String json) {
            IRemoteEngineListener target = listener;
            if (target == null || !attached || !running) return;
            try {
                target.onState(json);
            } catch (Throwable ignored) {
            }
        }

        @Override
        public int getProtocolVersion() {
            checkOwner();
            return PROTOCOL_VERSION;
        }

        @Override
        public int getUid() {
            checkOwner();
            return Process.myUid();
        }

        @Override
        public synchronized void attach(IBinder token, IRemoteEngineListener listener, IRemoteTextInput textInput) {
            checkOwner();
            if (token == null || !token.isBinderAlive()) {
                throw new IllegalArgumentException("owner unavailable");
            }
            if (owner != null && death != null) owner.unlinkToDeath(death, 0);
            owner = token;
            this.listener = listener;
            this.textInput = textInput;
            waitingForKey = false;
            death = () -> {
                attached = false;
                this.listener = null;
                this.textInput = null;
                fastOfferUntilMs = android.os.SystemClock.elapsedRealtime() + 15_000L;
                controller.setStreamEnabled(false);
                audio.close(); // the owning app is gone: the sound goes back to the speaker
                handler.post(offer);
            };
            try {
                owner.linkToDeath(death, 0);
                attached = true;
            } catch (android.os.RemoteException gone) {
                throw new IllegalStateException("owner unavailable");
            }
        }

        /** Input commands. They keep their own order but never wait behind a launch, an encoder restart or similar. */
        private static final Set<String> INPUT_OPS = new HashSet<>(Arrays.asList(
                "touch", "tap", "swipe", "scroll", "key", "keyev", "text", "compose"));
        private final Object inputGate = new Object();
        /** The frame already captured is read without the main lock: it must not wait for the encoder to start. */
        private final Object frameGate = new Object();

        @Override
        public Bundle execute(String raw) {
            checkOwner();
            String op = raw != null && raw.length() <= 16384 ? opOf(raw) : "";
            if (INPUT_OPS.contains(op)) {
                synchronized (inputGate) {
                    return executeLocked(raw);
                }
            }
            if ("frame".equals(op) && raw.contains("\"captured\":true")) {
                synchronized (frameGate) {
                    return executeLocked(raw);
                }
            }
            synchronized (this) {
                return executeLocked(raw);
            }
        }

        private static String opOf(String raw) {
            try {
                JSONObject command = new JSONObject(raw);
                return command.optString("op");
            } catch (Exception error) {
                return "";
            }
        }

        private Bundle executeLocked(String raw) {
            checkOwner();
            if (raw == null || raw.length() > 16384) {
                throw new IllegalArgumentException("invalid command");
            }
            long identity = Binder.clearCallingIdentity();
            try {
                Reply reply = EngineMain.execute(controller, audio, textInput, new JSONObject(raw));
                if (reply.payload != null && reply.payload.length > MAX_FRAME) {
                    throw new IllegalStateException("frame too large");
                }
                Bundle result = new Bundle();
                result.putString("json", reply.json.toString());
                if (reply.payload != null) result.putByteArray("payload", reply.payload);
                if (!running) handler.postDelayed(() -> shutdown(0), 200L);
                return result;
            } catch (Throwable error) {
                Bundle result = new Bundle();
                try {
                    result.putString("json", new JSONObject().put("ok", false).put("error", safeError(error)).toString());
                } catch (Exception ignored) {
                    result.putString("json", "{\"ok\":false}");
                }
                return result;
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        void shutdown() {
            shutdown(1);
        }

        void shutdown(int exitCode) {
            running = false;
            audio.close();
            controller.releaseKeyboard();
            controller.shutdown();
            Runnable cleanup = onCleanup;
            if (cleanup != null) cleanup.run();
            // Exit 0 on intentional stop so the supervisor stops cleanly; exit non-zero on APK change so it restarts.
            System.exit(exitCode);
        }
    }

    private static void checkDisplaySize(int w, int h) {
        if (Math.min(w, h) < MIN_SIDE || w > MAX_SIDE || h > MAX_SIDE || (long) w * h > MAX_PIXELS
                || (w & 1) != 0 || (h & 1) != 0) {
            throw new IllegalArgumentException("unsupported display size");
        }
    }

    /** The requested density, or one that keeps the phone's proportions for the screen's short side. */
    private static int densityFor(JSONObject request, int w, int h) {
        int asked = request.optInt("density", 0);
        if (asked >= 120 && asked <= 640) return asked;
        return Math.max(160, Math.round(DEFAULT_DENSITY * (Math.min(w, h) / (float) DEFAULT_WIDTH)));
    }

    private static JSONObject audioStateJson(AudioStreamer.State state) throws Exception {
        return new JSONObject()
                .put("ok", state.error.isEmpty())
                .put("running", state.running)
                .put("streamId", state.streamId)
                .put("codec", state.codec)
                .put("sampleRate", state.sampleRate)
                .put("channels", state.channels)
                .put("backend", state.backend)
                .put("error", state.error);
    }

    private static Reply execute(VirtualDisplayController controller, AudioStreamer audio, IRemoteTextInput textInput,
            JSONObject request) throws Exception {
        String op = request.getString("op");
        int id = controller.getDisplayId();
        JSONObject result = new JSONObject().put("ok", true).put("display", id);
        switch (op) {
            case "audio": {
                AudioStreamer.State state = audio.configure(request.optBoolean("enabled", false),
                        request.optString("codec", "opus"));
                return new Reply(audioStateJson(state).put("display", id), null);
            }
            case "app_policy": {
                org.json.JSONArray entries = request.getJSONArray("packages");
                java.util.Set<String> packages = new java.util.HashSet<>();
                for (int i = 0; i < entries.length(); i++) {
                    packages.add(entries.getString(i));
                }
                boolean released = controller.setAllowedPackages(packages);
                if (released) audio.close();
                result.put("released", released);
                return new Reply(result, null);
            }
            case "tasks":
                result.put("tasks", DisplayContentInspector.virtualTasks(id, new ComponentName(PACKAGE, PACKAGE + ".VirtualHomeActivity")));
                return new Reply(result, null);
            case "close_task":
                boolean closed = DisplayContentInspector.closeVirtualTask(id, request.getInt("id"),
                        ComponentName.unflattenFromString(request.getString("component")),
                        new ComponentName(PACKAGE, PACKAGE + ".VirtualHomeActivity"));
                if (closed) audio.onTasksChanged();
                result.put("ok", closed);
                return new Reply(result, null);
            case "open_task": {
                ComponentName component = ComponentName.unflattenFromString(request.getString("component"));
                boolean opened = controller.openTask(request.getInt("id"), component);
                result.put("ok", opened);
                return new Reply(result, null);
            }
            case "display_health": {
                result.put("ok", controller.maintainDisplay());
                return new Reply(result, null);
            }
            case "status": {
                Bundle info = controller.inspect();
                result.put("status", info.getString("status"));
                result.put("protocol", PROTOCOL_VERSION);
                result.put("pid", Process.myPid());
                result.put("interactive", info.getBoolean("interactive"));
                result.put("virtualTouchscreen", info.getBoolean("virtualTouchscreen"));
                result.put("displayGroup", info.getInt("displayGroup"));
                result.put("activityCount", info.getInt("activityCount"));
                result.put("topComponent", info.getString("topComponent"));
                result.put("leakedToDefaultDisplay", info.getBoolean("leakedToDefaultDisplay"));
                result.put("frameAt", info.getLong("frameAtMs"));
                result.put("width", controller.getWidth()).put("height", controller.getHeight())
                        .put("density", controller.getDensity());
                int[] nativeScreen = controller.nativeScreen();
                result.put("nativeWidth", nativeScreen[0]).put("nativeHeight", nativeScreen[1]).put("nativeDpi", nativeScreen[2]);
                return new Reply(result, null);
            }
            case "start": {
                int[] nativeScreen = controller.nativeScreen();
                boolean own = request.has("width") && request.has("height");
                int w = own ? request.getInt("width") : nativeScreen[0], h = own ? request.getInt("height") : nativeScreen[1];
                checkDisplaySize(w, h);
                boolean started = controller.start(w, h, own ? densityFor(request, w, h) : nativeScreen[2]);
                controller.setStreamQuality(60, 0, request.optInt("scale", 800));
                id = controller.getDisplayId();
                result.put("ok", started && id > 0)
                        .put("display", id)
                        .put("width", controller.getWidth())
                        .put("height", controller.getHeight());
                if (!started) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "resize": {
                int[] nativeScreen = controller.nativeScreen();
                boolean own = request.has("width") && request.has("height");
                int w = own ? request.getInt("width") : nativeScreen[0], h = own ? request.getInt("height") : nativeScreen[1];
                checkDisplaySize(w, h);
                boolean ok = controller.resize(w, h, own ? densityFor(request, w, h) : nativeScreen[2]);
                result.put("ok", ok).put("width", controller.getWidth()).put("height", controller.getHeight())
                        .put("density", controller.getDensity());
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "home": {
                boolean ok = controller.launchHome();
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "stream": {
                boolean jpeg = request.has("jpeg") ? request.optBoolean("jpeg", false) : request.optBoolean("enabled", false);
                boolean h264 = request.optBoolean("h264", false);
                controller.setStreamConfig(jpeg, h264);
                if (request.optBoolean("keyframe", false)) {
                    controller.refreshStream();
                }
                result.put("h264Active", controller.isH264Active());
                result.put("codec", controller.getH264CodecString());
                result.put("streamId", controller.streamId());
                result.put("streamWidth", controller.streamWidth()).put("streamHeight", controller.streamHeight());
                return new Reply(result, null);
            }
            case "keyframe": {
                controller.refreshStream();
                result.put("h264Active", controller.isH264Active());
                result.put("codec", controller.getH264CodecString());
                return new Reply(result, null);
            }
            case "screen_locked": {
                boolean ok = controller.onScreenLocked();
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "screen_unlocked": {
                boolean ok = controller.onScreenUnlocked();
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "frame": {
                if (id <= 0) throw new IllegalStateException("virtual display unavailable");
                Bundle frame = request.optBoolean("captured") ? controller.capturedFrame() : controller.capturePreviewFrame();
                byte[] jpeg = frame == null ? null : frame.getByteArray("jpeg");
                if (jpeg == null) throw new IllegalStateException("frame not ready");
                result.put("frameAt", frame.getLong("frameAtMs")).put("width", controller.getWidth()).put("height", controller.getHeight());
                return new Reply(result, jpeg);
            }
            case "launch": {
                String raw = request.getString("component");
                ComponentName component = ComponentName.unflattenFromString(raw);
                if (component == null
                        || !component.getPackageName().matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
                        || !component.getClassName().matches("[A-Za-z0-9_.$]+")
                        || (PACKAGE.equals(component.getPackageName()) && (!appDebuggable || !component.getClassName().endsWith(".TestActivity")))) {
                    throw new IllegalArgumentException("invalid activity");
                }
                VirtualDisplayController.Launch launch = controller.launchActivity(component);
                boolean ok = launch == VirtualDisplayController.Launch.STARTED;
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                // Android can accept a launch but put it on the phone instead of the virtual display.
                if (launch != VirtualDisplayController.Launch.REJECTED) {
                    audio.onTasksChanged();
                    Bundle info = controller.inspect();
                    result.put("leakedToDefaultDisplay", info.getBoolean("leakedToDefaultDisplay"));
                    result.put("topComponent", info.getString("topComponent"));
                }
                return new Reply(result, null);
            }
            case "tap": {
                int x = coordinate(request, "x", controller.getWidth()), y = coordinate(request, "y", controller.getHeight());
                boolean ok = controller.tap(x, y);
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "touch": {
                int action = request.getInt("action");
                org.json.JSONArray points = request.getJSONArray("pts");
                int n = points.length();
                if (n < 1 || n > VirtualDisplayController.MAX_POINTERS) throw new IllegalArgumentException("pointer count");
                int[] ids = new int[n], xs = new int[n], ys = new int[n];
                for (int i = 0; i < n; i++) {
                    JSONObject point = points.getJSONObject(i);
                    ids[i] = point.getInt("id");
                    if (ids[i] < 0 || ids[i] >= 32) throw new IllegalArgumentException("pointer id");
                    xs[i] = coordinate(point, "x", controller.getWidth());
                    ys[i] = coordinate(point, "y", controller.getHeight());
                }
                long downTime = request.optLong("downTime", System.currentTimeMillis());
                long eventTime = request.optLong("eventTime", downTime);
                boolean ok = controller.touch(action, request.optInt("idx", 0), ids, xs, ys, downTime, eventTime);
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "keyev": {
                int key = request.getInt("key");
                int meta = request.optInt("meta", 0) & ALLOWED_META;
                if (!isAllowedKeyEvent(key, meta)) throw new IllegalArgumentException("unsupported key");
                boolean ok = controller.keyEvent(key, request.optBoolean("down", true), meta, request.optInt("repeat", 0));
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "scroll": {
                int x = coordinate(request, "x", controller.getWidth()), y = coordinate(request, "y", controller.getHeight());
                float dx = (float) Math.max(-12.0, Math.min(12.0, request.optDouble("dx", 0.0)));
                float dy = (float) Math.max(-12.0, Math.min(12.0, request.optDouble("dy", 0.0)));
                boolean ok = controller.scroll(x, y, dx, dy);
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "quality": {
                controller.setStreamQuality(request.optInt("fps", 60), request.optInt("bitrate", 0), request.optInt("scale", 1000));
                return new Reply(result, null);
            }
            case "swipe": {
                int x1 = coordinate(request, "x1", controller.getWidth()), y1 = coordinate(request, "y1", controller.getHeight());
                int x2 = coordinate(request, "x2", controller.getWidth()), y2 = coordinate(request, "y2", controller.getHeight());
                int duration = Math.max(80, Math.min(request.optInt("duration", 300), 3000));
                boolean ok = controller.swipe(x1, y1, x2, y2, duration);
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "key": {
                int key = request.getInt("key");
                if (!ALLOWED_KEYS.contains(key)) throw new IllegalArgumentException("unsupported key");
                boolean ok = controller.key(key);
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "text": {
                String text = request.getString("text");
                if (text.length() > 1024) throw new IllegalArgumentException("text too long");
                boolean ok = controller.text(text, textInput);
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "compose": {
                String text = request.getString("text");
                if (text.length() > 1024) throw new IllegalArgumentException("text too long");
                boolean ok = controller.compose(text, textInput);
                result.put("ok", ok);
                if (!ok) result.put("error", controller.getLastError());
                return new Reply(result, null);
            }
            case "select_keyboard": {
                controller.selectKeyboardLater();
                result.put("ok", true);
                return new Reply(result, null);
            }
            case "release_keyboard": {
                // In order with selecting it, off this thread: the next session does not wait for it.
                controller.releaseKeyboardLater();
                result.put("ok", true);
                return new Reply(result, null);
            }
            case "release_display": {
                audio.close();
                // Before the display goes: Android must not start a keyboard for a display it has just removed.
                controller.releaseKeyboard();
                boolean ok = controller.shutdown();
                result.put("ok", ok).put("display", controller.getDisplayId());
                return new Reply(result, null);
            }
            case "stop":
                running = false;
                return new Reply(result, null);
            default:
                throw new IllegalArgumentException("unsupported operation");
        }
    }

    private static final int ALLOWED_META = KeyEvent.META_SHIFT_ON | KeyEvent.META_ALT_ON | KeyEvent.META_CTRL_ON
            | KeyEvent.META_CAPS_LOCK_ON | KeyEvent.META_SHIFT_LEFT_ON
            | KeyEvent.META_SHIFT_RIGHT_ON | KeyEvent.META_CTRL_LEFT_ON | KeyEvent.META_CTRL_RIGHT_ON
            | KeyEvent.META_ALT_LEFT_ON | KeyEvent.META_ALT_RIGHT_ON;

    private static final int ALT_META_MASK = KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON | KeyEvent.META_ALT_RIGHT_ON;

    /** Keys and modifier combinations safe to forward to an allowed app (no global system/call/app-launch keys). */
    static boolean isAllowedKeyEvent(int key, int meta) {
        if (!isTypingKey(key)) return false;
        int cleanMeta = meta & ALLOWED_META;
        // Alt+Tab and Alt+Escape are intercepted globally by PhoneWindowManager to open Recents / switch tasks.
        if ((cleanMeta & ALT_META_MASK) != 0
                && (key == KeyEvent.KEYCODE_TAB || key == KeyEvent.KEYCODE_ESCAPE)) {
            return false;
        }
        return true;
    }

    /** Keys a keyboard types with: letters, digits, punctuation, editing, navigation and modifiers (no Meta/system shortcuts). */
    static boolean isTypingKey(int key) {
        return (key >= KeyEvent.KEYCODE_0 && key <= KeyEvent.KEYCODE_9)
                || key == KeyEvent.KEYCODE_STAR || key == KeyEvent.KEYCODE_POUND
                || (key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_CENTER)
                || (key >= KeyEvent.KEYCODE_A && key <= KeyEvent.KEYCODE_Z)
                || key == KeyEvent.KEYCODE_COMMA || key == KeyEvent.KEYCODE_PERIOD
                || (key >= KeyEvent.KEYCODE_GRAVE && key <= KeyEvent.KEYCODE_SLASH)
                || key == KeyEvent.KEYCODE_AT || key == KeyEvent.KEYCODE_PLUS
                || (key >= KeyEvent.KEYCODE_PAGE_UP && key <= KeyEvent.KEYCODE_PAGE_DOWN)
                || (key >= KeyEvent.KEYCODE_ESCAPE && key <= KeyEvent.KEYCODE_CAPS_LOCK)
                || (key >= KeyEvent.KEYCODE_MOVE_HOME && key <= KeyEvent.KEYCODE_MOVE_END)
                || key == KeyEvent.KEYCODE_INSERT || key == KeyEvent.KEYCODE_FORWARD
                || (key >= KeyEvent.KEYCODE_NUMPAD_0 && key <= KeyEvent.KEYCODE_NUMPAD_EQUALS)
                || key == KeyEvent.KEYCODE_DEL || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_TAB
                || key == KeyEvent.KEYCODE_SPACE || key == KeyEvent.KEYCODE_BACK
                || key == KeyEvent.KEYCODE_FORWARD_DEL || key == KeyEvent.KEYCODE_BREAK
                || key == KeyEvent.KEYCODE_SHIFT_LEFT || key == KeyEvent.KEYCODE_SHIFT_RIGHT
                || key == KeyEvent.KEYCODE_ALT_LEFT || key == KeyEvent.KEYCODE_ALT_RIGHT
                || key == KeyEvent.KEYCODE_CTRL_LEFT || key == KeyEvent.KEYCODE_CTRL_RIGHT;
    }

    private static int coordinate(JSONObject value, String key, int max) throws Exception {
        int n = value.getInt(key);
        if (n < 0 || n >= max) throw new IllegalArgumentException("coordinate outside display");
        return n;
    }

    private static String safeError(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String name = root.getClass().getSimpleName();
        String message = root.getMessage();
        return message == null ? name : name + ": " + message.substring(0, Math.min(message.length(), 180));
    }

    private static final class Reply {
        final JSONObject json;
        final byte[] payload;

        Reply(JSONObject json, byte[] payload) {
            this.json = json;
            this.payload = payload;
        }
    }
}
