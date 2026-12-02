package com.daydrift.app.render;

import android.content.Context;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.Surface;
import android.view.TextureView;
import com.daydrift.app.model.WallpaperConfig;
import com.daydrift.app.util.RefreshRateHelper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Hardware-accelerated OpenGL TextureView for live 120fps procedural motion shader previews
 * inside phone mockups and fullscreen enlarged previews.
 */
public class GLMotionTextureView extends TextureView implements TextureView.SurfaceTextureListener {
    private static final float[] QUAD_VERTS = {
            -1f, -1f, 0f,
             1f, -1f, 0f,
            -1f,  1f, 0f,
             1f,  1f, 0f
    };
    private static final float[] QUAD_UVS = {
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f
    };

    private FloatBuffer vertBuf;
    private FloatBuffer uvBuf;

    private volatile WallpaperConfig configSnapshot = new WallpaperConfig();
    private volatile boolean active = false;
    private volatile boolean surfaceReady = false;
    private volatile int surfaceW = 1;
    private volatile int surfaceH = 1;

    private HandlerThread glThread;
    private Handler glHandler;
    private Choreographer choreographer;
    private long lastFrameNanos = 0;
    private float phaseTimeSec = 0f;
    private long lastClockNanos = 0;

    private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
    private Surface windowSurface;

