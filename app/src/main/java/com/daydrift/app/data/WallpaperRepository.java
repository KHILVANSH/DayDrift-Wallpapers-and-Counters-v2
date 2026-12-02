package com.daydrift.app.data;

import android.content.Context;
import android.content.SharedPreferences;
import com.daydrift.app.model.WallpaperConfig;
import org.json.JSONObject;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class WallpaperRepository {
    public static final String TARGET_HOME = "HOME";
    public static final String TARGET_LOCK = "LOCK";

    private static final String PREF_NAME = "daydrift_wallpaper_pref";
    private static final String KEY_CONFIG = "wallpaper_config_json";
    private static final String KEY_LOCK_CONFIG = "wallpaper_lock_config_json";
    private static WallpaperRepository instance;

    private final SharedPreferences prefs;
    private volatile WallpaperConfig cachedConfig;
    private volatile WallpaperConfig cachedLockConfig;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public static boolean isLockTarget(String targetScreen) {
        return TARGET_LOCK.equals(targetScreen);
    }

    private WallpaperRepository(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        loadFromPrefs();
    }

    public static synchronized WallpaperRepository getInstance(Context context) {
        if (instance == null) {
            instance = new WallpaperRepository(context);
        }
        return instance;
    }

    private synchronized void loadFromPrefs() {
        String jsonStr = prefs.getString(KEY_CONFIG, null);
        if (jsonStr != null) {
            try {
                cachedConfig = WallpaperConfig.fromJsonObject(new JSONObject(jsonStr));
            } catch (Exception e) {
                cachedConfig = new WallpaperConfig();
            }
        } else {
            cachedConfig = new WallpaperConfig();
        }

        String lockJsonStr = prefs.getString(KEY_LOCK_CONFIG, null);
        if (lockJsonStr != null) {
            try {
                cachedLockConfig = WallpaperConfig.fromJsonObject(new JSONObject(lockJsonStr));
            } catch (Exception e) {
                cachedLockConfig = cachedConfig.copy();
            }
        } else {
            cachedLockConfig = cachedConfig.copy();
        }
    }

    public WallpaperConfig getConfig() {
        return getConfig(TARGET_HOME);
    }

    public WallpaperConfig getConfig(String targetScreen) {
        if (isLockTarget(targetScreen)) {
            WallpaperConfig cfg = cachedLockConfig;
            if (cfg == null) {
                cfg = cachedConfig != null ? cachedConfig.copy() : new WallpaperConfig();
                cachedLockConfig = cfg;
            }
            return cfg;
        }
        WallpaperConfig cfg = cachedConfig;
        if (cfg == null) {
            cfg = new WallpaperConfig();
            cachedConfig = cfg;
        }
        return cfg;
    }

    public WallpaperConfig getConfigSnapshot() {
        return getConfigSnapshot(TARGET_HOME);
    }

    public WallpaperConfig getConfigSnapshot(String targetScreen) {
        return getConfig(targetScreen).copy();
    }

    public synchronized void saveConfig(WallpaperConfig config) {
        saveConfig(TARGET_HOME, config);
    }

    public synchronized void saveConfig(String targetScreen, WallpaperConfig config) {
        WallpaperConfig copy = config.copy();
        if (isLockTarget(targetScreen)) {
            this.cachedLockConfig = copy;
            prefs.edit().putString(KEY_LOCK_CONFIG, copy.toJsonObject().toString()).apply();
        } else {
            this.cachedConfig = copy;
            prefs.edit().putString(KEY_CONFIG, copy.toJsonObject().toString()).apply();
        }
        notifyListeners();
    }

    public void addChangeListener(Runnable listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeChangeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (Exception ignored) {}
        }
    }
}
