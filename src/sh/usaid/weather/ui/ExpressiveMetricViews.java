/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import sh.usaid.weather.core.WmoWeather;

/**
 * Pixel Weather Material 3 Expressive geometric bento metric cards drawn natively in Canvas:
 * - Precipitation (rounded square)
 * - Wind (circle with rotated rounded-triangle directional arrow)
 * - Sunrise & sunset (rounded square with solar horizon arc + sun orb, never truncated)
 * - UV index (12-petal scalloped flower/cookie shape + 6-dot arc)
 * - Air quality (rounded square with 6-color EPA spectrum bar + glowing marker)
 * - Visibility (circle with inner 12-petal scalloped cloud shape)
 * - Humidity (rounded square with gently animated wavy water level + dew point pill)
 * - Pressure (circle with 270-degree swept gauge arc + trend indicator)
 * - Pollen (wide stadium pill with Grass / Tree / Weed circular gauges)
 *
 * Uses Android's system font (Typeface.DEFAULT) with tabular numerals throughout.
 */
public final class ExpressiveMetricViews {

    private static float textScale = 1.0f;

    private ExpressiveMetricViews() {}

    public static void setTextScale(float scale) {
        // Clamp slightly tighter inside square bento tiles so labels never overflow
        textScale = Math.max(0.88f, Math.min(1.16f, scale));
    }

