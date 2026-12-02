package com.daydrift.app.util;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.view.Display;
import android.view.Surface;
import com.daydrift.app.model.WallpaperConfig;

/**
 * Hardware refresh rate discovery & SurfaceFlinger 120Hz/144Hz frame rate negotiation.
 */
public final class RefreshRateHelper {
    private RefreshRateHelper() {}

    public static float getMaxSupportedRefreshRate(Context context) {
        float maxHz = 60.0f;
        if (context == null) return maxHz;
        try {
            DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                Display display = dm.getDisplay(Display.DEFAULT_DISPLAY);
                if (display != null) {
                    maxHz = Math.max(maxHz, display.getRefreshRate());
                    Display.Mode[] modes = display.getSupportedModes();
                    if (modes != null) {
                        for (Display.Mode mode : modes) {
                            if (mode.getRefreshRate() > maxHz) {
                                maxHz = mode.getRefreshRate();
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return maxHz;
    }

    public static float getCurrentDisplayRefreshRate(Context context) {
        if (context == null) return 60.0f;
        try {
            DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                Display display = dm.getDisplay(Display.DEFAULT_DISPLAY);
                if (display != null) {
                    return display.getRefreshRate();
                }
            }
        } catch (Exception ignored) {}
        return 60.0f;
    }

    public static float resolveTargetFps(Context context, WallpaperConfig config, float detectedMediaFps) {
        float displayMax = getMaxSupportedRefreshRate(context);
        int prefFps = config != null ? config.targetFps : 0;

        float target;
        if (prefFps > 0) {
            target = Math.min((float) prefFps, Math.max(60.0f, displayMax));
        } else {
            target = displayMax;
        }

        if (detectedMediaFps > 0f && config != null && WallpaperConfig.TYPE_VIDEO.equals(config.backgroundType)) {
            target = Math.min(target, Math.max(60.0f, Math.max(detectedMediaFps, displayMax)));
        }

        return Math.max(30.0f, Math.min(144.0f, target));
    }

    public static void applySurfaceFrameRate(Surface surface, float frameRateHz, boolean isFixedSource) {
        if (surface == null || !surface.isValid() || frameRateHz <= 0f) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                int compatibility = isFixedSource
                        ? Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
                        : Surface.FRAME_RATE_COMPATIBILITY_DEFAULT;
                surface.setFrameRate(frameRateHz, compatibility, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS);
            } catch (Exception ignored) {}
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                int compatibility = isFixedSource
                        ? Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
                        : Surface.FRAME_RATE_COMPATIBILITY_DEFAULT;
                surface.setFrameRate(frameRateHz, compatibility);
            } catch (Exception ignored) {}
        }
    }
}
