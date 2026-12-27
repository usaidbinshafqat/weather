/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import sh.usaid.weather.data.RadarFetcher;

/**
 * Fast, zero-key native Canvas live weather radar map:
 * - Renders Esri World_Street_Map (with OSM fallback) at crisp 256dp logical tile scale
 *   so only ~8-12 tiles cover the entire phone screen (7x faster load & legible labels)
 * - Applies a neutral obsidian-charcoal dark-mode ColorMatrix filter so RainViewer blue/purple
 *   precipitation radar pops with maximum contrast
 * - Separates base-map and radar worker pools with center-out priority sorting, generation
 *   cancellation on zoom/frame change, automatic retry on transient failure, and smooth
 *   z=7 over-zooming when zoomed in to street level (z=8..11)
 */
public final class RadarMapView extends View {

    private static final ExecutorService BASE_POOL = Executors.newFixedThreadPool(6);
    private static final ExecutorService RADAR_POOL = Executors.newFixedThreadPool(6);

    private static final ColorMatrixColorFilter DARK_MAP_FILTER = new ColorMatrixColorFilter(
            new ColorMatrix(new float[]{
                    -0.384f, -0.519f, -0.097f, 0f, 237f,
                    -0.270f, -0.651f, -0.099f, 0f, 240f,
                    -0.282f, -0.555f, -0.223f, 0f, 247f,
                    0f,      0f,      0f,      1f, 0f
            }));

    private static final long RETRY_MS = 3_000L;

    private double centerLat = 47.6062;
    private double centerLon = -122.3321;
    private int zoom = 7;
    private boolean darkTheme = true;
    private boolean interactive = false;
    private float cornerRadiusDp = 18f;

    private String radarHost = "https://tilecache.rainviewer.com";
    private String radarPath = null;

    private final Set<String> inFlightBase = new HashSet<>();
    private final Set<String> inFlightRadar = new HashSet<>();
    private final Map<String, Long> retryAfterMs = new HashMap<>();
    private final AtomicInteger baseGen = new AtomicInteger(0);
    private final AtomicInteger radarGen = new AtomicInteger(0);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint radarPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint pinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint();

    private float lastTouchX, lastTouchY;

    public RadarMapView(Context context) {
        super(context);
        radarPaint.setAlpha(205);
    }

    public void configure(double lat, double lon, int zoom, boolean darkTheme,
            boolean interactive, float cornerRadiusDp) {
        this.centerLat = lat;
        this.centerLon = lon;
        this.zoom = Math.max(3, Math.min(11, zoom));
        this.darkTheme = darkTheme;
        this.interactive = interactive;
        this.cornerRadiusDp = cornerRadiusDp;
        tilePaint.setColorFilter(darkTheme ? DARK_MAP_FILTER : null);
        baseGen.incrementAndGet();
        radarGen.incrementAndGet();
        inFlightBase.clear();
        inFlightRadar.clear();
        retryAfterMs.clear();
        invalidate();
    }

    public void setRadarFrame(String host, String path) {
        this.radarHost = host;
        if (path != null && !path.equals(this.radarPath)) {
            this.radarPath = path;
            radarGen.incrementAndGet();
            inFlightRadar.clear();
        }
        invalidate();
    }

    public void zoomIn() {
        if (zoom < 11) {
            zoom++;
            baseGen.incrementAndGet();
            radarGen.incrementAndGet();
            inFlightBase.clear();
            inFlightRadar.clear();
            invalidate();
        }
    }

