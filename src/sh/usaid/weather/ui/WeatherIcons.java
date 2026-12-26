/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import sh.usaid.weather.core.WmoWeather.IconKind;

/**
 * Crisp, Pixel Weather-inspired multi-tone vector icons drawn cleanly via Android Canvas
 * at native screen density (zero blurry bitmaps, zero emojis).
 */
public final class WeatherIcons {

    private WeatherIcons() {}

    public static void drawWeatherIcon(Canvas c, float cx, float cy, float size,
            IconKind kind, boolean onDarkSurface) {
        float r = size * 0.5f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);

        int cloudStroke = onDarkSurface ? 0xFFC5CDD8 : 0xFF5D6570;
        int cloudFill = onDarkSurface ? 0xFF141820 : 0xFFFFFFFF;
        int sunGold = 0xFFFFB800;
        int moonBlue = onDarkSurface ? 0xFF8AB4F8 : 0xFF2B67F6;
        int dropBlue = onDarkSurface ? 0xFF66B2FF : 0xFF247BFF;
        int snowBlue = onDarkSurface ? 0xFFB8E2FF : 0xFF5FA8F5;

        switch (kind) {
            case CLEAR_DAY:
                drawScallopedSun(c, cx, cy, r * 0.78f, sunGold);
                break;

            case CLEAR_NIGHT:
                drawCrescentMoon(c, cx, cy, r * 0.74f, moonBlue, onDarkSurface ? 0xFF11141C : 0xFFFFFFFF);
                break;

            case PARTLY_CLOUDY_DAY:
                drawScallopedSun(c, cx - r * 0.14f, cy - r * 0.22f, r * 0.48f, sunGold);
                drawOutlinedCloud(c, cx + r * 0.08f, cy + r * 0.18f, r * 0.68f, cloudFill, cloudStroke);
                break;

            case PARTLY_CLOUDY_NIGHT:
                drawCrescentMoon(c, cx - r * 0.20f, cy - r * 0.24f, r * 0.48f, moonBlue,
                        onDarkSurface ? 0xFF11141C : 0xFFFFFFFF);
                drawOutlinedCloud(c, cx + r * 0.08f, cy + r * 0.18f, r * 0.68f, cloudFill, cloudStroke);
                break;

            case CLOUDY:
                drawOutlinedCloud(c, cx, cy + r * 0.06f, r * 0.80f, cloudFill, cloudStroke);
                break;

            case FOG:
                drawOutlinedCloud(c, cx, cy - r * 0.14f, r * 0.68f, cloudFill, cloudStroke);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(2f, size * 0.065f));
                p.setColor(cloudStroke);
                c.drawLine(cx - r * 0.55f, cy + r * 0.44f, cx + r * 0.55f, cy + r * 0.44f, p);
                c.drawLine(cx - r * 0.36f, cy + r * 0.68f, cx + r * 0.42f, cy + r * 0.68f, p);
                break;

            case DRIZZLE:
                drawOutlinedCloud(c, cx, cy - r * 0.16f, r * 0.70f, cloudFill, cloudStroke);
                drawRaindrop(c, cx + r * 0.06f, cy + r * 0.52f, r * 0.22f, dropBlue);
                break;

            case RAIN:
                drawOutlinedCloud(c, cx, cy - r * 0.18f, r * 0.70f, cloudFill, cloudStroke);
                drawRaindrop(c, cx - r * 0.22f, cy + r * 0.46f, r * 0.20f, dropBlue);
                drawRaindrop(c, cx + r * 0.20f, cy + r * 0.54f, r * 0.20f, dropBlue);
                break;

            case HEAVY_RAIN:
                drawOutlinedCloud(c, cx, cy - r * 0.20f, r * 0.70f, cloudFill, cloudStroke);
                drawRaindrop(c, cx - r * 0.32f, cy + r * 0.42f, r * 0.17f, dropBlue);
                drawRaindrop(c, cx, cy + r * 0.56f, r * 0.19f, dropBlue);
                drawRaindrop(c, cx + r * 0.32f, cy + r * 0.42f, r * 0.17f, dropBlue);
                break;

            case SNOW:
                drawOutlinedCloud(c, cx, cy - r * 0.18f, r * 0.70f, cloudFill, cloudStroke);
                drawSnowflakeDot(c, cx - r * 0.26f, cy + r * 0.46f, r * 0.14f, snowBlue);
                drawSnowflakeDot(c, cx + r * 0.02f, cy + r * 0.60f, r * 0.14f, snowBlue);
                drawSnowflakeDot(c, cx + r * 0.30f, cy + r * 0.46f, r * 0.14f, snowBlue);
                break;

