// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.engine;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.Matrix;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.function.BooleanSupplier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Zero-copy GLES2 SurfaceTexture tee: VirtualDisplay draws once into {@link #getInputSurface()},
 * and this class renders directly into MediaCodec's InputSurface and/or ImageReader's Surface.
 */
final class SurfaceTee implements AutoCloseable {
    private static final String TAG = "RemoteSurfaceTee";
    private static final int EGL_RECORDABLE_ANDROID = 0x3142;

    private static final String VERTEX_SHADER =
            "uniform mat4 uTexMatrix;\n" +
            "attribute vec4 aPos;\n" +
            "attribute vec4 aTex;\n" +
            "varying vec2 vTex;\n" +
            "void main() {\n" +
            "  gl_Position = aPos;\n" +
            "  vTex = (uTexMatrix * aTex).xy;\n" +
            "}\n";

    private static final String FRAGMENT_SHADER =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float;\n" +
            "varying vec2 vTex;\n" +
            "uniform samplerExternalOES sTex;\n" +
            "void main() {\n" +
            "  gl_FragColor = texture2D(sTex, vTex);\n" +
            "}\n";

    private static final float[] QUAD_COORDS = {
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f,
    };

    private final int width;
    private final int height;
    private final HandlerThread thread;
    private final Handler handler;

    private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
    private EGLConfig eglConfig;
    private EGLSurface pbufferSurface = EGL14.EGL_NO_SURFACE;
    private EGLSurface jpegEglSurface = EGL14.EGL_NO_SURFACE;
    private EGLSurface h264EglSurface = EGL14.EGL_NO_SURFACE;
    private Surface jpegSurface;
    private Surface h264Surface;

    private int program;
    private int texId;
    private int aPosLoc;
    private int aTexLoc;
    private int uTexMatrixLoc;
    private FloatBuffer vertexBuffer;
    private SurfaceTexture surfaceTexture;
    private Surface inputSurface;
    private final float[] texMatrix = new float[16];
    {
        Matrix.setIdentityM(texMatrix, 0);
    }

    private volatile int h264Width, h264Height;
    private volatile long minH264IntervalNs;
    private long lastH264Ns;
    private long lastH264PresentationUs;
    private final Runnable trailingH264Draw = this::redrawH264Only;
    private volatile boolean h264Active;
    private volatile boolean jpegContinuous;
    private volatile boolean jpegSnapshotPending = true;
    private volatile boolean closed;
    private volatile long sourceFrames;

    private final BooleanSupplier allowedContent;
    private boolean textureAllowed;

    SurfaceTee(int width, int height, Surface jpegSurface, BooleanSupplier allowedContent) throws Exception {
        this.allowedContent = allowedContent;
        this.width = width;
        this.height = height;
        this.jpegSurface = jpegSurface;
        this.thread = new HandlerThread("RemoteGlTee");
        this.thread.start();
        this.handler = new Handler(thread.getLooper());

        final Exception[] initError = new Exception[1];
        CountDownLatch ready = new CountDownLatch(1);
        handler.post(() -> {
            try {
                initGl();
            } catch (Exception e) {
                initError[0] = e;
            } finally {
                ready.countDown();
            }
        });
        boolean initialized;
        try {
            initialized = ready.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            close();
            Thread.currentThread().interrupt();
            throw interrupted;
        }
        if (!initialized) {
            close();
            throw new IllegalStateException("GL tee initialization timed out");
        }
        if (initError[0] != null) {
            close();
            throw initError[0];
        }
    }

    Surface getInputSurface() {
        return inputSurface;
    }

    /** Size of the encoder's surface; the picture is scaled to it when drawn. */
    void setH264Size(int w, int h) {
        h264Width = w;
        h264Height = h;
    }

