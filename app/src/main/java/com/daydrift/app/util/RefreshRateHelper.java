package com.daydrift.app.util;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.view.Display;
import android.view.Surface;
import android.view.Window;
import android.view.WindowManager;

import com.daydrift.app.model.WallpaperConfig;

/**
 * Hardware refresh rate discovery & SurfaceFlinger 120Hz/144Hz frame rate negotiation.
 */
public final class RefreshRateHelper {
    private RefreshRateHelper() {}

    public static Display getDefaultDisplay(Context context) {
        if (context == null) return null;
        try {
            DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                return dm.getDisplay(Display.DEFAULT_DISPLAY);
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static float getMaxSupportedRefreshRate(Context context) {
        float maxHz = 60.0f;
        Display display = getDefaultDisplay(context);
        if (display == null) return maxHz;
        try {
            maxHz = Math.max(maxHz, display.getRefreshRate());
            Display.Mode[] modes = display.getSupportedModes();
            if (modes != null) {
                for (Display.Mode mode : modes) {
                    if (mode.getRefreshRate() > maxHz) {
                        maxHz = mode.getRefreshRate();
                    }
                }
            }
        } catch (Exception ignored) {}
        return maxHz;
    }

    public static float getCurrentDisplayRefreshRate(Context context) {
        Display display = getDefaultDisplay(context);
        if (display != null) {
            try {
                return display.getRefreshRate();
            } catch (Exception ignored) {}
        }
        return 60.0f;
    }

    public static float findClosestSupportedRefreshRate(Context context, float desiredHz) {
        Display display = getDefaultDisplay(context);
        if (display == null) return desiredHz;
        Display.Mode[] modes = display.getSupportedModes();
        if (modes == null || modes.length == 0) return desiredHz;

        float bestHz = display.getRefreshRate();
        float bestDiff = Math.abs(bestHz - desiredHz);
        for (Display.Mode m : modes) {
            float r = m.getRefreshRate();
            float diff = Math.abs(r - desiredHz);
            if (diff < bestDiff) {
                bestDiff = diff;
                bestHz = r;
            }
        }
        return bestHz;
    }

    public static float resolveTargetFps(Context context, WallpaperConfig config, float detectedMediaFps) {
        float displayMax = getMaxSupportedRefreshRate(context);
        float activeHz = getCurrentDisplayRefreshRate(context);
        int prefFps = config != null ? config.targetFps : 0;

        float desired;
        if (prefFps > 0) {
            desired = Math.min((float) prefFps, Math.max(60.0f, displayMax));
            return Math.max(30.0f, Math.min(144.0f, findClosestSupportedRefreshRate(context, desired)));
        }

        // Native mode: match full active or maximum supported panel rate (e.g. 120Hz or 144Hz)
        desired = Math.max(activeHz, displayMax);
        return Math.max(30.0f, Math.min(144.0f, findClosestSupportedRefreshRate(context, desired)));
    }

    private static final int COMPATIBILITY_AT_LEAST = 2; // Surface.FRAME_RATE_COMPATIBILITY_AT_LEAST (API 36+)

    /**
     * Negotiates Surface frame rate using CHANGE_FRAME_RATE_ALWAYS and AT_LEAST (API 36+)
     * / DEFAULT compatibility so Android ARR / SurfaceFlinger honors >=120Hz requests
     * instead of halving frame rates or idling down to 60Hz during active rendering.
     */
    @SuppressLint("WrongConstant")
    public static void applySurfaceFrameRate(Surface surface, float frameRateHz, boolean isFixedSource) {
        if (surface == null || !surface.isValid() || frameRateHz <= 0f) return;
        int compatibility = (Build.VERSION.SDK_INT >= 36 && frameRateHz >= 85.0f)
                ? COMPATIBILITY_AT_LEAST
                : Surface.FRAME_RATE_COMPATIBILITY_DEFAULT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                surface.setFrameRate(frameRateHz, compatibility, Surface.CHANGE_FRAME_RATE_ALWAYS);
            } catch (Exception e) {
                try {
                    surface.setFrameRate(frameRateHz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                            Surface.CHANGE_FRAME_RATE_ALWAYS);
                } catch (Exception ignored) {}
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                surface.setFrameRate(frameRateHz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
            } catch (Exception ignored) {}
        }
    }

    /**
     * Requests the optimal hardware display mode for foreground UI / Studio previews.
     */
    public static void applyWindowPreferredRefreshRate(Activity activity, WallpaperConfig config) {
        if (activity == null) return;
        Window window = activity.getWindow();
        Display display = getDefaultDisplay(activity);
        if (window == null || display == null) return;

        try {
            float targetHz = resolveTargetFps(activity, config, 0f);
            Display.Mode[] modes = display.getSupportedModes();
            Display.Mode currentMode = display.getMode();
            int curW = currentMode != null ? currentMode.getPhysicalWidth() : 0;
            int curH = currentMode != null ? currentMode.getPhysicalHeight() : 0;

            Display.Mode bestMode = null;
            float bestDiff = Float.MAX_VALUE;
            if (modes != null) {
                for (Display.Mode m : modes) {
                    if (curW > 0 && curH > 0
                            && (m.getPhysicalWidth() != curW || m.getPhysicalHeight() != curH)) {
                        continue;
                    }
                    float diff = Math.abs(m.getRefreshRate() - targetHz);
                    if (diff < bestDiff) {
                        bestDiff = diff;
                        bestMode = m;
                    }
                }
            }

            WindowManager.LayoutParams lp = window.getAttributes();
            if (bestMode != null) {
                lp.preferredDisplayModeId = bestMode.getModeId();
                lp.preferredRefreshRate = bestMode.getRefreshRate();
            } else {
                lp.preferredRefreshRate = targetHz;
            }
            window.setAttributes(lp);
        } catch (Exception ignored) {}
    }
}
