// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.engine;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Routes playback from allowed apps with tasks on the remote display to the controllers.
 *
 * Runs in the shell-identity engine, which may route audio ({@code MODIFY_AUDIO_ROUTING}, {@code CAPTURE_AUDIO_OUTPUT}):
 * the {@code AudioMix} is loop-back only and always restricted to the UIDs of apps currently in the virtual space.
 *
 * Encodes 48 kHz stereo PCM to 20 ms Opus frames with {@link MediaCodec}, or 24 kHz stereo {@link ImaAdpcm} for
 * controllers without an Opus decoder.
 */
final class AudioStreamer implements AutoCloseable {
    private static final String TAG = "RemoteAudio";
    static final int FLAG_ADPCM = 1;
    static final int SAMPLE_RATE = 48_000;
    static final int CHANNELS = 2;
    static final int FRAME_MS = 20;
    private static final int PCM_FRAME_BYTES = SAMPLE_RATE * CHANNELS * 2 * FRAME_MS / 1000; // 3840 bytes
    private static final int OPUS_BITRATE = 96_000;
    private static final int SILENCE_FRAMES_TO_IDLE = 25; // about 500 ms of digital silence
    private static final long SCOPE_REFRESH_MS = 250L;

    private static final int ROUTE_FLAG_LOOP_BACK = 0x2;
    private static final int RULE_MATCH_ATTRIBUTE_USAGE = 0x1;
    private static final int RULE_MATCH_UID = 0x4;
    private static final int[] PLAYBACK_USAGES = {
            AudioAttributes.USAGE_UNKNOWN,
            AudioAttributes.USAGE_MEDIA,
            AudioAttributes.USAGE_GAME,
    };

    interface PacketListener {
        void onState(State state);
        void onPacket(int streamId, long ptsUs, int flags, byte[] data);
    }

    static final class State {
        final boolean running;
        final int streamId;
        final String codec;
        final int sampleRate;
        final int channels;
        final String backend;
        final String error;

        State(boolean running, int streamId, String codec, int sampleRate, int channels, String backend, String error) {
            this.running = running;
            this.streamId = streamId;
            this.codec = codec;
            this.sampleRate = sampleRate;
            this.channels = channels;
            this.backend = backend;
            this.error = error;
        }
    }

    private final Context context;
    private final Handler handler;
    private final Supplier<Set<String>> audioPackages;
    private final PacketListener listener;
    private final Runnable refreshScope = this::refreshScope;
    private volatile int streamSeq;
    private volatile int invalidatedStream;
    private volatile boolean active;
    private boolean enabled;
    private boolean opusFailed;
    private String desiredCodec = "opus";
    private Map<String, Integer> attemptedScope = Map.of();
    private volatile State currentState = new State(false, 0, "opus", SAMPLE_RATE, CHANNELS, "none", "");

    private Object audioPolicy;
    private AudioManager audioManager;
    private AudioRecord record;
    private MediaCodec opusCodec;
    private Thread captureThread;
    private Thread drainThread;

    AudioStreamer(Context context, Handler handler, Supplier<Set<String>> audioPackages, PacketListener listener) {
        this.context = context;
        this.handler = handler;
        this.audioPackages = audioPackages;
        this.listener = listener;
    }

    synchronized State configure(boolean enabled, String codec) {
        String normalizedCodec = "adpcm".equals(codec) ? "adpcm" : "opus";
        if (enabled) {
            if (!desiredCodec.equals(normalizedCodec) || !active) attemptedScope = Map.of();
            desiredCodec = normalizedCodec;
            this.enabled = true;
            refreshScope();
        } else {
            close();
        }
        return currentState;
    }

    void onTasksChanged() {
        handler.post(refreshScope);
    }