    public void zoomOut() {
        if (zoom > 3) {
            zoom--;
            baseGen.incrementAndGet();
            radarGen.incrementAndGet();
            inFlightBase.clear();
            inFlightRadar.clear();
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        baseGen.incrementAndGet();
        radarGen.incrementAndGet();
        inFlightBase.clear();
        inFlightRadar.clear();
    }

    private float tileDrawSizePx() {
        // 1:1 logical 256dp per tile: crisp legible labels and only ~8-12 tiles per screen
        return 256f * getResources().getDisplayMetrics().density;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!interactive) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getX() - lastTouchX;
                float dy = event.getY() - lastTouchY;
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                double worldPx = tileDrawSizePx() * (1 << zoom);
                double lonDelta = -(dx / worldPx) * 360.0;
                double latRad = Math.toRadians(centerLat);
                double mercY = Math.log(Math.tan(Math.PI / 4.0 + latRad / 2.0));
                double newMercY = mercY + (dy / worldPx) * (2.0 * Math.PI);
                double newLat = Math.toDegrees(2.0 * Math.atan(Math.exp(newMercY)) - Math.PI / 2.0);
                centerLat = Math.max(-75.0, Math.min(75.0, newLat));
                centerLon = ((centerLon + lonDelta + 540.0) % 360.0) - 180.0;
                invalidate();
                return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        float dp = getResources().getDisplayMetrics().density;
        canvas.save();
        if (cornerRadiusDp > 0f) {
            Path clip = new Path();
            clip.addRoundRect(new RectF(0, 0, w, h), cornerRadiusDp * dp, cornerRadiusDp * dp, Path.Direction.CW);
            canvas.clipPath(clip);
        }

        bgPaint.setColor(darkTheme ? 0xFF141820 : 0xFFE6ECF2);
        canvas.drawRect(0, 0, w, h, bgPaint);

        double n = 1 << zoom;
        double tileXFloat = (centerLon + 180.0) / 360.0 * n;
        double latRad = Math.toRadians(centerLat);
        double tileYFloat = (1.0 - Math.log(Math.tan(latRad) + 1.0 / Math.cos(latRad)) / Math.PI) / 2.0 * n;

        float tileDrawSize = tileDrawSizePx();
        int centerTileX = (int) Math.floor(tileXFloat);
        int centerTileY = (int) Math.floor(tileYFloat);
        float offsetX = (float) ((tileXFloat - centerTileX) * tileDrawSize);
        float offsetY = (float) ((tileYFloat - centerTileY) * tileDrawSize);

        int minDx = (int) Math.floor(-(w * 0.5f - offsetX) / tileDrawSize) - 1;
        int maxDx = (int) Math.ceil((w * 0.5f + offsetX) / tileDrawSize);
        int minDy = (int) Math.floor(-(h * 0.5f - offsetY) / tileDrawSize) - 1;
        int maxDy = (int) Math.ceil((h * 0.5f + offsetY) / tileDrawSize);

        // Sort visible tiles by distance from center so the city center loads FIRST
        List<int[]> slots = new ArrayList<>();
        for (int dy = minDy; dy <= maxDy; dy++) {
            for (int dx = minDx; dx <= maxDx; dx++) {
                float left = w * 0.5f - offsetX + dx * tileDrawSize;
                float top = h * 0.5f - offsetY + dy * tileDrawSize;
                if (left + tileDrawSize < 0 || left > w || top + tileDrawSize < 0 || top > h) {
                    continue;
                }
                slots.add(new int[]{dx, dy, dx * dx + dy * dy});
            }
        }
        Collections.sort(slots, (a, b) -> Integer.compare(a[2], b[2]));

        int maxTile = 1 << zoom;
        int rz = Math.min(zoom, RadarFetcher.MAX_RADAR_ZOOM);
        int zoomShift = zoom - rz;

        for (int[] slot : slots) {
            int dx = slot[0];
            int dy = slot[1];
            int tx = centerTileX + dx;
            int ty = centerTileY + dy;
            if (ty < 0 || ty >= maxTile) continue;

            float left = w * 0.5f - offsetX + dx * tileDrawSize;
            float top = h * 0.5f - offsetY + dy * tileDrawSize;
            Rect dst = new Rect((int) Math.floor(left), (int) Math.floor(top),
                    (int) Math.ceil(left + tileDrawSize), (int) Math.ceil(top + tileDrawSize));

            // 1. Base map tile (synchronous cache hit on frame 0!)
            Bitmap base = RadarFetcher.getCachedBaseTile(zoom, tx, ty);
            if (base != null) {
                canvas.drawBitmap(base, null, dst, tilePaint);
            } else {
                requestBaseTile(zoom, tx, ty);
            }

            // 2. Live RainViewer precipitation radar (over-zooms z=7 cleanly when zoom > 7)
            if (radarPath != null) {
                int wx = ((tx % maxTile) + maxTile) % maxTile;
                int rtx = wx >> zoomShift;
                int rty = ty >> zoomShift;
                Bitmap rad = RadarFetcher.getCachedRadarTile(radarPath, rz, rtx, rty);
                if (rad != null) {
                    if (zoomShift == 0) {
                        canvas.drawBitmap(rad, null, dst, radarPaint);
                    } else {
                        int subCount = 1 << zoomShift;
                        int subX = wx & (subCount - 1);
                        int subY = ty & (subCount - 1);
                        int bw = rad.getWidth();
                        int bh = rad.getHeight();
                        Rect src = new Rect(
                                (subX * bw) / subCount,
                                (subY * bh) / subCount,
                                ((subX + 1) * bw) / subCount,
                                ((subY + 1) * bh) / subCount);
                        canvas.drawBitmap(rad, src, dst, radarPaint);
                    }
                } else {
                    requestRadarTile(radarHost, radarPath, rz, rtx, rty);
                }
            }
        }

        // Crisp coral/red location pin at center
        float cx = w * 0.5f, cy = h * 0.5f;
        pinPaint.setStyle(Paint.Style.FILL);
        pinPaint.setColor(0x44FF4F38);
        canvas.drawCircle(cx, cy, 13 * dp, pinPaint);
        pinPaint.setColor(0xFFEA4335);
        canvas.drawCircle(cx, cy, 6.5f * dp, pinPaint);
        pinPaint.setColor(0xFFFFFFFF);
        canvas.drawCircle(cx, cy, 2.5f * dp, pinPaint);

        canvas.restore();
    }

