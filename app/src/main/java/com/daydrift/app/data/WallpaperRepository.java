package com.daydrift.app.data;

import android.content.Context;
import android.content.SharedPreferences;
import com.daydrift.app.model.WallpaperConfig;
import org.json.JSONObject;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class WallpaperRepository {
    private static final String PREF_NAME = "daydrift_wallpaper_pref";
    private static final String KEY_CONFIG = "wallpaper_config_json";
    private static WallpaperRepository instance;

    private final SharedPreferences prefs;
    private volatile WallpaperConfig cachedConfig;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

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
    }

    public WallpaperConfig getConfig() {
        WallpaperConfig cfg = cachedConfig;
        if (cfg == null) {
            cfg = new WallpaperConfig();
            cachedConfig = cfg;
        }
        return cfg;
    }

    public WallpaperConfig getConfigSnapshot() {
        return getConfig().copy();
    }

    public synchronized void saveConfig(WallpaperConfig config) {
        this.cachedConfig = config.copy();
        prefs.edit().putString(KEY_CONFIG, this.cachedConfig.toJsonObject().toString()).apply();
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