    boolean setH264Target(Surface surface) {
        if (closed) return false;
        CountDownLatch latch = new CountDownLatch(1);
        boolean[] ok = new boolean[]{surface == null};
        boolean posted = handler.post(() -> {
            try {
                if (closed) return;
                // Always switch away from h264EglSurface before destroying it so EGL never destroys the current surface.
                EGL14.eglMakeCurrent(eglDisplay, pbufferSurface, pbufferSurface, eglContext);
                if (h264EglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, h264EglSurface);
                    h264EglSurface = EGL14.EGL_NO_SURFACE;
                }
                h264Surface = surface;
                h264Active = surface != null && surface.isValid();
                if (h264Active) {
                    h264EglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, new int[]{EGL14.EGL_NONE}, 0);
                    if (h264EglSurface == EGL14.EGL_NO_SURFACE) {
                        Log.w(TAG, "eglCreateWindowSurface for H.264 failed: 0x" + Integer.toHexString(EGL14.eglGetError()));
                        h264Active = false;
                        h264Surface = null;
                        ok[0] = false;
                    } else {
                        ok[0] = true;
                        if (sourceFrames > 0) renderToSurface(h264EglSurface, System.nanoTime());
                    }
                } else {
                    ok[0] = surface == null;
                }
            } finally {
                latch.countDown();
            }
        });
        if (!posted) return false;
        try {
            if (!latch.await(1500L, TimeUnit.MILLISECONDS)) {
                Log.w(TAG, "Timed out waiting for setH264Target");
                return false;
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return false;
        }
        return ok[0];
    }

    void setJpegContinuous(boolean enabled) {
        jpegContinuous = enabled;
        if (enabled) requestJpegSnapshot();
    }

    void requestJpegSnapshot() {
        jpegSnapshotPending = true;
        if (!closed) {
            handler.post(this::redrawJpegOnly);
        }
    }

    /** Caps frames sent to the encoder (including 90/120/144Hz displays down to the 60fps stream target). */
    void setMaxFps(int fps) {
        minH264IntervalNs = fps <= 0 ? 0L : 900_000_000L / fps;
    }

    void requestH264KeyframeDraw() {
        if (!closed) {
            handler.post(this::redrawH264Only);
        }
    }

    private void initGl() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw new IllegalStateException("eglGetDisplay failed");
        int[] vers = new int[2];
        if (!EGL14.eglInitialize(eglDisplay, vers, 0, vers, 1)) throw new IllegalStateException("eglInitialize failed");

        String extensions = EGL14.eglQueryString(eglDisplay, EGL14.EGL_EXTENSIONS);
        boolean surfaceless = extensions != null && extensions.contains("EGL_KHR_surfaceless_context");
        boolean needsPbuffer = true;
        eglConfig = chooseConfig(true, true);
        if (eglConfig == null && surfaceless) {
            eglConfig = chooseConfig(true, false);
            if (eglConfig != null) needsPbuffer = false;
        }
        if (eglConfig == null) eglConfig = chooseConfig(false, true);
        if (eglConfig == null) throw new IllegalStateException("eglChooseConfig failed");

        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        if (eglContext == EGL14.EGL_NO_CONTEXT) throw new IllegalStateException("eglCreateContext failed");

        if (needsPbuffer) {
            pbufferSurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig,
                    new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            if (pbufferSurface == EGL14.EGL_NO_SURFACE) throw new IllegalStateException("eglCreatePbufferSurface failed");
        } else {
            pbufferSurface = EGL14.EGL_NO_SURFACE;
        }

        if (!EGL14.eglMakeCurrent(eglDisplay, pbufferSurface, pbufferSurface, eglContext)) {
            throw new IllegalStateException("eglMakeCurrent failed");
        }

        if (jpegSurface != null && jpegSurface.isValid()) {
            jpegEglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, jpegSurface, new int[]{EGL14.EGL_NONE}, 0);
            if (jpegEglSurface == EGL14.EGL_NO_SURFACE) {
                Log.w(TAG, "eglCreateWindowSurface for JPEG failed: 0x" + Integer.toHexString(EGL14.eglGetError()));
            }
        }

        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER);
        aPosLoc = GLES20.glGetAttribLocation(program, "aPos");
        aTexLoc = GLES20.glGetAttribLocation(program, "aTex");
        uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix");

        ByteBuffer bb = ByteBuffer.allocateDirect(QUAD_COORDS.length * 4).order(ByteOrder.nativeOrder());
        vertexBuffer = bb.asFloatBuffer();
        vertexBuffer.put(QUAD_COORDS).position(0);

        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        texId = textures[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        surfaceTexture = new SurfaceTexture(texId);
        surfaceTexture.setDefaultBufferSize(width, height);
        surfaceTexture.setOnFrameAvailableListener(st -> onFrameAvailable(), handler);
        inputSurface = new Surface(surfaceTexture);
    }

    private EGLConfig chooseConfig(boolean recordable, boolean withPbuffer) {
        int surfaceType = withPbuffer ? (EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT) : EGL14.EGL_WINDOW_BIT;
        int[] attribs = recordable
                ? new int[]{
                        EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                        EGL14.EGL_SURFACE_TYPE, surfaceType,
                        EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                        EGL_RECORDABLE_ANDROID, 1,
                        EGL14.EGL_NONE
                }
                : new int[]{
                        EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                        EGL14.EGL_SURFACE_TYPE, surfaceType,
                        EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                        EGL14.EGL_NONE
                };
        EGLConfig[] configs = new EGLConfig[1];
        int[] num = new int[1];
        if (EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, num, 0) && num[0] > 0) {
            return configs[0];
        }
        return null;
    }

    /** How many pictures the display has drawn: it draws only when something on it changes. */
    long sourceFrames() {
        return sourceFrames;
    }

    private void onFrameAvailable() {
        if (closed) return;
        sourceFrames++;
        try {
            EGL14.eglMakeCurrent(eglDisplay, pbufferSurface, pbufferSurface, eglContext);
            surfaceTexture.updateTexImage();
            textureAllowed = allowedContent.getAsBoolean();
            if (!textureAllowed) return;
            surfaceTexture.getTransformMatrix(texMatrix);
            long ptsNs = surfaceTexture.getTimestamp();
            if (ptsNs <= 0L) ptsNs = System.nanoTime();
            drawToEnabledTargets(ptsNs);
        } catch (Throwable t) {
            Log.w(TAG, "onFrameAvailable failed", t);
        }
    }

    private void redrawJpegOnly() {
        if (closed || sourceFrames == 0) return;
        try {
            if (!allowedContent.getAsBoolean()) {
                textureAllowed = false;
                return;
            }
            textureAllowed = true;
            EGL14.eglMakeCurrent(eglDisplay, pbufferSurface, pbufferSurface, eglContext);
            surfaceTexture.getTransformMatrix(texMatrix);
            if (jpegEglSurface != EGL14.EGL_NO_SURFACE) {
                jpegSnapshotPending = false;
                renderToSurface(jpegEglSurface, System.nanoTime());
            }
        } catch (Throwable ignored) {
        }
    }

    private void redrawH264Only() {
        if (closed || sourceFrames == 0 || !h264Active || h264EglSurface == EGL14.EGL_NO_SURFACE) return;
        try {
            if (!allowedContent.getAsBoolean()) {
                textureAllowed = false;
                return;
            }
            textureAllowed = true;
            EGL14.eglMakeCurrent(eglDisplay, pbufferSurface, pbufferSurface, eglContext);
            surfaceTexture.getTransformMatrix(texMatrix);
            lastH264Ns = System.nanoTime();
            renderToSurface(h264EglSurface, lastH264Ns);
        } catch (Throwable ignored) {
        }
    }

    private void drawToEnabledTargets(long ptsNs) {
        if (h264Active && h264EglSurface != EGL14.EGL_NO_SURFACE) {
            long now = System.nanoTime();
            long interval = minH264IntervalNs;
            handler.removeCallbacks(trailingH264Draw);
            if (interval > 0 && now - lastH264Ns < interval) {
                // Too soon: remember to draw the newest picture once the interval has passed, so a screen that
                // stops changing still ends on its final state.
                handler.postDelayed(trailingH264Draw, (interval - (now - lastH264Ns)) / 1_000_000L + 1L);
            } else {
                lastH264Ns = now;
                renderToSurface(h264EglSurface, ptsNs);
            }
        }
        if ((jpegContinuous || jpegSnapshotPending || !h264Active) && jpegEglSurface != EGL14.EGL_NO_SURFACE) {
            jpegSnapshotPending = false;
            renderToSurface(jpegEglSurface, ptsNs);
        }
    }

    private void renderToSurface(EGLSurface target, long ptsNs) {
        if (!textureAllowed) return;
        if (!EGL14.eglMakeCurrent(eglDisplay, target, target, eglContext)) {
            Log.w(TAG, "eglMakeCurrent failed: 0x" + Integer.toHexString(EGL14.eglGetError()));
            return;
        }
        boolean toEncoder = target == h264EglSurface && h264Width > 0;
        GLES20.glViewport(0, 0, toEncoder ? h264Width : width, toEncoder ? h264Height : height);
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
        GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0);

        vertexBuffer.position(0);
        GLES20.glEnableVertexAttribArray(aPosLoc);
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);

        vertexBuffer.position(2);
        GLES20.glEnableVertexAttribArray(aTexLoc);
        GLES20.glVertexAttribPointer(aTexLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        if (target == h264EglSurface) {
            // Key-frame redraws and fresh SurfaceTexture frames share a single encoder clock.
            // The codec rounds to microseconds, so two submitted frames must not get the same PTS.
            lastH264PresentationUs = Math.max(System.nanoTime() / 1_000L, lastH264PresentationUs + 1L);
            ptsNs = lastH264PresentationUs * 1_000L;
        }
        EGLExt.eglPresentationTimeANDROID(eglDisplay, target, ptsNs);
        if (!EGL14.eglSwapBuffers(eglDisplay, target)) {
            Log.w(TAG, "eglSwapBuffers failed: 0x" + Integer.toHexString(EGL14.eglGetError()));
        }
    }

    private static int createProgram(String vs, String fs) {
        int v = compileShader(GLES20.GL_VERTEX_SHADER, vs);
        int f = compileShader(GLES20.GL_FRAGMENT_SHADER, fs);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        GLES20.glDeleteShader(v);
        GLES20.glDeleteShader(f);
        return p;
    }

    private static int compileShader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        return s;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        CountDownLatch latch = new CountDownLatch(1);
        handler.post(() -> {
            try {
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (h264EglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, h264EglSurface);
                    if (jpegEglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, jpegEglSurface);
                    if (pbufferSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, pbufferSurface);
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext);
                    EGL14.eglTerminate(eglDisplay);
                }
                if (inputSurface != null) inputSurface.release();
                if (surfaceTexture != null) surfaceTexture.release();
            } catch (Throwable ignored) {
            } finally {
                latch.countDown();
            }
        });
        try { latch.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        thread.quitSafely();
    }
}
