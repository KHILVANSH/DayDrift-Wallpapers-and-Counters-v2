package com.daydrift.app.service;

import com.daydrift.app.data.WallpaperRepository;

/**
 * Dedicated live wallpaper service for Lock Screen so Android devices supporting
 * independent home and lock live wallpapers can run distinct backgrounds and counters.
 */
public class DayDriftLockWallpaperService extends DayDriftWallpaperService {

    @Override
    protected String getFixedTargetScreen() {
        return WallpaperRepository.TARGET_LOCK;
    }
}
