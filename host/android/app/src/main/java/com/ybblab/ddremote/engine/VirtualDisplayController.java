// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.engine;

import com.ybblab.ddremote.BoundedInput;
import com.ybblab.ddremote.RemoteInputMethod;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.hardware.display.VirtualDisplayConfig;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Self-contained shell-identity VirtualDisplay controller.
 * Owns display creation, power-group wakeup, surface reattach on lock/unlock,
 * leak inspection, frame capture/push, and display-scoped input injection.
 */
final class VirtualDisplayController {
    private static final String TAG = "RemoteVDisplay";
    private static final String DISPLAY_NAME = "DD-Remote Display";
    private static final String VIRTUAL_DEVICE_NAME = "DD-Remote";
    private static final String COMPANION_MAC = "02:00:00:00:dd:01";
    private static final String COMPANION_PROFILE = "android.app.role.COMPANION_DEVICE_APP_STREAMING";
    private static final int LOCK_STATE_ALWAYS_UNLOCKED = 1;
    private static final int USER_ACTIVITY_EVENT_TOUCH = 2;
    private static final Pattern ASSOCIATION_ID_PATTERN = Pattern.compile("mId=(\\d+)");
    /** How long a newly selected keyboard may take to connect to the focused editor. */
    private static final long KEYBOARD_CONNECT_MS = 900;
    /** How long an editor that just took focus may take to reach the selected keyboard. */
    private static final long KEYBOARD_SETTLE_MS = 250;
    private static final long KEYBOARD_CHECK_INTERVAL_MS = 3_000;
    private static final String WAKE_LOCK_TAG = "DDRemote:Display";
    private static final int SCREEN_BRIGHT_WAKE_LOCK = 0x0000000a;
    private static final int ACQUIRE_CAUSES_WAKEUP = 0x10000000;
    private static final int WAKE_REASON_APPLICATION = 2;
    private static final long WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L;
    private static final long INTERACTIVE_REUSE_MS = 800L;
    private static final long INTERACTIVE_SETTLE_MS = 120L;
    private static final long SURFACE_RECOVERY_INTERVAL_MS = 5000L;
    private static final int INTERACTIVE_ATTEMPTS = 3;
    private static final int INJECT_ASYNC = 0;
    private static final int INJECT_WAIT = 2;
    private static final int INJECT_MAX_ATTEMPTS = 4;
    private static final long INJECT_RETRY_MS = 120L;
    /** Long enough for an app to start drawing its answer to Back. */
    private static final long BACK_SETTLE_MS = 600L;
    private static final long STREAM_MIN_INTERVAL_MS = 33L; // ~30 fps cap
    private static final int STREAM_JPEG_QUALITY = 72;

    interface FrameListener {
        void onFrame(long frameAtMs, byte[] jpeg);
        void onH264Config(int streamId, String codec, int width, int height);
        void onH264Packet(int streamId, long ptsUs, int flags, byte[] data);
    }