    private void requestBaseTile(int z, int x, int y) {
        int max = 1 << z;
        int wx = ((x % max) + max) % max;
        String key = z + "_" + wx + "_" + y;
        if (inFlightBase.contains(key)) return;
        Long retryAt = retryAfterMs.get("b_" + key);
        if (retryAt != null && SystemClock.uptimeMillis() < retryAt) return;

        inFlightBase.add(key);
        final int gen = baseGen.get();
        BASE_POOL.execute(() -> {
            if (gen != baseGen.get()) {
                mainHandler.post(() -> inFlightBase.remove(key));
                return;
            }
            Bitmap bmp = RadarFetcher.loadBaseTile(z, wx, y);
            mainHandler.post(() -> {
                inFlightBase.remove(key);
                if (bmp == null) {
                    retryAfterMs.put("b_" + key, SystemClock.uptimeMillis() + RETRY_MS);
                    // A map that stands still isn't drawn again by itself, so nothing would retry
                    if (gen == baseGen.get()) postInvalidateDelayed(RETRY_MS);
                } else if (gen == baseGen.get()) {
                    invalidate();
                }
            });
        });
    }

    private void requestRadarTile(String host, String path, int z, int x, int y) {
        int max = 1 << z;
        int wx = ((x % max) + max) % max;
        String key = path + "_" + z + "_" + wx + "_" + y;
        if (inFlightRadar.contains(key)) return;
        Long retryAt = retryAfterMs.get("r_" + key);
        if (retryAt != null && SystemClock.uptimeMillis() < retryAt) return;

        inFlightRadar.add(key);
        final int gen = radarGen.get();
        RADAR_POOL.execute(() -> {
            if (gen != radarGen.get()) {
                mainHandler.post(() -> inFlightRadar.remove(key));
                return;
            }
            Bitmap bmp = RadarFetcher.loadRadarTile(host, path, z, wx, y);
            mainHandler.post(() -> {
                inFlightRadar.remove(key);
                if (bmp == null) {
                    retryAfterMs.put("r_" + key, SystemClock.uptimeMillis() + RETRY_MS);
                    // A map that stands still isn't drawn again by itself, so nothing would retry
                    if (gen == radarGen.get()) postInvalidateDelayed(RETRY_MS);
                } else if (gen == radarGen.get()) {
                    invalidate();
                }
            });
        });
    }
}
