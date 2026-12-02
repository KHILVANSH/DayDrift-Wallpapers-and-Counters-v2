package com.daydrift.app.service;

import android.app.WallpaperColors;
import android.graphics.Canvas;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.service.wallpaper.WallpaperService;
import android.view.Choreographer;
import android.view.Surface;
import android.view.SurfaceHolder;
import com.daydrift.app.data.CounterRepository;
import com.daydrift.app.data.WallpaperRepository;
import com.daydrift.app.model.CounterModel;
import com.daydrift.app.model.WallpaperConfig;
import com.daydrift.app.render.VideoWallpaperRenderer;
import com.daydrift.app.util.RefreshRateHelper;
import com.daydrift.app.util.VideoSanitizer;
import com.daydrift.app.view.DayDriftWallpaperRenderer;

import java.io.File;
import java.io.FileInputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 120fps Hardware-Accelerated Live Wallpaper Service.
 * - Uses a dedicated high-priority Render HandlerThread + Choreographer VSYNC
 * loop
 * - Negotiates seamless 60/90/120/144Hz SurfaceFlinger frame rates via
 * Surface.setFrameRate
 * - Renders Motion Shaders & Videos on OpenGL ES 2.0 and Static/Photo/Gradient
 * via LockHardwareCanvas
 * - Releases hardware video decoders immediately when hidden so Camera video
 * recording never conflicts
 * - Implements Material You WallpaperColors computation and synchronous
 * SurfaceRedrawNeeded
 */
public class DayDriftWallpaperService extends WallpaperService {

    @Override
    public Engine onCreateEngine() {
        return new DayDriftEngine();
    }

    private class DayDriftEngine extends Engine {
        private final HandlerThread renderThread;
        private final Handler renderHandler;
        private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
        private Choreographer choreographer;

        private DayDriftWallpaperRenderer canvasRenderer;
        private VideoWallpaperRenderer glRenderer;
        private CounterRepository counterRepo;
        private WallpaperRepository wallpaperRepo;

        private volatile boolean visible = false;
        private volatile boolean surfaceValid = false;
        private int surfaceWidth = 1080;
        private int surfaceHeight = 1920;
        private float currentParallaxX = 0.5f;
        private String currentPlayingVideoPath = null;
        private boolean isSanitizingVideo = false;
        private boolean needsStaticRedraw = true;

        private long lastDrawnFrameNanos = 0;

        // Direct MediaPlayer fallback only if EGL creation fails on an exotic GPU
        private MediaPlayer directMediaPlayer;
        private boolean isDirectPrepared = false;
        private boolean isDirectPausedRequested = false;
        private int lastDirectPosition = 0;
        private int lastRendererPosition = 0;

        private final Runnable dataChangeListener;

        DayDriftEngine() {
            renderThread = new HandlerThread("DayDriftWallpaperRender", Process.THREAD_PRIORITY_DISPLAY);
            renderThread.start();
            renderHandler = new Handler(renderThread.getLooper());
            dataChangeListener = () -> renderHandler.post(() -> {
                if (glRenderer != null) {
                    glRenderer.invalidateOverlayCache();
                }
                needsStaticRedraw = true;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    new Handler(Looper.getMainLooper()).post(this::notifyColorsChanged);
                }
                updateEngineStateOnRenderThread();
            });
        }

        private final Choreographer.FrameCallback vsyncCallback = new Choreographer.FrameCallback() {
            @Override
            public void doFrame(long frameTimeNanos) {
                if (!visible || !surfaceValid)
                    return;
                onRenderTick(frameTimeNanos);
            }
        };

        @Override
        public void onCreate(SurfaceHolder surfaceHolder) {
            super.onCreate(surfaceHolder);
            surfaceHolder.setFormat(android.graphics.PixelFormat.RGBA_8888);
            setOffsetNotificationsEnabled(true);

            canvasRenderer = new DayDriftWallpaperRenderer(DayDriftWallpaperService.this);
            glRenderer = new VideoWallpaperRenderer(DayDriftWallpaperService.this);
            counterRepo = CounterRepository.getInstance(DayDriftWallpaperService.this);
            wallpaperRepo = WallpaperRepository.getInstance(DayDriftWallpaperService.this);

            counterRepo.addChangeListener(dataChangeListener);
            wallpaperRepo.addChangeListener(dataChangeListener);
        }

