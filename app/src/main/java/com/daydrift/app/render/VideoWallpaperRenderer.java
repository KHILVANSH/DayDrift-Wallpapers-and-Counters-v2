package com.daydrift.app.render;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.os.Build;
import android.util.Log;
import android.view.Surface;
import com.daydrift.app.model.CounterModel;
import com.daydrift.app.model.WallpaperConfig;
import com.daydrift.app.util.RefreshRateHelper;
import com.daydrift.app.util.VideoSanitizer;
import com.daydrift.app.view.DayDriftWallpaperRenderer;

import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Unified 120fps OpenGL ES 2.0 Wallpaper Renderer for BOTH:
 * - Procedural 120fps Motion Shaders (TYPE_MOTION)
 * - Hardware-decoded Silent Looping Videos (TYPE_VIDEO)
 * with band-cropped dirty-rect GPU counter compositing.
 */
public class VideoWallpaperRenderer {
    private final Context context;
    private final DayDriftWallpaperRenderer counterRenderer;

    private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;

    private int videoTextureId = 0;
    private SurfaceTexture videoSurfaceTexture;
    private Surface videoSurface;
    private MediaPlayer mediaPlayer;
    private boolean isPrepared = false;
    private boolean isPausedRequested = false;
    private int lastPlaybackPosition = 0;
    private float detectedVideoFps = 60.0f;

    // Band-cropped counter overlay state (cuts CPU->GPU upload bandwidth by 3-4x at 120fps)
    private int overlayTextureId = 0;
    private Bitmap overlayBitmap;
    private Canvas overlayCanvas;
    private int bandWidth = 0;
    private int bandHeight = 0;
    private int bandTopPx = 0;
    private int lastOverlaySecond = -1;
    private String lastOverlaySignature = "";

    private int videoProgram = 0;
    private int overlayProgram = 0;
    private int motionProgram = 0;
    private String loadedMotionScene = null;

    // Cached GL handles
    private int vPosHandle, vTexHandle, vMvpHandle, vStHandle, vSamplerHandle, vDimHandle;
    private int oPosHandle, oTexHandle, oSamplerHandle;
    private int mPosHandle, mTexHandle, mTimeHandle, mResHandle, mPriHandle, mAccHandle, mDimHandle, mParallaxHandle;

    private final float[] videoTransformMatrix = new float[16];
    private final float[] mvpMatrix = new float[16];

    private FloatBuffer vertexBuffer;
    private FloatBuffer texCoordBuffer;
    private FloatBuffer overlayVertexBuffer;
    private FloatBuffer overlayTexCoordBuffer;
    private final float[] overlayVertsScratch = new float[12];

    private int surfaceWidth = 1080;
    private int surfaceHeight = 1920;
    private boolean isInitialized = false;

    private float phaseTimeSec = 0f;
    private long lastPhaseNanos = 0;

    private final Object frameLock = new Object();
    private boolean hasNewVideoFrame = false;
    private static final ConcurrentHashMap<String, Float> VIDEO_FPS_CACHE = new ConcurrentHashMap<>();
    private long fpsWindowStartNanos = 0;
    private int fpsRenderCount = 0;
    private int fpsVideoFrameCount = 0;

    private static final String VERTEX_SHADER_VIDEO =
            "uniform mat4 uMVPMatrix;\n" +
            "uniform mat4 uSTMatrix;\n" +
            "attribute vec4 aPosition;\n" +
            "attribute vec4 aTextureCoord;\n" +
            "varying vec2 vTextureCoord;\n" +
            "void main() {\n" +
            "  gl_Position = uMVPMatrix * aPosition;\n" +
            "  vTextureCoord = (uSTMatrix * aTextureCoord).xy;\n" +
            "}\n";

    private static final String FRAGMENT_SHADER_VIDEO =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float;\n" +
            "varying vec2 vTextureCoord;\n" +
            "uniform samplerExternalOES sTexture;\n" +
            "uniform float uDim;\n" +
            "void main() {\n" +
            "  vec4 tex = texture2D(sTexture, vTextureCoord);\n" +
            "  gl_FragColor = vec4(tex.rgb * (1.0 - clamp(uDim, 0.0, 0.85)), tex.a);\n" +
            "}\n";

