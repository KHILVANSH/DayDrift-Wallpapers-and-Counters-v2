package com.daydrift.app.ui;

import android.Manifest;
import android.app.ActivityOptions;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.SystemBarStyle;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.transition.AutoTransition;
import androidx.transition.TransitionManager;

import com.daydrift.app.R;
import com.daydrift.app.data.CounterRepository;
import com.daydrift.app.data.UnsplashService;
import com.daydrift.app.data.UpdateManager;
import com.daydrift.app.data.WallpaperRepository;
import com.daydrift.app.model.CounterModel;
import com.daydrift.app.model.GradientConfig;
import com.daydrift.app.model.WallpaperConfig;
import com.daydrift.app.render.GLMotionTextureView;
import com.daydrift.app.service.DayDriftLockWallpaperService;
import com.daydrift.app.service.DayDriftWallpaperService;
import com.daydrift.app.util.RefreshRateHelper;
import com.daydrift.app.util.VideoSanitizer;
import com.daydrift.app.view.LiveWallpaperPreviewView;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private WallpaperRepository wallpaperRepo;
    private CounterRepository counterRepo;
    private UnsplashService unsplashService;
    private UpdateManager updateManager;
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Navigation & Containers
    private View containerCounters;
    private ScrollView containerStudio;
    private ScrollView containerSettings;
    private BottomNavigationView bottomNavigation;
    private int currentTabId = R.id.nav_counters;

    // Header
    private TextView tvHeaderHzBadge;
    private TextView tvHeaderSubtitle;
    private MaterialButton btnApplyWallpaper;

    // Tab 1: Counters
    private View dotSummaryStatus;
    private TextView tvSummaryMode;
    private TextView tvSummarySub;
    private RecyclerView recyclerCounters;
    private LinearLayout emptyCountersState;
    private CounterAdapter counterAdapter;

    // Tab 2: Studio Preview & Unsaved Bar
    private LinearLayout studioLayoutRoot;
    private MaterialButton btnStudioTargetHome, btnStudioTargetLock;
    private ImageButton btnSyncScreenWallpaper;
    private FrameLayout phoneMockupFrame;
    private GLMotionTextureView studioMotionView;
    private TextureView studioVideoTextureView;
    private LiveWallpaperPreviewView studioPreviewView;
    private MaterialButton btnToggleTouchLock;
    private LinearLayout barUnsavedChanges;
    private MaterialSwitch switchStudioMasterShowCounters;
    private TextView tvStudioMasterCounterStatus;

    // Studio Mode Buttons & Panels
    private MaterialButton btnModeMotion, btnModeGradient, btnModeSolid, btnModePhoto, btnModeUnsplash, btnModeVideo;
    private LinearLayout panelMotionControls, panelGradientControls, panelSolidControls, panelPhotoControls,
            panelUnsplash, panelVideo;

    // Motion Shader Controls
    private MaterialButton sceneAurora, sceneLiquid, sceneStarfield, sceneNeonWave, scenePrismOrbit;
    private TextView tvMotionSpeedVal;
    private Slider sliderMotionSpeed;
    private MaterialButton btnMotionPrimaryColor, btnMotionAccentColor;

    // Gradient Controls
    private MaterialButton btnGradLinear, btnGradRadial, btnGradSweep;
    private LinearLayout layoutGradAngleGroup;
    private TextView tvBgAngle;
    private Slider sliderBgAngle;
    private MaterialButton chipAngle0, chipAngle45, chipAngle90, chipAngle135, chipAngle180, chipAngle270;
    private MaterialButton btnBgStartColor, btnBgEndColor, btnSwapBgGradient;

    // Solid & Photo & Video & Unsplash
    private MaterialButton btnPickSolidColor;
    private TextView tvPhotoStatus;
    private TextInputEditText inputUnsplashQuery;
    private RecyclerView recyclerUnsplash;
    private UnsplashAdapter unsplashAdapter;
    private TextView tvVideoStatus;
    private MaterialButton btnPlayPauseVideo;
    private MaterialSwitch switchRestartVideoOnWake;

    // Finishing Effects
    private TextView tvBgDimValue;
    private Slider sliderBgDim;
    private LinearLayout layoutBlurControls;
    private TextView tvBgBlurValue;
    private Slider sliderBgBlur;

    // Tab 3: Settings
    private TextView tvHardwareRefreshBadge;
    private MaterialButton btnFpsAuto, btnFps60, btnFps90, btnFps120, btnFps144;
    private MaterialSwitch switchAdaptiveRefresh, switchParallax, switchAutoCheckUpdates;
    private TextView tvSystemWallpaperState;
    private TextView tvCacheSizeStatus;
    private TextView tvAppVersion;

    // Working state
    private String activeStudioTarget = WallpaperRepository.TARGET_HOME;
    private WallpaperConfig homeDraftConfig;
    private WallpaperConfig lockDraftConfig;
    private WallpaperConfig draftConfig;
    private boolean isBindingUi = false;
    private boolean isPreviewTouchLocked = true;
    private boolean isUnsplashSubMode = false;
    private boolean isActivityResumed = false;

    // Video studio preview playback
    private MediaPlayer previewMediaPlayer;
    private Surface previewVideoSurface;
    private String currentVideoPathLoaded = null;
    private boolean isPreviewVideoPaused = false;

    // Periodic 1Hz counter card refresh
    private final Runnable liveCounterTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (currentTabId == R.id.nav_counters && counterAdapter != null) {
                counterAdapter.updateLiveDisplays(recyclerCounters);
            }
            mainHandler.postDelayed(this, 1000L);
        }
    };

    // Debounced counter transform persistence
    private CounterModel pendingTransformSave;
    private final Runnable debouncedSaveTransform = () -> {
        if (pendingTransformSave != null) {
            counterRepo.saveCounter(pendingTransformSave);
            pendingTransformSave = null;
        }
    };

    private final Runnable repoChangeListener = () -> mainHandler.post(this::onRepositoriesChanged);

    // Media Pickers (Zero-permission Android Photo Picker)
    private ActivityResultLauncher<PickVisualMediaRequest> pickImageLauncher;
    private ActivityResultLauncher<PickVisualMediaRequest> pickVideoLauncher;
    private ActivityResultLauncher<String> requestNotificationPermLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this,
                SystemBarStyle.dark(Color.TRANSPARENT),
                SystemBarStyle.dark(Color.TRANSPARENT));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        wallpaperRepo = WallpaperRepository.getInstance(this);
        counterRepo = CounterRepository.getInstance(this);
        unsplashService = new UnsplashService();
        updateManager = new UpdateManager();
        homeDraftConfig = wallpaperRepo.getConfigSnapshot(WallpaperRepository.TARGET_HOME);
        lockDraftConfig = wallpaperRepo.getConfigSnapshot(WallpaperRepository.TARGET_LOCK);
        draftConfig = homeDraftConfig;
        RefreshRateHelper.applyWindowPreferredRefreshRate(this, draftConfig);

        registerActivityLaunchers();
        bindViews();
        setupInsetsAndBackNavigation();
        setupCountersTab();
        setupStudioTab();
        setupSettingsTab();
        setupBottomNavigation();

        counterRepo.addChangeListener(repoChangeListener);
        wallpaperRepo.addChangeListener(repoChangeListener);

        refreshCountersList();
        bindStudioFromConfig();
        refreshSettingsUi();
        refreshHeaderAndSummary();

        handleIntentForUpdate(getIntent());
        if (draftConfig.autoCheckUpdates) {
            maybeRequestNotificationPermission(false);
            updateManager.checkSilentBackgroundUpdate(this);
        }
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntentForUpdate(intent);
    }

    private void handleIntentForUpdate(Intent intent) {
        if (intent == null)
            return;
        if (intent.getBooleanExtra(UpdateManager.EXTRA_SHOW_UPDATE_DIALOG, false)) {
            String tag = intent.getStringExtra(UpdateManager.EXTRA_RELEASE_TAG);
            String name = intent.getStringExtra(UpdateManager.EXTRA_RELEASE_NAME);
            String notes = intent.getStringExtra(UpdateManager.EXTRA_RELEASE_NOTES);
            String url = intent.getStringExtra(UpdateManager.EXTRA_RELEASE_URL);
            long size = intent.getLongExtra(UpdateManager.EXTRA_RELEASE_SIZE, 0);
            intent.removeExtra(UpdateManager.EXTRA_SHOW_UPDATE_DIALOG);
            if (url != null) {
                updateManager.showUpdateDialog(this, name, tag, notes, url, size);
            }
        }
    }

    private void registerActivityLaunchers() {
        pickImageLauncher = registerForActivityResult(
                new ActivityResultContracts.PickVisualMedia(),
                uri -> {
                    if (uri != null) {
                        importPickedPhoto(uri);
                    }
                });

        pickVideoLauncher = registerForActivityResult(
                new ActivityResultContracts.PickVisualMedia(),
                uri -> {
                    if (uri != null) {
                        importPickedVideo(uri);
                    }
                });

        requestNotificationPermLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    // Notification alerts optional; in-app dialog still shows automatically
                });
    }

    private void bindViews() {
        tvHeaderHzBadge = findViewById(R.id.tvHeaderHzBadge);
        tvHeaderSubtitle = findViewById(R.id.tvHeaderSubtitle);
        btnApplyWallpaper = findViewById(R.id.btnApplyWallpaper);

        containerCounters = findViewById(R.id.containerCounters);
        containerStudio = findViewById(R.id.containerStudio);
        containerSettings = findViewById(R.id.containerSettings);
        bottomNavigation = findViewById(R.id.bottomNavigation);

        // Counters tab
        dotSummaryStatus = findViewById(R.id.dotSummaryStatus);
        tvSummaryMode = findViewById(R.id.tvSummaryMode);
        tvSummarySub = findViewById(R.id.tvSummarySub);
        recyclerCounters = findViewById(R.id.recyclerCounters);
        emptyCountersState = findViewById(R.id.emptyCountersState);

        // Studio tab
        studioLayoutRoot = findViewById(R.id.studioLayoutRoot);
        btnStudioTargetHome = findViewById(R.id.btnStudioTargetHome);
        btnStudioTargetLock = findViewById(R.id.btnStudioTargetLock);
        btnSyncScreenWallpaper = findViewById(R.id.btnSyncScreenWallpaper);
        phoneMockupFrame = findViewById(R.id.phoneMockupFrame);
        if (phoneMockupFrame != null) {
            phoneMockupFrame.setClipToOutline(true);
        }
        studioMotionView = findViewById(R.id.studioMotionView);
        studioVideoTextureView = findViewById(R.id.studioVideoTextureView);
        studioPreviewView = findViewById(R.id.studioPreviewView);
        btnToggleTouchLock = findViewById(R.id.btnToggleTouchLock);
        barUnsavedChanges = findViewById(R.id.barUnsavedChanges);
        switchStudioMasterShowCounters = findViewById(R.id.switchStudioMasterShowCounters);
        tvStudioMasterCounterStatus = findViewById(R.id.tvStudioMasterCounterStatus);

        btnModeMotion = findViewById(R.id.btnModeMotion);
        btnModeGradient = findViewById(R.id.btnModeGradient);
        btnModeSolid = findViewById(R.id.btnModeSolid);
        btnModePhoto = findViewById(R.id.btnModePhoto);
        btnModeUnsplash = findViewById(R.id.btnModeUnsplash);
        btnModeVideo = findViewById(R.id.btnModeVideo);

        panelMotionControls = findViewById(R.id.panelMotionControls);
        panelGradientControls = findViewById(R.id.panelGradientControls);
        panelSolidControls = findViewById(R.id.panelSolidControls);
        panelPhotoControls = findViewById(R.id.panelPhotoControls);
        panelUnsplash = findViewById(R.id.panelUnsplash);
        panelVideo = findViewById(R.id.panelVideo);

        sceneAurora = findViewById(R.id.sceneAurora);
        sceneLiquid = findViewById(R.id.sceneLiquid);
        sceneStarfield = findViewById(R.id.sceneStarfield);
        sceneNeonWave = findViewById(R.id.sceneNeonWave);
        scenePrismOrbit = findViewById(R.id.scenePrismOrbit);
        tvMotionSpeedVal = findViewById(R.id.tvMotionSpeedVal);
        sliderMotionSpeed = findViewById(R.id.sliderMotionSpeed);
        btnMotionPrimaryColor = findViewById(R.id.btnMotionPrimaryColor);
        btnMotionAccentColor = findViewById(R.id.btnMotionAccentColor);

        btnGradLinear = findViewById(R.id.btnGradLinear);
        btnGradRadial = findViewById(R.id.btnGradRadial);
        btnGradSweep = findViewById(R.id.btnGradSweep);
        layoutGradAngleGroup = findViewById(R.id.layoutGradAngleGroup);
        tvBgAngle = findViewById(R.id.tvBgAngle);
        sliderBgAngle = findViewById(R.id.sliderBgAngle);
        chipAngle0 = findViewById(R.id.chipAngle0);
        chipAngle45 = findViewById(R.id.chipAngle45);
        chipAngle90 = findViewById(R.id.chipAngle90);
        chipAngle135 = findViewById(R.id.chipAngle135);
        chipAngle180 = findViewById(R.id.chipAngle180);
        chipAngle270 = findViewById(R.id.chipAngle270);
        btnBgStartColor = findViewById(R.id.btnBgStartColor);
        btnBgEndColor = findViewById(R.id.btnBgEndColor);
        btnSwapBgGradient = findViewById(R.id.btnSwapBgGradient);

        btnPickSolidColor = findViewById(R.id.btnPickSolidColor);
        tvPhotoStatus = findViewById(R.id.tvPhotoStatus);
        inputUnsplashQuery = findViewById(R.id.inputUnsplashQuery);
        recyclerUnsplash = findViewById(R.id.recyclerUnsplash);
        tvVideoStatus = findViewById(R.id.tvVideoStatus);
        btnPlayPauseVideo = findViewById(R.id.btnPlayPauseVideo);
        switchRestartVideoOnWake = findViewById(R.id.switchRestartVideoOnWake);

        tvBgDimValue = findViewById(R.id.tvBgDimValue);
        sliderBgDim = findViewById(R.id.sliderBgDim);
        layoutBlurControls = findViewById(R.id.layoutBlurControls);
        tvBgBlurValue = findViewById(R.id.tvBgBlurValue);
        sliderBgBlur = findViewById(R.id.sliderBgBlur);

        // Settings tab
        tvHardwareRefreshBadge = findViewById(R.id.tvHardwareRefreshBadge);
        btnFpsAuto = findViewById(R.id.btnFpsAuto);
        btnFps60 = findViewById(R.id.btnFps60);
        btnFps90 = findViewById(R.id.btnFps90);
        btnFps120 = findViewById(R.id.btnFps120);
        btnFps144 = findViewById(R.id.btnFps144);
        switchAdaptiveRefresh = findViewById(R.id.switchAdaptiveRefresh);
        switchParallax = findViewById(R.id.switchParallax);
        switchAutoCheckUpdates = findViewById(R.id.switchAutoCheckUpdates);
        tvSystemWallpaperState = findViewById(R.id.tvSystemWallpaperState);
        tvCacheSizeStatus = findViewById(R.id.tvCacheSizeStatus);
        tvAppVersion = findViewById(R.id.tvAppVersion);
    }

    private void setupInsetsAndBackNavigation() {
        View rootMain = findViewById(R.id.rootMainLayout);
        View topBar = findViewById(R.id.topHeaderBar);
        final int topBarBaseTop = topBar.getPaddingTop();
        final int bottomNavBaseBottom = bottomNavigation.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(rootMain, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            topBar.setPadding(
                    topBar.getPaddingLeft(),
                    topBarBaseTop + bars.top,
                    topBar.getPaddingRight(),
                    topBar.getPaddingBottom());
            bottomNavigation.setPadding(
                    bottomNavigation.getPaddingLeft(),
                    bottomNavigation.getPaddingTop(),
                    bottomNavigation.getPaddingRight(),
                    bottomNavBaseBottom + bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (currentTabId != R.id.nav_counters) {
                    bottomNavigation.setSelectedItemId(R.id.nav_counters);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        btnApplyWallpaper.setOnClickListener(v -> applyLiveWallpaper());
    }

    private void setupBottomNavigation() {
        bottomNavigation.setOnItemSelectedListener(item -> {
            switchTab(item.getItemId());
            return true;
        });
    }

    private int tabIndexForId(int id) {
        if (id == R.id.nav_studio) return 1;
        if (id == R.id.nav_settings) return 2;
        return 0;
    }

    private View containerForTab(int id) {
        if (id == R.id.nav_studio) return containerStudio;
        if (id == R.id.nav_settings) return containerSettings;
        return containerCounters;
    }

    private void switchTab(int itemId) {
        if (currentTabId == itemId) {
            return;
        }
        int prevIndex = tabIndexForId(currentTabId);
        int nextIndex = tabIndexForId(itemId);
        View outgoing = containerForTab(currentTabId);
        View incoming = containerForTab(itemId);
        currentTabId = itemId;

        if (outgoing != null) {
            outgoing.animate().cancel();
            outgoing.setVisibility(View.GONE);
            outgoing.setAlpha(1f);
            outgoing.setTranslationX(0f);
        }

        if (incoming != null) {
            incoming.animate().cancel();
            float slidePx = 22f * getResources().getDisplayMetrics().density * (nextIndex > prevIndex ? 1f : -1f);
            incoming.setAlpha(0f);
            incoming.setTranslationX(slidePx);
            incoming.setVisibility(View.VISIBLE);
            incoming.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(220L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();
        }

        if (itemId == R.id.nav_studio) {
            syncStudioPreviewSurface();
        } else {
            studioMotionView.setRunning(false);
            pausePreviewVideo();
        }

        if (itemId == R.id.nav_settings) {
            refreshSettingsUi();
        }
    }

    // ---------------------------------------------------------
    // TAB 1: COUNTERS
    // ---------------------------------------------------------
    private void setupCountersTab() {
        recyclerCounters.setLayoutManager(new LinearLayoutManager(this));
        counterAdapter = new CounterAdapter(new CounterAdapter.OnCounterActionListener() {
            @Override
            public void onEdit(CounterModel counter) {
                CounterEditorDialog.show(MainActivity.this, counter, draftConfig,
                        saved -> counterRepo.saveCounter(saved));
            }

            @Override
            public void onDelete(CounterModel counter) {
                new MaterialAlertDialogBuilder(MainActivity.this, R.style.ThemeOverlay_DayDrift_AlertDialog)
                        .setTitle("Delete Counter")
                        .setMessage("Remove \"" + counter.title + "\" from your counters list?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete", (d, w) -> counterRepo.deleteCounter(counter.id))
                        .show();
            }

            @Override
            public void onToggleHomeWallpaper(CounterModel counter) {
                counterRepo.toggleWallpaperCounterForScreen(counter.id, WallpaperRepository.TARGET_HOME);
            }

            @Override
            public void onToggleLockWallpaper(CounterModel counter) {
                counterRepo.toggleWallpaperCounterForScreen(counter.id, WallpaperRepository.TARGET_LOCK);
            }

            @Override
            public void onToggleEnabled(CounterModel counter, boolean enabled) {
                counterRepo.setCounterEnabled(counter.id, enabled);
            }
        });
        recyclerCounters.setAdapter(counterAdapter);

        ExtendedFloatingActionButton fabNew = findViewById(R.id.fabNewCounter);
        fabNew.setOnClickListener(v -> CounterEditorDialog.show(MainActivity.this, null, draftConfig,
                saved -> {
                    List<CounterModel> existing = counterRepo.getAllCounters();
                    for (CounterModel other : existing) {
                        if (other.isEnabled && Math.abs(other.yOffset - saved.yOffset) < 0.08f
                                && Math.abs(other.xOffset - saved.xOffset) < 0.08f) {
                            saved.yOffset = other.yOffset < 0.5f ? 0.65f : 0.28f;
                            break;
                        }
                    }
                    counterRepo.saveCounter(saved);
                }));

        findViewById(R.id.btnOpenStudioFromCounters)
                .setOnClickListener(v -> bottomNavigation.setSelectedItemId(R.id.nav_studio));
    }

    private void refreshCountersList() {
        List<CounterModel> list = counterRepo.getAllCounters();
        counterAdapter.submitList(list);
        boolean isEmpty = list.isEmpty();
        recyclerCounters.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        emptyCountersState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------
    // TAB 2: WALLPAPER STUDIO
    // ---------------------------------------------------------
    private void setupStudioTab() {
        // Preview controls
        studioPreviewView.setInteractive(!isPreviewTouchLocked);
        studioPreviewView.setOnTransformChangeListener((x, y, scale, rot) -> {
            CounterModel active = studioPreviewView.getSelectedCounter();
            if (active == null) {
                active = counterRepo.getActiveWallpaperCounterForScreen(activeStudioTarget);
            }
            if (active != null) {
                CounterModel real = null;
                for (CounterModel c : counterRepo.getAllCounters()) {
                    if (c.id.equals(active.id)) {
                        real = CounterModel.fromJsonObject(c.toJsonObject());
                        break;
                    }
                }
                if (real != null) {
                    real.xOffset = x;
                    real.yOffset = y;
                    real.scale = scale;
                    real.rotation = rot;
                    pendingTransformSave = real;
                    mainHandler.removeCallbacks(debouncedSaveTransform);
                    mainHandler.postDelayed(debouncedSaveTransform, 250L);
                }
            }
        });

        btnStudioTargetHome.setOnClickListener(v -> switchStudioTarget(WallpaperRepository.TARGET_HOME));
        btnStudioTargetLock.setOnClickListener(v -> switchStudioTarget(WallpaperRepository.TARGET_LOCK));
        if (btnSyncScreenWallpaper != null) {
            btnSyncScreenWallpaper.setOnClickListener(v -> showSyncScreenDialog());
        }

        btnToggleTouchLock.setOnClickListener(v -> {
            isPreviewTouchLocked = !isPreviewTouchLocked;
            updateTouchLockUi();
        });
        updateTouchLockUi();

        findViewById(R.id.btnEnlargePreview).setOnClickListener(v -> openEnlargedPreview());

        findViewById(R.id.btnSaveChanges).setOnClickListener(v -> {
            saveBothStudioDrafts();
            Toast.makeText(this, "Wallpaper configurations saved", Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.btnDiscardChanges).setOnClickListener(v -> {
            homeDraftConfig = wallpaperRepo.getConfigSnapshot(WallpaperRepository.TARGET_HOME);
            lockDraftConfig = wallpaperRepo.getConfigSnapshot(WallpaperRepository.TARGET_LOCK);
            draftConfig = WallpaperRepository.isLockTarget(activeStudioTarget) ? lockDraftConfig : homeDraftConfig;
            currentVideoPathLoaded = null;
            isUnsplashSubMode = false;
            bindStudioFromConfig();
            Toast.makeText(this, "Draft edits discarded", Toast.LENGTH_SHORT).show();
        });

        switchStudioMasterShowCounters.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isBindingUi)
                return;
            draftConfig.showCountersOnWallpaper = isChecked;
            updateMasterCounterStatusText(isChecked);
            syncStudioPreviewSurface();
            updateUnsavedBarVisibility();
        });

        // Source Mode Buttons
        btnModeMotion.setOnClickListener(v -> selectSourceMode(WallpaperConfig.TYPE_MOTION, false));
        btnModeGradient.setOnClickListener(v -> selectSourceMode(WallpaperConfig.TYPE_GRADIENT, false));
        btnModeSolid.setOnClickListener(v -> selectSourceMode(WallpaperConfig.TYPE_SOLID, false));
        btnModePhoto.setOnClickListener(v -> selectSourceMode(WallpaperConfig.TYPE_IMAGE, false));
        btnModeUnsplash.setOnClickListener(v -> selectSourceMode(WallpaperConfig.TYPE_IMAGE, true));
        btnModeVideo.setOnClickListener(v -> selectSourceMode(WallpaperConfig.TYPE_VIDEO, false));

        // Motion Shaders
        setupMotionSceneButton(sceneAurora, WallpaperConfig.SCENE_AURORA);
        setupMotionSceneButton(sceneLiquid, WallpaperConfig.SCENE_LIQUID);
        setupMotionSceneButton(sceneStarfield, WallpaperConfig.SCENE_STARFIELD);
        setupMotionSceneButton(sceneNeonWave, WallpaperConfig.SCENE_NEON_WAVE);
        setupMotionSceneButton(scenePrismOrbit, WallpaperConfig.SCENE_PRISM_ORBIT);

        sliderMotionSpeed.addOnChangeListener((slider, value, fromUser) -> {
            if (!fromUser || isBindingUi)
                return;
            draftConfig.motionSpeed = value;
            tvMotionSpeedVal.setText(String.format(Locale.US, "%.2fx", value));
            syncStudioPreviewSurface();
            updateUnsavedBarVisibility();
        });

        btnMotionPrimaryColor.setOnClickListener(
                v -> ColorPickerDialog.show(this, "Shader Primary Color", draftConfig.motionPrimaryColor, color -> {
                    draftConfig.motionPrimaryColor = color;
                    applyColorSwatch(btnMotionPrimaryColor, color, "Primary");
                    syncStudioPreviewSurface();
                    updateUnsavedBarVisibility();
                }));

        btnMotionAccentColor.setOnClickListener(
                v -> ColorPickerDialog.show(this, "Shader Accent Color", draftConfig.motionAccentColor, color -> {
                    draftConfig.motionAccentColor = color;
                    applyColorSwatch(btnMotionAccentColor, color, "Accent");
                    syncStudioPreviewSurface();
                    updateUnsavedBarVisibility();
                }));

        // Gradient Controls
        btnGradLinear.setOnClickListener(v -> setGradientType(GradientConfig.TYPE_LINEAR));
        btnGradRadial.setOnClickListener(v -> setGradientType(GradientConfig.TYPE_RADIAL));
        btnGradSweep.setOnClickListener(v -> setGradientType(GradientConfig.TYPE_SWEEP));

        sliderBgAngle.addOnChangeListener((slider, value, fromUser) -> {
            if (!fromUser || isBindingUi)
                return;
            setGradientAngle(Math.round(value));
        });

        setupAngleChip(chipAngle0, 0);
        setupAngleChip(chipAngle45, 45);
        setupAngleChip(chipAngle90, 90);
        setupAngleChip(chipAngle135, 135);
        setupAngleChip(chipAngle180, 180);
        setupAngleChip(chipAngle270, 270);

        btnBgStartColor.setOnClickListener(v -> {
            GradientConfig gc = ensureGradientConfig();
            ColorPickerDialog.show(this, "Gradient Start Color", gc.startColor, color -> {
                gc.startColor = color;
                applyColorSwatch(btnBgStartColor, color, "Start");
                syncStudioPreviewSurface();
                updateUnsavedBarVisibility();
            });
        });

        btnBgEndColor.setOnClickListener(v -> {
            GradientConfig gc = ensureGradientConfig();
            ColorPickerDialog.show(this, "Gradient End Color", gc.endColor, color -> {
                gc.endColor = color;
                applyColorSwatch(btnBgEndColor, color, "End");
                syncStudioPreviewSurface();
                updateUnsavedBarVisibility();
            });
        });

        btnSwapBgGradient.setOnClickListener(v -> {
            GradientConfig gc = ensureGradientConfig();
            int tmp = gc.startColor;
            gc.startColor = gc.endColor;
            gc.endColor = tmp;
            applyColorSwatch(btnBgStartColor, gc.startColor, "Start");
            applyColorSwatch(btnBgEndColor, gc.endColor, "End");
            syncStudioPreviewSurface();
            updateUnsavedBarVisibility();
        });

        setupGradientPreset(R.id.presetCyberpunk, "#0F0C29", "#302B63", 135);
        setupGradientPreset(R.id.presetSunset, "#2E1038", "#FF512F", 135);
        setupGradientPreset(R.id.presetEmerald, "#022C22", "#10B981", 135);
        setupGradientPreset(R.id.presetObsidian, "#080A0F", "#1E293B", 180);
        setupGradientPreset(R.id.presetAurora, "#042F2E", "#22D3EE", 45);
        setupGradientPreset(R.id.presetCosmic, "#1E1B4B", "#7C3AED", 135);
        setupGradientPreset(R.id.presetVampire, "#2B0810", "#991B1B", 180);
        setupGradientPreset(R.id.presetNordic, "#0F172A", "#38BDF8", 90);
        setupGradientPreset(R.id.presetSolar, "#1A1205", "#F59E0B", 135);
        setupGradientPreset(R.id.presetMidnight, "#090D16", "#2563EB", 135);

        // Solid Controls
        findViewById(R.id.btnQuickAmoled).setOnClickListener(v -> setSolidColor(Color.BLACK));
        findViewById(R.id.btnQuickObsidian).setOnClickListener(v -> setSolidColor(Color.parseColor("#080A0F")));
        btnPickSolidColor.setOnClickListener(v -> ColorPickerDialog.show(this, "Solid Background Color",
                draftConfig.solidColor, this::setSolidColor));

        // Photo Picker
        findViewById(R.id.btnPickPhoto)
                .setOnClickListener(v -> pickImageLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build()));

        // Unsplash Search
        recyclerUnsplash.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        unsplashAdapter = new UnsplashAdapter(this::downloadUnsplashWallpaper);
        recyclerUnsplash.setAdapter(unsplashAdapter);

        findViewById(R.id.btnSearchUnsplash).setOnClickListener(v -> triggerUnsplashSearch());
        inputUnsplashQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                triggerUnsplashSearch();
                return true;
            }
            return false;
        });

        // Video Controls & Texture Listener
        findViewById(R.id.btnPickVideo)
                .setOnClickListener(v -> pickVideoLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.VideoOnly.INSTANCE)
                        .build()));

        btnPlayPauseVideo.setOnClickListener(v -> {
            isPreviewVideoPaused = !isPreviewVideoPaused;
            if (previewMediaPlayer != null) {
                try {
                    if (isPreviewVideoPaused && previewMediaPlayer.isPlaying()) {
                        previewMediaPlayer.pause();
                    } else if (!isPreviewVideoPaused) {
                        previewMediaPlayer.start();
                    }
                } catch (Exception ignored) {
                }
            }
            updateVideoPlayPauseUi();
        });

        switchRestartVideoOnWake.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isBindingUi)
                return;
            draftConfig.restartVideoOnScreenOn = isChecked;
            updateUnsavedBarVisibility();
        });

        studioVideoTextureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
                if (previewVideoSurface != null)
                    previewVideoSurface.release();
                previewVideoSurface = new Surface(surface);
                if (currentTabId == R.id.nav_studio && WallpaperConfig.TYPE_VIDEO.equals(draftConfig.backgroundType)) {
                    startPreviewVideoPlayer();
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
                applyVideoCenterCropTransform();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
                releasePreviewVideoPlayer();
                if (previewVideoSurface != null) {
                    previewVideoSurface.release();
                    previewVideoSurface = null;
                }
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
            }
        });

        // Finishing Effects (Dim & Blur)
        sliderBgDim.addOnChangeListener((slider, value, fromUser) -> {
            if (!fromUser || isBindingUi)
                return;
            draftConfig.dimPercent = Math.round(value);
            tvBgDimValue.setText(draftConfig.dimPercent + "%");
            syncStudioPreviewSurface();
            updateUnsavedBarVisibility();
        });

        sliderBgBlur.addOnChangeListener((slider, value, fromUser) -> {
            if (!fromUser || isBindingUi)
                return;
            draftConfig.blurRadius = Math.round(value);
            tvBgBlurValue.setText(draftConfig.blurRadius == 0 ? "0 (Sharp)" : String.valueOf(draftConfig.blurRadius));
            syncStudioPreviewSurface();
            updateUnsavedBarVisibility();
        });
    }

    private void selectSourceMode(String type, boolean unsplashPanel) {
        if (studioLayoutRoot != null) {
            AutoTransition t = new AutoTransition();
            t.setDuration(180L);
            t.setInterpolator(new FastOutSlowInInterpolator());
            TransitionManager.beginDelayedTransition(studioLayoutRoot, t);
        }
        draftConfig.backgroundType = type;
        isUnsplashSubMode = unsplashPanel;
        bindStudioFromConfig();
        updateUnsavedBarVisibility();
    }

    private void setupMotionSceneButton(MaterialButton btn, String sceneId) {
        btn.setOnClickListener(v -> {
            draftConfig.motionScene = sceneId;
            updateMotionSceneButtons();
            syncStudioPreviewSurface();
            updateUnsavedBarVisibility();
        });
    }

    private void setupAngleChip(MaterialButton chip, int angle) {
        chip.setOnClickListener(v -> setGradientAngle(angle));
    }

    private void setupGradientPreset(int buttonId, String startHex, String endHex, int angle) {
        findViewById(buttonId).setOnClickListener(v -> {
            GradientConfig gc = ensureGradientConfig();
            gc.startColor = Color.parseColor(startHex);
            gc.endColor = Color.parseColor(endHex);
            gc.angle = angle;
            bindGradientControls();
            syncStudioPreviewSurface();
            updateUnsavedBarVisibility();
        });
    }

    private GradientConfig ensureGradientConfig() {
        if (draftConfig.gradientConfig == null) {
            draftConfig.gradientConfig = new GradientConfig(
                    true, GradientConfig.TYPE_LINEAR, 135,
                    Color.parseColor("#080A0F"), Color.parseColor("#182238"));
        }
        return draftConfig.gradientConfig;
    }

    private void setGradientType(String type) {
        GradientConfig gc = ensureGradientConfig();
        gc.type = type;
        bindGradientControls();
        syncStudioPreviewSurface();
        updateUnsavedBarVisibility();
    }

    private void setGradientAngle(int angle) {
        GradientConfig gc = ensureGradientConfig();
        gc.angle = Math.max(0, Math.min(360, angle));
        bindGradientControls();
        syncStudioPreviewSurface();
        updateUnsavedBarVisibility();
    }

    private void setSolidColor(int color) {
        draftConfig.solidColor = color;
        applyColorSwatch(btnPickSolidColor, color, "Custom Color");
        syncStudioPreviewSurface();
        updateUnsavedBarVisibility();
    }

    private void triggerUnsplashSearch() {
        String raw = inputUnsplashQuery.getText() != null ? inputUnsplashQuery.getText().toString().trim() : "";
        final String searchQuery = raw.isEmpty() ? "minimalist dark abstract" : raw;
        Toast.makeText(this, "Searching Unsplash...", Toast.LENGTH_SHORT).show();
        unsplashService.searchPhotos(searchQuery, new UnsplashService.SearchCallback() {
            @Override
            public void onSuccess(List<UnsplashService.PhotoItem> photos) {
                mainHandler.post(() -> {
                    if (photos.isEmpty()) {
                        Toast.makeText(MainActivity.this, "No photos matched \"" + searchQuery + "\"",
                                Toast.LENGTH_SHORT).show();
                    }
                    unsplashAdapter.setItems(photos);
                });
            }

            @Override
            public void onError(String error) {
                mainHandler.post(() -> Toast
                        .makeText(MainActivity.this, "Search unavailable: " + error, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void downloadUnsplashWallpaper(UnsplashService.PhotoItem item) {
        Toast.makeText(this, "Downloading high-res wallpaper...", Toast.LENGTH_SHORT).show();
        unsplashService.downloadPhoto(this, item, new UnsplashService.DownloadCallback() {
            @Override
            public void onSuccess(String localFilePath) {
                mainHandler.post(() -> {
                    draftConfig.backgroundType = WallpaperConfig.TYPE_IMAGE;
                    draftConfig.imageUri = localFilePath;
                    isUnsplashSubMode = true;
                    bindStudioFromConfig();
                    updateUnsavedBarVisibility();
                    Toast.makeText(MainActivity.this, "Wallpaper ready in preview", Toast.LENGTH_SHORT).show();
                });
            }

            @Override
            public void onError(String error) {
                mainHandler.post(() -> Toast
                        .makeText(MainActivity.this, "Download failed: " + error, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void importPickedPhoto(@NonNull Uri uri) {
        tvPhotoStatus.setText("Importing photo...");
        bgExecutor.execute(() -> {
            File dir = new File(getFilesDir(), "wallpapers");
            if (!dir.exists())
                dir.mkdirs();
            File dest = new File(dir, "photo_" + System.currentTimeMillis() + ".jpg");
            boolean ok = copyUriToFile(uri, dest);
            mainHandler.post(() -> {
                if (ok) {
                    draftConfig.backgroundType = WallpaperConfig.TYPE_IMAGE;
                    draftConfig.imageUri = dest.getAbsolutePath();
                    isUnsplashSubMode = false;
                    bindStudioFromConfig();
                    updateUnsavedBarVisibility();
                } else {
                    tvPhotoStatus.setText("Failed to read photo");
                    Toast.makeText(this, "Could not import selected photo", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void importPickedVideo(@NonNull Uri uri) {
        tvVideoStatus.setText("Processing high-fps video...");
        bgExecutor.execute(() -> {
            File dir = new File(getFilesDir(), "wallpapers");
            if (!dir.exists())
                dir.mkdirs();
            File rawDest = new File(dir, "raw_vid_" + System.currentTimeMillis() + ".mp4");
            if (!copyUriToFile(uri, rawDest)) {
                mainHandler.post(() -> Toast.makeText(this, "Could not read video file", Toast.LENGTH_SHORT).show());
                return;
            }

            String finalPath = rawDest.getAbsolutePath();
            if (VideoSanitizer.needsSanitization(finalPath)) {
                String cleanPath = VideoSanitizer.sanitizeVideo(MainActivity.this, finalPath);
                if (cleanPath != null && !cleanPath.equals(finalPath)) {
                    rawDest.delete();
                    finalPath = cleanPath;
                }
            }

            VideoSanitizer.VideoMetadata meta = VideoSanitizer.probeVideo(finalPath);
            final String resolvedPath = finalPath;
            mainHandler.post(() -> {
                draftConfig.backgroundType = WallpaperConfig.TYPE_VIDEO;
                draftConfig.videoUri = resolvedPath;
                isUnsplashSubMode = false;
                isPreviewVideoPaused = false;
                currentVideoPathLoaded = null;
                bindStudioFromConfig();
                updateUnsavedBarVisibility();
                if (meta != null && meta.width > 0) {
                    tvVideoStatus.setText(String.format(Locale.US, "%d×%d • %.0f fps • Silent",
                            meta.width, meta.height, meta.fps));
                }
            });
        });
    }

    private boolean copyUriToFile(Uri uri, File dest) {
        try (InputStream in = getContentResolver().openInputStream(uri);
                FileOutputStream out = new FileOutputStream(dest)) {
            if (in == null)
                return false;
            byte[] buf = new byte[16384];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
            out.flush();
            return dest.exists() && dest.length() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private void bindStudioFromConfig() {
        if (homeDraftConfig == null)
            homeDraftConfig = wallpaperRepo.getConfigSnapshot(WallpaperRepository.TARGET_HOME);
        if (lockDraftConfig == null)
            lockDraftConfig = wallpaperRepo.getConfigSnapshot(WallpaperRepository.TARGET_LOCK);
        boolean isLockTarget = WallpaperRepository.isLockTarget(activeStudioTarget);
        draftConfig = isLockTarget ? lockDraftConfig : homeDraftConfig;

        styleSelectableButton(btnStudioTargetHome, !isLockTarget);
        styleSelectableButton(btnStudioTargetLock, isLockTarget);

        isBindingUi = true;
        try {
            // Master counter switch
            switchStudioMasterShowCounters.setChecked(draftConfig.showCountersOnWallpaper);
            updateMasterCounterStatusText(draftConfig.showCountersOnWallpaper);

            String type = draftConfig.backgroundType != null ? draftConfig.backgroundType : WallpaperConfig.TYPE_MOTION;

            // Source mode pills & panels
            styleSelectableButton(btnModeMotion, WallpaperConfig.TYPE_MOTION.equals(type));
            styleSelectableButton(btnModeGradient, WallpaperConfig.TYPE_GRADIENT.equals(type));
            styleSelectableButton(btnModeSolid, WallpaperConfig.TYPE_SOLID.equals(type));
            styleSelectableButton(btnModePhoto, WallpaperConfig.TYPE_IMAGE.equals(type) && !isUnsplashSubMode);
            styleSelectableButton(btnModeUnsplash, WallpaperConfig.TYPE_IMAGE.equals(type) && isUnsplashSubMode);
            styleSelectableButton(btnModeVideo, WallpaperConfig.TYPE_VIDEO.equals(type));

            panelMotionControls.setVisibility(WallpaperConfig.TYPE_MOTION.equals(type) ? View.VISIBLE : View.GONE);
            panelGradientControls.setVisibility(WallpaperConfig.TYPE_GRADIENT.equals(type) ? View.VISIBLE : View.GONE);
            panelSolidControls.setVisibility(WallpaperConfig.TYPE_SOLID.equals(type) ? View.VISIBLE : View.GONE);
            panelPhotoControls.setVisibility(
                    (WallpaperConfig.TYPE_IMAGE.equals(type) && !isUnsplashSubMode) ? View.VISIBLE : View.GONE);
            panelUnsplash.setVisibility(
                    (WallpaperConfig.TYPE_IMAGE.equals(type) && isUnsplashSubMode) ? View.VISIBLE : View.GONE);
            panelVideo.setVisibility(WallpaperConfig.TYPE_VIDEO.equals(type) ? View.VISIBLE : View.GONE);

            // Motion shader bindings
            updateMotionSceneButtons();
            float snappedSpeed = snapToStep(draftConfig.motionSpeed, 0.25f, 2.0f, 0.25f);
            draftConfig.motionSpeed = snappedSpeed;
            sliderMotionSpeed.setValue(snappedSpeed);
            tvMotionSpeedVal.setText(String.format(Locale.US, "%.2fx", snappedSpeed));
            applyColorSwatch(btnMotionPrimaryColor, draftConfig.motionPrimaryColor, "Primary");
            applyColorSwatch(btnMotionAccentColor, draftConfig.motionAccentColor, "Accent");

            // Gradient bindings
            bindGradientControls();

            // Solid bindings
            applyColorSwatch(btnPickSolidColor, draftConfig.solidColor, "Custom Color");

            // Photo status
            if (draftConfig.imageUri != null && new File(draftConfig.imageUri).exists()) {
                tvPhotoStatus.setText("Active: " + new File(draftConfig.imageUri).getName());
            } else {
                tvPhotoStatus.setText("No photo selected");
            }

            // Video status
            if (draftConfig.videoUri != null && new File(draftConfig.videoUri).exists()) {
                VideoSanitizer.VideoMetadata meta = VideoSanitizer.probeVideo(draftConfig.videoUri);
                tvVideoStatus.setText(meta != null && meta.width > 0
                        ? String.format(Locale.US, "%d×%d • %.0f fps • Ready", meta.width, meta.height, meta.fps)
                        : "Active: " + new File(draftConfig.videoUri).getName());
            } else {
                tvVideoStatus.setText("Supports 60fps & 120fps MP4 loops");
            }
            switchRestartVideoOnWake.setChecked(draftConfig.restartVideoOnScreenOn);
            updateVideoPlayPauseUi();

            // Finishing Dim & Blur
            float snappedDim = snapToStep(draftConfig.dimPercent, 0f, 80f, 5f);
            draftConfig.dimPercent = Math.round(snappedDim);
            sliderBgDim.setValue(snappedDim);
            tvBgDimValue.setText(draftConfig.dimPercent + "%");

            boolean showBlur = WallpaperConfig.TYPE_IMAGE.equals(type);
            layoutBlurControls.setVisibility(showBlur ? View.VISIBLE : View.GONE);
            float snappedBlur = snapToStep(draftConfig.blurRadius, 0f, 25f, 1f);
            draftConfig.blurRadius = Math.round(snappedBlur);
            sliderBgBlur.setValue(snappedBlur);
            tvBgBlurValue.setText(draftConfig.blurRadius == 0 ? "0 (Sharp)" : String.valueOf(draftConfig.blurRadius));
        } finally {
            isBindingUi = false;
        }

        syncStudioPreviewSurface();
        updateUnsavedBarVisibility();
    }

    private void updateMotionSceneButtons() {
        String scene = draftConfig.motionScene != null ? draftConfig.motionScene : WallpaperConfig.SCENE_AURORA;
        styleSelectableButton(sceneAurora, WallpaperConfig.SCENE_AURORA.equals(scene));
        styleSelectableButton(sceneLiquid, WallpaperConfig.SCENE_LIQUID.equals(scene));
        styleSelectableButton(sceneStarfield, WallpaperConfig.SCENE_STARFIELD.equals(scene));
        styleSelectableButton(sceneNeonWave, WallpaperConfig.SCENE_NEON_WAVE.equals(scene));
        styleSelectableButton(scenePrismOrbit, WallpaperConfig.SCENE_PRISM_ORBIT.equals(scene));
    }

    private void bindGradientControls() {
        GradientConfig gc = ensureGradientConfig();
        String gType = gc.type != null ? gc.type : GradientConfig.TYPE_LINEAR;
        styleSelectableButton(btnGradLinear, GradientConfig.TYPE_LINEAR.equals(gType));
        styleSelectableButton(btnGradRadial, GradientConfig.TYPE_RADIAL.equals(gType));
        styleSelectableButton(btnGradSweep, GradientConfig.TYPE_SWEEP.equals(gType));

        layoutGradAngleGroup.setVisibility(GradientConfig.TYPE_RADIAL.equals(gType) ? View.GONE : View.VISIBLE);

        float snappedAngle = snapToStep(gc.angle, 0f, 360f, 15f);
        gc.angle = Math.round(snappedAngle);
        boolean prevBind = isBindingUi;
        isBindingUi = true;
        sliderBgAngle.setValue(snappedAngle);
        isBindingUi = prevBind;
        tvBgAngle.setText(gc.angle + "°");

        styleAngleChip(chipAngle0, gc.angle == 0);
        styleAngleChip(chipAngle45, gc.angle == 45);
        styleAngleChip(chipAngle90, gc.angle == 90);
        styleAngleChip(chipAngle135, gc.angle == 135);
        styleAngleChip(chipAngle180, gc.angle == 180);
        styleAngleChip(chipAngle270, gc.angle == 270);

        applyColorSwatch(btnBgStartColor, gc.startColor, "Start");
        applyColorSwatch(btnBgEndColor, gc.endColor, "End");
    }

    private void syncStudioPreviewSurface() {
        List<CounterModel> activeCounters = counterRepo.getActiveWallpaperCountersForScreen(activeStudioTarget);
        studioPreviewView.setConfig(draftConfig, activeCounters);

        String type = draftConfig.backgroundType != null ? draftConfig.backgroundType : WallpaperConfig.TYPE_MOTION;
        boolean isMotion = WallpaperConfig.TYPE_MOTION.equals(type);
        boolean isVideo = WallpaperConfig.TYPE_VIDEO.equals(type);
        boolean canPlay = isActivityResumed && hasWindowFocus() && currentTabId == R.id.nav_studio;

        studioMotionView.setVisibility(isMotion ? View.VISIBLE : View.GONE);
        if (isMotion) {
            studioMotionView.setConfig(draftConfig);
            studioMotionView.setRunning(canPlay);
        } else {
            studioMotionView.setRunning(false);
        }

        studioVideoTextureView.setVisibility(isVideo ? View.VISIBLE : View.GONE);
        if (isVideo && canPlay) {
            startPreviewVideoPlayer();
        } else {
            pausePreviewVideo();
        }
    }

    private void startPreviewVideoPlayer() {
        if (previewVideoSurface == null || draftConfig.videoUri == null)
            return;
        File f = new File(draftConfig.videoUri);
        if (!f.exists())
            return;

        if (previewMediaPlayer != null && draftConfig.videoUri.equals(currentVideoPathLoaded)) {
            if (!isPreviewVideoPaused && !previewMediaPlayer.isPlaying()) {
                try {
                    previewMediaPlayer.start();
                } catch (Exception ignored) {
                }
            }
            return;
        }

        releasePreviewVideoPlayer();
        try {
            currentVideoPathLoaded = draftConfig.videoUri;
            previewMediaPlayer = new MediaPlayer();
            previewMediaPlayer.setDataSource(draftConfig.videoUri);
            previewMediaPlayer.setSurface(previewVideoSurface);
            previewMediaPlayer.setLooping(true);
            previewMediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN)
                    .build());
            previewMediaPlayer.setVolume(0f, 0f);
            previewMediaPlayer.setOnPreparedListener(mp -> {
                applyVideoCenterCropTransform();
                VideoSanitizer.VideoMetadata meta = VideoSanitizer.probeVideo(draftConfig.videoUri);
                float fps = RefreshRateHelper.resolveTargetFps(this, draftConfig, meta != null ? meta.fps : 60f);
                RefreshRateHelper.applySurfaceFrameRate(previewVideoSurface, fps, true);
                if (!isPreviewVideoPaused && isActivityResumed && hasWindowFocus()
                        && currentTabId == R.id.nav_studio) {
                    mp.start();
                }
            });
            previewMediaPlayer.setOnErrorListener((mp, what, extra) -> true);
            previewMediaPlayer.prepareAsync();
        } catch (Exception ignored) {
        }
    }

    private void pausePreviewVideo() {
        if (previewMediaPlayer != null) {
            try {
                if (previewMediaPlayer.isPlaying()) {
                    previewMediaPlayer.pause();
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void releasePreviewVideoPlayer() {
        currentVideoPathLoaded = null;
        if (previewMediaPlayer != null) {
            try {
                previewMediaPlayer.stop();
            } catch (Exception ignored) {
            }
            try {
                previewMediaPlayer.reset();
            } catch (Exception ignored) {
            }
            try {
                previewMediaPlayer.release();
            } catch (Exception ignored) {
            }
            previewMediaPlayer = null;
        }
    }

    private void applyVideoCenterCropTransform() {
        if (previewMediaPlayer == null || studioVideoTextureView == null)
            return;
        int viewW = studioVideoTextureView.getWidth();
        int viewH = studioVideoTextureView.getHeight();
        int videoW = previewMediaPlayer.getVideoWidth();
        int videoH = previewMediaPlayer.getVideoHeight();
        if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0)
            return;

        float viewRatio = (float) viewW / (float) viewH;
        float videoRatio = (float) videoW / (float) videoH;
        float sx = 1f;
        float sy = 1f;
        if (videoRatio > viewRatio) {
            sx = videoRatio / viewRatio;
        } else {
            sy = viewRatio / videoRatio;
        }
        Matrix matrix = new Matrix();
        matrix.setScale(sx, sy, viewW / 2f, viewH / 2f);
        studioVideoTextureView.setTransform(matrix);
    }

    private void updateTouchLockUi() {
        studioPreviewView.setInteractive(!isPreviewTouchLocked);
        if (isPreviewTouchLocked) {
            btnToggleTouchLock.setText("Locked");
            btnToggleTouchLock.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_lock));
            btnToggleTouchLock.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            btnToggleTouchLock
                    .setIconTint(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.text_secondary)));
            btnToggleTouchLock.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#CC10141E")));
        } else {
            btnToggleTouchLock.setText("Interactive");
            btnToggleTouchLock.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_unlock));
            btnToggleTouchLock.setTextColor(ContextCompat.getColor(this, R.color.primary));
            btnToggleTouchLock.setIconTint(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.primary)));
            btnToggleTouchLock.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#CC0F2922")));
        }
    }

    private void updateMasterCounterStatusText(boolean enabled) {
        tvStudioMasterCounterStatus.setText(enabled
                ? "Visible on live wallpaper"
                : "Hidden on wallpaper (background only)");
    }

    private void updateVideoPlayPauseUi() {
        if (isPreviewVideoPaused) {
            btnPlayPauseVideo.setText("Play");
            btnPlayPauseVideo.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_play));
        } else {
            btnPlayPauseVideo.setText("Pause");
            btnPlayPauseVideo.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_pause));
        }
    }

    private void switchStudioTarget(String target) {
        String normalized = WallpaperRepository.isLockTarget(target)
                ? WallpaperRepository.TARGET_LOCK
                : WallpaperRepository.TARGET_HOME;
        if (normalized.equals(activeStudioTarget)) {
            return;
        }
        activeStudioTarget = normalized;
        draftConfig = WallpaperRepository.isLockTarget(normalized) ? lockDraftConfig : homeDraftConfig;
        currentVideoPathLoaded = null;
        isUnsplashSubMode = false;
        bindStudioFromConfig();
    }

    private void showSyncScreenDialog() {
        String[] options = new String[] {
                "Copy Home Screen → Lock Screen",
                "Copy Lock Screen → Home Screen"
        };
        new MaterialAlertDialogBuilder(this, R.style.ThemeOverlay_DayDrift_AlertDialog)
                .setTitle("Copy Wallpaper Setup")
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        lockDraftConfig = homeDraftConfig.copy();
                        if (WallpaperRepository.isLockTarget(activeStudioTarget)) {
                            draftConfig = lockDraftConfig;
                        }
                        Toast.makeText(this, "Copied Home setup to Lock Screen draft", Toast.LENGTH_SHORT).show();
                    } else {
                        homeDraftConfig = lockDraftConfig.copy();
                        if (!WallpaperRepository.isLockTarget(activeStudioTarget)) {
                            draftConfig = homeDraftConfig;
                        }
                        Toast.makeText(this, "Copied Lock setup to Home Screen draft", Toast.LENGTH_SHORT).show();
                    }
                    currentVideoPathLoaded = null;
                    bindStudioFromConfig();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void saveBothStudioDrafts() {
        if (homeDraftConfig != null) {
            wallpaperRepo.saveConfig(WallpaperRepository.TARGET_HOME, homeDraftConfig);
        }
        if (lockDraftConfig != null) {
            wallpaperRepo.saveConfig(WallpaperRepository.TARGET_LOCK, lockDraftConfig);
        }
        updateUnsavedBarVisibility();
        refreshHeaderAndSummary();
    }

    private boolean hasUnsavedStudioChanges() {
        boolean homeChanged = homeDraftConfig != null
                && !homeDraftConfig.toJsonObject().toString()
                        .equals(wallpaperRepo.getConfig(WallpaperRepository.TARGET_HOME).toJsonObject().toString());
        boolean lockChanged = lockDraftConfig != null
                && !lockDraftConfig.toJsonObject().toString()
                        .equals(wallpaperRepo.getConfig(WallpaperRepository.TARGET_LOCK).toJsonObject().toString());
        return homeChanged || lockChanged;
    }

    private void updateUnsavedBarVisibility() {
        boolean visible = hasUnsavedStudioChanges();
        int targetVis = visible ? View.VISIBLE : View.GONE;
        if (barUnsavedChanges.getVisibility() != targetVis && studioLayoutRoot != null) {
            AutoTransition t = new AutoTransition();
            t.setDuration(160L);
            TransitionManager.beginDelayedTransition(studioLayoutRoot, t);
        }
        barUnsavedChanges.setVisibility(targetVis);
    }

    private void openEnlargedPreview() {
        Intent intent = new Intent(this, EnlargedPreviewActivity.class);
        intent.putExtra(EnlargedPreviewActivity.EXTRA_TARGET_SCREEN, activeStudioTarget);
        intent.putExtra(EnlargedPreviewActivity.EXTRA_CONFIG_JSON, draftConfig.toJsonObject().toString());
        CounterModel active = counterRepo.getActiveWallpaperCounterForScreen(activeStudioTarget);
        if (active != null) {
            intent.putExtra(EnlargedPreviewActivity.EXTRA_COUNTER_JSON, active.toJsonObject().toString());
        }
        ActivityOptions opts = ActivityOptions.makeCustomAnimation(this, R.anim.slide_in_right, R.anim.slide_out_left);
        startActivity(intent, opts.toBundle());
    }

    // ---------------------------------------------------------
    // TAB 3: SETTINGS
    // ---------------------------------------------------------
    private void setupSettingsTab() {
        btnFpsAuto.setOnClickListener(v -> updateFpsTarget(0));
        btnFps60.setOnClickListener(v -> updateFpsTarget(60));
        btnFps90.setOnClickListener(v -> updateFpsTarget(90));
        btnFps120.setOnClickListener(v -> updateFpsTarget(120));
        if (btnFps144 != null) {
            btnFps144.setOnClickListener(v -> updateFpsTarget(144));
        }

        switchAdaptiveRefresh.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isBindingUi)
                return;
            persistSettingsFlag(cfg -> cfg.adaptiveRefreshRate = isChecked);
        });

        switchParallax.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isBindingUi)
                return;
            persistSettingsFlag(cfg -> cfg.enableParallax = isChecked);
        });

        switchAutoCheckUpdates.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isBindingUi)
                return;
            persistSettingsFlag(cfg -> cfg.autoCheckUpdates = isChecked);
            if (isChecked) {
                maybeRequestNotificationPermission(true);
            }
        });

        findViewById(R.id.btnSettingsApplyWallpaper).setOnClickListener(v -> applyLiveWallpaper());
        findViewById(R.id.btnClearCache).setOnClickListener(v -> clearUnusedCacheFiles());
        findViewById(R.id.btnCheckUpdates).setOnClickListener(v -> {
            if (draftConfig.autoCheckUpdates) {
                maybeRequestNotificationPermission(true);
            }
            updateManager.checkForUpdates(this, true);
        });
    }

    private void maybeRequestNotificationPermission(boolean explicitAction) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        if (explicitAction && shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            new MaterialAlertDialogBuilder(this, R.style.ThemeOverlay_DayDrift_AlertDialog)
                    .setTitle("Enable Update Alerts")
                    .setMessage("Allow notifications so DayDrift can alert you when a new version is ready to install.")
                    .setNegativeButton("Not Now", null)
                    .setPositiveButton("Allow", (d, w) ->
                            requestNotificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS))
                    .show();
        } else {
            requestNotificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    private interface ConfigMutator {
        void apply(WallpaperConfig cfg);
    }

    private void persistSettingsFlag(ConfigMutator mutator) {
        WallpaperConfig savedHome = wallpaperRepo.getConfigSnapshot(WallpaperRepository.TARGET_HOME);
        WallpaperConfig savedLock = wallpaperRepo.getConfigSnapshot(WallpaperRepository.TARGET_LOCK);
        mutator.apply(savedHome);
        mutator.apply(savedLock);
        if (homeDraftConfig != null) mutator.apply(homeDraftConfig);
        if (lockDraftConfig != null) mutator.apply(lockDraftConfig);
        wallpaperRepo.saveConfig(WallpaperRepository.TARGET_HOME, savedHome);
        wallpaperRepo.saveConfig(WallpaperRepository.TARGET_LOCK, savedLock);
        refreshHeaderAndSummary();
    }

    private void updateFpsTarget(int fps) {
        persistSettingsFlag(cfg -> cfg.targetFps = fps);
        RefreshRateHelper.applyWindowPreferredRefreshRate(this, draftConfig);
        syncStudioPreviewSurface();
        refreshSettingsUi();
    }

    private void refreshSettingsUi() {
        WallpaperConfig cfg = wallpaperRepo.getConfigSnapshot();
        float maxHz = RefreshRateHelper.getMaxSupportedRefreshRate(this);
        float activeTarget = RefreshRateHelper.resolveTargetFps(this, cfg, 0f);
        tvHardwareRefreshBadge.setText(String.format(Locale.US, "Panel Max %.0f Hz (Target %.0f fps)", maxHz, activeTarget));

        isBindingUi = true;
        try {
            styleSelectableButton(btnFpsAuto, cfg.targetFps == 0);
            styleSelectableButton(btnFps60, cfg.targetFps == 60);
            styleSelectableButton(btnFps90, cfg.targetFps == 90);
            styleSelectableButton(btnFps120, cfg.targetFps == 120);
            if (btnFps144 != null) {
                btnFps144.setVisibility(maxHz >= 140f ? View.VISIBLE : View.GONE);
                styleSelectableButton(btnFps144, cfg.targetFps == 144);
            }

            btnFps90.setEnabled(maxHz >= 85f);
            btnFps120.setEnabled(maxHz >= 110f);
            btnFps90.setAlpha(maxHz >= 85f ? 1f : 0.45f);
            btnFps120.setAlpha(maxHz >= 110f ? 1f : 0.45f);

            switchAdaptiveRefresh.setChecked(cfg.adaptiveRefreshRate);
            switchParallax.setChecked(cfg.enableParallax);
            switchAutoCheckUpdates.setChecked(cfg.autoCheckUpdates);
        } finally {
            isBindingUi = false;
        }

        String activeDesc = getActiveWallpaperDescription();
        boolean active = isDayDriftWallpaperActive();
        tvSystemWallpaperState.setText(activeDesc);
        tvSystemWallpaperState.setTextColor(ContextCompat.getColor(
                this, active ? R.color.primary : R.color.accent_amber));
        MaterialButton btnSettingsApply = findViewById(R.id.btnSettingsApplyWallpaper);
        if (btnSettingsApply != null) {
            btnSettingsApply.setText(active ? "Reapply" : "Set Active");
        }

        tvAppVersion.setText("DayDrift v" + updateManager.getLocalVersionName(this));
        computeCacheSizeAsync();
    }

    private void computeCacheSizeAsync() {
        bgExecutor.execute(() -> {
            long bytes = folderSize(getCacheDir()) + unusedWallpaperMediaBytes();
            String label = String.format(Locale.US, "Cache: %.2f MB", bytes / (1024.0 * 1024.0));
            mainHandler.post(() -> tvCacheSizeStatus.setText(label));
        });
    }

    private long folderSize(File dir) {
        if (dir == null || !dir.exists())
            return 0L;
        long total = 0L;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File f : children) {
                total += f.isDirectory() ? folderSize(f) : f.length();
            }
        }
        return total;
    }

    private long unusedWallpaperMediaBytes() {
        return unusedDirMediaBytes(new File(getFilesDir(), "wallpapers"))
                + unusedDirMediaBytes(new File(getFilesDir(), "user_media"));
    }

    private boolean isMediaReferenced(String path) {
        if (path == null) return false;
        WallpaperConfig savedHome = wallpaperRepo.getConfig(WallpaperRepository.TARGET_HOME);
        WallpaperConfig savedLock = wallpaperRepo.getConfig(WallpaperRepository.TARGET_LOCK);
        return path.equals(savedHome.imageUri) || path.equals(savedHome.videoUri)
                || path.equals(savedLock.imageUri) || path.equals(savedLock.videoUri)
                || (homeDraftConfig != null && (path.equals(homeDraftConfig.imageUri) || path.equals(homeDraftConfig.videoUri)))
                || (lockDraftConfig != null && (path.equals(lockDraftConfig.imageUri) || path.equals(lockDraftConfig.videoUri)));
    }

    private long unusedDirMediaBytes(File dir) {
        if (!dir.exists())
            return 0L;
        long total = 0L;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (!isMediaReferenced(f.getAbsolutePath())) {
                    total += f.length();
                }
            }
        }
        return total;
    }

    private void clearUnusedCacheFiles() {
        bgExecutor.execute(() -> {
            deleteRecursive(getCacheDir());
            cleanUnusedMediaDir(new File(getFilesDir(), "wallpapers"));
            cleanUnusedMediaDir(new File(getFilesDir(), "user_media"));
            mainHandler.post(() -> {
                Toast.makeText(this, "Unused cache cleaned", Toast.LENGTH_SHORT).show();
                computeCacheSizeAsync();
            });
        });
    }

    private void cleanUnusedMediaDir(File dir) {
        File[] files = dir.exists() ? dir.listFiles() : null;
        if (files != null) {
            for (File f : files) {
                if (!isMediaReferenced(f.getAbsolutePath())) {
                    f.delete();
                }
            }
        }
    }

    private void deleteRecursive(File file) {
        if (file == null || !file.exists())
            return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File c : children)
                    deleteRecursive(c);
            }
        } else {
            file.delete();
        }
    }

    // ---------------------------------------------------------
    // HEADER, SYSTEM WALLPAPER CHECK & HELPERS
    // ---------------------------------------------------------
    private boolean isWallpaperActiveFor(int whichFlag) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(this);
            if (wm == null) return false;
            WallpaperInfo info = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                    ? wm.getWallpaperInfo(whichFlag)
                    : wm.getWallpaperInfo();
            return info != null && getPackageName().equals(info.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isDayDriftWallpaperActive() {
        boolean home = isWallpaperActiveFor(WallpaperManager.FLAG_SYSTEM);
        boolean lock = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                && isWallpaperActiveFor(WallpaperManager.FLAG_LOCK);
        return home || lock;
    }

    private String getActiveWallpaperDescription() {
        boolean home = isWallpaperActiveFor(WallpaperManager.FLAG_SYSTEM);
        boolean lock = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                && isWallpaperActiveFor(WallpaperManager.FLAG_LOCK);
        if (home && lock) return "Active on Home & Lock Screen";
        if (home) return "Active on Home Screen";
        if (lock) return "Active on Lock Screen";
        return "Not set as active wallpaper";
    }

    private void applyLiveWallpaper() {
        if (hasUnsavedStudioChanges()) {
            saveBothStudioDrafts();
        }

        String[] items = new String[] {
                "Apply Home Screen Wallpaper",
                "Apply Lock Screen Wallpaper"
        };
        new MaterialAlertDialogBuilder(this, R.style.ThemeOverlay_DayDrift_AlertDialog)
                .setTitle("Apply Live Wallpaper")
                .setItems(items, (dialog, which) -> {
                    Class<?> serviceCls = which == 1
                            ? DayDriftLockWallpaperService.class
                            : DayDriftWallpaperService.class;
                    launchWallpaperPicker(serviceCls);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void launchWallpaperPicker(Class<?> serviceClass) {
        try {
            Intent intent = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
            intent.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    new ComponentName(this, serviceClass));
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            try {
                startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER));
            } catch (Exception ex) {
                Toast.makeText(this, "Open Android Wallpaper settings and choose DayDrift", Toast.LENGTH_LONG).show();
            }
        }
    }

    private String formatShortMode(WallpaperConfig cfg, float targetHz) {
        if (WallpaperConfig.TYPE_MOTION.equals(cfg.backgroundType)) {
            return Math.round(targetHz) + " Hz " + sceneDisplayName(cfg.motionScene);
        } else if (WallpaperConfig.TYPE_VIDEO.equals(cfg.backgroundType)) {
            return "Video Loop";
        } else if (WallpaperConfig.TYPE_IMAGE.equals(cfg.backgroundType)) {
            return "Photo";
        } else if (WallpaperConfig.TYPE_GRADIENT.equals(cfg.backgroundType)) {
            return "Gradient";
        }
        return "Solid";
    }

    private void refreshHeaderAndSummary() {
        WallpaperConfig homeCfg = wallpaperRepo.getConfig(WallpaperRepository.TARGET_HOME);
        WallpaperConfig lockCfg = wallpaperRepo.getConfig(WallpaperRepository.TARGET_LOCK);
        float maxHz = RefreshRateHelper.getMaxSupportedRefreshRate(this);
        float targetHz = RefreshRateHelper.resolveTargetFps(this, homeCfg, 0f);
        tvHeaderHzBadge.setText(Math.round(targetHz) + " Hz");
        tvHeaderSubtitle.setText(String.format(Locale.US, "Max Display %.0f Hz", maxHz));

        boolean activeSystem = isDayDriftWallpaperActive();
        String homeMode = formatShortMode(homeCfg, targetHz);
        String lockMode = formatShortMode(lockCfg, targetHz);
        String modeLabel;
        if (homeCfg.toJsonObject().toString().equals(lockCfg.toJsonObject().toString())) {
            modeLabel = homeMode + " (Home & Lock)";
        } else {
            modeLabel = "Home: " + homeMode + "  •  Lock: " + lockMode;
        }

        tvSummaryMode.setText(modeLabel);
        List<CounterModel> homeCounters = counterRepo.getActiveWallpaperCountersForScreen(WallpaperRepository.TARGET_HOME);
        List<CounterModel> lockCounters = counterRepo.getActiveWallpaperCountersForScreen(WallpaperRepository.TARGET_LOCK);
        String counterDesc;
        if (!homeCfg.showCountersOnWallpaper && !lockCfg.showCountersOnWallpaper) {
            counterDesc = "Counters hidden in Studio";
        } else {
            String hStr = homeCfg.showCountersOnWallpaper ? formatCounterListSummary(homeCounters) : "Off";
            String lStr = lockCfg.showCountersOnWallpaper ? formatCounterListSummary(lockCounters) : "Off";
            counterDesc = "Counters • Home: " + hStr + " • Lock: " + lStr;
        }
        String statusText = activeSystem ? getActiveWallpaperDescription() : "Tap Apply to set wallpaper";
        tvSummarySub.setText(statusText + " • " + counterDesc);

        dotSummaryStatus.setBackgroundResource(
                activeSystem ? R.drawable.bg_pill_active : R.drawable.bg_pill);
    }

    private String formatCounterListSummary(List<CounterModel> counters) {
        if (counters == null || counters.isEmpty()) {
            return "Off";
        }
        if (counters.size() == 1) {
            return counters.get(0).title;
        }
        return counters.size() + " active";
    }

    private String sceneDisplayName(String sceneId) {
        if (WallpaperConfig.SCENE_LIQUID.equals(sceneId))
            return "Liquid";
        if (WallpaperConfig.SCENE_STARFIELD.equals(sceneId))
            return "Starfield";
        if (WallpaperConfig.SCENE_NEON_WAVE.equals(sceneId))
            return "Neon Wave";
        if (WallpaperConfig.SCENE_PRISM_ORBIT.equals(sceneId))
            return "Prism";
        return "Aurora";
    }

    private void onRepositoriesChanged() {
        refreshCountersList();
        refreshHeaderAndSummary();
        if (currentTabId == R.id.nav_studio) {
            studioPreviewView.setConfig(draftConfig, counterRepo.getActiveWallpaperCountersForScreen(activeStudioTarget));
        }
    }

    private void styleSelectableButton(MaterialButton btn, boolean selected) {
        if (btn == null)
            return;
        if (selected) {
            btn.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.primary)));
            btn.setTextColor(ContextCompat.getColor(this, R.color.bg_dark));
            btn.setIconTint(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.bg_dark)));
            btn.setStrokeWidth(0);
        } else {
            btn.setBackgroundTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.bg_surface_elevated)));
            btn.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            btn.setIconTint(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.text_secondary)));
            btn.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.border_subtle)));
            btn.setStrokeWidth(Math.max(1, (int) getResources().getDisplayMetrics().density));
        }
    }

    private void styleAngleChip(MaterialButton chip, boolean selected) {
        if (chip == null)
            return;
        if (selected) {
            chip.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.primary)));
            chip.setTextColor(ContextCompat.getColor(this, R.color.bg_dark));
        } else {
            chip.setBackgroundTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.bg_surface_elevated)));
            chip.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        }
    }

    private void applyColorSwatch(MaterialButton btn, int color, String label) {
        if (btn == null)
            return;
        float d = getResources().getDisplayMetrics().density;
        btn.setBackgroundTintList(
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.bg_surface_elevated)));
        btn.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        btn.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.border_card)));
        btn.setStrokeWidth(Math.max(1, (int) d));

        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        dot.setStroke(Math.max(1, (int) d), Color.parseColor("#475569"));
        int sz = (int) (16 * d);
        dot.setBounds(0, 0, sz, sz);
        btn.setIconTint(null);
        btn.setIcon(dot);
        btn.setIconSize(sz);
        btn.setIconPadding((int) (8 * d));
        btn.setText(label);
    }

    private float snapToStep(float value, float min, float max, float step) {
        float clamped = Math.max(min, Math.min(max, value));
        float snapped = Math.round((clamped - min) / step) * step + min;
        return Math.max(min, Math.min(max, snapped));
    }

    @Override
    protected void onResume() {
        super.onResume();
        isActivityResumed = true;
        refreshHeaderAndSummary();
        if (currentTabId == R.id.nav_studio) {
            syncStudioPreviewSurface();
        } else if (currentTabId == R.id.nav_settings) {
            refreshSettingsUi();
        }
        mainHandler.removeCallbacks(liveCounterTickRunnable);
        mainHandler.post(liveCounterTickRunnable);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) {
            studioMotionView.setRunning(false);
            pausePreviewVideo();
        } else if (isActivityResumed && currentTabId == R.id.nav_studio) {
            syncStudioPreviewSurface();
        }
    }

    @Override
    protected void onPause() {
        isActivityResumed = false;
        mainHandler.removeCallbacks(liveCounterTickRunnable);
        studioMotionView.setRunning(false);
        releasePreviewVideoPlayer();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        counterRepo.removeChangeListener(repoChangeListener);
        wallpaperRepo.removeChangeListener(repoChangeListener);
        releasePreviewVideoPlayer();
        bgExecutor.shutdownNow();
        super.onDestroy();
    }
}