    private static Paint textPaint(float textSizePx, int color, boolean bold) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setTextSize(textSizePx * textScale);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL));
        p.setFontFeatureSettings("tnum");
        return p;
    }

    public static abstract class SquareMetricView extends View {
        protected boolean darkCard = true;

        protected SquareMetricView(Context context) {
            super(context);
        }

        public void setDarkCard(boolean dark) {
            this.darkCard = dark;
            invalidate();
        }

        protected int cardBg() {
            return darkCard ? 0xE80A0C10 : 0xF8FFFFFF;
        }

        protected int innerShapeBg() {
            return darkCard ? 0xFF282B31 : 0xFFE5E6DF;
        }

        protected int primaryText() {
            return darkCard ? 0xFFF4F6FA : 0xFF14171C;
        }

        protected int secondaryText() {
            return darkCard ? 0xFFB8C0CC : 0xFF474E59;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(w, w);
        }
    }

    /** 1. Precipitation card (rounded square). */
    public static final class PrecipitationCardView extends SquareMetricView {
        private String value = "0";
        private String unit = "in";
        private String subtitle = "Total rain for the day";

        public PrecipitationCardView(Context c) { super(c); }

        public void bind(double precipIn, boolean metric, String customSub) {
            this.value = WmoWeather.formatPrecipValue(precipIn, metric);
            this.unit = WmoWeather.precipUnit(metric);
            this.subtitle = (customSub != null && !customSub.isEmpty())
                    ? customSub : "Total rain for the day";
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(cardBg());
            canvas.drawRoundRect(0, 0, w, h, 26 * dp, 26 * dp, p);

            // Header with rain-slash glyph
            float pad = 16 * dp;
            Paint iconP = new Paint(Paint.ANTI_ALIAS_FLAG);
            iconP.setColor(primaryText());
            iconP.setStrokeWidth(1.8f * dp);
            iconP.setStrokeCap(Paint.Cap.ROUND);
            float ix = pad + 4 * dp, iy = pad + 7 * dp;
            canvas.drawLine(ix, iy - 4 * dp, ix + 3 * dp, iy + 4 * dp, iconP);
            canvas.drawLine(ix + 5 * dp, iy - 4 * dp, ix + 8 * dp, iy + 4 * dp, iconP);
            canvas.drawLine(ix + 10 * dp, iy - 4 * dp, ix + 13 * dp, iy + 4 * dp, iconP);

            Paint titleP = textPaint(13.5f * dp, primaryText(), false);
            canvas.drawText("Precipitation", pad + 21 * dp, pad + 12 * dp, titleP);

            Paint valP = textPaint(40 * dp, primaryText(), false);
            float valW = valP.measureText(value);
            float valY = h * 0.60f;
            canvas.drawText(value, pad, valY, valP);

            Paint unitP = textPaint(19 * dp, primaryText(), false);
            canvas.drawText(" " + unit, pad + valW, valY, unitP);

            Paint subP = textPaint(12.5f * dp, secondaryText(), false);
            canvas.drawText(subtitle, pad, h - 18 * dp, subP);
        }
    }

    /** 2. Wind card (full circle with rotated rounded-triangle directional arrow). */
    public static final class WindCompassView extends SquareMetricView {
        private String speedText = "0";
        private String unit = "mph";
        private String dirText = "From N";
        private int bearingDeg = 0;

        public WindCompassView(Context c) { super(c); }

        public void bind(double mph, int deg, boolean metric) {
            this.speedText = WmoWeather.formatWindValue(mph, metric);
            this.unit = WmoWeather.windUnit(metric);
            this.bearingDeg = deg;
            this.dirText = "From " + WmoWeather.cardinalDirection(deg);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;
            float cx = w * 0.5f, cy = h * 0.5f, r = Math.min(w, h) * 0.5f;

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(cardBg());
            canvas.drawCircle(cx, cy, r, p);

            // Rotated Pixel-style rounded triangular directional wedge pointing toward wind flow
            canvas.save();
            canvas.rotate((bearingDeg + 180) % 360, cx, cy);
            Paint wedge = new Paint(Paint.ANTI_ALIAS_FLAG);
            wedge.setColor(innerShapeBg());
            wedge.setStyle(Paint.Style.FILL);
            Path tri = buildRoundedTriangle(cx, cy, r * 0.78f);
            canvas.drawPath(tri, wedge);
            canvas.restore();

            // Header
            Paint titleP = textPaint(13.5f * dp, primaryText(), false);
            titleP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("Wind", cx, h * 0.25f, titleP);

            // Speed + unit centered
            Paint valP = textPaint(36 * dp, primaryText(), false);
            Paint unitP = textPaint(16 * dp, primaryText(), false);
            float vw = valP.measureText(speedText);
            float uw = unitP.measureText(" " + unit);
            float startX = cx - (vw + uw) * 0.5f;
            float baseline = cy + 12 * dp;
            canvas.drawText(speedText, startX, baseline, valP);
            canvas.drawText(" " + unit, startX + vw, baseline, unitP);

            Paint dirP = textPaint(12.5f * dp, secondaryText(), false);
            dirP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(dirText, cx, h * 0.76f, dirP);
        }

        private static Path buildRoundedTriangle(float cx, float cy, float rad) {
            // Pointing right (0 deg), smoothed via quadratic curves
            float x0 = cx + rad * 0.96f, y0 = cy;
            float x1 = cx - rad * 0.68f, y1 = cy - rad * 0.80f;
            float x2 = cx - rad * 0.68f, y2 = cy + rad * 0.80f;
            float m01x = (x0 + x1) * 0.5f, m01y = (y0 + y1) * 0.5f;
            float m12x = (x1 + x2) * 0.5f, m12y = (y1 + y2) * 0.5f;
            float m20x = (x2 + x0) * 0.5f, m20y = (y2 + y0) * 0.5f;
            Path path = new Path();
            path.moveTo(m01x, m01y);
            path.quadTo(x0, y0, m20x, m20y);
            path.quadTo(x2, y2, m12x, m12y);
            path.quadTo(x1, y1, m01x, m01y);
            path.close();
            return path;
        }
    }

    /** 3. Sunrise & sunset card (rounded square with solar curve + glowing sun orb). */
    public static final class SunArcCardView extends SquareMetricView {
        private String sunrise = "7:00 AM";
        private String sunset = "6:00 PM";
        private float solarProgress = 0.5f;

        public SunArcCardView(Context c) { super(c); }

        public void bind(String sunrise, String sunset, float solarProgress) {
            this.sunrise = sunrise;
            this.sunset = sunset;
            this.solarProgress = solarProgress;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(cardBg());
            canvas.drawRoundRect(0, 0, w, h, 26 * dp, 26 * dp, p);

            float pad = 15 * dp;
            // Full title (fixing Pixel Weather's truncated "Sunrise & suns...")
            Paint titleP = textPaint(13 * dp, primaryText(), false);
            canvas.drawText("Sunrise & sunset", pad, pad + 11 * dp, titleP);

            // Horizon line & curved solar dome
            float horizonY = h * 0.56f;
            float hillTop = h * 0.36f;

            // Clip inside rounded card
            Path clip = new Path();
            clip.addRoundRect(new RectF(0, 0, w, h), 26 * dp, 26 * dp, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);

            // Below-horizon tint
            Paint belowP = new Paint(Paint.ANTI_ALIAS_FLAG);
            belowP.setColor(darkCard ? 0xFF15181F : 0xFFF2F4F7);
            canvas.drawRect(0, horizonY, w, h, belowP);

            // Smooth solar arc mound
            Path dome = new Path();
            dome.moveTo(w * 0.16f, horizonY);
            dome.cubicTo(w * 0.34f, hillTop, w * 0.66f, hillTop, w * 0.84f, horizonY);
            dome.close();
            Paint domeP = new Paint(Paint.ANTI_ALIAS_FLAG);
            domeP.setColor(innerShapeBg());
            canvas.drawPath(dome, domeP);

            // Horizon rule
            Paint ruleP = new Paint(Paint.ANTI_ALIAS_FLAG);
            ruleP.setColor(darkCard ? 0x33FFFFFF : 0x22000000);
            ruleP.setStrokeWidth(1.2f * dp);
            canvas.drawLine(0, horizonY, w, horizonY, ruleP);

            // Glowing sun orb positioned along arc during daylight
            if (solarProgress >= 0f && solarProgress <= 1f) {
                float sx = w * (0.18f + 0.64f * solarProgress);
                float sy = horizonY - (horizonY - hillTop) * (float) Math.sin(solarProgress * Math.PI) * 0.86f;
                WeatherIcons.drawScallopedSun(canvas, sx, sy, 8.5f * dp, 0xFFFFB800);
            }

            // Sunrise & sunset times
            Paint timeP = textPaint(12.5f * dp, primaryText(), false);
            Paint dotP = new Paint(Paint.ANTI_ALIAS_FLAG);
            dotP.setColor(0xFFFFB800);
            canvas.drawCircle(pad + 5 * dp, h * 0.72f - 4 * dp, 4 * dp, dotP);
            canvas.drawText(sunrise, pad + 16 * dp, h * 0.72f, timeP);

            dotP.setColor(0xFFFF8C42);
            canvas.drawCircle(pad + 5 * dp, h * 0.86f - 4 * dp, 4 * dp, dotP);
            canvas.drawText(sunset, pad + 16 * dp, h * 0.86f, timeP);

            canvas.restore();
        }
    }

    /** 4. UV Index card (exact Pixel Weather 12-petal scalloped cookie/flower badge + 6 color dots). */
    public static final class UvFlowerView extends SquareMetricView {
        private int uv = 0;
        private String label = "Low";

        public UvFlowerView(Context c) { super(c); }

        public void bind(double uvIndex) {
            this.uv = Math.max(0, (int) Math.round(uvIndex));
            this.label = WmoWeather.uvLabel(uvIndex);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;
            float cx = w * 0.5f, cy = h * 0.5f, r = Math.min(w, h) * 0.5f;

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(cardBg());
            canvas.drawPath(WeatherIcons.buildScallopedPath(cx, cy, r, 12, 0.12f), p);

            Paint titleP = textPaint(13.5f * dp, primaryText(), false);
            titleP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("UV index", cx, h * 0.28f, titleP);

            Paint valP = textPaint(38 * dp, primaryText(), false);
            valP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(String.valueOf(uv), cx, cy + 12 * dp, valP);

            Paint labP = textPaint(13 * dp, secondaryText(), false);
            labP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(label, cx, h * 0.71f, labP);

            // 6 colored severity dots along the bottom arc
            int[] dotColors = {0xFF4CD964, 0xFFFFD60A, 0xFFFF9F0A, 0xFFFF6B35, 0xFFFF3B30, 0xFFAF52DE};
            int activeIdx = uv <= 2 ? 0 : (uv <= 5 ? 1 : (uv <= 7 ? 2 : (uv <= 9 ? 3 : (uv <= 10 ? 4 : 5))));
            Paint dotP = new Paint(Paint.ANTI_ALIAS_FLAG);
            float arcR = r * 0.70f;
            for (int i = 0; i < dotColors.length; i++) {
                double ang = Math.toRadians(142.0 - i * (104.0 / 5.0));
                float dx = cx + (float) (Math.cos(ang) * arcR);
                float dy = cy + (float) (Math.sin(ang) * arcR);
                dotP.setColor(dotColors[i]);
                dotP.setAlpha(i == activeIdx ? 255 : (darkCard ? 60 : 50));
                canvas.drawCircle(dx, dy, (i == activeIdx ? 6.0f : 4.2f) * dp, dotP);
            }
        }
    }

    /** 5. Air Quality card (rounded square + US EPA AQI + 6-color bar with glowing dot). */
    public static final class AirQualityCardView extends SquareMetricView {
        private int aqi = -1;
        private String label = "Good air quality";

        public AirQualityCardView(Context c) { super(c); }

        public void bind(int aqiUs) {
            this.aqi = aqiUs;
            this.label = WmoWeather.aqiLabel(aqiUs);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(cardBg());
            canvas.drawRoundRect(0, 0, w, h, 26 * dp, 26 * dp, p);

            float pad = 16 * dp;
            Paint titleP = textPaint(13.5f * dp, primaryText(), false);
            canvas.drawText("Air quality", pad, pad + 12 * dp, titleP);

            Paint valP = textPaint(38 * dp, primaryText(), false);
            canvas.drawText(aqi >= 0 ? String.valueOf(aqi) : "--", pad, h * 0.54f, valP);

            // Rainbow AQI bar
            float barY = h * 0.68f;
            float barH = 5.5f * dp;
            Paint barP = new Paint(Paint.ANTI_ALIAS_FLAG);
            barP.setShader(new LinearGradient(pad, barY, w - pad, barY,
                    new int[]{0xFF28CD41, 0xFFFFD60A, 0xFFFF9500, 0xFFFF3B30, 0xFF9C27B0, 0xFF7E0023},
                    null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(pad, barY - barH * 0.5f, w - pad, barY + barH * 0.5f, barH, barH, barP);

            if (aqi >= 0) {
                float frac = Math.min(1f, Math.max(0f, aqi / 250f));
                float dotX = pad + (w - pad * 2) * frac;
                Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
                ring.setColor(cardBg());
                canvas.drawCircle(dotX, barY, 7f * dp, ring);
                ring.setColor(aqi <= 50 ? 0xFF28CD41 : (aqi <= 100 ? 0xFFFFD60A : 0xFFFF5722));
                canvas.drawCircle(dotX, barY, 5f * dp, ring);
            }

            Paint labP = textPaint(12.2f * dp, secondaryText(), false);
            canvas.drawText(label, pad, h - 18 * dp, labP);
        }
    }

    /** 6. Visibility card (circle with inner 12-petal scalloped cloud burst). */
    public static final class VisibilityCloudView extends SquareMetricView {
        private String value = "10";
        private String unit = "mi";

        public VisibilityCloudView(Context c) { super(c); }

        public void bind(double miles, boolean metric) {
            this.value = WmoWeather.formatVisibilityValue(miles, metric);
            this.unit = WmoWeather.visibilityUnit(metric);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;
            float cx = w * 0.5f, cy = h * 0.5f, r = Math.min(w, h) * 0.5f;

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(cardBg());
            canvas.drawCircle(cx, cy, r, p);

            p.setColor(innerShapeBg());
            canvas.drawPath(WeatherIcons.buildScallopedPath(cx, cy, r * 0.85f, 16, 0.06f), p);

            Paint titleP = textPaint(13.5f * dp, primaryText(), false);
            titleP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("Visibility", cx, h * 0.34f, titleP);

            Paint valP = textPaint(36 * dp, primaryText(), false);
            Paint unitP = textPaint(17 * dp, primaryText(), false);
            float vw = valP.measureText(value);
            float uw = unitP.measureText(" " + unit);
            float sx = cx - (vw + uw) * 0.5f;
            canvas.drawText(value, sx, cy + 16 * dp, valP);
            canvas.drawText(" " + unit, sx + vw, cy + 16 * dp, unitP);
        }
    }

    /** 7. Humidity card (rounded square with wavy liquid fill rising to humidity% + dew point pill). */
    public static final class HumidityWaveView extends SquareMetricView {
        private int humidity = 50;
        private String dewPoint = "40\u00B0";

        public HumidityWaveView(Context c) { super(c); }

        public void bind(int humidityPct, double dewPointF, boolean metric) {
            this.humidity = Math.max(0, Math.min(100, humidityPct));
            this.dewPoint = WmoWeather.formatTemp(dewPointF, metric);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;
            Path clip = new Path();
            clip.addRoundRect(new RectF(0, 0, w, h), 26 * dp, 26 * dp, Path.Direction.CW);

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(cardBg());
            canvas.drawPath(clip, p);

            // Wavy fill rising proportionally to humidity%
            canvas.save();
            canvas.clipPath(clip);
            float levelFrac = 0.22f + (1f - humidity / 100f) * 0.58f;
            float waveY = h * levelFrac;
            Path wave = new Path();
            wave.moveTo(0, h);
            wave.lineTo(0, waveY);
            float amp = 4.5f * dp;
            int crests = 4;
            for (int i = 0; i <= 40; i++) {
                float x = (w * i) / 40f;
                float y = waveY + (float) Math.sin((i / 40.0) * crests * Math.PI * 2.0) * amp;
                wave.lineTo(x, y);
            }
            wave.lineTo(w, h);
            wave.close();
            p.setColor(innerShapeBg());
            canvas.drawPath(wave, p);
            canvas.restore();

            float pad = 16 * dp;
            Paint titleP = textPaint(13.5f * dp, primaryText(), false);
            canvas.drawText("Humidity", pad, pad + 12 * dp, titleP);

            Paint valP = textPaint(38 * dp, primaryText(), false);
            canvas.drawText(humidity + "%", pad, h * 0.62f, valP);

            // Dew point circular pill
            float pillR = 14.5f * dp;
            float px = pad + pillR, py = h - 22 * dp;
            Paint pillP = new Paint(Paint.ANTI_ALIAS_FLAG);
            pillP.setColor(darkCard ? 0xFF1F5D34 : 0xFFD9F0D8);
            canvas.drawCircle(px, py, pillR, pillP);

            Paint dpText = textPaint(11.5f * dp, darkCard ? 0xFFD8F5DE : 0xFF1A4728, true);
            dpText.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(dewPoint, px, py + 4 * dp, dpText);

            Paint dpLab = textPaint(12.5f * dp, secondaryText(), false);
            canvas.drawText("Dew point", px + pillR + 8 * dp, py + 4.5f * dp, dpLab);
        }
    }

    /** 8. Pressure card (circle with 270-degree swept gauge arc + trend indicator). */
    public static final class PressureGaugeView extends SquareMetricView {
        private double inHg = 29.92;
        private String value = "29.92";
        private String unit = "inHg";
        private int trend = 0;

        public PressureGaugeView(Context c) { super(c); }

        public void bind(double pressureInHg, int trend, boolean metric) {
            this.inHg = pressureInHg;
            this.value = WmoWeather.formatPressureValue(pressureInHg, metric);
            this.unit = WmoWeather.pressureUnit(metric);
            this.trend = trend;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;
            float cx = w * 0.5f, cy = h * 0.5f, r = Math.min(w, h) * 0.5f;

            Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            bg.setColor(cardBg());
            canvas.drawCircle(cx, cy, r, bg);

            float strokeW = 7.5f * dp;
            float inset = 11 * dp;
            RectF oval = new RectF(inset, inset, w - inset, h - inset);

            Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeWidth(strokeW);
            track.setStrokeCap(Paint.Cap.ROUND);
            track.setColor(innerShapeBg());
            canvas.drawArc(oval, 135f, 270f, false, track);

            float norm = (float) Math.max(0.05, Math.min(0.95, (inHg - 28.8) / 2.2));
            Paint active = new Paint(Paint.ANTI_ALIAS_FLAG);
            active.setStyle(Paint.Style.STROKE);
            active.setStrokeWidth(strokeW);
            active.setStrokeCap(Paint.Cap.ROUND);
            active.setColor(darkCard ? 0xFFAAB4C4 : 0xFF5A6470);
            canvas.drawArc(oval, 135f, 270f * norm, false, active);

            Paint titleP = textPaint(13 * dp, primaryText(), false);
            titleP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("Pressure", cx, h * 0.33f, titleP);

            Paint valP = textPaint(30 * dp, primaryText(), false);
            valP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(value, cx, cy + 12 * dp, valP);

            String trendArrow = trend > 0 ? " \u2191" : (trend < 0 ? " \u2193" : "");
            Paint unitP = textPaint(12.5f * dp, secondaryText(), false);
            unitP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(unit + trendArrow, cx, h * 0.72f, unitP);
        }
    }

    /** 9. Pollen full-width stadium pill card with Grass / Tree / Weed circular rings. */
    public static final class PollenPillView extends View {
        private boolean darkCard = true;
        private int grass = 0, tree = 0, weed = 0;

        public PollenPillView(Context c) { super(c); }

        public void bind(int grass, int tree, int weed, boolean dark) {
            this.grass = Math.max(0, grass);
            this.tree = Math.max(0, tree);
            this.weed = Math.max(0, weed);
            this.darkCard = dark;
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            int h = (int) (176 * getResources().getDisplayMetrics().density);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;
            int bg = darkCard ? 0xE80A0C10 : 0xF8FFFFFF;
            int ringBg = darkCard ? 0xFF282B31 : 0xFFE5E6DF;
            int primary = darkCard ? 0xFFF4F6FA : 0xFF14171C;
            int secondary = darkCard ? 0xFFB8C0CC : 0xFF474E59;

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(bg);
            canvas.drawRoundRect(0, 0, w, h, h * 0.45f, h * 0.45f, p);

            Paint titleP = textPaint(14 * dp, primary, false);
            titleP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("Pollen", w * 0.5f, 28 * dp, titleP);

            String[] names = {"Grass", "Tree", "Weed"};
            int[] vals = {grass, tree, weed};
            float cy = h * 0.56f;
            float ringR = 32 * dp;

            for (int i = 0; i < 3; i++) {
                float cx = w * (0.21f + i * 0.29f);
                RectF oval = new RectF(cx - ringR, cy - ringR, cx + ringR, cy + ringR);

                Paint tr = new Paint(Paint.ANTI_ALIAS_FLAG);
                tr.setStyle(Paint.Style.STROKE);
                tr.setStrokeWidth(5.5f * dp);
                tr.setStrokeCap(Paint.Cap.ROUND);
                tr.setColor(ringBg);
                canvas.drawArc(oval, 135f, 270f, false, tr);

                if (vals[i] > 0) {
                    tr.setColor(vals[i] >= 3 ? 0xFFFF9500 : 0xFF4CD964);
                    canvas.drawArc(oval, 135f, 270f * (vals[i] / 4f), false, tr);
                }

                Paint nameP = textPaint(13 * dp, primary, false);
                nameP.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(names[i], cx, cy + 5 * dp, nameP);

                Paint cntP = textPaint(12 * dp, primary, false);
                cntP.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(vals[i] + "/4", cx, cy + ringR + 12 * dp, cntP);

                Paint labP = textPaint(11.5f * dp, secondary, false);
                labP.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(WmoWeather.pollenLabel(vals[i]), cx, cy + ringR + 27 * dp, labP);
            }
        }
    }
}