    private synchronized void refreshScope() {
        if (!enabled) return;
        handler.removeCallbacks(refreshScope);
        Map<String, Integer> scope = resolveUids(audioPackages.get());
        if (!scope.equals(attemptedScope) || (active && invalidatedStream == streamSeq)
                || (scope.isEmpty() && !currentState.error.isEmpty())) {
            // A failed open owns no resources. Keep the error visible until capture
            // actually recovers or the last eligible app has left the display.
            if (active || scope.isEmpty()) stopLocked("");
            attemptedScope = scope;
            if (!scope.isEmpty()) {
                startLocked(opusFailed ? "adpcm" : desiredCodec, scope);
                // If opening the audio policy failed transiently, clear attemptedScope so the next refresh retries.
                if (!active) attemptedScope = Map.of();
            }
        }
        handler.postDelayed(refreshScope, SCOPE_REFRESH_MS);
    }

    private Map<String, Integer> resolveUids(Set<String> packages) {
        Map<String, Integer> uids = new HashMap<>();
        PackageManager pm = context.getPackageManager();
        for (String pkg : packages) {
            try {
                int uid = pm.getPackageUid(pkg, 0);
                if (uid < android.os.Process.FIRST_APPLICATION_UID) continue;
                String[] owners = pm.getPackagesForUid(uid);
                if (owners != null && owners.length == 1 && pkg.equals(owners[0])) uids.put(pkg, uid);
            } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            }
        }
        return uids;
    }

    private void startLocked(String requestedCodec, Map<String, Integer> scope) {
        int id = ++streamSeq;
        CaptureBackend backend;
        try {
            backend = openAudioPolicy(Set.copyOf(scope.values()));
        } catch (Throwable error) {
            Log.w(TAG, "AudioPolicy for the virtual space unavailable", error);
            publishState(new State(false, id, requestedCodec, SAMPLE_RATE, CHANNELS, "none",
                    error.getClass().getSimpleName() + ": " + safeMsg(error)));
            return;
        }

        String actualCodec = requestedCodec;
        MediaCodec encoder = null;
        if ("opus".equals(requestedCodec)) {
            encoder = tryCreateOpusEncoder();
            if (encoder == null) actualCodec = "adpcm";
        }

        int outRate = "opus".equals(actualCodec) ? SAMPLE_RATE : SAMPLE_RATE / 2;
        this.audioManager = backend.manager;
        this.audioPolicy = backend.policy;
        this.record = backend.record;
        this.opusCodec = encoder;
        this.active = true;

        try {
            backend.record.startRecording();
            if (backend.record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IllegalStateException("AudioRecord did not start");
            }
        } catch (Throwable startError) {
            Log.w(TAG, "AudioRecord.startRecording failed", startError);
            stopLocked(startError.getClass().getSimpleName() + ": " + safeMsg(startError));
            return;
        }

        publishState(new State(true, id, actualCodec, outRate, CHANNELS, "apps", ""));

        final AudioRecord activeRecord = backend.record;
        final MediaCodec activeEncoder = encoder;
        final boolean useOpus = "opus".equals(actualCodec) && activeEncoder != null;
        if (useOpus) {
            drainThread = new Thread(() -> drainOpusLoop(id, scope.keySet(), activeEncoder), "remote-audio-drain");
            drainThread.setDaemon(true);
            drainThread.start();
        }
        captureThread = new Thread(() -> captureLoop(id, scope.keySet(), activeRecord, activeEncoder, useOpus), "remote-audio-cap");
        captureThread.setDaemon(true);
        captureThread.start();
    }

    private void captureLoop(int id, Set<String> packages, AudioRecord rec, MediaCodec encoder, boolean useOpus) {
        byte[] pcm = new byte[PCM_FRAME_BYTES];
        ImaAdpcm.State adpcmState = new ImaAdpcm.State();
        int silentStreak = 0;
        int readErrors = 0;
        long basePtsUs = SystemClock.elapsedRealtimeNanos() / 1000L;
        long frameIndex = 0;

        while (active && id == streamSeq) {
            int read;
            try {
                read = readFully(rec, pcm, pcm.length);
            } catch (RuntimeException error) {
                if (active && id == streamSeq) {
                    Log.w(TAG, "AudioRecord stopped, reopening capture", error);
                    invalidatedStream = id;
                    onTasksChanged();
                }
                break;
            }
            if (read <= 0) {
                if (read < 0 && ++readErrors >= 5) {
                    // AudioServer restart or dead AudioRecord: invalidate so refreshScope reopens cleanly.
                    Log.w(TAG, "AudioRecord read failed (" + read + "), restarting audio stream");
                    invalidatedStream = id;
                    onTasksChanged();
                    break;
                }
                if (active && id == streamSeq) SystemClock.sleep(10L);
                continue;
            }
            readErrors = 0;
            for (int i = read; i < pcm.length; i++) pcm[i] = 0; // a short read keeps 20 ms framing
            long ptsUs = basePtsUs + frameIndex * (FRAME_MS * 1000L);
            frameIndex++;

            if (isSilent(pcm, pcm.length)) {
                if (++silentStreak > SILENCE_FRAMES_TO_IDLE) continue;
            } else {
                silentStreak = 0;
            }

            if (useOpus) {
                try {
                    int offset = 0;
                    while (offset < pcm.length && active && id == streamSeq) {
                        int inIndex = encoder.dequeueInputBuffer(15_000L);
                        if (inIndex < 0) break;
                        ByteBuffer buf = encoder.getInputBuffer(inIndex);
                        if (buf == null) {
                            encoder.queueInputBuffer(inIndex, 0, 0, ptsUs, 0);
                            break;
                        }
                        buf.clear();
                        int chunk = Math.min(pcm.length - offset, buf.remaining());
                        buf.put(pcm, offset, chunk);
                        encoder.queueInputBuffer(inIndex, 0, chunk, ptsUs, 0);
                        offset += chunk;
                    }
                } catch (Throwable error) {
                    onOpusFailure(id, error);
                    break;
                }
            } else {
                byte[] encoded = ImaAdpcm.encodeStereo48kTo24k(pcm, pcm.length, adpcmState);
                if (encoded.length > 0) sendPacket(id, packages, ptsUs, FLAG_ADPCM, encoded);
            }
        }
    }

    private void drainOpusLoop(int id, Set<String> packages, MediaCodec encoder) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (active && id == streamSeq) {
            try {
                int outIndex = encoder.dequeueOutputBuffer(info, 25_000L);
                if (outIndex < 0) continue;
                try {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        ByteBuffer buf = encoder.getOutputBuffer(outIndex);
                        if (buf != null) {
                            buf.position(info.offset);
                            buf.limit(info.offset + info.size);
                            byte[] packet = new byte[info.size];
                            buf.get(packet);
                            sendPacket(id, packages, info.presentationTimeUs, 0, packet);
                        }
                    }
                } finally {
                    encoder.releaseOutputBuffer(outIndex, false);
                }
            } catch (Throwable error) {
                onOpusFailure(id, error);
                break;
            }
        }
    }

    // Never join a codec worker from itself. A late error from a retired encoder must
    // not tear down its replacement, nor should a failing codec restart indefinitely.
    private void onOpusFailure(int id, Throwable error) {
        if (!active || id != streamSeq) return;
        handler.post(() -> {
            synchronized (AudioStreamer.this) {
                if (!active || id != streamSeq) return;
                Log.w(TAG, "Opus failed, switching to IMA-ADPCM", error);
                opusFailed = true;
                invalidatedStream = id;
                refreshScope();
            }
        });
    }

    private void sendPacket(int id, Set<String> packages, long ptsUs, int flags, byte[] data) {
        // A task can leave the virtual display before the scheduled mix update.
        if (!active || id != streamSeq || invalidatedStream == id) return;
        boolean inScope = audioPackages.get().containsAll(packages);
        if (!active || id != streamSeq) return;
        if (!inScope) {
            invalidatedStream = id;
            onTasksChanged();
            return;
        }
        listener.onPacket(id, ptsUs, flags, data);
    }

    private static int readFully(AudioRecord rec, byte[] target, int len) {
        int offset = 0;
        while (offset < len) {
            int n = rec.read(target, offset, len - offset, AudioRecord.READ_BLOCKING);
            if (n <= 0) return offset > 0 ? offset : n;
            offset += n;
        }
        return offset;
    }

    private static boolean isSilent(byte[] pcm, int len) {
        for (int i = 0; i + 1 < len; i += 2) {
            int sample = (short) ((pcm[i] & 0xFF) | ((pcm[i + 1] & 0xFF) << 8));
            if (sample > 4 || sample < -4) return false;
        }
        return true;
    }

    private static MediaCodec tryCreateOpusEncoder() {
        MediaCodec codec = null;
        try {
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS);
            MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, SAMPLE_RATE, CHANNELS);
            format.setInteger(MediaFormat.KEY_BIT_RATE, OPUS_BITRATE);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PCM_FRAME_BYTES * 2);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            return codec;
        } catch (Throwable error) {
            Log.w(TAG, "Opus encoder unavailable, falling back to IMA-ADPCM", error);
            if (codec != null) {
                try { codec.release(); } catch (Throwable ignored) {}
            }
            return null;
        }
    }

    private static final class CaptureBackend {
        final AudioManager manager;
        final Object policy;
        final AudioRecord record;

        CaptureBackend(AudioManager manager, Object policy, AudioRecord record) {
            this.manager = manager;
            this.policy = policy;
            this.record = record;
        }
    }

    /** Both UID and playback usage must match for Android to route a track into this mix. */
    private CaptureBackend openAudioPolicy(Set<Integer> uids) throws Exception {
        if (uids.isEmpty()) throw new IllegalArgumentException("no virtual app UIDs");
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("shell does not hold RECORD_AUDIO");
        }
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) throw new IllegalStateException("AudioManager unavailable");

        Class<?> ruleBuilderCls = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder");
        Object ruleBuilder = ruleBuilderCls.getConstructor().newInstance();
        Method addMixRule = ruleBuilderCls.getMethod("addMixRule", int.class, Object.class);
        for (int uid : uids) addMixRule.invoke(ruleBuilder, RULE_MATCH_UID, uid);
        Method addRule = ruleBuilderCls.getMethod("addRule", AudioAttributes.class, int.class);
        for (int usage : PLAYBACK_USAGES) {
            addRule.invoke(ruleBuilder, new AudioAttributes.Builder().setUsage(usage).build(), RULE_MATCH_ATTRIBUTE_USAGE);
        }
        Object mixingRule = ruleBuilderCls.getMethod("build").invoke(ruleBuilder);

        AudioFormat mixFormat = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build();

        Class<?> ruleCls = Class.forName("android.media.audiopolicy.AudioMixingRule");
        Class<?> mixBuilderCls = Class.forName("android.media.audiopolicy.AudioMix$Builder");
        Constructor<?> mixBuilderCtor = mixBuilderCls.getConstructor(ruleCls);
        Object mixBuilder = mixBuilderCtor.newInstance(mixingRule);
        mixBuilderCls.getMethod("setFormat", AudioFormat.class).invoke(mixBuilder, mixFormat);
        // Loop-back only: the sound goes to this engine, never also to the speaker.
        mixBuilderCls.getMethod("setRouteFlags", int.class).invoke(mixBuilder, ROUTE_FLAG_LOOP_BACK);
        Object audioMix = mixBuilderCls.getMethod("build").invoke(mixBuilder);

        Class<?> mixCls = Class.forName("android.media.audiopolicy.AudioMix");
        Class<?> policyBuilderCls = Class.forName("android.media.audiopolicy.AudioPolicy$Builder");
        Object policyBuilder = policyBuilderCls.getConstructor(Context.class).newInstance(context);
        policyBuilderCls.getMethod("addMix", mixCls).invoke(policyBuilder, audioMix);
        Object policy = policyBuilderCls.getMethod("build").invoke(policyBuilder);

        Class<?> policyCls = Class.forName("android.media.audiopolicy.AudioPolicy");
        int status = (Integer) AudioManager.class.getMethod("registerAudioPolicy", policyCls).invoke(am, policy);
        if (status != 0) throw new IllegalStateException("registerAudioPolicy failed (" + status + ")");

        try {
            AudioRecord sink = openMixSink(mixCls, audioMix, mixFormat);
            if (sink.getState() != AudioRecord.STATE_INITIALIZED) {
                sink.release();
                throw new IllegalStateException("AudioPolicy sink uninitialized");
            }
            return new CaptureBackend(am, policy, sink);
        } catch (Throwable error) {
            unregisterPolicyQuietly(am, policy);
            throw error;
        }
    }

    @SuppressLint("MissingPermission") // Runs under the shell UID, checked before registering the mix.
    private AudioRecord openMixSink(Class<?> mixClass, Object mix, AudioFormat mixFormat) throws Exception {
        String registration = (String) mixClass.getMethod("getRegistration").invoke(mix);
        if (registration == null || registration.isEmpty()) throw new IllegalStateException("unregistered audio mix");
        // AudioPolicy's sink uses the mix address, but its implicit attribution is wrong in an app_process engine.
        AudioAttributes.Builder attributes = new AudioAttributes.Builder();
        AudioAttributes.Builder.class.getMethod("setInternalCapturePreset", int.class)
                .invoke(attributes, MediaRecorder.AudioSource.REMOTE_SUBMIX);
        AudioAttributes.Builder.class.getMethod("addTag", String.class).invoke(attributes, "addr=" + registration);
        AudioFormat format = new AudioFormat.Builder(mixFormat).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build();
        int bufferBytes = Math.max(PCM_FRAME_BYTES * 2, AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT));
        AudioRecord.Builder sink = new AudioRecord.Builder().setContext(context).setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes);
        AudioRecord.Builder.class.getMethod("setAudioAttributes", AudioAttributes.class).invoke(sink, attributes.build());
        return sink.build();
    }

    private synchronized void stopLocked(String error) {
        boolean wasActive = active;
        active = false;
        streamSeq++;

        AudioRecord rec = record;
        record = null;
        if (rec != null) {
            try { rec.stop(); } catch (Throwable ignored) {}
        }
        Thread cap = captureThread;
        captureThread = null;
        if (cap != null && cap != Thread.currentThread()) {
            cap.interrupt();
            try { cap.join(300L); } catch (InterruptedException ignored) {}
        }
        MediaCodec enc = opusCodec;
        opusCodec = null;
        if (enc != null) {
            try { enc.stop(); } catch (Throwable ignored) {}
        }
        Thread drn = drainThread;
        drainThread = null;
        if (drn != null && drn != Thread.currentThread()) {
            drn.interrupt();
            try { drn.join(300L); } catch (InterruptedException ignored) {}
        }
        if (enc != null) {
            try { enc.release(); } catch (Throwable ignored) {}
        }
        if (rec != null) {
            try { rec.release(); } catch (Throwable ignored) {}
        }
        Object pol = audioPolicy;
        AudioManager am = audioManager;
        audioPolicy = null;
        audioManager = null;
        if (pol != null && am != null) unregisterPolicyQuietly(am, pol);

        if (wasActive || !error.isEmpty() || !currentState.error.isEmpty()) {
            publishState(new State(false, streamSeq, desiredCodec,
                    "opus".equals(desiredCodec) ? SAMPLE_RATE : SAMPLE_RATE / 2, CHANNELS, "none", error));
        }
    }

    private static void unregisterPolicyQuietly(AudioManager am, Object policy) {
        try {
            Class<?> policyCls = Class.forName("android.media.audiopolicy.AudioPolicy");
            try {
                // Synchronous, so a restart with other apps sees a clean slate before it registers again.
                AudioManager.class.getMethod("unregisterAudioPolicy", policyCls).invoke(am, policy);
            } catch (NoSuchMethodException ignored) {
                AudioManager.class.getMethod("unregisterAudioPolicyAsync", policyCls).invoke(am, policy);
            }
        } catch (Throwable error) {
            Log.w(TAG, "unregisterAudioPolicy failed", error);
        }
    }

    private void publishState(State state) {
        currentState = state;
        try {
            listener.onState(state);
        } catch (Throwable ignored) {
        }
    }

    private static String safeMsg(Throwable t) {
        Throwable root = t;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String m = root.getMessage();
        return m == null ? "" : m.substring(0, Math.min(m.length(), 140));
    }

    @Override
    public synchronized void close() {
        enabled = false;
        opusFailed = false;
        handler.removeCallbacks(refreshScope);
        attemptedScope = Map.of();
        stopLocked("");
    }
}