            case STORM:
                drawOutlinedCloud(c, cx, cy - r * 0.20f, r * 0.72f, cloudFill, cloudStroke);
                drawLightningBolt(c, cx + r * 0.02f, cy + r * 0.46f, r * 0.34f, sunGold);
                drawRaindrop(c, cx - r * 0.34f, cy + r * 0.48f, r * 0.15f, dropBlue);
                break;
        }
    }

    /** Exact Pixel Weather scalloped 10-petal sunny badge glyph. */
    public static void drawScallopedSun(Canvas c, float cx, float cy, float radius, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        Path path = buildScallopedPath(cx, cy, radius, 10, 0.10f);
        c.drawPath(path, p);
    }

    public static void drawCrescentMoon(Canvas c, float cx, float cy, float radius, int color, int cutoutBg) {
        int save = c.saveLayer(cx - radius * 1.4f, cy - radius * 1.4f,
                cx + radius * 1.4f, cy + radius * 1.4f, null);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawCircle(cx, cy, radius, p);

        p.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
        c.drawCircle(cx + radius * 0.48f, cy - radius * 0.22f, radius * 0.84f, p);
        c.restoreToCount(save);
    }

    public static void drawOutlinedCloud(Canvas c, float cx, float cy, float radius, int fillColor, int strokeColor) {
        Path path = new Path();
        float w = radius * 1.95f;
        float h = radius * 1.15f;
        float left = cx - w * 0.5f;
        float bottom = cy + h * 0.42f;
        float baseR = h * 0.38f;

        path.moveTo(left + baseR, bottom);
        path.lineTo(cx + w * 0.5f - baseR * 0.9f, bottom);
        RectF rightArc = new RectF(cx + w * 0.5f - baseR * 1.8f, bottom - baseR * 1.8f,
                cx + w * 0.5f, bottom);
        path.arcTo(rightArc, 90f, -155f, false);

        RectF topArc = new RectF(cx - radius * 0.62f, cy - h * 0.58f,
                cx + radius * 0.52f, cy + h * 0.36f);
        path.arcTo(topArc, -20f, -165f, false);

        RectF leftArc = new RectF(left, bottom - baseR * 1.95f,
                left + baseR * 1.95f, bottom);
        path.arcTo(leftArc, 200f, -110f, false);
        path.close();

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(fillColor);
        c.drawPath(path, fill);

        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(2f, radius * 0.14f));
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setColor(strokeColor);
        c.drawPath(path, stroke);
    }

    private static void drawRaindrop(Canvas c, float cx, float cy, float r, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        Path path = new Path();
        path.moveTo(cx, cy - r * 1.25f);
        path.cubicTo(cx + r * 0.95f, cy - r * 0.1f, cx + r * 0.95f, cy + r * 0.9f, cx, cy + r * 0.95f);
        path.cubicTo(cx - r * 0.95f, cy + r * 0.9f, cx - r * 0.95f, cy - r * 0.1f, cx, cy - r * 1.25f);
        path.close();
        c.drawPath(path, p);
    }

    private static void drawSnowflakeDot(Canvas c, float cx, float cy, float r, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.8f, r * 0.38f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        for (int i = 0; i < 3; i++) {
            double ang = i * Math.PI / 3.0;
            float dx = (float) Math.cos(ang) * r;
            float dy = (float) Math.sin(ang) * r;
            c.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, p);
        }
    }

    private static void drawLightningBolt(Canvas c, float cx, float cy, float r, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        Path path = new Path();
        path.moveTo(cx + r * 0.15f, cy - r * 1.0f);
        path.lineTo(cx - r * 0.45f, cy + r * 0.08f);
        path.lineTo(cx + r * 0.02f, cy + r * 0.08f);
        path.lineTo(cx - r * 0.20f, cy + r * 1.05f);
        path.lineTo(cx + r * 0.48f, cy - r * 0.12f);
        path.lineTo(cx + r * 0.02f, cy - r * 0.12f);
        path.close();
        c.drawPath(path, p);
    }

    /** Smooth Material 3 Expressive scalloped flower/cookie contour used by Sun, UV, and Visibility cards. */
    public static Path buildScallopedPath(float cx, float cy, float radius, int petals, float depthFraction) {
        Path path = new Path();
        int steps = petals * 16;
        for (int i = 0; i <= steps; i++) {
            double t = (2.0 * Math.PI * i) / steps;
            double r = radius * (1.0 - depthFraction * 0.5 + depthFraction * 0.5 * Math.cos(petals * t));
            float x = cx + (float) (r * Math.cos(t));
            float y = cy + (float) (r * Math.sin(t));
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.close();
        return path;
    }

    /** Lightweight View wrapper to embed crisp vector weather icons anywhere in layouts. */
    public static final class WeatherIconView extends View {
        private IconKind kind = IconKind.CLEAR_DAY;
        private boolean onDark = true;

        public WeatherIconView(Context context) {
            super(context);
        }

        public void setIcon(IconKind kind, boolean onDarkSurface) {
            this.kind = kind;
            this.onDark = onDarkSurface;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float sz = Math.min(getWidth(), getHeight()) * 0.90f;
            drawWeatherIcon(canvas, getWidth() * 0.5f, getHeight() * 0.5f, sz, kind, onDark);
        }
    }
}
