/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import sh.usaid.weather.core.WeatherBriefing;
import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;
import sh.usaid.weather.core.WeatherParser;

/**
 * Local storage for saved cities, current location, preferences, cached weather payloads,
 * and cached on-device AI briefings.
 */
public final class WeatherRepository {

    private static final String PREFS = "leap_weather_prefs";
    private static final String CACHE_PREFS = "leap_weather_cache";

    private static final String KEY_LOCATIONS = "saved_locations";
    private static final String KEY_CURRENT_LOC = "current_location";
    private static final String KEY_METRIC = "use_metric";
    private static final String KEY_PIRATE_KEY = "pirate_api_key";
    private static final String KEY_AI_ENABLED = "ai_enabled";
    private static final String KEY_AI_STYLE = "ai_style";
    private static final String KEY_HAPTICS = "haptics_enabled";
    private static final String KEY_TEXT_SCALE = "text_scale";

    private final SharedPreferences prefs;
    private final SharedPreferences cache;

    public WeatherRepository(Context context) {
        Context app = context.getApplicationContext();
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.cache = app.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE);
    }

    public boolean isMetric() {
        return prefs.getBoolean(KEY_METRIC, false);
    }

    public void setMetric(boolean metric) {
        prefs.edit().putBoolean(KEY_METRIC, metric).apply();
    }

    public String getPirateApiKey() {
        return prefs.getString(KEY_PIRATE_KEY, "");
    }

    public void setPirateApiKey(String key) {
        prefs.edit().putString(KEY_PIRATE_KEY, key == null ? "" : key.trim()).apply();
    }

    public boolean isAiEnabled() {
        return prefs.getBoolean(KEY_AI_ENABLED, true);
    }

    public void setAiEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AI_ENABLED, enabled).apply();
    }

    public String getAiStyle() {
        return prefs.getString(KEY_AI_STYLE, WeatherBriefing.STYLE_BALANCED);
    }

    public void setAiStyle(String style) {
        prefs.edit().putString(KEY_AI_STYLE, style).apply();
    }

    public boolean isHapticsEnabled() {
        return prefs.getBoolean(KEY_HAPTICS, true);
    }

    public void setHapticsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_HAPTICS, enabled).apply();
    }

    /** User-chosen in-app text scale multiplier (0.88f Small, 1.0f Default, 1.14f Large, 1.28f XL). */
    public float getTextScale() {
        float s = prefs.getFloat(KEY_TEXT_SCALE, 1.0f);
        return Math.max(0.85f, Math.min(1.35f, s));
    }

    public void setTextScale(float scale) {
        float clamped = Math.max(0.85f, Math.min(1.35f, scale));
        prefs.edit().putFloat(KEY_TEXT_SCALE, clamped).apply();
    }

    public SavedLocation getCurrentLocation() {
        String raw = prefs.getString(KEY_CURRENT_LOC, null);
        if (raw == null) return null;
        try {
            return fromJson(new JSONObject(raw), true);
        } catch (JSONException e) {
            return null;
        }
    }

    public void setCurrentLocation(SavedLocation loc) {
        if (loc == null) return;
        try {
            prefs.edit().putString(KEY_CURRENT_LOC, toJson(loc).toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    public List<SavedLocation> getSavedLocations() {
        List<SavedLocation> out = new ArrayList<>();
        String raw = prefs.getString(KEY_LOCATIONS, null);
        if (raw == null) {
            return out;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                out.add(fromJson(arr.getJSONObject(i), false));
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    public boolean isLocationSaved(String id) {
        for (SavedLocation l : getSavedLocations()) {
            if (l.id.equals(id)) return true;
        }
        return false;
    }

    public void addSavedLocation(SavedLocation loc) {
        List<SavedLocation> list = getSavedLocations();
        for (SavedLocation existing : list) {
            if (existing.id.equals(loc.id)) return;
        }
        list.add(new SavedLocation(loc.id, loc.name, loc.region, loc.country,
                loc.lat, loc.lon, loc.timezone, false));
        saveLocations(list);
    }

    public void removeSavedLocation(String id) {
        List<SavedLocation> list = getSavedLocations();
        List<SavedLocation> kept = new ArrayList<>();
        for (SavedLocation l : list) {
            if (!l.id.equals(id)) kept.add(l);
        }
        saveLocations(kept);
    }

    private void saveLocations(List<SavedLocation> list) {
        JSONArray arr = new JSONArray();
        for (SavedLocation l : list) {
            try {
                arr.put(toJson(l));
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString(KEY_LOCATIONS, arr.toString()).apply();
    }

    public void cacheWeather(String locationId, WeatherNetwork.FetchResult res) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("fetchedAt", res.snapshot.fetchedAtMillis);
            obj.put("forecast", res.forecastJson);
            if (res.aqiJson != null) obj.put("aqi", res.aqiJson);
            if (res.nwsJson != null) obj.put("nws", res.nwsJson);
            if (res.pirateJson != null) obj.put("pirate", res.pirateJson);
            cache.edit().putString("w_" + locationId, obj.toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    public WeatherSnapshot getCachedWeather(String locationId) {
        String raw = cache.getString("w_" + locationId, null);
        if (raw == null) return null;
        try {
            JSONObject obj = new JSONObject(raw);
            long fetchedAt = obj.optLong("fetchedAt", System.currentTimeMillis());
            WeatherSnapshot snap = WeatherParser.parseOpenMeteo(
                    obj.getString("forecast"),
                    obj.optString("aqi", null),
                    obj.optString("nws", null),
                    obj.optString("pirate", null),
                    fetchedAt);
            // Restore cached AI summary if it matches current style/metric
            String aiKey = aiCacheKey(locationId);
            String aiRaw = cache.getString(aiKey, null);
            if (aiRaw != null) {
                JSONObject aiObj = new JSONObject(aiRaw);
                if (System.currentTimeMillis() - aiObj.optLong("ts", 0) < 90 * 60 * 1000L) {
                    snap.aiSummary = aiObj.optString("text", null);
                    snap.aiSource = aiObj.optString("source", null);
                }
            }
            return snap;
        } catch (Exception e) {
            return null;
        }
    }

    public void cacheAiSummary(String locationId, String text, String source) {
        if (text == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("text", text);
            o.put("source", source);
            o.put("ts", System.currentTimeMillis());
            cache.edit().putString(aiCacheKey(locationId), o.toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    public void clearAiCache() {
        SharedPreferences.Editor ed = cache.edit();
        for (String k : cache.getAll().keySet()) {
            if (k.startsWith("ai_")) ed.remove(k);
        }
        ed.apply();
    }

    private String aiCacheKey(String locationId) {
        return "ai_" + locationId + "_" + (isMetric() ? "m" : "i") + "_" + getAiStyle();
    }

    private static JSONObject toJson(SavedLocation l) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", l.id);
        o.put("name", l.name);
        o.put("region", l.region);
        o.put("country", l.country);
        o.put("lat", l.lat);
        o.put("lon", l.lon);
        o.put("tz", l.timezone);
        return o;
    }

    private static SavedLocation fromJson(JSONObject o, boolean isCurrent) {
        return new SavedLocation(
                o.optString("id", "current"),
                o.optString("name", "Current location"),
                o.optString("region", ""),
                o.optString("country", ""),
                o.optDouble("lat", 0.0),
                o.optDouble("lon", 0.0),
                o.optString("tz", "auto"),
                isCurrent);
    }
}