    private int program = 0;
    private String loadedScene = null;
    private int aPos, aTex, uTime, uRes, uPrimary, uAccent, uDim, uParallax;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!active || !surfaceReady) return;
            renderFrame(frameTimeNanos);
            if (choreographer != null && active && surfaceReady) {
                choreographer.postFrameCallback(this);
            }
        }
    };

    public GLMotionTextureView(Context context) {
        super(context);
        init();
    }

    public GLMotionTextureView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public GLMotionTextureView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        vertBuf = ByteBuffer.allocateDirect(QUAD_VERTS.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(QUAD_VERTS);
        vertBuf.position(0);
        uvBuf = ByteBuffer.allocateDirect(QUAD_UVS.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(QUAD_UVS);
        uvBuf.position(0);
        setOpaque(true);
        setSurfaceTextureListener(this);
    }

    public void setConfig(WallpaperConfig config) {
        if (config != null) {
            this.configSnapshot = config.copy();
            if (glHandler != null && surfaceReady && windowSurface != null && windowSurface.isValid()) {
                glHandler.post(() -> {
                    if (windowSurface != null && windowSurface.isValid()) {
                        float fps = RefreshRateHelper.resolveTargetFps(getContext(), configSnapshot, 0f);
                        RefreshRateHelper.applySurfaceFrameRate(windowSurface, fps, false);
                    }
                });
            }
        }
    }

    public void setRunning(boolean running) {
        if (this.active == running) return;
        this.active = running;
        if (running) {
            startRenderThreadIfNeeded();
            if (glHandler != null && surfaceReady) {
                glHandler.post(this::scheduleNextFrame);
            }
        } else {
            if (glHandler != null) {
                glHandler.post(this::unscheduleFrames);
            }
        }
    }

    private synchronized void startRenderThreadIfNeeded() {
        if (glThread == null) {
            glThread = new HandlerThread("DayDriftMotionPreview", Process.THREAD_PRIORITY_DISPLAY);
            glThread.start();
            glHandler = new Handler(glThread.getLooper());
            glHandler.post(() -> choreographer = Choreographer.getInstance());
        }
    }

    private void scheduleNextFrame() {
        if (choreographer == null) choreographer = Choreographer.getInstance();
        choreographer.removeFrameCallback(frameCallback);
        if (active && surfaceReady) {
            choreographer.postFrameCallback(frameCallback);
        }
    }

    private void unscheduleFrames() {
        if (choreographer != null) {
            choreographer.removeFrameCallback(frameCallback);
        }
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        this.surfaceW = Math.max(1, width);
        this.surfaceH = Math.max(1, height);
        this.surfaceReady = true;
        startRenderThreadIfNeeded();
        glHandler.post(() -> {
            initEGL(surface);
            if (active) scheduleNextFrame();
        });
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        this.surfaceW = Math.max(1, width);
        this.surfaceH = Math.max(1, height);
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        this.surfaceReady = false;
        if (glHandler != null) {
            final Object lock = new Object();
            final boolean[] done = { false };
            glHandler.post(() -> {
                unscheduleFrames();
                releaseEGL();
                synchronized (lock) {
                    done[0] = true;
                    lock.notifyAll();
                }
            });
            synchronized (lock) {
                long end = System.currentTimeMillis() + 500;
                while (!done[0] && System.currentTimeMillis() < end) {
                    try { lock.wait(100); } catch (InterruptedException ignored) {}
                }
            }
        }
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surface) {}

    private void initEGL(SurfaceTexture surfaceTexture) {
        releaseEGL();
        windowSurface = new Surface(surfaceTexture);
        WallpaperConfig cfg = configSnapshot;
        float fps = RefreshRateHelper.resolveTargetFps(getContext(), cfg, 0f);
        RefreshRateHelper.applySurfaceFrameRate(windowSurface, fps, false);

        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(eglDisplay, ver, 0, ver, 1)) return;

        int[] cfgAttrs = {
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] numCfg = new int[1];
        if (!EGL14.eglChooseConfig(eglDisplay, cfgAttrs, 0, configs, 0, 1, numCfg, 0) || numCfg[0] == 0) return;

        int[] ctxAttrs = { EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE };
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttrs, 0);
        int[] surfAttrs = { EGL14.EGL_NONE };
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], windowSurface, surfAttrs, 0);
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext);
        EGL14.eglSwapInterval(eglDisplay, 0);
        loadedScene = null;
        lastClockNanos = 0;
    }

    private void renderFrame(long frameTimeNanos) {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return;

        WallpaperConfig cfg = configSnapshot;
        float targetFps = RefreshRateHelper.resolveTargetFps(getContext(), cfg, 0f);
        long minIntervalNs = (long) (1_000_000_000.0 / targetFps) - 1_500_000L;
        if (lastFrameNanos != 0 && targetFps < 110f && (frameTimeNanos - lastFrameNanos) < minIntervalNs) {
            return;
        }
        lastFrameNanos = frameTimeNanos;

        if (lastClockNanos == 0) lastClockNanos = frameTimeNanos;
        float dt = Math.min(0.1f, Math.max(0.0001f, (frameTimeNanos - lastClockNanos) / 1_000_000_000.0f));
        lastClockNanos = frameTimeNanos;
        float speed = cfg != null ? Math.max(0.1f, cfg.motionSpeed) : 1.0f;
        phaseTimeSec = (phaseTimeSec + dt * speed) % 6283.185f;

        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext);

        String scene = (cfg != null && cfg.motionScene != null) ? cfg.motionScene : WallpaperConfig.SCENE_AURORA;
        if (!scene.equals(loadedScene) || program == 0) {
            if (program != 0) GLES20.glDeleteProgram(program);
            program = MotionShaderPrograms.linkProgram(MotionShaderPrograms.VERTEX_SHADER,
                    MotionShaderPrograms.getFragmentShaderForScene(scene));
            if (program != 0) {
                aPos = GLES20.glGetAttribLocation(program, "aPosition");
                aTex = GLES20.glGetAttribLocation(program, "aTexCoord");
                uTime = GLES20.glGetUniformLocation(program, "uTime");
                uRes = GLES20.glGetUniformLocation(program, "uResolution");
                uPrimary = GLES20.glGetUniformLocation(program, "uPrimary");
                uAccent = GLES20.glGetUniformLocation(program, "uAccent");
                uDim = GLES20.glGetUniformLocation(program, "uDim");
                uParallax = GLES20.glGetUniformLocation(program, "uParallax");
            }
            loadedScene = scene;
        }

        if (program == 0) return;

        GLES20.glViewport(0, 0, surfaceW, surfaceH);
        GLES20.glUseProgram(program);

        int pri = cfg != null ? cfg.motionPrimaryColor : Color.parseColor("#22D3A6");
        int acc = cfg != null ? cfg.motionAccentColor : Color.parseColor("#6366F1");
        float dim = cfg != null ? (cfg.dimPercent / 100.0f) : 0f;

        GLES20.glUniform1f(uTime, phaseTimeSec);
        GLES20.glUniform2f(uRes, (float) surfaceW, (float) surfaceH);
        GLES20.glUniform3f(uPrimary, Color.red(pri) / 255f, Color.green(pri) / 255f, Color.blue(pri) / 255f);
        GLES20.glUniform3f(uAccent, Color.red(acc) / 255f, Color.green(acc) / 255f, Color.blue(acc) / 255f);
        GLES20.glUniform1f(uDim, dim);
        GLES20.glUniform1f(uParallax, 0.5f);

        vertBuf.position(0);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 12, vertBuf);

        uvBuf.position(0);
        GLES20.glEnableVertexAttribArray(aTex);
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 8, uvBuf);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aTex);

        EGL14.eglSwapBuffers(eglDisplay, eglSurface);
        recordPreviewFps(frameTimeNanos);
    }

    private long fpsPreviewStartNs = 0;
    private int fpsPreviewCount = 0;

    private void recordPreviewFps(long nowNanos) {
        if (fpsPreviewStartNs == 0) fpsPreviewStartNs = nowNanos;
        fpsPreviewCount++;
        long elapsed = nowNanos - fpsPreviewStartNs;
        if (elapsed >= 2_500_000_000L) {
            android.util.Log.d("DayDriftFPS", String.format(java.util.Locale.US,
                    "PREVIEW_SHADER drawFps=%.1f", fpsPreviewCount / (elapsed / 1_000_000_000.0f)));
            fpsPreviewStartNs = nowNanos;
            fpsPreviewCount = 0;
        }
    }

    private void releaseEGL() {
        if (program != 0) {
            try { GLES20.glDeleteProgram(program); } catch (Exception ignored) {}
            program = 0;
        }
        loadedScene = null;
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface);
                eglSurface = EGL14.EGL_NO_SURFACE;
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext);
                eglContext = EGL14.EGL_NO_CONTEXT;
            }
            EGL14.eglTerminate(eglDisplay);
            eglDisplay = EGL14.EGL_NO_DISPLAY;
        }
        if (windowSurface != null) {
            try { windowSurface.release(); } catch (Exception ignored) {}
            windowSurface = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        setRunning(false);
        if (glThread != null) {
            glThread.quitSafely();
            glThread = null;
            glHandler = null;
        }
        super.onDetachedFromWindow();
    }
}