    private static final String VERTEX_SHADER_OVERLAY =
            "attribute vec4 aPosition;\n" +
            "attribute vec2 aTextureCoord;\n" +
            "varying vec2 vTextureCoord;\n" +
            "void main() {\n" +
            "  gl_Position = aPosition;\n" +
            "  vTextureCoord = aTextureCoord;\n" +
            "}\n";

    private static final String FRAGMENT_SHADER_OVERLAY =
            "precision mediump float;\n" +
            "varying vec2 vTextureCoord;\n" +
            "uniform sampler2D sTexture;\n" +
            "void main() {\n" +
            "  gl_FragColor = texture2D(sTexture, vTextureCoord);\n" +
            "}\n";

    private static final float[] FULLSCREEN_VERTICES = {
            -1.0f, -1.0f, 0.0f,
             1.0f, -1.0f, 0.0f,
            -1.0f,  1.0f, 0.0f,
             1.0f,  1.0f, 0.0f,
    };

    private static final float[] TEX_COORDS = {
            0.0f, 0.0f,
            1.0f, 0.0f,
            0.0f, 1.0f,
            1.0f, 1.0f,
    };

    private static final float[] OVERLAY_TEX_COORDS = {
            0.0f, 1.0f,
            1.0f, 1.0f,
            0.0f, 0.0f,
            1.0f, 0.0f,
    };

    public VideoWallpaperRenderer(Context context) {
        this.context = context.getApplicationContext();
        this.counterRenderer = new DayDriftWallpaperRenderer(context);
        initBuffers();
    }

    private void initBuffers() {
        vertexBuffer = ByteBuffer.allocateDirect(FULLSCREEN_VERTICES.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().put(FULLSCREEN_VERTICES);
        vertexBuffer.position(0);

        texCoordBuffer = ByteBuffer.allocateDirect(TEX_COORDS.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().put(TEX_COORDS);
        texCoordBuffer.position(0);

        overlayVertexBuffer = ByteBuffer.allocateDirect(FULLSCREEN_VERTICES.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().put(FULLSCREEN_VERTICES);
        overlayVertexBuffer.position(0);

        overlayTexCoordBuffer = ByteBuffer.allocateDirect(OVERLAY_TEX_COORDS.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().put(OVERLAY_TEX_COORDS);
        overlayTexCoordBuffer.position(0);

        Matrix.setIdentityM(mvpMatrix, 0);
        Matrix.setIdentityM(videoTransformMatrix, 0);
    }

    public boolean isInitialized() {
        return isInitialized;
    }

    public float getDetectedVideoFps() {
        return detectedVideoFps;
    }

    public boolean initEGL(Surface surface, int width, int height) {
        releaseEGL();
        if (surface == null || !surface.isValid()) return false;

        this.surfaceWidth = Math.max(1, width);
        this.surfaceHeight = Math.max(1, height);

        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false;

        int[] version = new int[2];
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false;

        int[] attribList = {
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_NONE
        };

        EGLConfig[] configs = new EGLConfig[1];
        int[] numConfigs = new int[1];
        if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
            return false;
        }

        int[] contextAttribs = {
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE
        };
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0);
        if (eglContext == EGL14.EGL_NO_CONTEXT) return false;

        int[] surfaceAttribs = { EGL14.EGL_NONE };
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surface, surfaceAttribs, 0);
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false;

        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false;
        EGL14.eglSwapInterval(eglDisplay, 0);

        initGL();
        isInitialized = true;
        return true;
    }

    public void onSurfaceResize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        this.surfaceWidth = width;
        this.surfaceHeight = height;
        invalidateOverlayCache();

        if (mediaPlayer != null && isPrepared) {
            updateVideoAspectMatrix(mediaPlayer.getVideoWidth(), mediaPlayer.getVideoHeight());
        }
    }

    public void invalidateOverlayCache() {
        lastOverlaySecond = -1;
        lastOverlaySignature = "";
    }

