package com.daydrift.app.model;

import android.graphics.Color;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.Serializable;

public class WallpaperConfig implements Serializable {
    public static final String TYPE_MOTION = "MOTION";
    public static final String TYPE_SOLID = "SOLID";
    public static final String TYPE_GRADIENT = "GRADIENT";
    public static final String TYPE_IMAGE = "IMAGE";
    public static final String TYPE_VIDEO = "VIDEO";

    public static final String SCENE_AURORA = "AURORA";
    public static final String SCENE_LIQUID = "LIQUID";
    public static final String SCENE_STARFIELD = "STARFIELD";
    public static final String SCENE_NEON_WAVE = "NEON_WAVE";
    public static final String SCENE_PRISM_ORBIT = "PRISM_ORBIT";

    public String backgroundType;
    public int solidColor;
    public GradientConfig gradientConfig;
    public String imageUri;
    public String videoUri;

    // 120fps Procedural Motion Shader settings
    public String motionScene = SCENE_AURORA;
    public int motionPrimaryColor = Color.parseColor("#22D3A6");
    public int motionAccentColor = Color.parseColor("#6366F1");
    public float motionSpeed = 1.0f; // 0.25f to 2.0f

    // Finishing adjustments
    public int dimPercent; // 0 - 80%
    public int blurRadius; // 0 - 25

    // Playback & Engine Settings
    public boolean restartVideoOnScreenOn = true;
    public boolean showCountersOnWallpaper = true;
    public int targetFps = 0; // 0 = Auto (Display Native max, e.g. 120Hz), 60, 90, 120
    public boolean adaptiveRefreshRate = true;
    public boolean enableParallax = true;
    public boolean autoCheckUpdates = true;

    public WallpaperConfig() {
        this.backgroundType = TYPE_MOTION;
        this.solidColor = Color.parseColor("#080A0F");
        this.gradientConfig = new GradientConfig(true, GradientConfig.TYPE_LINEAR, 135, Color.parseColor("#080A0F"), Color.parseColor("#182238"));
        this.imageUri = null;
        this.videoUri = null;
        this.motionScene = SCENE_AURORA;
        this.motionPrimaryColor = Color.parseColor("#22D3A6");
        this.motionAccentColor = Color.parseColor("#6366F1");
        this.motionSpeed = 1.0f;
        this.dimPercent = 15;
        this.blurRadius = 0;
        this.restartVideoOnScreenOn = true;
        this.showCountersOnWallpaper = true;
        this.targetFps = 0;
        this.adaptiveRefreshRate = true;
        this.enableParallax = true;
        this.autoCheckUpdates = true;
    }

    public WallpaperConfig copy() {
        return fromJsonObject(toJsonObject());
    }

    public JSONObject toJsonObject() {
        JSONObject json = new JSONObject();
        try {
            json.put("backgroundType", backgroundType);
            json.put("solidColor", solidColor);
            json.put("gradientConfig", gradientConfig != null ? gradientConfig.toJsonObject() : null);
            json.put("imageUri", imageUri);
            json.put("videoUri", videoUri);
            json.put("motionScene", motionScene);
            json.put("motionPrimaryColor", motionPrimaryColor);
            json.put("motionAccentColor", motionAccentColor);
            json.put("motionSpeed", (double) motionSpeed);
            json.put("dimPercent", dimPercent);
            json.put("blurRadius", blurRadius);
            json.put("restartVideoOnScreenOn", restartVideoOnScreenOn);
            json.put("showCountersOnWallpaper", showCountersOnWallpaper);
            json.put("targetFps", targetFps);
            json.put("adaptiveRefreshRate", adaptiveRefreshRate);
            json.put("enableParallax", enableParallax);
            json.put("autoCheckUpdates", autoCheckUpdates);
        } catch (JSONException ignored) {}
        return json;
    }

    public static WallpaperConfig fromJsonObject(JSONObject json) {
        if (json == null) return new WallpaperConfig();
        WallpaperConfig config = new WallpaperConfig();
        config.backgroundType = json.optString("backgroundType", TYPE_GRADIENT);
        config.solidColor = json.optInt("solidColor", Color.parseColor("#080A0F"));
        config.gradientConfig = GradientConfig.fromJsonObject(json.optJSONObject("gradientConfig"));
        config.imageUri = json.isNull("imageUri") ? null : json.optString("imageUri", null);
        config.videoUri = json.isNull("videoUri") ? null : json.optString("videoUri", null);
        config.motionScene = json.optString("motionScene", SCENE_AURORA);
        config.motionPrimaryColor = json.optInt("motionPrimaryColor", Color.parseColor("#22D3A6"));
        config.motionAccentColor = json.optInt("motionAccentColor", Color.parseColor("#6366F1"));
        config.motionSpeed = (float) json.optDouble("motionSpeed", 1.0);
        config.dimPercent = json.optInt("dimPercent", 15);
        config.blurRadius = json.optInt("blurRadius", 0);
        config.restartVideoOnScreenOn = json.optBoolean("restartVideoOnScreenOn", true);
        config.showCountersOnWallpaper = json.optBoolean("showCountersOnWallpaper", true);
        config.targetFps = json.optInt("targetFps", 0);
        config.adaptiveRefreshRate = json.optBoolean("adaptiveRefreshRate", true);
        config.enableParallax = json.optBoolean("enableParallax", true);
        config.autoCheckUpdates = json.optBoolean("autoCheckUpdates", true);
        return config;
    }
}