        @Override
        public void onDestroy() {
            visible = false;
            surfaceValid = false;
            counterRepo.removeChangeListener(dataChangeListener);
            wallpaperRepo.removeChangeListener(dataChangeListener);

            final Object lock = new Object();
            final boolean[] done = { false };
            renderHandler.post(() -> {
                unscheduleVsync();
                releaseAllVideoPlayers();
                currentPlayingVideoPath = null;
                synchronized (lock) {
                    done[0] = true;
                    lock.notifyAll();
                }
            });
            synchronized (lock) {
                long deadline = System.currentTimeMillis() + 500;
                while (!done[0] && System.currentTimeMillis() < deadline) {
                    try {
                        lock.wait(100);
                    } catch (InterruptedException ignored) {
                    }
                }
            }
            renderThread.quitSafely();
            bgExecutor.shutdownNow();
            super.onDestroy();
        }

        @Override
        public void onOffsetsChanged(float xOffset, float yOffset, float xOffsetStep, float yOffsetStep,
                int xPixelOffset, int yPixelOffset) {
            currentParallaxX = Math.max(0f, Math.min(1f, xOffset));
            if (canvasRenderer != null) {
                canvasRenderer.setParallaxOffset(currentParallaxX);
            }
            WallpaperConfig cfg = wallpaperRepo != null ? wallpaperRepo.getConfigSnapshot() : null;
            if (cfg != null && cfg.enableParallax && visible && surfaceValid) {
                needsStaticRedraw = true;
                if (!isMotionMode(cfg) && !isVideoMode(cfg)) {
                    renderHandler.post(this::scheduleImmediateVsync);
                }
            }
        }

        @Override
        public void onVisibilityChanged(boolean visible) {
            this.visible = visible;
            renderHandler.post(() -> {
                if (this.visible) {
                    needsStaticRedraw = true;
                    updateEngineStateOnRenderThread();
                } else {
                    unscheduleVsync();
                    // Release MediaPlayer completely when wallpaper leaves screen so Camera/Mic are
                    // 100% free
                    if (directMediaPlayer != null && isDirectPrepared) {
                        try {
                            lastDirectPosition = directMediaPlayer.getCurrentPosition();
                        } catch (Exception ignored) {
                        }
                    }
                    if (glRenderer != null) {
                        lastRendererPosition = glRenderer.getCurrentPosition();
                    }
                    releaseAllVideoPlayers();
                    currentPlayingVideoPath = null;
                }
            });
        }

        @Override
        public void onSurfaceCreated(SurfaceHolder holder) {
            super.onSurfaceCreated(holder);
            surfaceValid = true;
            renderHandler.post(() -> {
                needsStaticRedraw = true;
                updateEngineStateOnRenderThread();
            });
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            this.surfaceWidth = Math.max(1, width);
            this.surfaceHeight = Math.max(1, height);
            this.surfaceValid = true;
            renderHandler.post(() -> {
                if (glRenderer != null) {
                    glRenderer.onSurfaceResize(surfaceWidth, surfaceHeight);
                }
                needsStaticRedraw = true;
                updateEngineStateOnRenderThread();
            });
        }

