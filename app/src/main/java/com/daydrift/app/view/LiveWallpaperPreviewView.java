package com.daydrift.app.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewParent;
import com.daydrift.app.model.CounterModel;
import com.daydrift.app.model.WallpaperConfig;

import java.util.ArrayList;
import java.util.List;

public class LiveWallpaperPreviewView extends View {
    public interface OnTransformChangeListener {
        void onTransformChanged(float xOffset, float yOffset, float scale, float rotation);
    }

    public static final int MODE_PHONE_MOCKUP = 0;
    public static final int MODE_CARD = 1;

    private int previewMode = MODE_PHONE_MOCKUP;
    private DayDriftWallpaperRenderer renderer;
    private WallpaperConfig wallpaperConfig;
    private final List<CounterModel> activeCounters = new ArrayList<>();
    private CounterModel counterModel;
    private CounterModel scratchRenderModel;

    private final RectF badgeRect = new RectF();
    private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect textBounds = new Rect();

    private boolean interactive = true;
    private OnTransformChangeListener transformListener;

    private ScaleGestureDetector scaleDetector;
    private float lastTouchX;
    private float lastTouchY;
    private boolean isDragging = false;
    private double lastAngle = 0;

    // VSYNC-synced live rendering loop at native display rate (60/90/120/144Hz)
    private boolean isTickingActive = false;
    private long testAnimStartTime = 0;
    private final Runnable frameCallback = new Runnable() {
        @Override
        public void run() {
            if (isTickingActive && (previewMode == MODE_CARD || isShown() || isAttachedToWindow())) {
                invalidate();
                postOnAnimation(this);
            } else {
                isTickingActive = false;
            }
        }
    };

    public LiveWallpaperPreviewView(Context context) {
        super(context);
        init(context);
    }