    private Context context;
    private Object virtualDevice;
    private volatile boolean deviceKeyboard;
    private volatile Object virtualTouchscreen;
    // Volatile so input can check the display without waiting for the controller's lock.
    private volatile VirtualDisplay display;
    private volatile DisplayState displayState;
    private ImageReader reader;
    private int density = 320;
    private volatile SurfaceTee surfaceTee;
    private H264Encoder h264Encoder;
    private HandlerThread frameThread;
    private volatile FrameLeaseStore<CapturedFrame> frames = new FrameLeaseStore<>(() -> {}, err -> {});
    private final ExecutorService backWatch = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "RemoteBackWatch");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService streamExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "remote-stream-encode");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean streamEncoding = new AtomicBoolean(false);

    private static final ComponentName HOME = new ComponentName("com.ybblab.ddremote", "com.ybblab.ddremote.VirtualHomeActivity");
    private volatile int displayId = -1;
    private volatile Set<String> allowedPackages = Set.of();
    private volatile String permissionControllerPackage;
    private volatile boolean permissionControllerResolved;

    private String permissionControllerPackage() {
        if (!permissionControllerResolved) {
            permissionControllerResolved = true;
            try {
                android.content.pm.PackageManager pm = resolveContext().getPackageManager();
                Object name = android.content.pm.PackageManager.class
                        .getMethod("getPermissionControllerPackageName")
                        .invoke(pm);
                if (name instanceof String && !((String) name).isEmpty()) {
                    permissionControllerPackage = (String) name;
                } else {
                    android.content.pm.ResolveInfo info = pm.resolveActivity(
                            new android.content.Intent("android.content.pm.action.REQUEST_PERMISSIONS"),
                            android.content.pm.PackageManager.MATCH_SYSTEM_ONLY);
                    permissionControllerPackage = info != null && info.activityInfo != null
                            ? info.activityInfo.packageName : null;
                }
            } catch (Throwable ignored) {
                permissionControllerPackage = null;
            }
        }
        return permissionControllerPackage;
    }

    private static final long ALLOWED_CONTENT_CACHE_MS = 200L;
    private volatile boolean cachedAllowedContent;
    private volatile long allowedContentCheckedAtMs;

    private void invalidateAllowedContentCache() {
        allowedContentCheckedAtMs = 0L;
    }

    synchronized boolean setAllowedPackages(Set<String> packages) {
        boolean removed = !packages.containsAll(allowedPackages);
        allowedPackages = Set.copyOf(packages);
        invalidateAllowedContentCache();
        if (removed) releaseDisplay();
        return removed;
    }

    private boolean allowedContent() {
        int id = displayId;
        if (id <= Display.DEFAULT_DISPLAY) return false;
        long now = SystemClock.uptimeMillis();
        long checkedAt = allowedContentCheckedAtMs;
        if (checkedAt != 0L && now - checkedAt < ALLOWED_CONTENT_CACHE_MS) {
            return cachedAllowedContent;
        }
        boolean allowed = DisplayContentInspector.isAllowedContent(id, allowedPackages, HOME, permissionControllerPackage());
        cachedAllowedContent = allowed;
        allowedContentCheckedAtMs = now;
        return allowed;
    }

    Set<String> audioPackages(ActivityManager manager) {
        return DisplayContentInspector.audioPackages(manager, getDisplayId(), allowedPackages, HOME.getPackageName());
    }

    private int width;
    private int height;
    private volatile long latestFrameAtMs;
    private volatile boolean streamEnabled;
    private volatile boolean h264StreamEnabled;
    private volatile int h264StreamId;
    private volatile String h264CodecString = "avc1.42E01F";
    private volatile FrameListener frameListener;
    private volatile String status = "NEW";
    private volatile String lastError = "";
    private volatile String lastLaunchedComponent;
    private Object wakeLock;
    private volatile long lastInteractiveAtMs;
    private volatile long lastDisplayWakeAtMs;
    private long lastSurfaceRecoveryAtMs = -SURFACE_RECOVERY_INTERVAL_MS;
    private final Object inputLock = new Object();
    /** Counts every input that reaches the display, so a later check can tell whether the user did anything since. */
    private volatile long inputSerial;
    // All input commands are serialized by the engine Binder.
    private String inputPackage;
    private int inputUid = -1;
    private DisplayImePolicy imePolicy;
    private final RemoteKeyboard keyboard = new RemoteKeyboard(HOME.getPackageName(),
            new java.io.File(EngineMain.DIRECTORY, "owner-keyboard"));
    private volatile long lastKeyboardCheckAtMs;
    private boolean pointerDown;
    private final VirtualTouchGesture virtualGesture = new VirtualTouchGesture(this::sendVirtualTouch);
    private int lastPointerX;
    private int lastPointerY;
    private long activeTouchDownUptimeMs;
    private long touchClockOffsetMs;
    private long lastTouchEventUptimeMs;

    void setFrameListener(FrameListener listener) {
        this.frameListener = listener;
    }

    synchronized void setStreamConfig(boolean jpegEnabled, boolean h264Enabled) {
        this.streamEnabled = jpegEnabled;
        this.h264StreamEnabled = h264Enabled;
        if (surfaceTee != null) {
            if (h264Enabled && h264Encoder == null && getDisplayId() > Display.DEFAULT_DISPLAY) {
                try {
                    int streamId = ++h264StreamId;
                    int[] aligned = H264Encoder.alignDimensions(streamWidth(), streamHeight());
                    int encW = aligned[0];
                    int encH = aligned[1];
                    int initBitRate = streamBitRate > 0 ? streamBitRate : bitRateFor(encW, encH);
                    H264Encoder enc = new H264Encoder(encW, encH, initBitRate, 60, new H264Encoder.PacketListener() {
                        private String announcedCodec;

                        @Override
                        public void onConfig(String codecString, int w, int h) {
                            if (streamId != h264StreamId) return;
                            if (codecString.equals(announcedCodec)) return;
                            announcedCodec = codecString;
                            h264CodecString = codecString;
                            FrameListener l = frameListener;
                            if (l != null && h264StreamEnabled) l.onH264Config(streamId, codecString, w, h);
                        }

                        @Override
                        public void onPacket(long ptsUs, int flags, byte[] annexB) {
                            FrameListener l = frameListener;
                            if (l == null || !h264StreamEnabled || streamId != h264StreamId) return;
                            if (annexB.length > 512 * 1024) {
                                onH264DeliveryTooLarge();
                                return;
                            }
                            if (allowedContent()) {
                                l.onH264Packet(streamId, ptsUs, flags, annexB);
                            }
                        }

                        @Override
                        public void onError(Throwable error) {
                            handleH264EncoderError(streamId, error);
                        }
                    });
                    surfaceTee.setMaxFps(streamFps);
                    surfaceTee.setH264Size(encW, encH);
                    if (surfaceTee.setH264Target(enc.getInputSurface())) {
                        h264Encoder = enc;
                        encodedWidth = encW;
                        encodedHeight = encH;
                    } else {
                        Log.w(TAG, "SurfaceTee rejected H.264 target surface, falling back to JPEG");
                        try { enc.close(); } catch (Throwable ignored) {}
                        h264Encoder = null;
                        encodedWidth = 0;
                        encodedHeight = 0;
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "H.264 encoder unavailable, keeping JPEG stream", t);
                    h264Encoder = null;
                    encodedWidth = 0;
                    encodedHeight = 0;
                }
            }
            if (!h264Enabled && h264Encoder != null) {
                surfaceTee.setH264Target(null);
                try { h264Encoder.close(); } catch (Throwable ignored) {}
                h264Encoder = null;
                encodedWidth = 0;
                encodedHeight = 0;
            }
            surfaceTee.setJpegContinuous(jpegEnabled || h264Encoder == null);
            if (h264Enabled && h264Encoder != null) {
                h264Encoder.requestSyncFrame();
                surfaceTee.requestH264KeyframeDraw();
            }
        }
        if ((jpegEnabled || h264Encoder == null) && hasFrame()) {
            scheduleStreamPush();
        }
    }

    private synchronized void handleH264EncoderError(int failedStreamId, Throwable error) {
        if (failedStreamId != h264StreamId || h264Encoder == null) return;
        Log.w(TAG, "H.264 encoder failed at runtime, falling back to JPEG", error);
        H264Encoder dead = h264Encoder;
        h264Encoder = null;
        h264CodecString = "";
        if (surfaceTee != null) {
            surfaceTee.setH264Target(null);
            surfaceTee.setJpegContinuous(true);
        }
        try { dead.close(); } catch (Throwable ignored) {}
        if (streamEnabled && hasFrame()) scheduleStreamPush();
    }

    synchronized void onH264DeliveryTooLarge() {
        H264Encoder enc = h264Encoder;
        if (enc == null) return;
        int current = streamBitRate > 0 ? streamBitRate : bitRateFor(streamWidth(), streamHeight());
        int reduced = Math.max(600_000, (int) (current * 0.65));
        if (reduced < current) {
            streamBitRate = reduced;
            enc.setBitRate(reduced);
            Log.w(TAG, "H.264 frame exceeded Binder/delivery cap; stepping bitrate down to " + reduced);
        }
        requestKeyFrame();
    }

    synchronized void requestKeyFrame() {
        if (h264Encoder != null) {
            h264Encoder.requestSyncFrame();
            if (surfaceTee != null) {
                surfaceTee.requestH264KeyframeDraw();
            }
        }
        if (surfaceTee != null) {
            surfaceTee.requestJpegSnapshot();
        }
    }

    String getH264CodecString() {
        return h264Encoder != null ? h264Encoder.getCodecString() : h264CodecString;
    }

    boolean isH264Active() {
        return h264Encoder != null && h264StreamEnabled;
    }

    void setStreamEnabled(boolean enabled) {
        setStreamConfig(enabled, false);
    }

    int getWidth() { return width; }

    int getHeight() { return height; }

    int getDensity() { return density; }

    /** The phone's own screen, upright: short side, long side, dpi. A process with activities cannot tell, so the engine does. */
    int[] nativeScreen() {
        try {
            DisplayManager dm = (DisplayManager) resolveContext().getSystemService(Context.DISPLAY_SERVICE);
            android.util.DisplayMetrics m = new android.util.DisplayMetrics();
            dm.getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m);
            int shortSide = Math.min(m.widthPixels, m.heightPixels) & ~1;
            int longSide = Math.max(m.widthPixels, m.heightPixels) & ~1;
            int dpi = m.densityDpi;
            // Clamp unfolded foldable screens (e.g., 2224x2488 = 5.53M px) into EngineMain's display pixel budget.
            final long maxPixels = 4_700_000L;
            if ((long) shortSide * longSide > maxPixels) {
                double scale = Math.sqrt(maxPixels / (double) ((long) shortSide * longSide));
                shortSide = Math.max(360, ((int) (shortSide * scale)) & ~1);
                longSide = Math.max(360, ((int) (longSide * scale)) & ~1);
                dpi = Math.max(120, Math.min(640, (int) Math.round(dpi * scale)));
            }
            return new int[]{shortSide, longSide, dpi};
        } catch (Throwable t) {
            Log.w(TAG, "native screen unavailable", t);
            return new int[]{1080, 2400, 420};
        }
    }

    synchronized boolean start(int width, int height, int densityDpi) {
        if (getDisplayId() > Display.DEFAULT_DISPLAY) {
            return maintainDisplay();
        }
        releaseDisplay();
        this.width = Math.max(width, 1);
        this.height = Math.max(height, 1);
        this.density = Math.max(densityDpi, 120);
        int density = this.density;
        status = "STARTING";
        lastError = "";

        try {
            Context sys = resolveContext();
            DisplayManager dm = (DisplayManager) sys.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) {
                return fail("DisplayManager unavailable");
            }
            Pipeline pipe = createPipeline(this.width, this.height);
            // releaseDisplay owns every resource before the next framework call can fail.
            frameThread = pipe.thread;
            reader = pipe.reader;
            surfaceTee = pipe.tee;
            frames = pipe.store;

            int flags = PlatformCompat.virtualDisplayFlags(Build.VERSION.SDK_INT);
            Handler mainHandler = new Handler(android.os.Looper.getMainLooper());
            DisplayState state = new DisplayState();
            Object ownedVirtualDevice = null;
            VirtualDisplay created = null;
            // On Android 14+ (API 34+), prefer a VirtualDeviceManager VirtualDisplay with an independent
            // ALWAYS_UNLOCKED display group and VirtualTouchscreen, falling back to DisplayManager if unavailable.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                VirtualDeviceDisplay vdmDisplay = tryCreateVirtualDeviceDisplay(
                        sys, this.width, this.height, density, null, state, mainHandler);
                if (vdmDisplay != null) {
                    created = vdmDisplay.display;
                    ownedVirtualDevice = vdmDisplay.virtualDevice;
                    deviceKeyboard = vdmDisplay.deviceKeyboard;
                }
            }
            // On Android 12 attaching a surface later leaves the display OFF until
            // the asynchronous state update reaches our shared power group.
            Surface initialSurface = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ? pipe.surface : null;
            if (created == null) {
                created = dm.createVirtualDisplay(
                        DISPLAY_NAME, this.width, this.height, density, initialSurface, flags, state, mainHandler);
            }
            virtualDevice = ownedVirtualDevice;
            display = created;
            displayState = state;
            if (created == null || created.getDisplay() == null) {
                releaseDisplay();
                return fail("createVirtualDisplay returned null");
            }
            if (initialSurface == null) created.setSurface(pipe.surface);
            displayId = created.getDisplay().getDisplayId();
            syncActualDisplaySize();
            if (ownedVirtualDevice != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                virtualTouchscreen = tryCreateVirtualTouchscreen(ownedVirtualDevice, displayId, this.width, this.height);
            }
            invalidateAllowedContentCache();
            if (!prepareDisplay("virtual display created", true)) {
                releaseDisplay();
                return fail("virtual display is not interactive");
            }
            configureIme();
            status = "READY";
            return true;
        } catch (Throwable t) {
            releaseDisplay();
            return fail(t.getClass().getSimpleName() + ": " + safeMessage(t));
        }
    }


    private static final class VirtualDeviceDisplay {
        final Object virtualDevice;
        final VirtualDisplay display;
        final boolean deviceKeyboard;

        VirtualDeviceDisplay(Object virtualDevice, VirtualDisplay display, boolean deviceKeyboard) {
            this.virtualDevice = virtualDevice;
            this.display = display;
            this.deviceKeyboard = deviceKeyboard;
        }
    }

    /**
     * Creates a VirtualDisplay owned by a VirtualDeviceManager VirtualDevice so Android 17+ assigns an
     * independent display group that stays ON and unlocked while the physical screen is locked.
     */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private VirtualDeviceDisplay tryCreateVirtualDeviceDisplay(
            Context sys, int w, int h, int densityDpi, Surface surface, DisplayState state, Handler mainHandler
    ) {
        Object createdDevice = null;
        VirtualDisplay createdDisplay = null;
        try {
            int associationId = ensureShellCompanionAssociation();
            if (associationId <= 0) {
                Log.w(TAG, "No matching shell association, using DisplayManager");
                return null;
            }
            Object vdm = sys.getSystemService(Context.VIRTUAL_DEVICE_SERVICE);
            if (vdm == null) return null;
            Class<?> vdmClass = Class.forName("android.companion.virtual.VirtualDeviceManager");
            Class<?> paramsClass = Class.forName("android.companion.virtual.VirtualDeviceParams");
            Class<?> builderClass = Class.forName("android.companion.virtual.VirtualDeviceParams$Builder");
            Object builder = builderClass.getConstructor().newInstance();
            try { builderClass.getMethod("setName", String.class).invoke(builder, VIRTUAL_DEVICE_NAME); } catch (Throwable ignored) {}
            try { builderClass.getMethod("setLockState", int.class).invoke(builder, LOCK_STATE_ALWAYS_UNLOCKED); } catch (Throwable ignored) {}
            // On devices with separate IME selection, "ime set" changes the phone keyboard
            // while the focused virtual display keeps its own input method.
            boolean deviceKeyboard = false;
            try {
                builderClass.getMethod("setInputMethodComponent", ComponentName.class)
                        .invoke(builder, new ComponentName(HOME.getPackageName(), RemoteInputMethod.class.getName()));
                deviceKeyboard = true;
            } catch (NoSuchMethodException unsupported) {
                // Older frameworks select one keyboard for the whole user.
            } catch (ReflectiveOperationException denied) {
                Log.w(TAG, "Could not set the virtual device keyboard", denied);
            }
            Object params = builderClass.getMethod("build").invoke(builder);
            createdDevice = vdmClass.getMethod("createVirtualDevice", int.class, paramsClass)
                    .invoke(vdm, associationId, params);
            if (createdDevice == null) return null;

            int vdmFlags = PlatformCompat.virtualDeviceDisplayFlags(Build.VERSION.SDK_INT);
            VirtualDisplayConfig config = new VirtualDisplayConfig.Builder(DISPLAY_NAME, w, h, densityDpi)
                    .setSurface(surface)
                    .setFlags(vdmFlags)
                    .build();
            Executor executor = mainHandler::post;
            createdDisplay = (VirtualDisplay) createdDevice.getClass()
                    .getMethod("createVirtualDisplay", VirtualDisplayConfig.class, Executor.class, VirtualDisplay.Callback.class)
                    .invoke(createdDevice, config, executor, state);
            if (createdDisplay == null || createdDisplay.getDisplay() == null
                    || displayGroupIdOf(createdDisplay.getDisplay()) <= 0) {
                Log.w(TAG, "VirtualDevice display did not receive an independent display group");
                if (createdDisplay != null) {
                    try { createdDisplay.setSurface(null); } catch (Throwable ignored) {}
                    try { createdDisplay.release(); } catch (Throwable ignored) {}
                }
                closeVirtualDevice(createdDevice);
                return null;
            }
            Log.i(TAG, "Created VirtualDevice display id=" + createdDisplay.getDisplay().getDisplayId()
                    + " group=" + displayGroupIdOf(createdDisplay.getDisplay()));
            return new VirtualDeviceDisplay(createdDevice, createdDisplay, deviceKeyboard);
        } catch (Throwable error) {
            Log.w(TAG, "VirtualDevice display upgrade unavailable; keeping DisplayManager display", error);
            if (createdDisplay != null) {
                try { createdDisplay.setSurface(null); } catch (Throwable ignored) {}
                try { createdDisplay.release(); } catch (Throwable ignored) {}
            }
            closeVirtualDevice(createdDevice);
            return null;
        }
    }

    private static int ensureShellCompanionAssociation() {
        try {
            int userId = DisplayContentInspector.engineUserId();
            int existing = parseShellAssociationId(runCommand("/system/bin/cmd", "companiondevice", "list", String.valueOf(userId)));
            if (existing > 0) return existing;
            runCommand("/system/bin/cmd", "companiondevice", "associate",
                    String.valueOf(userId), "com.android.shell", COMPANION_MAC, COMPANION_PROFILE);
            // Role grants and association persistence can finish after the shell command returns.
            for (int i = 0; i < 4; i++) {
                if (i != 0) SystemClock.sleep(100);
                int id = parseShellAssociationId(runCommand("/system/bin/cmd", "companiondevice", "list", String.valueOf(userId)));
                if (id > 0) return id;
            }
            return -1;
        } catch (Throwable error) {
            Log.w(TAG, "Could not prepare shell companion association", error);
            return -1;
        }
    }

    static int parseShellAssociationId(String listing) {
        if (listing == null || listing.isEmpty()) return -1;
        for (String line : listing.split("\n")) {
            String row = line.trim();
            String id;
            if (row.startsWith("Association")) {
                if (!row.contains("mPackageName='com.android.shell'")
                        || !row.contains("mDeviceProfile='" + COMPANION_PROFILE + "'")
                        || !row.toLowerCase(java.util.Locale.ROOT).contains("mdevicemacaddress=" + COMPANION_MAC + ",")
                        || row.contains("mRevoked=true")) continue;
                Matcher m = ASSOCIATION_ID_PATTERN.matcher(row);
                if (!m.find()) continue;
                id = m.group(1);
            } else {
                // Android 14 prints package MAC ID. Android 15/16 print ID | package | MAC.
                boolean table = row.contains("|");
                String[] fields = row.split(table ? "\\s*\\|\\s*" : "\\s+", -1);
                if (fields.length != 3 || !"com.android.shell".equals(fields[table ? 1 : 0])
                        || !COMPANION_MAC.equalsIgnoreCase(fields[table ? 2 : 1])) continue;
                id = fields[table ? 0 : 2];
            }
            try {
                int value = Integer.parseInt(id);
                if (value > 0) return value;
            } catch (NumberFormatException ignored) {}
        }
        return -1;
    }

    private static String runCommand(String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        if (!process.waitFor(5, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("command timed out");
        }
        try (InputStream input = process.getInputStream()) {
            return new String(BoundedInput.readAtMost(input, 32_768), StandardCharsets.UTF_8);
        }
    }

    private static void closeVirtualDevice(Object device) {
        if (device == null) return;
        try {
            device.getClass().getMethod("close").invoke(device);
        } catch (Throwable ignored) {
        }
    }

    private static void closeVirtualTouchscreen(Object touchscreen) {
        if (touchscreen == null) return;
        try {
            touchscreen.getClass().getMethod("close").invoke(touchscreen);
        } catch (Throwable ignored) {
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static Object tryCreateVirtualTouchscreen(Object device, int targetDisplayId, int w, int h) {
        if (device == null || targetDisplayId <= Display.DEFAULT_DISPLAY || w <= 0 || h <= 0) return null;
        try {
            Class<?> configClass = Class.forName("android.hardware.input.VirtualTouchscreenConfig");
            Class<?> builderClass = Class.forName("android.hardware.input.VirtualTouchscreenConfig$Builder");
            Object builder = builderClass.getConstructor(int.class, int.class).newInstance(w, h);
            builderClass.getMethod("setAssociatedDisplayId", int.class).invoke(builder, targetDisplayId);
            builderClass.getMethod("setInputDeviceName", String.class).invoke(builder, "DD-Remote Touch");
            Object config = builderClass.getMethod("build").invoke(builder);
            Object touch = device.getClass().getMethod("createVirtualTouchscreen", configClass).invoke(device, config);
            if (touch != null) {
                Log.i(TAG, "Attached VirtualTouchscreen for display id=" + targetDisplayId + " (" + w + "x" + h + ")");
            }
            return touch;
        } catch (Throwable error) {
            Log.d(TAG, "VirtualTouchscreen unavailable; using InputManager injection: " + safeMessage(error));
            return null;
        }
    }

    private boolean sendVirtualTouch(int action, int pointerId, int x, int y, float pressure) {
        Object touch = virtualTouchscreen;
        if (touch == null) return false;
        try {
            Class<?> eventClass = Class.forName("android.hardware.input.VirtualTouchEvent");
            Class<?> builderClass = Class.forName("android.hardware.input.VirtualTouchEvent$Builder");
            Object builder = builderClass.getConstructor().newInstance();
            builderClass.getMethod("setPointerId", int.class).invoke(builder, pointerId);
            builderClass.getMethod("setToolType", int.class).invoke(builder, VirtualTouchGesture.toolType(action));
            builderClass.getMethod("setAction", int.class).invoke(builder, action);
            builderClass.getMethod("setX", float.class).invoke(builder, (float) x);
            builderClass.getMethod("setY", float.class).invoke(builder, (float) y);
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                builderClass.getMethod("setPressure", float.class).invoke(builder, Math.max(1f, pressure * 255f));
                builderClass.getMethod("setMajorAxisSize", float.class).invoke(builder, 10f);
            }
            Object event = builderClass.getMethod("build").invoke(builder);
            touch.getClass().getMethod("sendTouchEvent", eventClass).invoke(touch, event);
            return true;
        } catch (Throwable error) {
            Log.w(TAG, "VirtualTouchscreen sendTouchEvent failed; falling back to InputManager: " + safeMessage(error));
            closeVirtualTouchscreen(virtualTouchscreen);
            virtualTouchscreen = null;
            return false;
        }
    }

    private void syncActualDisplaySize() {
        VirtualDisplay current = display;
        if (current == null) return;
        Display target = current.getDisplay();
        if (target == null) return;
        try {
            Class<?> infoClass = Class.forName("android.view.DisplayInfo");
            Object info = infoClass.getConstructor().newInstance();
            boolean ok = (Boolean) Display.class.getMethod("getDisplayInfo", infoClass).invoke(target, info);
            if (ok) {
                int lw = infoClass.getField("logicalWidth").getInt(info);
                int lh = infoClass.getField("logicalHeight").getInt(info);
                if (lw > 0 && lh > 0) {
                    this.width = lw;
                    this.height = lh;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void configureIme() {
        if (imePolicy == null) imePolicy = DisplayImePolicy.open();
        // The keyboard belongs to this display, so the phone's own screen never shows it. The DD-Remote keyboard
        // receives this display's editor connection without drawing anything.
        if (imePolicy != null) imePolicy.set(displayId, DisplayImePolicy.LOCAL);
    }

    /** Selects the DD-Remote keyboard off the caller's thread. Called when a controller connects. */
    void selectKeyboardLater() {
        int id = getDisplayId();
        if (deviceKeyboard || id <= Display.DEFAULT_DISPLAY) return;
        backWatch.execute(() -> {
            if (!deviceKeyboard && id == getDisplayId()) keyboard.select();
        });
    }

    /** Checks now and then, off the input thread, that the owner has not switched the keyboard back meanwhile. */
    private void ensureKeyboardLater() {
        long now = SystemClock.uptimeMillis();
        if (now - lastKeyboardCheckAtMs < KEYBOARD_CHECK_INTERVAL_MS) return;
        lastKeyboardCheckAtMs = now;
        selectKeyboardLater();
    }

    /** Gives the owner's keyboard back. Called when no controller uses the display any more. */
    void releaseKeyboardLater() {
        if (!deviceKeyboard) backWatch.execute(keyboard::restore);
    }

    void releaseKeyboard() {
        if (!deviceKeyboard) keyboard.restore();
    }

    private static final class Pipeline implements AutoCloseable {
        HandlerThread thread;
        ImageReader reader;
        FrameLeaseStore<CapturedFrame> store;
        SurfaceTee tee;
        Surface surface;

        @Override public void close() {
            try { if (tee != null) tee.close(); } catch (Throwable ignored) {}
            try {
                if (store != null) store.close();
                else if (reader != null) reader.close();
            } catch (Throwable ignored) {}
            try { if (thread != null) thread.quitSafely(); } catch (Throwable ignored) {}
        }
    }

    private static final class DisplayState extends VirtualDisplay.Callback {
        volatile boolean paused;
        volatile boolean stopped;

        @Override public void onPaused() { paused = true; }
        @Override public void onResumed() { paused = false; }
        @Override public void onStopped() { stopped = true; }
    }

    /** The capture side of the display: an image reader (JPEG fallback) fed through the GL tee. */
    private Pipeline createPipeline(int w, int h) {
        Pipeline pipe = new Pipeline();
        try {
            pipe.reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 4);
            pipe.store = new FrameLeaseStore<>(pipe.reader::close, err -> Log.w(TAG, "frame close failed", err));
            pipe.thread = new HandlerThread("RemoteDisplayFrames");
            pipe.thread.start();
            listenForFrames(pipe.reader, pipe.store, pipe.thread);
            pipe.surface = pipe.reader.getSurface();
            try {
                pipe.tee = new SurfaceTee(w, h, pipe.surface, this::allowedContent);
                pipe.surface = pipe.tee.getInputSurface();
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException("Display setup interrupted", interrupted);
            } catch (Throwable teeError) {
                Log.w(TAG, "SurfaceTee unavailable, using direct ImageReader", teeError);
            }
            return pipe;
        } catch (Throwable failure) {
            pipe.close();
            throw failure;
        }
    }

    private void listenForFrames(ImageReader imageReader, FrameLeaseStore<CapturedFrame> store, HandlerThread thread) {
        imageReader.setOnImageAvailableListener(source -> {
            Image image = null;
            try {
                image = source.acquireLatestImage();
                if (image == null || !allowedContent()) return;
                long atMs = System.currentTimeMillis();
                store.publish(new CapturedFrame(image, image.getWidth(), image.getHeight(), atMs));
                image = null;
                latestFrameAtMs = atMs;
                if (streamEnabled && frameListener != null) {
                    scheduleStreamPush();
                }
            } catch (Throwable error) {
                Log.w(TAG, "frame acquisition failed", error);
            } finally {
                if (image != null) {
                    try { image.close(); } catch (Throwable ignored) {}
                }
            }
        }, new Handler(thread.getLooper()));
    }

    /**
     * Changes the virtual screen's size and density while it is running. The apps on it stay open and
     * simply get a new configuration, like a phone being rotated.
     */
    synchronized boolean resize(int newWidth, int newHeight, int densityDpi) {
        if (display == null || getDisplayId() <= Display.DEFAULT_DISPLAY) return fail("virtual display unavailable");
        int density = Math.max(densityDpi, 120);
        Pipeline pipe = null;
        try {
            pipe = createPipeline(newWidth, newHeight);
            SurfaceTee oldTee = surfaceTee;
            ImageReader oldReader = reader;
            HandlerThread oldThread = frameThread;
            FrameLeaseStore<CapturedFrame> oldStore = frames;
            if (oldTee != null) oldTee.setH264Target(null);
            try { if (h264Encoder != null) h264Encoder.close(); } catch (Throwable ignored) {}
            h264Encoder = null;
            encodedWidth = 0;
            encodedHeight = 0;
            h264CodecString = "";
            display.resize(newWidth, newHeight, density);
            this.density = density;
            display.setSurface(pipe.surface);
            this.width = newWidth;
            this.height = newHeight;
            if (virtualDevice != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                synchronized (inputLock) {
                    resetStuckPointerLocked(displayId);
                    closeVirtualTouchscreen(virtualTouchscreen);
                    virtualTouchscreen = tryCreateVirtualTouchscreen(virtualDevice, displayId, this.width, this.height);
                }
            }
            invalidateAllowedContentCache();
            frames = pipe.store;
            reader = pipe.reader;
            surfaceTee = pipe.tee;
            frameThread = pipe.thread;
            pipe = null;
            latestFrameAtMs = 0L;
            try { if (oldTee != null) oldTee.close(); } catch (Throwable ignored) {}
            try { oldStore.close(); } catch (Throwable ignored) {}
            try { if (oldThread != null) oldThread.quitSafely(); } catch (Throwable ignored) {}
            if (oldReader == null) Log.w(TAG, "resize without a previous reader");
            if (surfaceTee != null) surfaceTee.setMaxFps(streamFps);
            setStreamConfig(streamEnabled, h264StreamEnabled);
            requestKeyFrame();
            lastError = "";
            return true;
        } catch (Throwable t) {
            if (pipe != null) pipe.close();
            // If display.resize() failed after tearing down h264Encoder, restore streaming on the surviving display.
            if (surfaceTee != null && getDisplayId() > Display.DEFAULT_DISPLAY) {
                try { setStreamConfig(streamEnabled, h264StreamEnabled); } catch (Throwable ignored) {}
            }
            return fail("resize: " + safeMessage(t));
        }
    }


    private volatile int streamFps = 60;
    private volatile int streamBitRate = 0;
    private volatile int encodedWidth = 0;
    private volatile int encodedHeight = 0;

    /** Frame cap (frames per second) and target bitrate of the H.264 stream; 0 bitrate means the default. */
    private volatile int streamScalePermille = 1000;

    int streamId() { return h264StreamId; }

    int streamWidth() {
        int ew = encodedWidth;
        return h264Encoder != null && ew > 0 ? ew : even(width * streamScalePermille / 1000);
    }

    int streamHeight() {
        int eh = encodedHeight;
        return h264Encoder != null && eh > 0 ? eh : even(height * streamScalePermille / 1000);
    }

    private static int even(int v) { return Math.max(2, v & ~1); }

    /**
     * Picture quality: the stream is the display scaled by [scalePermille] (1000 = the display's own size),
     * at most [fps] frames per second and about [bitRate] bits per second. Changing the size starts a new
     * encoder, so viewers get a new stream configuration and a key frame.
     */
    synchronized void setStreamQuality(int fps, int bitRate, int scalePermille) {
        int scale = Math.max(250, Math.min(1000, scalePermille));
        boolean resize = scale != streamScalePermille;
        streamScalePermille = scale;
        if (resize && h264Encoder != null && surfaceTee != null) {
            surfaceTee.setH264Target(null);
            try { h264Encoder.close(); } catch (Throwable ignored) {}
            h264Encoder = null;
            encodedWidth = 0;
            encodedHeight = 0;
            h264CodecString = "";
            setStreamQuality(fps, bitRate, scale);
            setStreamConfig(streamEnabled, h264StreamEnabled);
            requestKeyFrame();
            return;
        }
        streamFps = Math.max(1, Math.min(60, fps));
        streamBitRate = bitRate <= 0 ? 0 : Math.max(150_000, Math.min(12_000_000, bitRate));
        if (surfaceTee != null) surfaceTee.setMaxFps(streamFps);
        if (h264Encoder != null && streamBitRate > 0) h264Encoder.setBitRate(streamBitRate);
    }

    int getDefaultBitRate() {
        return bitRateFor(width, height);
    }

    /** About 2.2 Mbit/s for a 720x1280 picture, scaled with the pixel count. */
    private static int bitRateFor(int w, int h) {
        return (int) Math.max(1_200_000L, Math.min(8_000_000L, 2_200_000L * w * h / (720L * 1280L)));
    }

    private void scheduleStreamPush() {
        if (!streamEnabled || frameListener == null) return;
        if (!streamEncoding.compareAndSet(false, true)) return;
        streamExecutor.execute(() -> {
            try {
                while (streamEnabled && frameListener != null) {
                    long elapsed = SystemClock.elapsedRealtime() - lastStreamPushRealtimeMs;
                    if (elapsed < STREAM_MIN_INTERVAL_MS) {
                        SystemClock.sleep(STREAM_MIN_INTERVAL_MS - elapsed);
                    }
                    FrameLeaseStore<CapturedFrame> source = frames;
                    FrameLeaseStore.Lease<CapturedFrame> lease = source.acquireForStream();
                    if (lease == null) break;
                    byte[] jpeg;
                    long frameAt;
                    lastStreamPushRealtimeMs = SystemClock.elapsedRealtime();
                    try (lease) {
                        frameAt = lease.value().atMs;
                        int maxW = Math.min(this.width, Math.max(streamWidth(), 720));
                        jpeg = lease.value().jpeg(maxW, STREAM_JPEG_QUALITY);
                        if (jpeg != null && jpeg.length > 512 * 1024) {
                            jpeg = lease.value().jpegFresh(Math.min(maxW, 960), 48);
                        }
                    }
                    if (jpeg != null && jpeg.length <= 512 * 1024 && streamEnabled && source == frames) {
                        FrameListener listener = frameListener;
                        if (listener != null && allowedContent()) listener.onFrame(frameAt, jpeg);
                    }
                }
            } catch (Throwable error) {
                Log.w(TAG, "stream encode failed", error);
            } finally {
                streamEncoding.set(false);
                if (streamEnabled && frameListener != null && frames.hasPendingStreamFrame()) {
                    scheduleStreamPush();
                }
            }
        });
    }

    private volatile long lastStreamPushRealtimeMs;


    int getDisplayId() {
        VirtualDisplay virtual = display;
        DisplayState state = displayState;
        int id = displayId;
        Display current = virtual == null ? null : virtual.getDisplay();
        return current != null && state != null && !state.stopped && current.isValid() && current.getDisplayId() == id ? id : -1;
    }

    String getStatus() {
        return status;
    }

    String getLastError() {
        return lastError;
    }

    long getLatestFrameAtMs() {
        return latestFrameAtMs;
    }

    boolean hasFrame() {
        return frames.hasFrame();
    }

    Context resolveContext() {
        if (context == null) {
            context = ShellContext.create();
        }
        return context;
    }

    synchronized boolean onScreenLocked() {
        if (getDisplayId() <= Display.DEFAULT_DISPLAY) return true;
        // Force a fresh ACQUIRE_CAUSES_WAKEUP WakeLock + wakeup/userActivity because screen-off puts
        // PowerGroups to sleep while keeping existing non-ref-counted WakeLock handles marked held.
        lastInteractiveAtMs = 0L;
        releaseWakeLock();
        return keepSurfaceAttached("screen locked", true);
    }

    synchronized boolean onScreenUnlocked() {
        if (getDisplayId() <= Display.DEFAULT_DISPLAY) return true;
        return keepSurfaceAttached("screen unlocked", false);
    }

    /** Recover the capture surface without replacing the display or moving its apps. */
    synchronized boolean maintainDisplay() {
        if (getDisplayId() <= Display.DEFAULT_DISPLAY) return false;
        Surface surface = captureSurface();
        boolean lostSurface = surface == null || !surface.isValid();
        boolean sleeping = isDisplayPaused() || !isVirtualDisplayOn();
        long now = SystemClock.uptimeMillis();
        if (!lostSurface && !sleeping) {
            // A viewer can watch without sending any input for longer than the lock timeout.
            if ((streamEnabled || h264StreamEnabled) && now - lastDisplayWakeAtMs >= WAKE_LOCK_TIMEOUT_MS / 2) {
                return prepareDisplay("watching", false);
            }
            return true;
        }
        if (!lostSurface && now - lastSurfaceRecoveryAtMs < SURFACE_RECOVERY_INTERVAL_MS) {
            // Surface callbacks can lag a power transition. Avoid tearing down live tasks
            // or reattaching the same surface again while the previous change settles.
            return prepareDisplay("display settling", true);
        }
        return keepSurfaceAttached("capture recovery", sleeping);
    }

    synchronized void refreshStream() {
        if (maintainDisplay()) requestKeyFrame();
    }

    private Surface captureSurface() {
        return surfaceTee != null ? surfaceTee.getInputSurface() : reader == null ? null : reader.getSurface();
    }

    private boolean isDisplayPaused() {
        return displayState.paused || display.getDisplay().getState() == Display.STATE_OFF;
    }

    private boolean keepSurfaceAttached(String reason, boolean forceWake) {
        if (getDisplayId() <= Display.DEFAULT_DISPLAY) {
            lastError = reason + ": virtual display unavailable";
            return false;
        }
        try {
            lastSurfaceRecoveryAtMs = SystemClock.uptimeMillis();
            lastInteractiveAtMs = 0L;
            Surface target = captureSurface();
            if (target == null || !target.isValid()) {
                if (!resize(width, height, density)) return false;
            } else {
                // Wake first so a routine power transition need not detach the surface.
                if (forceWake && hasIndependentDisplayGroup()) prepareDisplay(reason, true);
                // DisplayManager ignores assigning the same Surface. Rebind only a stalled isolated display.
                if (isDisplayPaused() && hasIndependentDisplayGroup() && display.getSurface() == target) {
                    display.setSurface(null);
                }
                display.setSurface(target);
            }
            if (!isVirtualDisplayOn() && !prepareDisplay(reason, true)) {
                return fail("virtual display is not interactive");
            }
            requestKeyFrame();
            status = "READY";
            lastError = "";
            return true;
        } catch (Throwable t) {
            return fail(reason + ": " + safeMessage(t));
        }
    }

    /** Brings an app's task on the virtual display to the front; reopens the app if the task cannot be moved. */
    boolean openTask(int taskId, ComponentName component) {
        int id = getDisplayId();
        if (component == null || !allowedPackages.contains(component.getPackageName())) return fail("app_not_allowed");
        if (!acceptsInteractiveDisplay(id)) return false;
        try {
            if (DisplayContentInspector.openVirtualTask(id, taskId, component, HOME)) return true;
        } catch (Throwable t) {
            Log.w(TAG, "could not move the task to the front", t);
        }
        try {
            return launchActivity(component) == Launch.STARTED;
        } catch (Throwable t) {
            return fail(safeMessage(t));
        }
    }

    private boolean acceptsInteractiveDisplay(int id) {
        if (id <= Display.DEFAULT_DISPLAY) return fail("virtual display unavailable");
        inputSerial++;
        return prepareDisplay("open task", false) || fail("virtual display is not interactive");
    }

    boolean launchHome() throws Exception {
        return launchActivity(HOME) == Launch.STARTED;
    }

    enum Launch { REJECTED, UNCONFIRMED, STARTED }

    Launch launchActivity(ComponentName component) throws Exception {
        if (!component.equals(HOME) && !allowedPackages.contains(component.getPackageName())) {
            fail("app_not_allowed");
            return Launch.REJECTED;
        }
        int id = getDisplayId();
        if (id <= Display.DEFAULT_DISPLAY) {
            throw new IllegalStateException("virtual display unavailable");
        }
        if (!prepareDisplay("launch", false)) {
            throw new IllegalStateException("virtual display is not interactive");
        }
        // Pin the launch to the host profile and send the same explicit MAIN intent as a launcher.
        // An unqualified start may bring up a profile chooser when a cloned app is installed.
        int user = DisplayContentInspector.engineUserId();
        boolean launcher = !HOME.getPackageName().equals(component.getPackageName());
        Process process = launchCommand(user, id, component.flattenToString(), launcher)
                .redirectErrorStream(true)
                .start();
        if (!process.waitFor(8, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Android activity launch timed out");
        }
        String output;
        try (InputStream input = process.getInputStream()) {
            output = new String(BoundedInput.readAtMost(input, 8192), StandardCharsets.UTF_8);
        }
        invalidateAllowedContentCache();
        if (process.exitValue() != 0 || output.contains("Error:")) {
            fail("Android could not start the selected activity");
            return Launch.REJECTED;
        }
        lastLaunchedComponent = component.flattenToShortString();
        // Internal activities are explicit, protected targets. Home can still be waiting for the lock
        // transition to finish and must not make the server release the display while it settles.
        if (!launcher) return Launch.STARTED;
        // am also exits successfully for a resolver, or when a task stayed on a different display.
        long deadline = SystemClock.uptimeMillis() + 1000L;
        do {
            if (id != getDisplayId()) {
                fail("virtual display unavailable");
                return Launch.UNCONFIRMED;
            }
            ComponentName top = DisplayContentInspector.allowedForeground(
                    id, allowedPackages, HOME, permissionControllerPackage());
            if (top != null && top.getPackageName().equals(permissionControllerPackage())) {
                // Only accept an Android permission prompt backed by the requested app.
                top = DisplayContentInspector.allowedForeground(
                        id, Set.of(component.getPackageName()), HOME, permissionControllerPackage());
            }
            if (top != null && launchReachedTarget(component.getPackageName(), top.getPackageName(),
                    permissionControllerPackage())) {
                invalidateAllowedContentCache();
                return Launch.STARTED;
            }
            SystemClock.sleep(40);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Android could not start the selected activity");
        return Launch.UNCONFIRMED;
    }

    static ProcessBuilder launchCommand(int user, int display, String component, boolean launcher) {
        if (user < 0 || display <= Display.DEFAULT_DISPLAY) throw new IllegalArgumentException("invalid launch target");
        ProcessBuilder command = new ProcessBuilder("/system/bin/am", "start",
                "--user", String.valueOf(user), "--display", String.valueOf(display), "-n", component);
        if (launcher) {
            Collections.addAll(command.command(), "-a", Intent.ACTION_MAIN, "-c", Intent.CATEGORY_LAUNCHER,
                    "-f", String.valueOf(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        }
        return command;
    }

    static boolean launchReachedTarget(String pkg, String topPkg, String permissionController) {
        // A launcher alias can redirect to another activity in the same package.
        return pkg.equals(topPkg) || (permissionController != null && permissionController.equals(topPkg));
    }

    static boolean leakedToDefaultDisplay(DisplayContentInspector.Snapshot snap, String lastLaunchedComponent) {
        if (snap.querySucceeded && lastLaunchedComponent != null) {
            String launchedPkg = packageOf(lastLaunchedComponent);
            if (snap.defaultTopComponent != null
                    && snap.defaultTopComponent.equals(lastLaunchedComponent)
                    && !lastLaunchedComponent.equals(snap.topComponent)) {
                return true;
            } else if (launchedPkg != null
                    && !launchedPkg.equals("com.ybblab.ddremote")
                    && launchedPkg.equals(snap.defaultTopPackage)
                    && !launchedPkg.equals(snap.topPackage)) {
                return true;
            }
        }
        return false;
    }

    Bundle inspect() {
        int id = getDisplayId();
        DisplayContentInspector.Snapshot snap = DisplayContentInspector.inspect(id);
        Bundle b = new Bundle();
        b.putInt("displayId", id);
        b.putString("status", status);
        b.putBoolean("interactive", isInteractiveFast());
        VirtualDisplay current = display;
        b.putBoolean("virtualTouchscreen", virtualTouchscreen != null);
        b.putInt("displayGroup", current == null ? -1 : displayGroupIdOf(current.getDisplay()));
        b.putBoolean("querySucceeded", snap.querySucceeded);
        b.putInt("activityCount", snap.activityCount);
        b.putString("topComponent", snap.topComponent);
        b.putString("defaultTopComponent", snap.defaultTopComponent);
        b.putBoolean("leakedToDefaultDisplay", leakedToDefaultDisplay(snap, lastLaunchedComponent));
        b.putLong("frameAtMs", latestFrameAtMs);
        return b;
    }

    private static String packageOf(String component) {
        if (component == null) return null;
        int slash = component.indexOf('/');
        return slash > 0 ? component.substring(0, slash) : null;
    }

    /** The frame last captured, without asking the capture pipeline for a new one. */
    Bundle capturedFrame() {
        if (getDisplayId() <= Display.DEFAULT_DISPLAY || !allowedContent()) return null;
        return encodeLatest(frames);
    }

    Bundle capturePreviewFrame() {
        int id = getDisplayId();
        if (id <= Display.DEFAULT_DISPLAY || !allowedContent()) return null;
        SurfaceTee tee = surfaceTee;
        if (tee != null) {
            tee.requestJpegSnapshot();
            if (!frames.hasFrame()) {
                long deadline = SystemClock.elapsedRealtime() + 250L;
                while (!frames.hasFrame() && SystemClock.elapsedRealtime() < deadline) {
                    SystemClock.sleep(20L);
                }
            }
        }
        return encodeLatest(frames);
    }

    private Bundle encodeLatest(FrameLeaseStore<CapturedFrame> store) {
        try (FrameLeaseStore.Lease<CapturedFrame> lease = store.acquire()) {
            if (lease == null) return null;
            CapturedFrame frame = lease.value();
            byte[] jpeg = frame.jpeg(width, STREAM_JPEG_QUALITY);
            if (jpeg == null || !allowedContent()) return null;
            Bundle b = new Bundle();
            b.putByteArray("jpeg", jpeg);
            b.putLong("frameAtMs", frame.atMs);
            return b;
        } catch (Exception error) {
            fail("capturePreviewFrame: " + safeMessage(error));
            return null;
        }
    }

    boolean tap(int x, int y) {
        int id = getDisplayId();
        if (!acceptsInteractive(id, true)) return false;
        ensureKeyboardLater();
        synchronized (inputLock) {
            try {
                resetStuckPointerLocked(id);
                injectTap(id, x, y, 60);
                return true;
            } catch (Throwable t) {
                pointerDown = false;
                return fail(safeMessage(t));
            }
        }
    }

    static final int MAX_POINTERS = 10;

    /**
     * Injects one touch event with every finger that is down. [actionIndex] names the finger for
     * POINTER_DOWN / POINTER_UP. Viewer timestamps are kept relative to each other, so the system sees the
     * speed of the gesture the user made and flings scroll as far as they would on the phone.
     */
    boolean touch(int action, int actionIndex, int[] ids, int[] xs, int[] ys, long downTimeMs, long eventTimeMs) {
        int id = getDisplayId();
        if (!acceptsInteractive(id, action == MotionEvent.ACTION_DOWN)) return false;
        int count = ids.length;
        if (count < 1 || count > MAX_POINTERS || xs.length != count || ys.length != count) return false;
        if (action != MotionEvent.ACTION_DOWN
                && action != MotionEvent.ACTION_MOVE
                && action != MotionEvent.ACTION_UP
                && action != MotionEvent.ACTION_CANCEL
                && action != MotionEvent.ACTION_POINTER_DOWN
                && action != MotionEvent.ACTION_POINTER_UP) {
            return false;
        }
        if ((action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP)
                && (actionIndex < 0 || actionIndex >= count)) {
            return false;
        }
        // A tap may focus an editor: have the DD-Remote keyboard ready for it, as the owner may have switched back.
        if (action == MotionEvent.ACTION_DOWN) ensureKeyboardLater();
        synchronized (inputLock) {
            long now = SystemClock.uptimeMillis();
            if (action == MotionEvent.ACTION_DOWN) {
                resetStuckPointerLocked(id);
                touchClockOffsetMs = now - eventTimeMs;
                long candidateDown = Math.min(now, downTimeMs + touchClockOffsetMs);
                activeTouchDownUptimeMs = Math.max(now - 5_000L, candidateDown);
                lastTouchEventUptimeMs = activeTouchDownUptimeMs;
                pointerDown = true;
            } else if (!pointerDown) {
                return true;
            }
            lastPointerX = xs[0];
            lastPointerY = ys[0];
            long safeDown = activeTouchDownUptimeMs > 0L ? activeTouchDownUptimeMs : now;
            long safeEvent = Math.min(now, eventTimeMs + touchClockOffsetMs);
            safeEvent = Math.max(safeEvent, Math.max(safeDown, lastTouchEventUptimeMs));
            lastTouchEventUptimeMs = safeEvent;
            boolean ending = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
            if (ending) {
                pointerDown = false;
                activeTouchDownUptimeMs = 0L;
            }
            int encoded = action;
            if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
                encoded = action | (actionIndex << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
            }
            // Only the initial down may fall back. Never split a gesture between input devices.
            if (action == MotionEvent.ACTION_DOWN ? virtualTouchscreen != null : virtualGesture.active()) {
                if (virtualGesture.send(action, actionIndex, ids, xs, ys)) return true;
                if (action != MotionEvent.ACTION_DOWN) {
                    pointerDown = false;
                    activeTouchDownUptimeMs = 0L;
                    return fail("touch injection refused");
                }
            }
            MotionEvent event = obtainMultiTouchEvent(safeDown, safeEvent, encoded, ids, xs, ys,
                    ending ? 0f : 0.72f);
            try {
                prepareMotionEvent(event, id);
                boolean injected = action == MotionEvent.ACTION_DOWN
                        ? injectTouchDown(event)
                        : injectInputEventOnce(event, action == MotionEvent.ACTION_MOVE ? INJECT_ASYNC : INJECT_WAIT);
                if (!injected && action == MotionEvent.ACTION_DOWN) {
                    pointerDown = false;
                    activeTouchDownUptimeMs = 0L;
                }
                return injected || fail("touch injection refused");
            } catch (Throwable t) {
                pointerDown = false;
                activeTouchDownUptimeMs = 0L;
                return fail(safeMessage(t));
            } finally {
                event.recycle();
            }
        }
    }

    private static MotionEvent obtainMultiTouchEvent(long downTime, long eventTime, int action,
                                                     int[] ids, int[] xs, int[] ys, float pressure) {
        int count = ids.length;
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = ids[i];
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = xs[i];
            coords[i].y = ys[i];
            coords[i].pressure = pressure;
            coords[i].size = 0.05f;
        }
        return MotionEvent.obtain(downTime, eventTime, action, count, props, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    }

    /** One raw key transition with modifiers, so shortcuts, selection and held keys behave as on a keyboard. */
    boolean keyEvent(int keycode, boolean down, int metaState, int repeat) {
        int id = getDisplayId();
        if (!acceptsInteractive(id)) return false;
        synchronized (inputLock) {
            long now = SystemClock.uptimeMillis();
            KeyEvent event = new KeyEvent(now, now, down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP,
                    keycode, repeat, metaState);
            event.setSource(InputDevice.SOURCE_KEYBOARD);
            try {
                setInputEventDisplayId(event, id);
                // Apply a cursor move or deletion before the next IME commit reaches the editor.
                return injectInputEventOnce(event, INJECT_WAIT) || fail("key injection refused");
            } catch (Throwable t) {
                return fail(safeMessage(t));
            }
        }
    }

    /** Mouse-wheel scroll in wheel notches (positive dy scrolls the content up, as a wheel away from the user). */
    boolean scroll(int x, int y, float dx, float dy) {
        int id = getDisplayId();
        if (!acceptsInteractive(id)) return false;
        if (dx == 0f && dy == 0f) return true;
        synchronized (inputLock) {
            long now = SystemClock.uptimeMillis();
            MotionEvent.PointerProperties props = new MotionEvent.PointerProperties();
            props.id = 0;
            props.toolType = MotionEvent.TOOL_TYPE_MOUSE;
            MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
            coords.x = x;
            coords.y = y;
            coords.setAxisValue(MotionEvent.AXIS_HSCROLL, dx);
            coords.setAxisValue(MotionEvent.AXIS_VSCROLL, dy);
            MotionEvent event = MotionEvent.obtain(
                    now, now, MotionEvent.ACTION_SCROLL, 1,
                    new MotionEvent.PointerProperties[]{props},
                    new MotionEvent.PointerCoords[]{coords},
                    0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0);
            try {
                setInputEventDisplayId(event, id);
                return injectInputEventOnce(event, INJECT_ASYNC) || fail("scroll injection refused");
            } catch (Throwable t) {
                return fail(safeMessage(t));
            } finally {
                event.recycle();
            }
        }
    }

    boolean swipe(int x1, int y1, int x2, int y2, int durationMs) {
        int id = getDisplayId();
        if (!acceptsInteractive(id, true)) return false;
        int dur = Math.max(durationMs, 1);
        synchronized (inputLock) {
            try {
                resetStuckPointerLocked(id);
                injectSwipe(id, x1, y1, x2, y2, dur);
                return true;
            } catch (Throwable t) {
                pointerDown = false;
                return fail(safeMessage(t));
            }
        }
    }

    private void resetStuckPointerLocked(int displayId) {
        if (!pointerDown) return;
        pointerDown = false;
        long down = activeTouchDownUptimeMs > 0L ? activeTouchDownUptimeMs : SystemClock.uptimeMillis();
        activeTouchDownUptimeMs = 0L;
        if (virtualGesture.active()) {
            virtualGesture.cancel();
            return;
        }
        MotionEvent cancel = obtainTouchEvent(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, lastPointerX, lastPointerY, 0f);
        try {
            prepareMotionEvent(cancel, displayId);
            injectInputEventOnce(cancel, INJECT_WAIT);
        } catch (Throwable ignored) {
        } finally {
            cancel.recycle();
        }
    }

    boolean key(int keycode) {
        if (keycode == KeyEvent.KEYCODE_HOME) {
            try {
                return launchHome();
            } catch (Throwable t) {
                return fail(safeMessage(t));
            }
        }
        int id = getDisplayId();
        if (!acceptsInteractive(id)) return false;
        try {
            long before = pictureMark();
            injectKey(id, keycode);
            if (keycode == KeyEvent.KEYCODE_BACK) leaveIfBackDidNothing(id, before, inputSerial);
            return true;
        } catch (Throwable t) {
            return fail(safeMessage(t));
        }
    }

    /**
     * Back on an app's first screen often does nothing on a virtual display (the app keeps its task, and there is no
     * launcher behind it to fall back to). When Back changed nothing on the display, and the user did nothing else
     * meanwhile, the app is left for the virtual desktop, as Back would leave it on a phone.
     */
    private void leaveIfBackDidNothing(int id, long before, long serial) {
        backWatch.execute(() -> {
            SystemClock.sleep(BACK_SETTLE_MS);
            if (pictureMark() != before || inputSerial != serial || getDisplayId() != id) return;
            ComponentName top = DisplayContentInspector.allowedForeground(
                    id, allowedPackages, HOME, permissionControllerPackage());
            if (top == null || top.equals(HOME)) return;
            try {
                launchHome();
            } catch (Throwable t) {
                Log.w(TAG, "could not leave the app after Back", t);
            }
        });
    }

    /** Changes whenever the display draws a new picture. */
    private long pictureMark() {
        SurfaceTee tee = surfaceTee;
        return tee != null ? tee.sourceFrames() : latestFrameAtMs;
    }

    /**
     * Types finished text at the cursor of the focused editor, as a keyboard would: through the DD-Remote keyboard's
     * connection to the editor, which takes any script, emoji and pasted text. Key events and accessibility are used
     * only when Android gives the keyboard no editor connection.
     */
    boolean text(String text, IRemoteTextInput ime) throws android.os.RemoteException {
        int id = getDisplayId();
        if (!acceptsInteractive(id)) return false;
        if (text == null || text.isEmpty()) return true;

        int result = typeThroughKeyboard(ime, id, text, false);
        if (result == RemoteInputMethod.COMMITTED) return true;
        if (result == RemoteInputMethod.REJECTED) {
            Log.w(TAG, "The focused editor refused the text");
            return fail("text_commit_failed");
        }
        if (result == RemoteInputMethod.NO_TARGET) Log.w(TAG, "No editor is connected to the DD-Remote keyboard");
        if (isPureAsciiPrintable(text)) {
            try {
                if (injectAsciiDirect(id, text)) return true;
            } catch (Throwable ignored) {
            }
        }
        synchronized (inputLock) {
            return FocusedTextInput.insert(id, inputPackage, text) || fail("text_commit_failed");
        }
    }

    /**
     * Shows text the controller's input method is still composing (Chinese pinyin, for example) in the editor, so
     * it appears there while the user types. Empty text removes it. Finished text then arrives through [text].
     */
    boolean compose(String text, IRemoteTextInput ime) throws android.os.RemoteException {
        int id = getDisplayId();
        if (!acceptsInteractive(id)) return false;
        boolean clearing = text == null || text.isEmpty();
        if (clearing) {
            // Clearing belongs to the current connection. A newly selected keyboard has nothing to clear.
            return ime == null || sendToKeyboard(ime, id, "", true) != RemoteInputMethod.REJECTED
                    || fail("text_commit_failed");
        }
        return typeThroughKeyboard(ime, id, text, true) == RemoteInputMethod.COMMITTED || fail("text_commit_failed");
    }

    /**
     * Hands text to the DD-Remote keyboard. When the editor has no connection to it yet, for example because the
     * owner switched keyboards on the phone, it is selected again and given a moment to connect.
     */
    private int typeThroughKeyboard(IRemoteTextInput ime, int id, String text, boolean composing)
            throws android.os.RemoteException {
        if (ime == null) return RemoteInputMethod.NO_TARGET;
        int result = sendToKeyboard(ime, id, text, composing);
        if (result != RemoteInputMethod.NO_TARGET) return result;
        boolean wasSelected = deviceKeyboard || keyboard.selected();
        if (!wasSelected && !keyboard.select()) return RemoteInputMethod.NO_TARGET;
        long deadline = SystemClock.uptimeMillis() + (wasSelected ? KEYBOARD_SETTLE_MS : KEYBOARD_CONNECT_MS);
        while (SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(40);
            result = sendToKeyboard(ime, id, text, composing);
            if (result != RemoteInputMethod.NO_TARGET) return result;
        }
        return RemoteInputMethod.NO_TARGET;
    }

    private int sendToKeyboard(IRemoteTextInput ime, int id, String text, boolean composing)
            throws android.os.RemoteException {
        synchronized (inputLock) {
            if (inputPackage == null) return RemoteInputMethod.NO_TARGET;
            return composing ? ime.compose(id, inputUid, inputPackage, text)
                    : ime.commit(id, inputUid, inputPackage, text);
        }
    }

    private static boolean isPureAsciiPrintable(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!((c >= 0x20 && c <= 0x7E) || c == '\n')) {
                return false;
            }
        }
        return true;
    }

    private boolean injectAsciiDirect(int id, String text) throws Exception {
        KeyCharacterMap kcm = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);
        KeyEvent[] events = kcm.getEvents(text.toCharArray());
        if (events == null || events.length == 0) {
            return false;
        }
        long currentDownTime = SystemClock.uptimeMillis();
        for (KeyEvent event : events) {
            long now = SystemClock.uptimeMillis();
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                currentDownTime = now;
            }
            KeyEvent dated = new KeyEvent(
                    currentDownTime,
                    Math.max(now, currentDownTime),
                    event.getAction(),
                    event.getKeyCode(),
                    0,
                    event.getMetaState(),
                    KeyCharacterMap.VIRTUAL_KEYBOARD,
                    event.getScanCode(),
                    event.getFlags(),
                    InputDevice.SOURCE_KEYBOARD);
            setInputEventDisplayId(dated, id);
            injectInputEventWithRetry(dated, INJECT_WAIT);
        }
        return true;
    }

    synchronized boolean shutdown() {
        streamEnabled = false;
        h264StreamEnabled = false;
        return releaseDisplay();
    }

    private synchronized boolean releaseDisplay() {
        releaseWakeLock();
        lastInteractiveAtMs = 0L;
        lastDisplayWakeAtMs = 0L;
        lastSurfaceRecoveryAtMs = -SURFACE_RECOVERY_INTERVAL_MS;
        try {
            if (display != null) display.setSurface(null);
        } catch (Throwable ignored) {}
        try {
            if (display != null) display.release();
        } catch (Throwable ignored) {}
        synchronized (inputLock) {
            virtualGesture.clear();
            closeVirtualTouchscreen(virtualTouchscreen);
            virtualTouchscreen = null;
        }
        closeVirtualDevice(virtualDevice);
        virtualDevice = null;
        deviceKeyboard = false;
        invalidateAllowedContentCache();
        try {
            if (h264Encoder != null) h264Encoder.close();
        } catch (Throwable ignored) {}
        try {
            if (surfaceTee != null) surfaceTee.close();
        } catch (Throwable ignored) {}
        try {
            frames.close();
        } catch (Throwable ignored) {}
        try {
            if (frameThread != null) frameThread.quitSafely();
        } catch (Throwable ignored) {}
        h264Encoder = null;
        h264CodecString = "";
        surfaceTee = null;
        display = null;
        displayState = null;
        reader = null;
        frameThread = null;
        displayId = -1;
        pointerDown = false;
        latestFrameAtMs = 0L;
        lastLaunchedComponent = null;
        status = "STOPPED";
        return true;
    }

    private boolean acceptsInteractive(int targetDisplayId) {
        return acceptsInteractive(targetDisplayId, false);
    }

    // On Android 12 both the virtual display and the phone share a power group.
    private boolean phoneAwakeAndUnlocked() {
        Context context = resolveContext();
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return power != null && power.isInteractive() && keyguard != null
                && !keyguard.isKeyguardLocked() && !keyguard.isDeviceLocked();
    }

    private boolean acceptsInteractive(int targetDisplayId, boolean gestureStart) {
        if (targetDisplayId <= Display.DEFAULT_DISPLAY || targetDisplayId != displayId) {
            return fail("virtual display unavailable");
        }
        inputSerial++;
        inputPackage = null;
        inputUid = -1;
        // Check here too: IME input does not go through injectInputEventOnce.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && !phoneAwakeAndUnlocked()) {
            return fail("virtual display is not interactive");
        }
        // Policy-consumed DOWN can return success. Check before injection, without replaying taps.
        boolean wake = gestureStart && !isInteractiveFast();
        if (!keepAwake("input", wake, DisplayUse.INPUT)) return fail("virtual display is not interactive");
        ComponentName foreground = DisplayContentInspector.allowedForeground(
                targetDisplayId, allowedPackages, HOME, permissionControllerPackage());
        if (foreground == null) return fail("app_not_allowed");
        try {
            inputPackage = foreground.getPackageName();
            inputUid = resolveContext().getPackageManager().getPackageUid(inputPackage, 0);
            return inputUid >= 0;
        } catch (android.content.pm.PackageManager.NameNotFoundException error) {
            return fail("app_not_allowed");
        }
    }

    // An independent display can still render while global interactivity blocks input on a locked phone.
    // An input failure must never cause display_health to tear down the viewer's running tasks.
    enum DisplayUse {
        CONTENT, INPUT;

        boolean ready(boolean displayOn, BooleanSupplier inputInteractive) {
            return displayOn && (this == CONTENT || inputInteractive.getAsBoolean());
        }
    }

    private boolean prepareDisplay(String reason, boolean forceWake) {
        return keepAwake(reason, forceWake, DisplayUse.CONTENT);
    }

    private boolean keepAwake(String reason, boolean forceWake, DisplayUse use) {
        if (displayId <= Display.DEFAULT_DISPLAY) return false;
        try {
            Object pm = resolveContext().getSystemService(Context.POWER_SERVICE);
            if (!hasIndependentDisplayGroup()) {
                releaseWakeLock();
                // A shared power group can report the physical screen's state even while the virtual
                // display stays on. Only try input on that virtual display and let Android dispatch it.
                return isVirtualDisplayOn();
            }
            long now = SystemClock.uptimeMillis();
            if (use == DisplayUse.INPUT && !forceWake && lastInteractiveAtMs != 0L
                    && now - lastInteractiveAtMs < INTERACTIVE_REUSE_MS) return true;
            BooleanSupplier inputInteractive = () -> isInputInteractive(pm);
            if (!forceWake && use.ready(isVirtualDisplayOn(), inputInteractive)) {
                refreshWakeLock(pm);
                if (use == DisplayUse.INPUT) lastInteractiveAtMs = SystemClock.uptimeMillis();
                return true;
            }
            // Re-acquiring an already-held non-ref-counted WakeLock only resets its client timeout without
            // calling IPowerManager.acquireWakeLock(), so ACQUIRE_CAUSES_WAKEUP would never fire after screen lock.
            // Release and acquire a fresh per-display WakeLock whenever the display group is asleep.
            for (int i = 0; i < INTERACTIVE_ATTEMPTS; i++) {
                releaseWakeLock();
                refreshWakeLock(pm);
                if (forceWake && i == 0) {
                    // The display can report ON before the power group has settled after a lock.
                    wakeDisplayGroup(pm);
                    reportUserActivity();
                    SystemClock.sleep(INTERACTIVE_SETTLE_MS);
                }
                if (use.ready(isVirtualDisplayOn(), inputInteractive)) {
                    if (use == DisplayUse.INPUT) lastInteractiveAtMs = SystemClock.uptimeMillis();
                    return true;
                }
                wakeDisplayGroup(pm);
                reportUserActivity();
                SystemClock.sleep(INTERACTIVE_SETTLE_MS);
            }
            if (use.ready(isVirtualDisplayOn(), inputInteractive)) {
                if (use == DisplayUse.INPUT) lastInteractiveAtMs = SystemClock.uptimeMillis();
                return true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "keepAwake(" + reason + ") failed: " + safeMessage(t));
        }
        return false;
    }

    private boolean isInteractiveFast() {
        try {
            Object pm = resolveContext().getSystemService(Context.POWER_SERVICE);
            return isVirtualDisplayOn() && (!hasIndependentDisplayGroup() || isInputInteractive(pm));
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isVirtualDisplayOn() {
        VirtualDisplay current = display;
        if (current == null || displayId <= Display.DEFAULT_DISPLAY) return false;
        Display target = current.getDisplay();
        return target != null && target.getDisplayId() == displayId && target.getState() == Display.STATE_ON;
    }

    private boolean hasIndependentDisplayGroup() {
        VirtualDisplay current = display;
        if (displayId <= Display.DEFAULT_DISPLAY || current == null) return false;
        Display target = current.getDisplay();
        if (target == null || target.getDisplayId() != displayId) return false;
        return displayGroupIdOf(target) > 0;
    }

    private static int displayGroupIdOf(Display target) {
        if (target == null) return 0;
        try {
            Class<?> infoClass = Class.forName("android.view.DisplayInfo");
            Object info = infoClass.getConstructor().newInstance();
            boolean ok = (Boolean) Display.class.getMethod("getDisplayInfo", infoClass).invoke(target, info);
            return ok ? infoClass.getField("displayGroupId").getInt(info) : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private void refreshWakeLock(Object pm) {
        lastDisplayWakeAtMs = SystemClock.uptimeMillis();
        try {
            if (wakeLock == null) {
                Method newWakeLock = pm.getClass().getMethod("newWakeLock", int.class, String.class, int.class);
                Object lock = newWakeLock.invoke(pm, SCREEN_BRIGHT_WAKE_LOCK | ACQUIRE_CAUSES_WAKEUP, WAKE_LOCK_TAG, displayId);
                if (lock != null) {
                    lock.getClass().getMethod("setReferenceCounted", boolean.class).invoke(lock, false);
                    wakeLock = lock;
                }
            }
            if (wakeLock != null) {
                wakeLock.getClass().getMethod("acquire", long.class).invoke(wakeLock, WAKE_LOCK_TIMEOUT_MS);
            }
        } catch (Throwable error) {
            Log.w(TAG, "Virtual display wake lock unavailable: " + safeMessage(error));
            releaseWakeLock();
        }
    }

    private void releaseWakeLock() {
        Object lock = wakeLock;
        wakeLock = null;
        if (lock != null) {
            try { lock.getClass().getMethod("release").invoke(lock); } catch (Throwable ignored) {}
        }
    }

    private boolean isInputInteractive(Object pm) {
        try {
            if (virtualTouchscreen == null && Build.VERSION.SDK_INT < 36
                    && !((android.os.PowerManager) pm).isInteractive()) return false;
            if (Build.VERSION.SDK_INT < 34) return true;
            return (Boolean) pm.getClass().getMethod("isInteractive", int.class).invoke(pm, displayId);
        } catch (Throwable ignored) {
            // Before API 34 InputManager gates injected touch on global interactivity.
            // An awake independent display group contributes to that state.
            return ((android.os.PowerManager) pm).isInteractive();
        }
    }

    private void wakeDisplayGroup(Object pm) {
        // API 36+ supplies the display-scoped overload. Never use the global wakeUp.
        if (Build.VERSION.SDK_INT < 36) return;
        try {
            pm.getClass().getMethod("wakeUp", long.class, int.class, String.class, int.class)
                    .invoke(pm, SystemClock.uptimeMillis(), WAKE_REASON_APPLICATION, "android.server.wm:display_wakeup", displayId);
        } catch (Throwable error) {
            Log.d(TAG, "wakeDisplayGroup unavailable: " + safeMessage(error));
        }
    }

    private void reportUserActivity() {
        try {
            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getDeclaredMethod("getService", String.class).invoke(null, Context.POWER_SERVICE);
            if (binder == null) return;
            Object powerService = Class.forName("android.os.IPowerManager$Stub")
                    .getDeclaredMethod("asInterface", IBinder.class).invoke(null, binder);
            Class.forName("android.os.IPowerManager")
                    .getMethod("userActivity", int.class, long.class, int.class, int.class)
                    .invoke(powerService, displayId, SystemClock.uptimeMillis(), USER_ACTIVITY_EVENT_TOUCH, 0);
        } catch (Throwable ignored) {
        }
    }

    private static MotionEvent obtainTouchEvent(long downTime, long eventTime, int action, int x, int y, float pressure) {
        MotionEvent.PointerProperties props = new MotionEvent.PointerProperties();
        props.id = 0;
        props.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.x = x;
        coords.y = y;
        coords.pressure = pressure;
        coords.size = 0.05f;
        return MotionEvent.obtain(
                downTime, eventTime, action, 1,
                new MotionEvent.PointerProperties[]{props},
                new MotionEvent.PointerCoords[]{coords},
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    }

    private void injectTap(int targetDisplayId, int x, int y, int durationMs) throws Exception {
        if (virtualTouchscreen != null && sendVirtualTouch(MotionEvent.ACTION_DOWN, 0, x, y, 0.72f)) {
            SystemClock.sleep(durationMs);
            if (sendVirtualTouch(MotionEvent.ACTION_UP, 0, x, y, 0f)) return;
            throw new IllegalStateException("touch injection refused");
        }
        long downTime = SystemClock.uptimeMillis();
        MotionEvent down = obtainTouchEvent(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0.72f);
        MotionEvent up = obtainTouchEvent(downTime, downTime + durationMs, MotionEvent.ACTION_UP, x, y, 0f);
        try {
            prepareMotionEvent(down, targetDisplayId);
            prepareMotionEvent(up, targetDisplayId);
            injectInputEventWithRetry(down, INJECT_WAIT);
            SystemClock.sleep(durationMs);
            injectInputEventWithRetry(up, INJECT_WAIT);
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private void injectSwipe(int targetDisplayId, int x1, int y1, int x2, int y2, int durationMs) throws Exception {
        if (virtualTouchscreen != null && sendVirtualTouch(MotionEvent.ACTION_DOWN, 0, x1, y1, 0.65f)) {
            int steps = Math.max(4, Math.min(18, durationMs / 30));
            long downTime = SystemClock.uptimeMillis();
            boolean ok = true;
            for (int i = 1; i < steps && ok; i++) {
                float t = (float) i / steps;
                long rem = downTime + Math.round(durationMs * t) - SystemClock.uptimeMillis();
                if (rem > 0) SystemClock.sleep(rem);
                ok = sendVirtualTouch(MotionEvent.ACTION_MOVE, 0,
                        Math.round(x1 + (x2 - x1) * t), Math.round(y1 + (y2 - y1) * t), 0.65f);
            }
            if (ok) {
                long rem = downTime + durationMs - SystemClock.uptimeMillis();
                if (rem > 0) SystemClock.sleep(rem);
                if (sendVirtualTouch(MotionEvent.ACTION_UP, 0, x2, y2, 0f)) return;
            }
            throw new IllegalStateException("touch injection refused");
        }
        long downTime = SystemClock.uptimeMillis();
        int steps = Math.max(4, Math.min(18, durationMs / 30));
        MotionEvent down = obtainTouchEvent(downTime, downTime, MotionEvent.ACTION_DOWN, x1, y1, 0.65f);
        try {
            prepareMotionEvent(down, targetDisplayId);
            injectInputEventWithRetry(down, INJECT_WAIT);
        } finally {
            down.recycle();
        }
        for (int i = 1; i < steps; i++) {
            float t = (float) i / steps;
            int x = Math.round(x1 + (x2 - x1) * t);
            int y = Math.round(y1 + (y2 - y1) * t);
            long eventTime = downTime + Math.round(durationMs * t);
            long rem = eventTime - SystemClock.uptimeMillis();
            if (rem > 0) SystemClock.sleep(rem);
            MotionEvent move = obtainTouchEvent(downTime, Math.max(eventTime, SystemClock.uptimeMillis()),
                    MotionEvent.ACTION_MOVE, x, y, 0.65f);
            try {
                prepareMotionEvent(move, targetDisplayId);
                injectInputEventOnce(move, INJECT_ASYNC);
            } finally {
                move.recycle();
            }
        }
        long upTime = downTime + durationMs;
        long rem = upTime - SystemClock.uptimeMillis();
        if (rem > 0) SystemClock.sleep(rem);
        MotionEvent up = obtainTouchEvent(downTime, Math.max(upTime, SystemClock.uptimeMillis()),
                MotionEvent.ACTION_UP, x2, y2, 0f);
        try {
            prepareMotionEvent(up, targetDisplayId);
            injectInputEventWithRetry(up, INJECT_WAIT);
        } finally {
            up.recycle();
        }
    }

    private void injectKey(int targetDisplayId, int keycode) throws Exception {
        long downTime = SystemClock.uptimeMillis();
        int hold = 28;
        KeyEvent down = new KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, keycode, 0);
        KeyEvent up = new KeyEvent(downTime, downTime + hold, KeyEvent.ACTION_UP, keycode, 0);
        down.setSource(InputDevice.SOURCE_KEYBOARD);
        up.setSource(InputDevice.SOURCE_KEYBOARD);
        setInputEventDisplayId(down, targetDisplayId);
        setInputEventDisplayId(up, targetDisplayId);
        injectInputEventWithRetry(down, INJECT_WAIT);
        SystemClock.sleep(hold);
        injectInputEventWithRetry(up, INJECT_WAIT);
    }

    private static void prepareMotionEvent(MotionEvent event, int targetDisplayId) throws Exception {
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        setInputEventDisplayId(event, targetDisplayId);
    }

    // The engine runs as the shell user under app_process, where the hidden-API rule for apps does not apply;
    // this is how input reaches the virtual display rather than the phone's own screen.
    @android.annotation.SuppressLint("BlockedPrivateApi")
    private static void setInputEventDisplayId(InputEvent event, int targetDisplayId) throws Exception {
        Method method = InputEvent.class.getDeclaredMethod("setDisplayId", int.class);
        method.setAccessible(true);
        method.invoke(event, targetDisplayId);
    }

    private static volatile Object cachedInputManager;
    private static volatile Method cachedInjectMethod;

    private static void resolveInputInjector() throws Exception {
        if (cachedInputManager != null && cachedInjectMethod != null) return;
        Class<?> inputManagerClass = Class.forName(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                ? "android.hardware.input.InputManagerGlobal" : "android.hardware.input.InputManager");
        Object manager = inputManagerClass.getDeclaredMethod("getInstance").invoke(null);
        Method inject = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? inputManagerClass.getDeclaredMethod("injectInputEvent", InputEvent.class, int.class, int.class)
                : inputManagerClass.getDeclaredMethod("injectInputEvent", InputEvent.class, int.class);
        inject.setAccessible(true);
        cachedInputManager = manager;
        cachedInjectMethod = inject;
    }

    private boolean injectInputEventOnce(InputEvent event, int mode) throws Exception {
        if (inputUid < 0) return false;
        resolveInputInjector();
        try {
            Object result;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result = cachedInjectMethod.invoke(cachedInputManager, event, mode, inputUid);
            } else {
                // Android 12 has no target-UID parameter. Recheck the actual event
                // display and the allowed foreground app immediately before each event.
                int id = getDisplayId();
                if (id <= Display.DEFAULT_DISPLAY || inputPackage == null
                        || (int) InputEvent.class.getMethod("getDisplayId").invoke(event) != id
                        || !phoneAwakeAndUnlocked()) {
                    return false;
                }
                ComponentName top = DisplayContentInspector.allowedForeground(
                        id, allowedPackages, HOME, permissionControllerPackage());
                if (top == null || !inputPackage.equals(top.getPackageName())
                        || resolveContext().getPackageManager().getPackageUid(inputPackage, 0) != inputUid) {
                    return false;
                }
                result = cachedInjectMethod.invoke(cachedInputManager, event, mode);
            }
            return !(result instanceof Boolean) || ((Boolean) result);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof SecurityException) {
                throw new SecurityException(PlatformCompat.INPUT_INJECTION_DENIED, failure.getCause());
            }
            throw failure;
        }
    }

    private boolean injectTouchDown(MotionEvent event) throws Exception {
        if (injectInputEventOnce(event, INJECT_WAIT)) return true;
        return refreshAfterTouchRefusal() && injectInputEventOnce(event, INJECT_WAIT);
    }

    private boolean refreshAfterTouchRefusal() {
        // The virtual display may still report interactive after Android has stopped dispatching to it.
        lastInteractiveAtMs = 0L;
        return keepAwake("touch-retry", true, DisplayUse.INPUT);
    }

    private void injectInputEventWithRetry(InputEvent event, int mode) throws Exception {
        Exception last = null;
        for (int i = 0; i < INJECT_MAX_ATTEMPTS; i++) {
            try {
                if (injectInputEventOnce(event, mode)) return;
                if (i == 0 && event instanceof MotionEvent
                        && ((MotionEvent) event).getActionMasked() == MotionEvent.ACTION_DOWN) {
                    refreshAfterTouchRefusal();
                }
                last = new IllegalStateException("injectInputEvent returned false");
            } catch (SecurityException denied) {
                throw denied;
            } catch (Exception e) {
                last = e;
            }
            if (i + 1 < INJECT_MAX_ATTEMPTS) SystemClock.sleep(INJECT_RETRY_MS);
        }
        throw last != null ? last : new IllegalStateException("injectInputEvent returned false");
    }

    private boolean fail(String detail) {
        lastError = detail == null ? "operation failed" : detail;
        Log.e(TAG, lastError);
        if (!"READY".equals(status)) {
            status = "ERROR";
        }
        return false;
    }

    private static String safeMessage(Throwable t) {
        String msg = t.getMessage();
        return msg == null || msg.isEmpty() ? t.getClass().getSimpleName() : msg;
    }

    private static final class CapturedFrame implements AutoCloseable {
        final Image image;
        final int width;
        final int height;
        final long atMs;
        private byte[] cachedJpeg;

        CapturedFrame(Image image, int width, int height, long atMs) {
            this.image = image;
            this.width = width;
            this.height = height;
            this.atMs = atMs;
        }

        synchronized byte[] jpeg(int maxWidth, int quality) {
            if (cachedJpeg != null) return cachedJpeg;
            cachedJpeg = jpegFresh(maxWidth, quality);
            return cachedJpeg;
        }

        synchronized byte[] jpegFresh(int maxWidth, int quality) {
            Image.Plane[] planes = image.getPlanes();
            if (planes == null || planes.length == 0) return null;
            ByteBuffer buffer = planes[0].getBuffer().duplicate();
            buffer.rewind();
            int pixelStride = Math.max(planes[0].getPixelStride(), 1);
            int rowStride = planes[0].getRowStride();
            int rowBytes = width * pixelStride;
            int rowPadding = Math.max(0, rowStride - rowBytes);
            int bitmapWidth = width + rowPadding / pixelStride;
            Bitmap source;
            long fullPaddedBytes = (long) bitmapWidth * height * pixelStride;
            if (rowPadding == 0 || (rowPadding % pixelStride == 0 && buffer.remaining() >= fullPaddedBytes)) {
                source = Bitmap.createBitmap(bitmapWidth, height, Bitmap.Config.ARGB_8888);
                source.copyPixelsFromBuffer(buffer);
                if (bitmapWidth != width) {
                    Bitmap cropped = Bitmap.createBitmap(source, 0, 0, width, height);
                    source.recycle();
                    source = cropped;
                }
            } else {
                // Some gralloc drivers omit trailing rowPadding on the last row; copy tightly packed rows.
                byte[] packed = new byte[rowBytes * height];
                int limit = buffer.limit();
                for (int row = 0; row < height; row++) {
                    int srcOffset = row * rowStride;
                    if (srcOffset + rowBytes > limit) break;
                    buffer.position(srcOffset);
                    buffer.get(packed, row * rowBytes, rowBytes);
                }
                source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                source.copyPixelsFromBuffer(ByteBuffer.wrap(packed));
            }
            int targetWidth = Math.min(width, Math.max(maxWidth, 1));
            int targetHeight = Math.max(1, Math.round(height * (targetWidth / (float) width)));
            Bitmap scaled = targetWidth == width ? source : Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out);
                return out.toByteArray();
            } finally {
                if (scaled != source) scaled.recycle();
                source.recycle();
            }
        }

        @Override
        public void close() {
            image.close();
        }
    }
}
