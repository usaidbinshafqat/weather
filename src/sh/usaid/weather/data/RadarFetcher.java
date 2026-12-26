/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.data;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Fetches live precipitation radar frames from RainViewer (past 2 hours + nowcast)
 * and zero-key rich street/city map tiles (Esri World_Street_Map with OSM fallback).
 *
 * Buffers HTTP bytes fully before BitmapFactory.decodeByteArray to avoid Android's
 * chunked InputStream decode failures, and exposes synchronous LRU cache lookups
 * so RadarMapView paints cached tiles on frame 0.
 */
public final class RadarFetcher {

    private static final String TAG = "LeapRadar";
    private static final String USER_AGENT = "LeapWeather/1.1 (Android; open-source)";
    /** RainViewer free public radar tiles cap at zoom 7 (higher zooms over-zoom z=7). */
    public static final int MAX_RADAR_ZOOM = 7;

    private static final LruCache<String, Bitmap> TILE_CACHE = new LruCache<String, Bitmap>(32 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };

    private RadarFetcher() {}

    public static final class RadarFrame {
        public final long timeEpochSec;
        public final String path;
        public final boolean isForecast;

        public RadarFrame(long timeEpochSec, String path, boolean isForecast) {
            this.timeEpochSec = timeEpochSec;
            this.path = path;
            this.isForecast = isForecast;
        }
    }

    public static final class RadarManifest {
        public final String host;
        public final List<RadarFrame> frames;

        public RadarManifest(String host, List<RadarFrame> frames) {
            this.host = host;
            this.frames = frames;
        }
    }

    public static RadarManifest fetchManifest() {
        String json = WeatherNetwork.safeHttpGet(
                "https://api.rainviewer.com/public/weather-maps.json", "application/json");
        List<RadarFrame> frames = new ArrayList<>();
        if (json == null) return new RadarManifest("https://tilecache.rainviewer.com", frames);
        try {
            JSONObject root = new JSONObject(json);
            String host = root.optString("host", "https://tilecache.rainviewer.com");
            JSONObject radar = root.optJSONObject("radar");
            if (radar != null) {
                JSONArray past = radar.optJSONArray("past");
                if (past != null) {
                    for (int i = 0; i < past.length(); i++) {
                        JSONObject f = past.getJSONObject(i);
                        frames.add(new RadarFrame(f.optLong("time"), f.optString("path"), false));
                    }
                }
                JSONArray nowcast = radar.optJSONArray("nowcast");
                if (nowcast != null) {
                    for (int i = 0; i < nowcast.length(); i++) {
                        JSONObject f = nowcast.getJSONObject(i);
                        frames.add(new RadarFrame(f.optLong("time"), f.optString("path"), true));
                    }
                }
            }
            return new RadarManifest(host, frames);
        } catch (Exception e) {
            Log.w(TAG, "Failed parsing RainViewer manifest", e);
            return new RadarManifest("https://tilecache.rainviewer.com", frames);
        }
    }

    private static String baseCacheKey(int z, int wx, int y) {
        return "street_" + z + "_" + wx + "_" + y;
    }

    private static String radarCacheKey(String framePath, int z, int wx, int y) {
        return "rad_" + framePath + "_" + z + "_" + wx + "_" + y;
    }

    /** Fast synchronous cache hit lookup for onDraw(). */
    public static Bitmap getCachedBaseTile(int z, int x, int y) {
        int max = 1 << z;
        int wx = ((x % max) + max) % max;
        if (y < 0 || y >= max) return null;
        return TILE_CACHE.get(baseCacheKey(z, wx, y));
    }

    /** Fast synchronous cache hit lookup for onDraw(). */
    public static Bitmap getCachedRadarTile(String framePath, int z, int x, int y) {
        if (framePath == null || framePath.isEmpty()) return null;
        int max = 1 << z;
        int wx = ((x % max) + max) % max;
        if (y < 0 || y >= max) return null;
        return TILE_CACHE.get(radarCacheKey(framePath, z, wx, y));
    }

    /**
     * Loads a zero-key rich street/city map tile (Esri World_Street_Map with OSM fallback).
     * Dark mode styling is applied via ColorMatrix in RadarMapView so one tile serves both themes.
     */
    public static Bitmap loadBaseTile(int z, int x, int y) {
        int max = 1 << z;
        int wx = ((x % max) + max) % max;
        if (y < 0 || y >= max) return null;
        String key = baseCacheKey(z, wx, y);
        Bitmap cached = TILE_CACHE.get(key);
        if (cached != null) return cached;

        // Primary: Esri World_Street_Map (zero API key, CloudFront CDN, {z}/{y}/{x})
        String esriUrl = String.format(Locale.US,
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/%d/%d/%d",
                z, y, wx);
        Bitmap bmp = downloadBitmap(esriUrl);

        if (bmp == null) {
            // Secondary: OpenStreetMap standard tiles (zero API key, {z}/{x}/{y})
            String osmUrl = String.format(Locale.US,
                    "https://tile.openstreetmap.org/%d/%d/%d.png", z, wx, y);
            bmp = downloadBitmap(osmUrl);
        }

        if (bmp != null) {
            TILE_CACHE.put(key, bmp);
        }
        return bmp;
    }

    /** Loads a RainViewer precipitation tile (caller caps z <= MAX_RADAR_ZOOM). */
    public static Bitmap loadRadarTile(String host, String framePath, int z, int x, int y) {
        if (framePath == null || framePath.isEmpty() || z > MAX_RADAR_ZOOM) return null;
        int max = 1 << z;
        int wx = ((x % max) + max) % max;
        if (y < 0 || y >= max) return null;
        String key = radarCacheKey(framePath, z, wx, y);
        Bitmap cached = TILE_CACHE.get(key);
        if (cached != null) return cached;

        // Color scheme 2 = Universal Blue (clean rain/snow palette), smooth=1, snow=1
        String url = String.format(Locale.US,
                "%s%s/256/%d/%d/%d/2/1_1.png", host, framePath, z, wx, y);
        Bitmap bmp = downloadBitmap(url);
        if (bmp != null) {
            TILE_CACHE.put(key, bmp);
        }
        return bmp;
    }

    private static Bitmap downloadBitmap(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(6_000);
            conn.setReadTimeout(7_000);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "image/png,image/jpeg,image/*;q=0.9");
            int code = conn.getResponseCode();
            if (code != 200) {
                Log.w(TAG, "HTTP " + code + " for " + urlStr);
                return null;
            }
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream(16 * 1024)) {
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > 2 * 1024 * 1024) return null;
                    out.write(buf, 0, n);
                }
                byte[] bytes = out.toByteArray();
                if (bytes.length == 0) return null;
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            }
        } catch (Exception e) {
            Log.w(TAG, "Tile download failed: " + urlStr + " (" + e.getMessage() + ")");
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