    private void initGL() {
        videoProgram = MotionShaderPrograms.linkProgram(VERTEX_SHADER_VIDEO, FRAGMENT_SHADER_VIDEO);
        overlayProgram = MotionShaderPrograms.linkProgram(VERTEX_SHADER_OVERLAY, FRAGMENT_SHADER_OVERLAY);
        loadedMotionScene = null;
        motionProgram = 0;
        lastPhaseNanos = 0;

        if (videoProgram != 0) {
            vPosHandle = GLES20.glGetAttribLocation(videoProgram, "aPosition");
            vTexHandle = GLES20.glGetAttribLocation(videoProgram, "aTextureCoord");
            vMvpHandle = GLES20.glGetUniformLocation(videoProgram, "uMVPMatrix");
            vStHandle = GLES20.glGetUniformLocation(videoProgram, "uSTMatrix");
            vSamplerHandle = GLES20.glGetUniformLocation(videoProgram, "sTexture");
            vDimHandle = GLES20.glGetUniformLocation(videoProgram, "uDim");
        }

        if (overlayProgram != 0) {
            oPosHandle = GLES20.glGetAttribLocation(overlayProgram, "aPosition");
            oTexHandle = GLES20.glGetAttribLocation(overlayProgram, "aTextureCoord");
            oSamplerHandle = GLES20.glGetUniformLocation(overlayProgram, "sTexture");
        }

        int[] textures = new int[2];
        GLES20.glGenTextures(2, textures, 0);
        videoTextureId = textures[0];
        overlayTextureId = textures[1];

        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTextureId);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        videoSurfaceTexture = new SurfaceTexture(videoTextureId);
        videoSurfaceTexture.setOnFrameAvailableListener(st -> {
            synchronized (frameLock) {
                hasNewVideoFrame = true;
            }
        });
        videoSurface = new Surface(videoSurfaceTexture);
        invalidateOverlayCache();
    }

    private void updateVideoAspectMatrix(int vw, int vh) {
        if (vw > 0 && vh > 0 && surfaceWidth > 0 && surfaceHeight > 0) {
            float videoAspect = (float) vw / (float) vh;
            float surfaceAspect = (float) surfaceWidth / (float) surfaceHeight;
            Matrix.setIdentityM(mvpMatrix, 0);
            if (videoAspect > surfaceAspect) {
                float scaleX = videoAspect / surfaceAspect;
                Matrix.scaleM(mvpMatrix, 0, scaleX, 1.0f, 1.0f);
            } else {
                float scaleY = surfaceAspect / videoAspect;
                Matrix.scaleM(mvpMatrix, 0, 1.0f, scaleY, 1.0f);
            }
        }
    }

    public void startVideo(String videoPath, int startPosition) {
        if (videoPath == null) return;
        File f = new File(videoPath);
        if (!f.exists()) return;

        releaseMediaPlayer();
        isPrepared = false;
        isPausedRequested = false;
        Float cachedFps = VIDEO_FPS_CACHE.get(videoPath);
        if (cachedFps != null && cachedFps > 0f) {
            detectedVideoFps = cachedFps;
        } else {
            detectedVideoFps = 60.0f;
            Thread probeThread = new Thread(() -> {
                float probed = VideoSanitizer.probeVideo(videoPath).fps;
                if (probed > 0f) {
                    VIDEO_FPS_CACHE.put(videoPath, probed);
                    detectedVideoFps = probed;
                }
            }, "DayDriftVideoProbe");
            probeThread.setDaemon(true);
            probeThread.start();
        }

        try {
            mediaPlayer = new MediaPlayer();
            if (videoSurface != null && videoSurface.isValid()) {
                RefreshRateHelper.applySurfaceFrameRate(videoSurface, Math.max(60f, detectedVideoFps), false);
                mediaPlayer.setSurface(videoSurface);
            }
            try (FileInputStream fis = new FileInputStream(f)) {
                mediaPlayer.setDataSource(fis.getFD(), 0, f.length());
            }
            mediaPlayer.setLooping(true);
            AudioAttributes audioAttributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN)
                    .build();
            mediaPlayer.setAudioAttributes(audioAttributes);
            mediaPlayer.setVolume(0f, 0f);
            mediaPlayer.setOnVideoSizeChangedListener((mp, vw, vh) -> updateVideoAspectMatrix(vw, vh));
            mediaPlayer.setOnPreparedListener(mp -> {
                isPrepared = true;
                updateVideoAspectMatrix(mp.getVideoWidth(), mp.getVideoHeight());
                if (startPosition > 0) {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            mp.seekTo(startPosition, MediaPlayer.SEEK_CLOSEST_SYNC);
                        } else {
                            mp.seekTo(startPosition);
                        }
                    } catch (Exception ignored) {}
                }
                if (!isPausedRequested) {
                    try { mp.start(); } catch (Exception ignored) {}
                }
            });
            mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                if (what != -38) {
                    releaseMediaPlayer();
                }
                return true;
            });
            mediaPlayer.prepareAsync();
        } catch (Exception e) {
            releaseMediaPlayer();
        }
    }

    public void renderMotion(WallpaperConfig config, CounterModel counter, long currentTimeMs, long frameTimeNanos, float parallaxX) {
        renderMotion(config, counter != null ? Collections.singletonList(counter) : Collections.emptyList(),
                currentTimeMs, frameTimeNanos, parallaxX);
    }

    public void renderMotion(WallpaperConfig config, List<CounterModel> counters, long currentTimeMs, long frameTimeNanos, float parallaxX) {
        if (!isInitialized || eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return;
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return;

        if (lastPhaseNanos == 0) lastPhaseNanos = frameTimeNanos;
        float dt = Math.min(0.1f, Math.max(0.0001f, (frameTimeNanos - lastPhaseNanos) / 1_000_000_000.0f));
        lastPhaseNanos = frameTimeNanos;
        float speed = config != null ? Math.max(0.1f, config.motionSpeed) : 1.0f;
        phaseTimeSec = (phaseTimeSec + dt * speed) % 6283.185f;

        String scene = (config != null && config.motionScene != null) ? config.motionScene : WallpaperConfig.SCENE_AURORA;
        if (!scene.equals(loadedMotionScene) || motionProgram == 0) {
            if (motionProgram != 0) GLES20.glDeleteProgram(motionProgram);
            motionProgram = MotionShaderPrograms.linkProgram(
                    MotionShaderPrograms.VERTEX_SHADER,
                    MotionShaderPrograms.getFragmentShaderForScene(scene));
            if (motionProgram != 0) {
                mPosHandle = GLES20.glGetAttribLocation(motionProgram, "aPosition");
                mTexHandle = GLES20.glGetAttribLocation(motionProgram, "aTexCoord");
                mTimeHandle = GLES20.glGetUniformLocation(motionProgram, "uTime");
                mResHandle = GLES20.glGetUniformLocation(motionProgram, "uResolution");
                mPriHandle = GLES20.glGetUniformLocation(motionProgram, "uPrimary");
                mAccHandle = GLES20.glGetUniformLocation(motionProgram, "uAccent");
                mDimHandle = GLES20.glGetUniformLocation(motionProgram, "uDim");
                mParallaxHandle = GLES20.glGetUniformLocation(motionProgram, "uParallax");
            }
            loadedMotionScene = scene;
        }

        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight);
        if (motionProgram != 0) {
            GLES20.glUseProgram(motionProgram);
            int pri = config != null ? config.motionPrimaryColor : Color.parseColor("#22D3A6");
            int acc = config != null ? config.motionAccentColor : Color.parseColor("#6366F1");
            float dim = config != null ? (config.dimPercent / 100.0f) : 0f;
            float par = (config != null && config.enableParallax) ? parallaxX : 0.5f;

            GLES20.glUniform1f(mTimeHandle, phaseTimeSec);
            GLES20.glUniform2f(mResHandle, (float) surfaceWidth, (float) surfaceHeight);
            GLES20.glUniform3f(mPriHandle, Color.red(pri) / 255f, Color.green(pri) / 255f, Color.blue(pri) / 255f);
            GLES20.glUniform3f(mAccHandle, Color.red(acc) / 255f, Color.green(acc) / 255f, Color.blue(acc) / 255f);
            GLES20.glUniform1f(mDimHandle, dim);
            GLES20.glUniform1f(mParallaxHandle, par);

            vertexBuffer.position(0);
            GLES20.glEnableVertexAttribArray(mPosHandle);
            GLES20.glVertexAttribPointer(mPosHandle, 3, GLES20.GL_FLOAT, false, 12, vertexBuffer);

            texCoordBuffer.position(0);
            GLES20.glEnableVertexAttribArray(mTexHandle);
            GLES20.glVertexAttribPointer(mTexHandle, 2, GLES20.GL_FLOAT, false, 8, texCoordBuffer);

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            GLES20.glDisableVertexAttribArray(mPosHandle);
            GLES20.glDisableVertexAttribArray(mTexHandle);
        }

        drawCounterOverlay(config, counters, currentTimeMs);
        EGL14.eglSwapBuffers(eglDisplay, eglSurface);
        recordFpsSample("MOTION", false, frameTimeNanos);
    }

    public void renderVideo(WallpaperConfig config, CounterModel counter, long currentTimeMs) {
        renderVideo(config, counter != null ? Collections.singletonList(counter) : Collections.emptyList(), currentTimeMs);
    }

    public void renderVideo(WallpaperConfig config, List<CounterModel> counters, long currentTimeMs) {
        if (!isInitialized || eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return;
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return;

        boolean hasFrame;
        synchronized (frameLock) {
            hasFrame = hasNewVideoFrame;
            hasNewVideoFrame = false;
        }

        if (hasFrame && videoSurfaceTexture != null) {
            try {
                videoSurfaceTexture.updateTexImage();
                videoSurfaceTexture.getTransformMatrix(videoTransformMatrix);
            } catch (Exception ignored) {}
        }

        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight);
        GLES20.glClearColor(0f, 0f, 0f, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

        if (videoProgram != 0) {
            GLES20.glUseProgram(videoProgram);

            vertexBuffer.position(0);
            GLES20.glEnableVertexAttribArray(vPosHandle);
            GLES20.glVertexAttribPointer(vPosHandle, 3, GLES20.GL_FLOAT, false, 12, vertexBuffer);

            texCoordBuffer.position(0);
            GLES20.glEnableVertexAttribArray(vTexHandle);
            GLES20.glVertexAttribPointer(vTexHandle, 2, GLES20.GL_FLOAT, false, 8, texCoordBuffer);

            GLES20.glUniformMatrix4fv(vMvpHandle, 1, false, mvpMatrix, 0);
            GLES20.glUniformMatrix4fv(vStHandle, 1, false, videoTransformMatrix, 0);
            if (vDimHandle >= 0) {
                GLES20.glUniform1f(vDimHandle, config != null ? (config.dimPercent / 100.0f) : 0f);
            }
            if (vSamplerHandle >= 0) {
                GLES20.glUniform1i(vSamplerHandle, 0);
            }

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTextureId);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            GLES20.glDisableVertexAttribArray(vPosHandle);
            GLES20.glDisableVertexAttribArray(vTexHandle);
        }

        drawCounterOverlay(config, counters, currentTimeMs);
        EGL14.eglSwapBuffers(eglDisplay, eglSurface);
        recordFpsSample("VIDEO", hasFrame, System.nanoTime());
    }

    private void recordFpsSample(String mode, boolean newVideoFrame, long nowNanos) {
        if (fpsWindowStartNanos == 0) fpsWindowStartNanos = nowNanos;
        fpsRenderCount++;
        if (newVideoFrame) fpsVideoFrameCount++;
        long elapsedNs = nowNanos - fpsWindowStartNanos;
        if (elapsedNs >= 3_000_000_000L) {
            float sec = elapsedNs / 1_000_000_000.0f;
            Log.d("DayDriftFPS", String.format(java.util.Locale.US,
                    "%s drawFps=%.1f videoDecodedFps=%.1f", mode, fpsRenderCount / sec, fpsVideoFrameCount / sec));
            fpsWindowStartNanos = nowNanos;
            fpsRenderCount = 0;
            fpsVideoFrameCount = 0;
        }
    }

    private void drawCounterOverlay(WallpaperConfig config, List<CounterModel> counters, long currentTimeMs) {
        if (overlayProgram == 0 || (config != null && !config.showCountersOnWallpaper)
                || counters == null || counters.isEmpty()) {
            return;
        }

        int visibleCount = 0;
        float minCy = surfaceHeight;
        float maxCy = 0f;
        float maxScale = 1.0f;
        boolean anyAnimating = false;
        int curSecKey = 0;
        StringBuilder sigBuilder = new StringBuilder();

        for (CounterModel counter : counters) {
            if (counter == null || !counter.isEnabled || !counter.isVisibleOnWallpaper) {
                continue;
            }
            visibleCount++;
            float cy = surfaceHeight * counter.yOffset;
            minCy = Math.min(minCy, cy);
            maxCy = Math.max(maxCy, cy);
            maxScale = Math.max(maxScale, Math.max(0.4f, counter.scale));

            boolean effectiveCountUp = counter.isCountUp || (currentTimeMs >= counter.targetTimestamp);
            long rem = effectiveCountUp ? Math.max(0, currentTimeMs - counter.targetTimestamp)
                    : (counter.targetTimestamp - currentTimeMs);
            long ms = rem % 1000L;
            long elapsedInSec = effectiveCountUp ? ms : (1000L - ms);
            int curSec = (int) (rem / 1000L);
            curSecKey = (curSecKey * 31) ^ curSec;

            if ((elapsedInSec < 440L && !CounterModel.ANIM_NONE.equals(counter.animationStyle))
                    || CounterModel.STYLE_SPEEDO_GAUGE.equals(counter.layoutStyle)
                    || CounterModel.STYLE_ARC_DIAL.equals(counter.layoutStyle)
                    || CounterModel.STYLE_RING.equals(counter.layoutStyle)) {
                anyAnimating = true;
            }

            sigBuilder.append(counter.id).append('|')
                    .append(counter.layoutStyle).append('|')
                    .append(counter.animationStyle).append('|')
                    .append(counter.title).append('|')
                    .append(counter.titleColor).append('|')
                    .append(counter.showTitle).append('|')
                    .append(counter.showEmoji).append('|')
                    .append(counter.emoji).append('|')
                    .append(counter.showTimeTags).append('|')
                    .append(counter.xOffset).append('|')
                    .append(counter.yOffset).append('|')
                    .append(counter.scale).append('|')
                    .append(counter.rotation).append('|')
                    .append(counter.fontFamily).append('|')
                    .append(counter.countColor).append('|')
                    .append(counter.isCountUp).append('|')
                    .append(counter.targetTimestamp).append(';');
        }

        if (visibleCount == 0) {
            return;
        }

        float density = context.getResources().getDisplayMetrics().scaledDensity;
        int halfBand = Math.round(250f * density * maxScale);
        int desiredTop = Math.max(0, Math.round(minCy - halfBand));
        int desiredBottom = Math.min(surfaceHeight, Math.round(maxCy + halfBand));
        int desiredH = Math.max(120, desiredBottom - desiredTop);

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId);

        boolean allocatedNew = false;
        if (overlayBitmap == null || overlayBitmap.isRecycled() || bandWidth != surfaceWidth
                || Math.abs(bandHeight - desiredH) > 48 || bandTopPx != desiredTop) {
            if (overlayBitmap != null && !overlayBitmap.isRecycled()) {
                overlayBitmap.recycle();
            }
            bandWidth = surfaceWidth;
            bandHeight = desiredH;
            bandTopPx = desiredTop;
            overlayBitmap = Bitmap.createBitmap(bandWidth, bandHeight, Bitmap.Config.ARGB_8888);
            overlayBitmap.setHasAlpha(true);
            overlayCanvas = new Canvas(overlayBitmap);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, overlayBitmap, 0);
            allocatedNew = true;
            updateOverlayQuadBuffer(desiredTop, desiredTop + bandHeight);
        }

        String sig = sigBuilder.toString();
        boolean needsUpload = allocatedNew || anyAnimating || (curSecKey != lastOverlaySecond)
                || !sig.equals(lastOverlaySignature);

        if (needsUpload && overlayCanvas != null) {
            overlayCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            overlayCanvas.save();
            overlayCanvas.translate(0, -bandTopPx);
            for (CounterModel counter : counters) {
                if (counter != null && counter.isEnabled && counter.isVisibleOnWallpaper) {
                    counterRenderer.renderCounter(overlayCanvas, surfaceWidth, surfaceHeight, counter, currentTimeMs);
                }
            }
            overlayCanvas.restore();
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, overlayBitmap);
            lastOverlaySecond = curSecKey;
            lastOverlaySignature = sig;
        }

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);

        GLES20.glUseProgram(overlayProgram);
        overlayVertexBuffer.position(0);
        GLES20.glEnableVertexAttribArray(oPosHandle);
        GLES20.glVertexAttribPointer(oPosHandle, 3, GLES20.GL_FLOAT, false, 12, overlayVertexBuffer);

        overlayTexCoordBuffer.position(0);
        GLES20.glEnableVertexAttribArray(oTexHandle);
        GLES20.glVertexAttribPointer(oTexHandle, 2, GLES20.GL_FLOAT, false, 8, overlayTexCoordBuffer);

        if (oSamplerHandle >= 0) {
            GLES20.glUniform1i(oSamplerHandle, 1);
        }

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glDisableVertexAttribArray(oPosHandle);
        GLES20.glDisableVertexAttribArray(oTexHandle);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private void updateOverlayQuadBuffer(int topPx, int bottomPx) {
        // Screen Y=0 is NDC +1.0, Y=surfaceHeight is NDC -1.0
        float ndcTop = 1.0f - (2.0f * topPx / (float) surfaceHeight);
        float ndcBottom = 1.0f - (2.0f * bottomPx / (float) surfaceHeight);

        overlayVertsScratch[0] = -1.0f; overlayVertsScratch[1] = ndcBottom; overlayVertsScratch[2] = 0.0f;
        overlayVertsScratch[3] =  1.0f; overlayVertsScratch[4] = ndcBottom; overlayVertsScratch[5] = 0.0f;
        overlayVertsScratch[6] = -1.0f; overlayVertsScratch[7] = ndcTop;    overlayVertsScratch[8] = 0.0f;
        overlayVertsScratch[9] =  1.0f; overlayVertsScratch[10] = ndcTop;   overlayVertsScratch[11] = 0.0f;

        overlayVertexBuffer.clear();
        overlayVertexBuffer.put(overlayVertsScratch);
        overlayVertexBuffer.position(0);
    }

    public void setPaused(boolean paused) {
        this.isPausedRequested = paused;
        if (mediaPlayer != null && isPrepared) {
            try {
                if (paused && mediaPlayer.isPlaying()) {
                    mediaPlayer.pause();
                } else if (!paused && !mediaPlayer.isPlaying()) {
                    mediaPlayer.start();
                }
            } catch (Exception ignored) {}
        }
    }

    public void restartToBeginning() {
        if (mediaPlayer != null && isPrepared) {
            try {
                mediaPlayer.seekTo(0);
                if (!isPausedRequested && !mediaPlayer.isPlaying()) {
                    mediaPlayer.start();
                }
            } catch (Exception ignored) {}
        }
    }

    public int getCurrentPosition() {
        if (mediaPlayer != null && isPrepared) {
            try {
                return mediaPlayer.getCurrentPosition();
            } catch (Exception ignored) {}
        }
        return lastPlaybackPosition;
    }

    public void releaseMediaPlayer() {
        isPrepared = false;
        if (mediaPlayer != null) {
            try {
                lastPlaybackPosition = mediaPlayer.getCurrentPosition();
            } catch (Exception ignored) {}
            try {
                mediaPlayer.setSurface(null);
            } catch (Exception ignored) {}
            try {
                if (mediaPlayer.isPlaying()) mediaPlayer.stop();
                mediaPlayer.reset();
                mediaPlayer.release();
            } catch (Exception ignored) {}
            mediaPlayer = null;
        }
    }

    public void releaseEGL() {
        releaseMediaPlayer();
        isInitialized = false;
        loadedMotionScene = null;

        if (videoSurface != null) {
            try { videoSurface.release(); } catch (Exception ignored) {}
            videoSurface = null;
        }
        if (videoSurfaceTexture != null) {
            try { videoSurfaceTexture.release(); } catch (Exception ignored) {}
            videoSurfaceTexture = null;
        }

        if (overlayBitmap != null && !overlayBitmap.isRecycled()) {
            overlayBitmap.recycle();
            overlayBitmap = null;
        }
        overlayCanvas = null;

        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (videoProgram != 0) { GLES20.glDeleteProgram(videoProgram); videoProgram = 0; }
            if (overlayProgram != 0) { GLES20.glDeleteProgram(overlayProgram); overlayProgram = 0; }
            if (motionProgram != 0) { GLES20.glDeleteProgram(motionProgram); motionProgram = 0; }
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
    }
}
