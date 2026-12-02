package com.daydrift.app.service;

import android.app.KeyguardManager;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.hardware.camera2.CameraManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.Choreographer;
import android.view.Surface;
import android.view.SurfaceHolder;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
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
import java.util.List;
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

    /**
     * Subclasses such as DayDriftLockWallpaperService override this to pin
     * rendering strictly to Home or Lock regardless of keyguard state.
     */
    protected String getFixedTargetScreen() {
        return null;
    }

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
        private KeyguardManager keyguardManager;
        private PowerManager powerManager;
        private CameraManager cameraManager;
        private AudioManager audioManager;
        private CameraManager.AvailabilityCallback cameraCallback;
        private AudioManager.AudioPlaybackCallback audioPlaybackCallback;
        private BroadcastReceiver screenStateReceiver;
        private boolean isScreenReceiverRegistered = false;
        private String lastRenderedTargetScreen = null;
        private final java.util.Set<String> busyCameraIds = new java.util.HashSet<>();
        private volatile boolean isCameraBusy = false;
        private volatile boolean isExternalMediaFocused = false;
        private volatile long lastWakeEventMs = 0L;
        private boolean shouldRestartOnNextVisible = true;
        private final Runnable deferredCameraBlockCheck = () -> {
            if (!busyCameraIds.isEmpty() && !isDeviceKeyguardLocked()) {
                if (!isCameraBusy) {
                    isCameraBusy = true;
                    pauseAndReleaseVideoForFocusLoss();
                }
            }
        };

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
            keyguardManager = (KeyguardManager) DayDriftWallpaperService.this.getSystemService(Context.KEYGUARD_SERVICE);
            powerManager = (PowerManager) DayDriftWallpaperService.this.getSystemService(Context.POWER_SERVICE);
            cameraManager = (CameraManager) DayDriftWallpaperService.this.getSystemService(Context.CAMERA_SERVICE);
            audioManager = (AudioManager) DayDriftWallpaperService.this.getSystemService(Context.AUDIO_SERVICE);

            counterRepo.addChangeListener(dataChangeListener);
            wallpaperRepo.addChangeListener(dataChangeListener);

            screenStateReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    String action = intent != null ? intent.getAction() : null;
                    if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                        renderHandler.post(() -> {
                            shouldRestartOnNextVisible = true;
                            pauseAndReleaseVideoForFocusLoss();
                        });
                    } else if (Intent.ACTION_SCREEN_ON.equals(action) || Intent.ACTION_USER_PRESENT.equals(action)) {
                        lastWakeEventMs = SystemClock.elapsedRealtime();
                        renderHandler.post(() -> {
                            isCameraBusy = false;
                            if (visible && surfaceValid) {
                                updateEngineStateOnRenderThread();
                            }
                        });
                    }
                    onTargetScreenContextChanged();
                }
            };
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            try {
                ContextCompat.registerReceiver(DayDriftWallpaperService.this, screenStateReceiver, filter,
                        ContextCompat.RECEIVER_NOT_EXPORTED);
                isScreenReceiverRegistered = true;
            } catch (Exception ignored) {
            }

            if (cameraManager != null) {
                cameraCallback = new CameraManager.AvailabilityCallback() {
                    @Override
                    public void onCameraUnavailable(@NonNull String cameraId) {
                        renderHandler.post(() -> {
                            busyCameraIds.add(cameraId);
                            boolean inFaceUnlockGrace = isDeviceKeyguardLocked()
                                    || (SystemClock.elapsedRealtime() - lastWakeEventMs) < 2000L;
                            if (inFaceUnlockGrace) {
                                renderHandler.removeCallbacks(deferredCameraBlockCheck);
                                renderHandler.postDelayed(deferredCameraBlockCheck, 2100L);
                            } else if (!isCameraBusy) {
                                isCameraBusy = true;
                                pauseAndReleaseVideoForFocusLoss();
                            }
                        });
                    }

                    @Override
                    public void onCameraAvailable(@NonNull String cameraId) {
                        renderHandler.post(() -> {
                            busyCameraIds.remove(cameraId);
                            if (busyCameraIds.isEmpty()) {
                                renderHandler.removeCallbacks(deferredCameraBlockCheck);
                                if (isCameraBusy) {
                                    isCameraBusy = false;
                                    if (visible && surfaceValid) {
                                        updateEngineStateOnRenderThread();
                                    }
                                }
                            }
                        });
                    }
                };
                try {
                    cameraManager.registerAvailabilityCallback(cameraCallback, renderHandler);
                } catch (Exception ignored) {
                }
            }

            if (audioManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioPlaybackCallback = new AudioManager.AudioPlaybackCallback() {
                    @Override
                    public void onPlaybackConfigChanged(java.util.List<AudioPlaybackConfiguration> configs) {
                        boolean blocking = hasBlockingExternalAudioPlayback(configs);
                        if (isExternalMediaFocused != blocking) {
                            isExternalMediaFocused = blocking;
                            renderHandler.post(() -> {
                                if (blocking) {
                                    pauseAndReleaseVideoForFocusLoss();
                                } else if (visible && surfaceValid) {
                                    updateEngineStateOnRenderThread();
                                }
                            });
                        }
                    }
                };
                try {
                    audioManager.registerAudioPlaybackCallback(audioPlaybackCallback, renderHandler);
                } catch (Exception ignored) {
                }
            }
        }

        private boolean hasBlockingExternalAudioPlayback(java.util.List<AudioPlaybackConfiguration> configs) {
            if (configs == null || configs.isEmpty()) {
                return false;
            }
            for (AudioPlaybackConfiguration cfg : configs) {
                if (cfg == null) continue;
                AudioAttributes attrs = cfg.getAudioAttributes();
                if (attrs == null) continue;
                int contentType = attrs.getContentType();
                int usage = attrs.getUsage();
                if (contentType == AudioAttributes.CONTENT_TYPE_MOVIE
                        || usage == AudioAttributes.USAGE_GAME
                        || usage == AudioAttributes.USAGE_VOICE_COMMUNICATION) {
                    return true;
                }
            }
            return false;
        }

        private boolean isDisplayInteractive() {
            if (powerManager == null) return true;
            try {
                return powerManager.isInteractive();
            } catch (Exception ignored) {
                return true;
            }
        }

        private boolean canActivelyPlayVideo() {
            return visible && surfaceValid && !isCameraBusy && !isExternalMediaFocused && isDisplayInteractive();
        }

        private void captureCurrentVideoPosition() {
            if (directMediaPlayer != null && isDirectPrepared) {
                try {
                    lastDirectPosition = directMediaPlayer.getCurrentPosition();
                } catch (Exception ignored) {
                }
            }
            if (glRenderer != null) {
                int pos = glRenderer.getCurrentPosition();
                if (pos > 0) {
                    lastRendererPosition = pos;
                }
            }
        }

        private boolean isDeviceKeyguardLocked() {
            if (keyguardManager == null) return false;
            try {
                return keyguardManager.isKeyguardLocked();
            } catch (Exception ignored) {
                return false;
            }
        }

        private void releaseVideoDecodersOnly() {
            if (glRenderer != null) {
                glRenderer.releaseMediaPlayer();
            }
            releaseDirectMediaPlayer();
        }

        private void pauseAndReleaseVideoForFocusLoss() {
            unscheduleVsync();
            captureCurrentVideoPosition();
            releaseVideoDecodersOnly();
            currentPlayingVideoPath = null;
        }

        private String resolveTargetScreen() {
            String fixed = getFixedTargetScreen();
            if (fixed != null) {
                return fixed;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    int flags = getWallpaperFlags();
                    boolean hasSystem = (flags & WallpaperManager.FLAG_SYSTEM) != 0;
                    boolean hasLock = (flags & WallpaperManager.FLAG_LOCK) != 0;
                    if (hasLock && !hasSystem) {
                        return WallpaperRepository.TARGET_LOCK;
                    }
                    if (hasSystem && !hasLock) {
                        return WallpaperRepository.TARGET_HOME;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (keyguardManager != null) {
                try {
                    if (keyguardManager.isKeyguardLocked()) {
                        return WallpaperRepository.TARGET_LOCK;
                    }
                } catch (Exception ignored) {
                }
            }
            return WallpaperRepository.TARGET_HOME;
        }

        private void onTargetScreenContextChanged() {
            renderHandler.post(() -> {
                String nextTarget = resolveTargetScreen();
                if (!nextTarget.equals(lastRenderedTargetScreen)) {
                    if (glRenderer != null) {
                        glRenderer.invalidateOverlayCache();
                    }
                    needsStaticRedraw = true;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        new Handler(Looper.getMainLooper()).post(this::notifyColorsChanged);
                    }
                    updateEngineStateOnRenderThread();
                }
            });
        }

        @Override
        public void onWallpaperFlagsChanged(int which) {
            super.onWallpaperFlagsChanged(which);
            onTargetScreenContextChanged();
        }

        @Override
        public void onDestroy() {
            visible = false;
            surfaceValid = false;
            counterRepo.removeChangeListener(dataChangeListener);
            wallpaperRepo.removeChangeListener(dataChangeListener);
            if (cameraManager != null && cameraCallback != null) {
                try {
                    cameraManager.unregisterAvailabilityCallback(cameraCallback);
                } catch (Exception ignored) {
                }
                cameraCallback = null;
            }
            if (audioManager != null && audioPlaybackCallback != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    audioManager.unregisterAudioPlaybackCallback(audioPlaybackCallback);
                } catch (Exception ignored) {
                }
                audioPlaybackCallback = null;
            }
            if (isScreenReceiverRegistered && screenStateReceiver != null) {
                try {
                    DayDriftWallpaperService.this.unregisterReceiver(screenStateReceiver);
                } catch (Exception ignored) {
                }
                isScreenReceiverRegistered = false;
            }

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
            WallpaperConfig cfg = wallpaperRepo != null ? wallpaperRepo.getConfigSnapshot(resolveTargetScreen()) : null;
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
            if (visible) {
                lastWakeEventMs = SystemClock.elapsedRealtime();
            }
            renderHandler.post(() -> {
                if (this.visible) {
                    isCameraBusy = false;
                    needsStaticRedraw = true;
                    updateEngineStateOnRenderThread();
                } else {
                    unscheduleVsync();
                    captureCurrentVideoPosition();
                    releaseVideoDecodersOnly();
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
                WallpaperConfig cfg = wallpaperRepo.getConfigSnapshot(resolveTargetScreen());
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

            String targetScreen = resolveTargetScreen();
            if (!targetScreen.equals(lastRenderedTargetScreen)) {
                lastRenderedTargetScreen = targetScreen;
                if (glRenderer != null) {
                    glRenderer.invalidateOverlayCache();
                }
                needsStaticRedraw = true;
            }
            WallpaperConfig config = wallpaperRepo.getConfigSnapshot(targetScreen);
            Surface surface = holder.getSurface();

            if (isVideoMode(config)) {
                String videoPath = config.videoUri;

                if (VideoSanitizer.needsSanitization(videoPath) && !isSanitizingVideo) {
                    isSanitizingVideo = true;
                    final String sanitizeTarget = targetScreen;
                    bgExecutor.execute(() -> {
                        try {
                            String sanitized = VideoSanitizer.sanitizeVideo(getApplicationContext(), videoPath);
                            if (sanitized != null && !sanitized.equals(videoPath)) {
                                WallpaperConfig updated = wallpaperRepo.getConfigSnapshot(sanitizeTarget);
                                updated.videoUri = sanitized;
                                wallpaperRepo.saveConfig(sanitizeTarget, updated);
                            }
                        } finally {
                            isSanitizingVideo = false;
                        }
                    });
                }

                if (!canActivelyPlayVideo()) {
                    pauseAndReleaseVideoForFocusLoss();
                } else if (!videoPath.equals(currentPlayingVideoPath)
                        || (directMediaPlayer == null && !glRenderer.isInitialized())) {
                    releaseVideoDecodersOnly();
                    boolean initialized = glRenderer.isInitialized()
                            || glRenderer.initEGL(surface, surfaceWidth, surfaceHeight);
                    boolean restartFromZero = config.restartVideoOnScreenOn && shouldRestartOnNextVisible;
                    int resumePos = restartFromZero ? 0 : lastRendererPosition;
                    int directResumePos = restartFromZero ? 0 : lastDirectPosition;
                    shouldRestartOnNextVisible = false;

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

                if (visible && canActivelyPlayVideo() && directMediaPlayer == null) {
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

            String targetScreen = resolveTargetScreen();
            if (!targetScreen.equals(lastRenderedTargetScreen)) {
                updateEngineStateOnRenderThread();
                targetScreen = resolveTargetScreen();
            }
            WallpaperConfig config = wallpaperRepo.getConfigSnapshot(targetScreen);
            List<CounterModel> counters = counterRepo.getActiveWallpaperCountersForScreen(targetScreen);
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
                if (!canActivelyPlayVideo()) {
                    pauseAndReleaseVideoForFocusLoss();
                    return;
                }
                if (directMediaPlayer == null) {
                    glRenderer.renderVideo(config, counters, nowMs);
                    if (visible)
                        choreographer.postFrameCallback(vsyncCallback);
                }
                return;
            }

            if (isMotionMode(config)) {
                glRenderer.renderMotion(config, counters, nowMs, frameTimeNanos, currentParallaxX);
                if (visible)
                    choreographer.postFrameCallback(vsyncCallback);
                return;
            }

            // Canvas Mode (Gradient / Solid / Photo) rendered on Hardware-Accelerated
            // Canvas
            drawCanvasFrame(config, counters, nowMs);
            needsStaticRedraw = false;

            boolean showCounter = (config == null || config.showCountersOnWallpaper)
                    && counters != null && !counters.isEmpty();

            if (!showCounter) {
                // Background is 100% static -> stop VSYNC ticks until next config change
                return;
            }

            boolean animating = !config.adaptiveRefreshRate
                    || DayDriftWallpaperRenderer.needsContinuousAnimation(counters, nowMs);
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
            String targetScreen = resolveTargetScreen();
            WallpaperConfig config = wallpaperRepo.getConfigSnapshot(targetScreen);
            List<CounterModel> counters = counterRepo.getActiveWallpaperCountersForScreen(targetScreen);
            long nowMs = System.currentTimeMillis();

            if (isVideoMode(config)) {
                if (directMediaPlayer == null && glRenderer.isInitialized()) {
                    glRenderer.renderVideo(config, counters, nowMs);
                }
            } else if (isMotionMode(config)) {
                if (!glRenderer.isInitialized()) {
                    SurfaceHolder holder = getSurfaceHolder();
                    if (holder != null && holder.getSurface() != null && holder.getSurface().isValid()) {
                        glRenderer.initEGL(holder.getSurface(), surfaceWidth, surfaceHeight);
                    }
                }
                if (glRenderer.isInitialized()) {
                    glRenderer.renderMotion(config, counters, nowMs, frameTimeNanos, currentParallaxX);
                }
            } else {
                drawCanvasFrame(config, counters, nowMs);
            }
        }

        private void drawCanvasFrame(WallpaperConfig config, List<CounterModel> counters, long nowMs) {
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
                    canvasRenderer.render(canvas, canvas.getWidth(), canvas.getHeight(), config, counters, nowMs);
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
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN)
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