        @Override
        public void onSurfaceRedrawNeeded(SurfaceHolder holder) {
            super.onSurfaceRedrawNeeded(holder);
            final Object lock = new Object();
            final boolean[] drawn = { false };
            renderHandler.post(() -> {
                needsStaticRedraw = true;
                renderSingleFrameNow(System.nanoTime());
                synchronized (lock) {
                    drawn[0] = true;
                    lock.notifyAll();
                }
            });
            synchronized (lock) {
                long end = System.currentTimeMillis() + 300;
                while (!drawn[0] && System.currentTimeMillis() < end) {
                    try {
                        lock.wait(50);
                    } catch (InterruptedException ignored) {
                    }
                }
            }
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            visible = false;
            surfaceValid = false;
            final Object lock = new Object();
            final boolean[] done = { false };
            renderHandler.post(() -> {
                unscheduleVsync();
                releaseAllVideoPlayers();
                currentPlayingVideoPath = null;
                synchronized (lock) {
                    done[0] = true;
                    lock.notifyAll();
                }
            });
            synchronized (lock) {
                long end = System.currentTimeMillis() + 500;
                while (!done[0] && System.currentTimeMillis() < end) {
                    try {
                        lock.wait(100);
                    } catch (InterruptedException ignored) {
                    }
                }
            }
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public WallpaperColors onComputeColors() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && wallpaperRepo != null) {
                WallpaperConfig cfg = wallpaperRepo.getConfigSnapshot();
                int primary = Color.parseColor("#080A0F");
                int secondary = Color.parseColor("#22D3A6");
                int tertiary = Color.parseColor("#6366F1");

                if (WallpaperConfig.TYPE_MOTION.equals(cfg.backgroundType)) {
                    secondary = cfg.motionPrimaryColor;
                    tertiary = cfg.motionAccentColor;
                } else if (WallpaperConfig.TYPE_GRADIENT.equals(cfg.backgroundType) && cfg.gradientConfig != null) {
                    primary = cfg.gradientConfig.startColor;
                    secondary = cfg.gradientConfig.endColor;
                } else if (WallpaperConfig.TYPE_SOLID.equals(cfg.backgroundType)) {
                    primary = cfg.solidColor;
                }
                return new WallpaperColors(
                        Color.valueOf(primary),
                        Color.valueOf(secondary),
                        Color.valueOf(tertiary));
            }
            return super.onComputeColors();
        }

        private boolean isMotionMode(WallpaperConfig config) {
            return config != null && WallpaperConfig.TYPE_MOTION.equals(config.backgroundType);
        }

        private boolean isVideoMode(WallpaperConfig config) {
            return config != null && WallpaperConfig.TYPE_VIDEO.equals(config.backgroundType)
                    && config.videoUri != null && new File(config.videoUri).exists();
        }

        private void unscheduleVsync() {
            if (choreographer != null) {
                choreographer.removeFrameCallback(vsyncCallback);
            }
        }

        private void scheduleImmediateVsync() {
            if (choreographer == null)
                choreographer = Choreographer.getInstance();
            choreographer.removeFrameCallback(vsyncCallback);
            if (visible && surfaceValid) {
                choreographer.postFrameCallback(vsyncCallback);
            }
        }

        private void updateEngineStateOnRenderThread() {
            SurfaceHolder holder = getSurfaceHolder();
            if (holder == null || holder.getSurface() == null || !holder.getSurface().isValid() || !surfaceValid)
                return;

            WallpaperConfig config = wallpaperRepo.getConfigSnapshot();
            Surface surface = holder.getSurface();

            if (isVideoMode(config)) {
                String videoPath = config.videoUri;

                if (VideoSanitizer.needsSanitization(videoPath) && !isSanitizingVideo) {
                    isSanitizingVideo = true;
                    bgExecutor.execute(() -> {
                        try {
                            String sanitized = VideoSanitizer.sanitizeVideo(getApplicationContext(), videoPath);
                            if (sanitized != null && !sanitized.equals(videoPath)) {
                                WallpaperConfig updated = wallpaperRepo.getConfigSnapshot();
                                updated.videoUri = sanitized;
                                wallpaperRepo.saveConfig(updated);
                            }
                        } finally {
                            isSanitizingVideo = false;
                        }
                    });
                }

                if (!videoPath.equals(currentPlayingVideoPath)
                        || (directMediaPlayer == null && !glRenderer.isInitialized())) {
                    releaseAllVideoPlayers();
                    boolean initialized = glRenderer.initEGL(surface, surfaceWidth, surfaceHeight);
                    int resumePos = config.restartVideoOnScreenOn ? 0 : lastRendererPosition;
                    int directResumePos = config.restartVideoOnScreenOn ? 0 : lastDirectPosition;

                    if (initialized) {
                        glRenderer.startVideo(videoPath, resumePos);
                        currentPlayingVideoPath = videoPath;
                        RefreshRateHelper.applySurfaceFrameRate(surface,
                                RefreshRateHelper.resolveTargetFps(DayDriftWallpaperService.this, config,
                                        glRenderer.getDetectedVideoFps()),
                                true);
                    } else {
                        startDirectVideoFallback(surface, videoPath, directResumePos);
                        currentPlayingVideoPath = videoPath;
                    }
                } else {
                    RefreshRateHelper.applySurfaceFrameRate(surface,
                            RefreshRateHelper.resolveTargetFps(DayDriftWallpaperService.this, config,
                                    glRenderer.getDetectedVideoFps()),
                            true);
                    if (directMediaPlayer != null) {
                        isDirectPausedRequested = !visible;
                        if (isDirectPrepared) {
                            try {
                                if (visible && !directMediaPlayer.isPlaying())
                                    directMediaPlayer.start();
                                else if (!visible && directMediaPlayer.isPlaying())
                                    directMediaPlayer.pause();
                            } catch (Exception ignored) {
                            }
                        }
                    } else {
                        glRenderer.setPaused(!visible);
                    }
                }

                if (visible && directMediaPlayer == null) {
                    scheduleImmediateVsync();
                }
            } else if (isMotionMode(config)) {
                releaseDirectMediaPlayer();
                currentPlayingVideoPath = null;
                if (!glRenderer.isInitialized()) {
                    glRenderer.initEGL(surface, surfaceWidth, surfaceHeight);
                } else {
                    glRenderer.releaseMediaPlayer();
                }
                RefreshRateHelper.applySurfaceFrameRate(surface,
                        RefreshRateHelper.resolveTargetFps(DayDriftWallpaperService.this, config, 0f),
                        false);
                if (visible) {
                    scheduleImmediateVsync();
                }
            } else {
                releaseAllVideoPlayers();
                currentPlayingVideoPath = null;
                RefreshRateHelper.applySurfaceFrameRate(surface,
                        RefreshRateHelper.resolveTargetFps(DayDriftWallpaperService.this, config, 0f),
                        false);
                if (visible) {
                    scheduleImmediateVsync();
                }
            }
        }

        private void onRenderTick(long frameTimeNanos) {
            if (!visible || !surfaceValid)
                return;

            WallpaperConfig config = wallpaperRepo.getConfigSnapshot();
            CounterModel counter = counterRepo.getActiveWallpaperCounter();
            long nowMs = System.currentTimeMillis();

            float targetFps = RefreshRateHelper.resolveTargetFps(DayDriftWallpaperService.this, config,
                    isVideoMode(config) ? glRenderer.getDetectedVideoFps() : 0f);
            long minIntervalNs = (long) (1_000_000_000.0 / targetFps) - 1_500_000L;

            boolean skipThrottle = targetFps >= 115f;
            if (!skipThrottle && lastDrawnFrameNanos != 0 && (frameTimeNanos - lastDrawnFrameNanos) < minIntervalNs
                    && !needsStaticRedraw) {
                choreographer.postFrameCallback(vsyncCallback);
                return;
            }
            lastDrawnFrameNanos = frameTimeNanos;

            if (isVideoMode(config)) {
                if (directMediaPlayer == null) {
                    glRenderer.renderVideo(config, counter, nowMs);
                    if (visible)
                        choreographer.postFrameCallback(vsyncCallback);
                }
                return;
            }

            if (isMotionMode(config)) {
                glRenderer.renderMotion(config, counter, nowMs, frameTimeNanos, currentParallaxX);
                if (visible)
                    choreographer.postFrameCallback(vsyncCallback);
                return;
            }

            // Canvas Mode (Gradient / Solid / Photo) rendered on Hardware-Accelerated
            // Canvas
            drawCanvasFrame(config, counter, nowMs);
            needsStaticRedraw = false;

            boolean showCounter = (config == null || config.showCountersOnWallpaper)
                    && counter != null && counter.isVisibleOnWallpaper;

            if (!showCounter) {
                // Background is 100% static -> stop VSYNC ticks until next config change
                return;
            }

            boolean animating = !config.adaptiveRefreshRate
                    || DayDriftWallpaperRenderer.needsContinuousAnimation(counter, nowMs);
            if (animating) {
                choreographer.postFrameCallback(vsyncCallback);
            } else {
                // Sleep cleanly until just before next second boundary, then resume 120Hz burst
                long msIntoSecond = nowMs % 1000L;
                long delayMs = Math.max(16L, 985L - msIntoSecond);
                choreographer.postFrameCallbackDelayed(vsyncCallback, delayMs);
            }
        }

        private void renderSingleFrameNow(long frameTimeNanos) {
            if (!surfaceValid)
                return;
            WallpaperConfig config = wallpaperRepo.getConfigSnapshot();
            CounterModel counter = counterRepo.getActiveWallpaperCounter();
            long nowMs = System.currentTimeMillis();

            if (isVideoMode(config)) {
                if (directMediaPlayer == null && glRenderer.isInitialized()) {
                    glRenderer.renderVideo(config, counter, nowMs);
                }
            } else if (isMotionMode(config)) {
                if (!glRenderer.isInitialized()) {
                    SurfaceHolder holder = getSurfaceHolder();
                    if (holder != null && holder.getSurface() != null && holder.getSurface().isValid()) {
                        glRenderer.initEGL(holder.getSurface(), surfaceWidth, surfaceHeight);
                    }
                }
                if (glRenderer.isInitialized()) {
                    glRenderer.renderMotion(config, counter, nowMs, frameTimeNanos, currentParallaxX);
                }
            } else {
                drawCanvasFrame(config, counter, nowMs);
            }
        }

        private void drawCanvasFrame(WallpaperConfig config, CounterModel counter, long nowMs) {
            SurfaceHolder holder = getSurfaceHolder();
            if (holder == null || holder.getSurface() == null || !holder.getSurface().isValid())
                return;

            Canvas canvas = null;
            try {
                try {
                    canvas = holder.lockHardwareCanvas();
                } catch (Throwable hwFallback) {
                    canvas = holder.lockCanvas();
                }
                if (canvas != null) {
                    canvasRenderer.render(canvas, canvas.getWidth(), canvas.getHeight(), config, counter, nowMs);
                }
            } catch (Exception ignored) {
            } finally {
                if (canvas != null) {
                    try {
                        holder.unlockCanvasAndPost(canvas);
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        private void startDirectVideoFallback(Surface surface, String videoPath, int startPosition) {
            releaseDirectMediaPlayer();
            isDirectPrepared = false;
            isDirectPausedRequested = false;
            try {
                directMediaPlayer = new MediaPlayer();
                directMediaPlayer.setSurface(surface);
                File f = new File(videoPath);
                try (FileInputStream fis = new FileInputStream(f)) {
                    directMediaPlayer.setDataSource(fis.getFD(), 0, f.length());
                }
                directMediaPlayer.setLooping(true);
                AudioAttributes audioAttributes = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build();
                directMediaPlayer.setAudioAttributes(audioAttributes);
                directMediaPlayer.setVolume(0f, 0f);
                directMediaPlayer.setOnPreparedListener(mp -> {
                    isDirectPrepared = true;
                    if (startPosition > 0) {
                        try {
                            mp.seekTo(startPosition);
                        } catch (Exception ignored) {
                        }
                    }
                    if (!isDirectPausedRequested) {
                        try {
                            mp.start();
                        } catch (Exception ignored) {
                        }
                    }
                });
                directMediaPlayer.setOnErrorListener((mp, what, extra) -> {
                    if (what != -38) {
                        releaseDirectMediaPlayer();
                    }
                    return true;
                });
                directMediaPlayer.prepareAsync();
            } catch (Exception e) {
                releaseDirectMediaPlayer();
            }
        }

        private void releaseDirectMediaPlayer() {
            isDirectPrepared = false;
            if (directMediaPlayer != null) {
                try {
                    lastDirectPosition = directMediaPlayer.getCurrentPosition();
                } catch (Exception ignored) {
                }
                try {
                    if (directMediaPlayer.isPlaying())
                        directMediaPlayer.stop();
                    directMediaPlayer.reset();
                    directMediaPlayer.release();
                } catch (Exception ignored) {
                }
                directMediaPlayer = null;
            }
        }

        private void releaseAllVideoPlayers() {
            if (glRenderer != null) {
                glRenderer.releaseEGL();
            }
            releaseDirectMediaPlayer();
        }
    }
}
