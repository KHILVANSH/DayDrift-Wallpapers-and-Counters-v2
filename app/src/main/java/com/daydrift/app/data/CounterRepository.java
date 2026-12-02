package com.daydrift.app.data;

import android.content.Context;
import android.content.SharedPreferences;
import com.daydrift.app.model.CounterModel;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class CounterRepository {
    private static final String PREF_NAME = "daydrift_counters_pref";
    private static final String KEY_COUNTERS = "counters_json";
    private static CounterRepository instance;

    private final SharedPreferences prefs;
    private final List<CounterModel> cachedCounters = new ArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private CounterRepository(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        loadFromPrefs();
        if (cachedCounters.isEmpty()) {
            CounterModel defaultCounter = new CounterModel();
            defaultCounter.title = "New Year";
            defaultCounter.emoji = "🎯";
            defaultCounter.targetTimestamp = System.currentTimeMillis() + (30L * 24 * 3600 * 1000);
            cachedCounters.add(defaultCounter);
            saveToPrefs();
        }
    }

    public static synchronized CounterRepository getInstance(Context context) {
        if (instance == null) {
            instance = new CounterRepository(context);
        }
        return instance;
    }

    private synchronized void loadFromPrefs() {
        cachedCounters.clear();
        String jsonStr = prefs.getString(KEY_COUNTERS, null);
        if (jsonStr != null) {
            try {
                JSONArray arr = new JSONArray(jsonStr);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.getJSONObject(i);
                    cachedCounters.add(CounterModel.fromJsonObject(obj));
                }
            } catch (Exception ignored) {}
        }
    }

    private synchronized void saveToPrefs() {
        JSONArray arr = new JSONArray();
        for (CounterModel model : cachedCounters) {
            arr.put(model.toJsonObject());
        }
        prefs.edit().putString(KEY_COUNTERS, arr.toString()).apply();
        notifyListeners();
    }

    public synchronized List<CounterModel> getCounters() {
        return new ArrayList<>(cachedCounters);
    }

    public synchronized List<CounterModel> getAllCounters() {
        return getCounters();
    }

    public synchronized CounterModel getActiveWallpaperCounter() {
        for (CounterModel model : cachedCounters) {
            if (model.isVisibleOnWallpaper) {
                return CounterModel.fromJsonObject(model.toJsonObject());
            }
        }
        return null;
    }

    public synchronized CounterModel getPrimaryOrFirstCounter() {
        CounterModel active = getActiveWallpaperCounter();
        if (active != null) {
            return active;
        }
        if (!cachedCounters.isEmpty()) {
            return CounterModel.fromJsonObject(cachedCounters.get(0).toJsonObject());
        }
        return null;
    }

    public synchronized void setActiveWallpaperCounter(String id) {
        for (CounterModel model : cachedCounters) {
            model.isVisibleOnWallpaper = model.id.equals(id);
        }
        saveToPrefs();
    }

    public synchronized void saveCounter(CounterModel counter) {
        CounterModel savedCopy = CounterModel.fromJsonObject(counter.toJsonObject());
        if (savedCopy.isVisibleOnWallpaper) {
            for (CounterModel m : cachedCounters) {
                if (!m.id.equals(savedCopy.id)) {
                    m.isVisibleOnWallpaper = false;
                }
            }
        }
        boolean found = false;
        for (int i = 0; i < cachedCounters.size(); i++) {
            if (cachedCounters.get(i).id.equals(savedCopy.id)) {
                cachedCounters.set(i, savedCopy);
                found = true;
                break;
            }
        }
        if (!found) {
            cachedCounters.add(0, savedCopy);
        }
        saveToPrefs();
    }

    public synchronized void deleteCounter(String id) {
        for (int i = 0; i < cachedCounters.size(); i++) {
            if (cachedCounters.get(i).id.equals(id)) {
                cachedCounters.remove(i);
                break;
            }
        }
        saveToPrefs();
    }

    public synchronized void setOnlyWallpaperCounter(String id) {
        for (CounterModel model : cachedCounters) {
            model.isVisibleOnWallpaper = model.id.equals(id);
        }
        saveToPrefs();
    }

    public synchronized void toggleWallpaperCounter(String id) {
        for (CounterModel model : cachedCounters) {
            if (model.id.equals(id)) {
                model.isVisibleOnWallpaper = !model.isVisibleOnWallpaper;
            } else {
                model.isVisibleOnWallpaper = false;
            }
        }
        saveToPrefs();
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