    public LiveWallpaperPreviewView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public LiveWallpaperPreviewView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        renderer = new DayDriftWallpaperRenderer(context);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                if (counterModel == null || !interactive)
                    return false;
                float newScale = counterModel.scale * detector.getScaleFactor();
                counterModel.scale = Math.max(0.4f, Math.min(3.0f, newScale));
                notifyTransform();
                invalidate();
                return true;
            }
        });
    }

    public void setPreviewMode(int mode) {
        this.previewMode = mode;
        invalidate();
    }

    public void setConfig(WallpaperConfig wallpaperConfig, CounterModel counterModel) {
        this.wallpaperConfig = wallpaperConfig;
        this.activeCounters.clear();
        if (counterModel != null) {
            CounterModel copy = CounterModel.fromJsonObject(counterModel.toJsonObject());
            this.activeCounters.add(copy);
            this.counterModel = copy;
        } else {
            this.counterModel = null;
        }
        this.scratchRenderModel = this.counterModel != null
                ? CounterModel.fromJsonObject(this.counterModel.toJsonObject())
                : null;
        invalidate();
        checkTickingState();
    }

    public void setConfig(WallpaperConfig wallpaperConfig, List<CounterModel> counters) {
        this.wallpaperConfig = wallpaperConfig;
        String prevSelectedId = this.counterModel != null ? this.counterModel.id : null;
        this.activeCounters.clear();
        CounterModel preserved = null;
        if (counters != null) {
            for (CounterModel c : counters) {
                if (c != null) {
                    CounterModel copy = CounterModel.fromJsonObject(c.toJsonObject());
                    this.activeCounters.add(copy);
                    if (prevSelectedId != null && prevSelectedId.equals(copy.id)) {
                        preserved = copy;
                    }
                }
            }
        }
        this.counterModel = preserved != null ? preserved
                : (this.activeCounters.isEmpty() ? null : this.activeCounters.get(0));
        this.scratchRenderModel = this.counterModel != null
                ? CounterModel.fromJsonObject(this.counterModel.toJsonObject())
                : null;
        invalidate();
        checkTickingState();
    }

    public CounterModel getSelectedCounter() {
        return counterModel;
    }

    public void setInteractive(boolean interactive) {
        this.interactive = interactive;
    }

    public void setOnTransformChangeListener(OnTransformChangeListener listener) {
        this.transformListener = listener;
    }

    public void startTicking() {
        if (!isTickingActive) {
            isTickingActive = true;
            removeCallbacks(frameCallback);
            postOnAnimation(frameCallback);
        }
    }

    public void stopTicking() {
        isTickingActive = false;
        removeCallbacks(frameCallback);
    }

    public void forceTestAnimation() {
        testAnimStartTime = System.currentTimeMillis();
        startTicking();
        invalidate();
    }

    private void checkTickingState() {
        if (previewMode == MODE_CARD || (isShown() && getWindowVisibility() == VISIBLE)) {
            startTicking();
        } else {
            stopTicking();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        checkTickingState();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopTicking();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        checkTickingState();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        checkTickingState();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0)
            return;

        long currentTime = System.currentTimeMillis();
        if (testAnimStartTime > 0) {
            long elapsedTest = currentTime - testAnimStartTime;
            if (elapsedTest < 1000) {
                currentTime = currentTime - (currentTime % 1000) + (long) (elapsedTest * 0.42f);
            } else {
                testAnimStartTime = 0;
            }
        }

        if (previewMode == MODE_CARD) {
            if (wallpaperConfig != null && !WallpaperConfig.TYPE_MOTION.equals(wallpaperConfig.backgroundType)) {
                renderer.renderBackground(canvas, w, h, wallpaperConfig);
            }
            if (counterModel != null) {
                CounterModel cardModel = ensureScratchCopy(counterModel);
                cardModel.xOffset = 0.5f;
                cardModel.yOffset = 0.5f;
                cardModel.isVisibleOnWallpaper = true;

                float density = getContext().getResources().getDisplayMetrics().density;
                float heightDp = h / density;
                if (heightDp < 120) {
                    cardModel.scale = Math.min(cardModel.scale, 0.55f);
                } else if (heightDp < 220) {
                    cardModel.scale = Math.min(cardModel.scale, 0.85f);
                }
                renderer.renderCounter(canvas, w, h, cardModel, currentTime);
            }
        } else {
            // For Video previews, apply dim uniformly across full view width so no pillar
            // seams appear
            if (wallpaperConfig != null && WallpaperConfig.TYPE_VIDEO.equals(wallpaperConfig.backgroundType)
                    && wallpaperConfig.dimPercent > 0) {
                int alpha = (int) (255 * (Math.min(wallpaperConfig.dimPercent, 85) / 100.0f));
                canvas.drawColor(Color.argb(alpha, 0, 0, 0));
            }

            DisplayMetrics dm = getContext().getResources().getDisplayMetrics();
            int screenW = Math.min(dm.widthPixels, dm.heightPixels);
            int screenH = Math.max(dm.widthPixels, dm.heightPixels);

            float uniformScale = Math.min((float) w / (float) screenW, (float) h / (float) screenH);
            if (uniformScale <= 0f)
                uniformScale = 1.0f;

            float drawW = screenW * uniformScale;
            float drawH = screenH * uniformScale;
            float left = (w - drawW) / 2.0f;
            float top = (h - drawH) / 2.0f;

            canvas.save();
            canvas.translate(left, top);
            canvas.scale(uniformScale, uniformScale);
            canvas.clipRect(0, 0, screenW, screenH);

            // Background (skip if GLMotionTextureView or Video TextureView renders
            // underneath)
            if (wallpaperConfig != null
                    && !WallpaperConfig.TYPE_MOTION.equals(wallpaperConfig.backgroundType)
                    && !WallpaperConfig.TYPE_VIDEO.equals(wallpaperConfig.backgroundType)) {
                renderer.renderBackground(canvas, screenW, screenH, wallpaperConfig);
            }

            boolean masterShow = wallpaperConfig == null || wallpaperConfig.showCountersOnWallpaper;
            if (masterShow && !activeCounters.isEmpty()) {
                for (CounterModel item : activeCounters) {
                    if (item != null && item.isEnabled && item.isVisibleOnWallpaper) {
                        CounterModel previewModel = ensureScratchCopy(item);
                        previewModel.isVisibleOnWallpaper = true;
                        renderer.renderCounter(canvas, screenW, screenH, previewModel, currentTime);
                    }
                }
            } else if (wallpaperConfig != null && !wallpaperConfig.showCountersOnWallpaper) {
                drawDisabledBadge(canvas, screenW, screenH);
            }

            canvas.restore();
        }
    }

    private CounterModel ensureScratchCopy(CounterModel source) {
        if (scratchRenderModel == null) {
            scratchRenderModel = new CounterModel(source);
        }
        scratchRenderModel.id = source.id;
        scratchRenderModel.title = source.title;
        scratchRenderModel.emoji = source.emoji;
        scratchRenderModel.targetTimestamp = source.targetTimestamp;
        scratchRenderModel.isCountUp = source.isCountUp;
        scratchRenderModel.isEnabled = source.isEnabled;
        scratchRenderModel.countColor = source.countColor;
        scratchRenderModel.countGradient = source.countGradient;
        scratchRenderModel.titleColor = source.titleColor;
        scratchRenderModel.titleGradient = source.titleGradient;
        scratchRenderModel.layoutStyle = source.layoutStyle;
        scratchRenderModel.animationStyle = source.animationStyle;
        scratchRenderModel.fontFamily = source.fontFamily;
        scratchRenderModel.xOffset = source.xOffset;
        scratchRenderModel.yOffset = source.yOffset;
        scratchRenderModel.scale = source.scale;
        scratchRenderModel.rotation = source.rotation;
        scratchRenderModel.showEmoji = source.showEmoji;
        scratchRenderModel.showTitle = source.showTitle;
        scratchRenderModel.showTimeTags = source.showTimeTags;
        return scratchRenderModel;
    }

    private void drawDisabledBadge(Canvas canvas, int width, int height) {
        String text = "Counter Overlay Hidden";
        badgePaint.setTextSize(width * 0.032f);
        badgePaint.getTextBounds(text, 0, text.length(), textBounds);

        float textW = badgePaint.measureText(text);
        float padX = width * 0.045f;
        float padY = height * 0.012f;
        float badgeW = textW + padX * 2;
        float badgeH = (textBounds.height() > 0 ? textBounds.height() : badgePaint.getTextSize()) + padY * 2;

        float badgeX = (width - badgeW) / 2.0f;
        float badgeY = height * 0.88f;

        badgeRect.set(badgeX, badgeY, badgeX + badgeW, badgeY + badgeH);
        badgeBgPaint.setColor(Color.parseColor("#E610141E"));
        badgeBgPaint.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(badgeRect, badgeH / 2.0f, badgeH / 2.0f, badgeBgPaint);

        badgeStrokePaint.setColor(Color.parseColor("#334155"));
        badgeStrokePaint.setStyle(Paint.Style.STROKE);
        badgeStrokePaint.setStrokeWidth(2f);
        canvas.drawRoundRect(badgeRect, badgeH / 2.0f, badgeH / 2.0f, badgeStrokePaint);

        badgePaint.setColor(Color.parseColor("#CBD5E1"));
        badgePaint.setStyle(Paint.Style.FILL);
        badgePaint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = badgePaint.getFontMetrics();
        float baseline = badgeRect.centerY() - (fm.ascent + fm.descent) / 2.0f;
        canvas.drawText(text, badgeRect.centerX(), baseline, badgePaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!interactive || counterModel == null) {
            return super.onTouchEvent(event);
        }

        // Prevent parent ScrollView from stealing vertical drag gestures during
        // placement edits
        ViewParent parent = getParent();
        if (parent != null) {
            int actionMasked = event.getActionMasked();
            if (actionMasked == MotionEvent.ACTION_DOWN || actionMasked == MotionEvent.ACTION_MOVE) {
                parent.requestDisallowInterceptTouchEvent(true);
            } else if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
                parent.requestDisallowInterceptTouchEvent(false);
            }
        }

        scaleDetector.onTouchEvent(event);

        int action = event.getActionMasked();
        int pointerCount = event.getPointerCount();

        if (pointerCount == 1) {
            float x = event.getX();
            float y = event.getY();

            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    selectClosestCounter(x, y);
                    lastTouchX = x;
                    lastTouchY = y;
                    isDragging = true;
                    return true;

                case MotionEvent.ACTION_MOVE:
                    if (isDragging) {
                        float dx = x - lastTouchX;
                        float dy = y - lastTouchY;

                        if (previewMode == MODE_PHONE_MOCKUP) {
                            DisplayMetrics dm = getContext().getResources().getDisplayMetrics();
                            int screenW = Math.min(dm.widthPixels, dm.heightPixels);
                            int screenH = Math.max(dm.widthPixels, dm.heightPixels);
                            float uniformScale = Math.min((float) getWidth() / (float) screenW,
                                    (float) getHeight() / (float) screenH);
                            float drawW = screenW * uniformScale;
                            float drawH = screenH * uniformScale;

                            if (drawW > 0 && drawH > 0) {
                                counterModel.xOffset = Math.max(0.05f,
                                        Math.min(0.95f, counterModel.xOffset + (dx / drawW)));
                                counterModel.yOffset = Math.max(0.05f,
                                        Math.min(0.95f, counterModel.yOffset + (dy / drawH)));
                            }
                        } else {
                            counterModel.xOffset = Math.max(0.05f,
                                    Math.min(0.95f, counterModel.xOffset + (dx / getWidth())));
                            counterModel.yOffset = Math.max(0.05f,
                                    Math.min(0.95f, counterModel.yOffset + (dy / getHeight())));
                        }

                        lastTouchX = x;
                        lastTouchY = y;
                        notifyTransform();
                        invalidate();
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    if (!isDragging) {
                        performClick();
                    }
                    isDragging = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    isDragging = false;
                    return true;
            }
        } else if (pointerCount == 2) {
            float x1 = event.getX(0);
            float y1 = event.getY(0);
            float x2 = event.getX(1);
            float y2 = event.getY(1);

            double angle = Math.toDegrees(Math.atan2(y2 - y1, x2 - x1));

            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                lastAngle = angle;
            } else if (action == MotionEvent.ACTION_MOVE) {
                double delta = angle - lastAngle;
                counterModel.rotation = (float) ((counterModel.rotation + delta) % 360);
                lastAngle = angle;
                notifyTransform();
                invalidate();
            }
            return true;
        }

        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void selectClosestCounter(float touchX, float touchY) {
        if (activeCounters.size() <= 1 || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        float normX;
        float normY;
        if (previewMode == MODE_PHONE_MOCKUP) {
            DisplayMetrics dm = getContext().getResources().getDisplayMetrics();
            int screenW = Math.min(dm.widthPixels, dm.heightPixels);
            int screenH = Math.max(dm.widthPixels, dm.heightPixels);
            float uniformScale = Math.min((float) getWidth() / (float) screenW,
                    (float) getHeight() / (float) screenH);
            float drawW = screenW * uniformScale;
            float drawH = screenH * uniformScale;
            float left = (getWidth() - drawW) / 2.0f;
            float top = (getHeight() - drawH) / 2.0f;
            normX = drawW > 0 ? (touchX - left) / drawW : 0.5f;
            normY = drawH > 0 ? (touchY - top) / drawH : 0.5f;
        } else {
            normX = touchX / getWidth();
            normY = touchY / getHeight();
        }
        CounterModel best = null;
        float bestDistSq = Float.MAX_VALUE;
        for (CounterModel c : activeCounters) {
            if (c == null || !c.isEnabled || !c.isVisibleOnWallpaper) continue;
            float dx = c.xOffset - normX;
            float dy = c.yOffset - normY;
            float distSq = dx * dx + dy * dy;
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = c;
            }
        }
        if (best != null) {
            counterModel = best;
        }
    }

    private void notifyTransform() {
        if (transformListener != null && counterModel != null) {
            transformListener.onTransformChanged(counterModel.xOffset, counterModel.yOffset, counterModel.scale,
                    counterModel.rotation);
        }
    }
}
