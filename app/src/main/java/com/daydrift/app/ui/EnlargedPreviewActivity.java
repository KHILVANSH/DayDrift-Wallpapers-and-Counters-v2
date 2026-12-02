package com.daydrift.app.ui;

import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.daydrift.app.R;
import com.daydrift.app.data.CounterRepository;
import com.daydrift.app.data.WallpaperRepository;
import com.daydrift.app.model.CounterModel;
import com.daydrift.app.model.WallpaperConfig;
import com.daydrift.app.render.GLMotionTextureView;
import com.daydrift.app.util.RefreshRateHelper;
import com.daydrift.app.util.VideoSanitizer;
import com.daydrift.app.view.LiveWallpaperPreviewView;

import org.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.Locale;

public class EnlargedPreviewActivity extends AppCompatActivity {

    public static final String EXTRA_CONFIG_JSON = "extra_config_json";
    public static final String EXTRA_COUNTER_JSON = "extra_counter_json";
    public static final String EXTRA_TARGET_SCREEN = "extra_target_screen";

    private WallpaperRepository wallpaperRepo;
    private CounterRepository counterRepo;
    private String targetScreen = WallpaperRepository.TARGET_HOME;
    private WallpaperConfig wallpaperConfig;
    private List<CounterModel> activeCountersList;
    private CounterModel counterWorkingCopy;

    private GLMotionTextureView enlargedMotionView;
    private TextureView enlargedVideoTextureView;
    private LiveWallpaperPreviewView enlargedPreviewView;
    private TextView tvTransformMetrics;

    private MediaPlayer mediaPlayer;
    private Surface videoSurface;
    private boolean isActivityResumed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this,
                SystemBarStyle.dark(Color.TRANSPARENT),
                SystemBarStyle.dark(Color.TRANSPARENT));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_enlarged_preview);

        wallpaperRepo = WallpaperRepository.getInstance(this);
        counterRepo = CounterRepository.getInstance(this);
        String passedTarget = getIntent().getStringExtra(EXTRA_TARGET_SCREEN);
        targetScreen = WallpaperRepository.isLockTarget(passedTarget)
                ? WallpaperRepository.TARGET_LOCK
                : WallpaperRepository.TARGET_HOME;
        RefreshRateHelper.applyWindowPreferredRefreshRate(this, wallpaperRepo.getConfigSnapshot(targetScreen));

        String cfgJson = getIntent().getStringExtra(EXTRA_CONFIG_JSON);
        if (cfgJson != null) {
            try {
                wallpaperConfig = WallpaperConfig.fromJsonObject(new JSONObject(cfgJson));
            } catch (Exception ignored) {
            }
        }
        if (wallpaperConfig == null) {
            wallpaperConfig = wallpaperRepo.getConfigSnapshot(targetScreen);
        }

        String cntJson = getIntent().getStringExtra(EXTRA_COUNTER_JSON);
        activeCountersList = counterRepo.getActiveWallpaperCountersForScreen(targetScreen);
        if (cntJson != null) {
            try {
                counterWorkingCopy = CounterModel.fromJsonObject(new JSONObject(cntJson));
            } catch (Exception ignored) {
            }
        }
        if (counterWorkingCopy == null) {
            CounterModel active = counterRepo.getActiveWallpaperCounterForScreen(targetScreen);
            counterWorkingCopy = active != null
                    ? CounterModel.fromJsonObject(active.toJsonObject())
                    : new CounterModel("Milestone", System.currentTimeMillis() + (14L * 24 * 3600 * 1000), "🎯");
        }
        counterWorkingCopy.isVisibleOnWallpaper = true;
        counterWorkingCopy.isEnabled = true;
        if (activeCountersList == null || activeCountersList.isEmpty()) {
            activeCountersList = java.util.Collections.singletonList(counterWorkingCopy);
        }

        bindViewsAndInsets();
        setupPreviewEngine();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                closeCleanly();
            }
        });
    }

    private void bindViewsAndInsets() {
        View root = findViewById(R.id.rootEnlarged);
        View topBar = findViewById(R.id.enlargedTopBar);
        View bottomBar = findViewById(R.id.enlargedBottomBar);
        final int topBase = topBar.getPaddingTop();
        final int bottomBaseMargin = ((ViewGroup.MarginLayoutParams) bottomBar.getLayoutParams()).bottomMargin;

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            topBar.setPadding(
                    topBar.getPaddingLeft() + bars.left,
                    topBase + bars.top,
                    topBar.getPaddingRight() + bars.right,
                    topBar.getPaddingBottom());
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) bottomBar.getLayoutParams();
            lp.bottomMargin = bottomBaseMargin + bars.bottom;
            bottomBar.setLayoutParams(lp);
            return WindowInsetsCompat.CONSUMED;
        });

        enlargedMotionView = findViewById(R.id.enlargedMotionView);
        enlargedVideoTextureView = findViewById(R.id.enlargedVideoTextureView);
        enlargedPreviewView = findViewById(R.id.enlargedPreviewView);
        tvTransformMetrics = findViewById(R.id.tvTransformMetrics);

        findViewById(R.id.btnCloseEnlarged).setOnClickListener(v -> closeCleanly());
        findViewById(R.id.btnDoneEnlarged).setOnClickListener(v -> {
            saveTransform();
            closeCleanly();
        });
        findViewById(R.id.btnResetTransform).setOnClickListener(v -> {
            CounterModel sel = enlargedPreviewView.getSelectedCounter();
            if (sel != null) {
                counterWorkingCopy = sel;
            }
            counterWorkingCopy.xOffset = 0.5f;
            counterWorkingCopy.yOffset = 0.45f;
            counterWorkingCopy.scale = 1.0f;
            counterWorkingCopy.rotation = 0f;
            enlargedPreviewView.invalidate();
            updateMetricsText();
            saveTransform();
            Toast.makeText(this, "Placement reset to center", Toast.LENGTH_SHORT).show();
        });
    }

    private void setupPreviewEngine() {
        enlargedPreviewView.setPreviewMode(LiveWallpaperPreviewView.MODE_PHONE_MOCKUP);
        enlargedPreviewView.setInteractive(true);
        enlargedPreviewView.setConfig(wallpaperConfig, activeCountersList);
        updateMetricsText();

        enlargedPreviewView.setOnTransformChangeListener((x, y, scale, rot) -> {
            CounterModel sel = enlargedPreviewView.getSelectedCounter();
            if (sel != null && (counterWorkingCopy == null || !sel.id.equals(counterWorkingCopy.id))) {
                saveTransform();
                counterWorkingCopy = sel;
            }
            counterWorkingCopy.xOffset = x;
            counterWorkingCopy.yOffset = y;
            counterWorkingCopy.scale = scale;
            counterWorkingCopy.rotation = rot;
            updateMetricsText();
        });

        String type = wallpaperConfig.backgroundType;
        if (WallpaperConfig.TYPE_MOTION.equals(type)) {
            enlargedMotionView.setVisibility(View.VISIBLE);
            enlargedMotionView.setConfig(wallpaperConfig);
            enlargedMotionView.setRunning(true);
        } else if (WallpaperConfig.TYPE_VIDEO.equals(type)) {
            enlargedVideoTextureView.setVisibility(View.VISIBLE);
            enlargedVideoTextureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
                    videoSurface = new Surface(surface);
                    startVideo();
                }

                @Override
                public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
                    applyCenterCrop();
                }

                @Override
                public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
                    releaseVideo();
                    if (videoSurface != null) {
                        videoSurface.release();
                        videoSurface = null;
                    }
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
                }
            });
        }
    }

    private void startVideo() {
        if (videoSurface == null || wallpaperConfig.videoUri == null)
            return;
        File f = new File(wallpaperConfig.videoUri);
        if (!f.exists())
            return;
        releaseVideo();
        try {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setDataSource(wallpaperConfig.videoUri);
            mediaPlayer.setSurface(videoSurface);
            mediaPlayer.setLooping(true);
            mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN)
                    .build());
            mediaPlayer.setVolume(0f, 0f);
            mediaPlayer.setOnPreparedListener(mp -> {
                applyCenterCrop();
                VideoSanitizer.VideoMetadata meta = VideoSanitizer.probeVideo(wallpaperConfig.videoUri);
                float fps = RefreshRateHelper.resolveTargetFps(this, wallpaperConfig, meta != null ? meta.fps : 60f);
                RefreshRateHelper.applySurfaceFrameRate(videoSurface, fps, true);
                mp.start();
            });
            mediaPlayer.prepareAsync();
        } catch (Exception ignored) {
        }
    }

    private void applyCenterCrop() {
        if (mediaPlayer == null || enlargedVideoTextureView == null)
            return;
        int vw = enlargedVideoTextureView.getWidth();
        int vh = enlargedVideoTextureView.getHeight();
        int mw = mediaPlayer.getVideoWidth();
        int mh = mediaPlayer.getVideoHeight();
        if (vw <= 0 || vh <= 0 || mw <= 0 || mh <= 0)
            return;

        float vRatio = (float) vw / (float) vh;
        float mRatio = (float) mw / (float) mh;
        float sx = 1f, sy = 1f;
        if (mRatio > vRatio)
            sx = mRatio / vRatio;
        else
            sy = vRatio / mRatio;

        Matrix m = new Matrix();
        m.setScale(sx, sy, vw / 2f, vh / 2f);
        enlargedVideoTextureView.setTransform(m);
    }

    private void releaseVideo() {
        if (mediaPlayer != null) {
            try {
                mediaPlayer.stop();
            } catch (Exception ignored) {
            }
            try {
                mediaPlayer.reset();
            } catch (Exception ignored) {
            }
            try {
                mediaPlayer.release();
            } catch (Exception ignored) {
            }
            mediaPlayer = null;
        }
    }

    private void updateMetricsText() {
        tvTransformMetrics.setText(String.format(
                Locale.US,
                "Pos %.0f%%, %.0f%%  |  %.2fx  |  %.0f°",
                counterWorkingCopy.xOffset * 100f,
                counterWorkingCopy.yOffset * 100f,
                counterWorkingCopy.scale,
                counterWorkingCopy.rotation));
    }

    private void saveTransform() {
        if (counterWorkingCopy != null) {
            CounterModel existing = null;
            for (CounterModel c : counterRepo.getAllCounters()) {
                if (c.id.equals(counterWorkingCopy.id)) {
                    existing = CounterModel.fromJsonObject(c.toJsonObject());
                    break;
                }
            }
            if (existing != null) {
                existing.xOffset = counterWorkingCopy.xOffset;
                existing.yOffset = counterWorkingCopy.yOffset;
                existing.scale = counterWorkingCopy.scale;
                existing.rotation = counterWorkingCopy.rotation;
                counterRepo.saveCounter(existing);
            }
        }
    }

    private void closeCleanly() {
        saveTransform();
        finish();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.slide_in_left, R.anim.slide_out_right);
        } else {
            applyLegacyCloseTransition();
        }
    }

    @SuppressWarnings("deprecation")
    private void applyLegacyCloseTransition() {
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }

    @Override
    protected void onResume() {
        super.onResume();
        isActivityResumed = true;
        resumePreviewMedia();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) {
            pauseOrReleasePreviewMedia();
        } else if (isActivityResumed) {
            resumePreviewMedia();
        }
    }

    private void resumePreviewMedia() {
        if (WallpaperConfig.TYPE_MOTION.equals(wallpaperConfig.backgroundType)) {
            enlargedMotionView.setRunning(true);
        } else if (WallpaperConfig.TYPE_VIDEO.equals(wallpaperConfig.backgroundType) && videoSurface != null) {
            startVideo();
        }
    }

    private void pauseOrReleasePreviewMedia() {
        enlargedMotionView.setRunning(false);
        releaseVideo();
    }

    @Override
    protected void onPause() {
        isActivityResumed = false;
        pauseOrReleasePreviewMedia();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        releaseVideo();
        super.onDestroy();
    }
}
