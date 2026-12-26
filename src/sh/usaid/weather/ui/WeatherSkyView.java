/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

import java.util.Random;

import sh.usaid.weather.core.WmoWeather.SkyMood;

/**
 * Full-bleed animated atmospheric sky canvas matching Pixel Weather's dynamic Day/Night look:
 * twinkling 4-point stars on clear nights, drifting layered clouds, diagonal rain streaks,
 * gentle lightning glow during storms, swaying snow flurries, and sunlit daylight halos.
 */
public final class WeatherSkyView extends View {

    private SkyMood mood = SkyMood.CLEAR_NIGHT;
    private float scrollParallaxPx = 0f;
    private boolean running = false;
    private long lastFrameMs = 0L;
    private float phase = 0f;

    private final Paint bgPaint = new Paint();
    private final Paint effectPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private LinearGradient cachedGradient;
    private int cachedW = -1;
    private int cachedH = -1;
    private SkyMood cachedMood;

    // Particle pools (stars / rain / snow / clouds)
    private static final int STAR_COUNT = 52;
    private static final int PRECIP_COUNT = 68;
    private static final int CLOUD_COUNT = 6;

    private final float[] starX = new float[STAR_COUNT];
    private final float[] starY = new float[STAR_COUNT];
    private final float[] starPhase = new float[STAR_COUNT];
    private final float[] starSize = new float[STAR_COUNT];

    private final float[] pX = new float[PRECIP_COUNT];
    private final float[] pY = new float[PRECIP_COUNT];
    private final float[] pSpeed = new float[PRECIP_COUNT];
    private final float[] pSize = new float[PRECIP_COUNT];

    private final float[] cX = new float[CLOUD_COUNT];
    private final float[] cY = new float[CLOUD_COUNT];
    private final float[] cRad = new float[CLOUD_COUNT];
    private final float[] cSpeed = new float[CLOUD_COUNT];

    private float lightningAlpha = 0f;
    private float nextLightningIn = 3.2f;
    private Runnable onLightningListener;

    public void setOnLightningListener(Runnable listener) {
        this.onLightningListener = listener;
    }

    private final Runnable frameLoop = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            long now = android.os.SystemClock.uptimeMillis();
            float dt = lastFrameMs == 0L ? 0.016f : Math.min(0.05f, (now - lastFrameMs) / 1000f);
            lastFrameMs = now;
            step(dt);
            invalidate();
            postOnAnimation(this);
        }
    };

    public WeatherSkyView(Context context) {
        super(context);
        Random r = new Random(42L);
        for (int i = 0; i < STAR_COUNT; i++) {
            starX[i] = r.nextFloat();
            starY[i] = r.nextFloat() * 0.62f;
            starPhase[i] = r.nextFloat() * 6.28f;
            starSize[i] = (i < 6) ? (2.2f + r.nextFloat() * 1.8f) : (0.9f + r.nextFloat() * 1.4f);
        }
        for (int i = 0; i < PRECIP_COUNT; i++) {
            pX[i] = r.nextFloat();
            pY[i] = r.nextFloat();
            pSpeed[i] = 0.55f + r.nextFloat() * 0.75f;
            pSize[i] = 0.65f + r.nextFloat() * 0.85f;
        }
        for (int i = 0; i < CLOUD_COUNT; i++) {
            cX[i] = r.nextFloat();
            cY[i] = 0.06f + (i * 0.09f) + r.nextFloat() * 0.06f;
            cRad[i] = 0.24f + r.nextFloat() * 0.22f;
            cSpeed[i] = 0.006f + r.nextFloat() * 0.008f;
        }
    }

    public void setMood(SkyMood newMood) {
        if (this.mood != newMood) {
            this.mood = newMood;
            this.cachedMood = null;
            invalidate();
        }
    }

    public void setScrollOffset(float scrollY) {
        this.scrollParallaxPx = scrollY * 0.18f;
        invalidate();
    }

    public void startAnimation() {
        if (!running) {
            running = true;
            lastFrameMs = 0L;
            postOnAnimation(frameLoop);
        }
    }

    public void stopAnimation() {
        running = false;
        removeCallbacks(frameLoop);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopAnimation();
    }

    public static boolean isLightDayMood(SkyMood m) {
        return m == SkyMood.CLOUDY_DAY || m == SkyMood.FOG_DAY || m == SkyMood.SNOW_DAY;
    }

    private void step(float dt) {
        phase += dt;
        for (int i = 0; i < CLOUD_COUNT; i++) {
            cX[i] += cSpeed[i] * dt;
            if (cX[i] > 1.35f) cX[i] = -0.35f;
        }
        if (mood == SkyMood.RAIN_DAY || mood == SkyMood.RAIN_NIGHT || mood == SkyMood.STORM) {
            for (int i = 0; i < PRECIP_COUNT; i++) {
                pY[i] += dt * (1.25f * pSpeed[i]);
                pX[i] -= dt * (0.14f * pSpeed[i]);
                if (pY[i] > 1.05f) {
                    pY[i] = -0.05f;
                    pX[i] = (pX[i] + 1.37f) % 1.0f;
                }
                if (pX[i] < -0.05f) pX[i] += 1.1f;
            }
            if (mood == SkyMood.STORM) {
                if (lightningAlpha > 0f) {
                    lightningAlpha = Math.max(0f, lightningAlpha - dt * 3.8f);
                } else {
                    nextLightningIn -= dt;
                    if (nextLightningIn <= 0f) {
                        lightningAlpha = 0.34f;
                        nextLightningIn = 3.0f + ((phase * 13.7f) % 4.5f);
                        if (onLightningListener != null) {
                            onLightningListener.run();
                        }
                    }
                }
            } else {
                lightningAlpha = 0f;
            }
        } else if (mood == SkyMood.SNOW_DAY || mood == SkyMood.SNOW_NIGHT) {
            for (int i = 0; i < PRECIP_COUNT; i++) {
                pY[i] += dt * (0.16f * pSpeed[i]);
                pX[i] += dt * 0.025f * (float) Math.sin(phase * 1.4f + i);
                if (pY[i] > 1.04f) {
                    pY[i] = -0.04f;
                }
                if (pX[i] > 1.05f) pX[i] -= 1.1f;
                if (pX[i] < -0.05f) pX[i] += 1.1f;
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        ensureGradient(w, h);
        bgPaint.setShader(cachedGradient);
        canvas.drawRect(0, 0, w, h, bgPaint);

        float dp = getResources().getDisplayMetrics().density;

        switch (mood) {
            case CLEAR_NIGHT:
                drawClearNightStars(canvas, w, h, dp);
                break;
            case CLEAR_DAY:
                drawSunHalo(canvas, w, h);
                drawSoftClouds(canvas, w, h, 0x22FFFFFF);
                break;
            case CLOUDY_DAY:
            case FOG_DAY:
                drawSoftClouds(canvas, w, h, 0x55FFFFFF);
                break;
            case CLOUDY_NIGHT:
            case FOG_NIGHT:
                drawSoftClouds(canvas, w, h, 0x20B6C4D8);
                break;
            case RAIN_DAY:
                drawSoftClouds(canvas, w, h, 0x2AFFFFFF);
                drawRain(canvas, w, h, dp, 0x66D8ECFF);
                break;
            case RAIN_NIGHT:
                drawSoftClouds(canvas, w, h, 0x1A9AB4D6);
                drawRain(canvas, w, h, dp, 0x559AC8FF);
                break;
            case STORM:
                drawSoftClouds(canvas, w, h, 0x208898B8);
                drawRain(canvas, w, h, dp, 0x66B4D2FF);
                if (lightningAlpha > 0.01f) {
                    effectPaint.setShader(null);
                    effectPaint.setStyle(Paint.Style.FILL);
                    effectPaint.setColor(0xFFFFFFFF);
                    effectPaint.setAlpha((int) (lightningAlpha * 255));
                    canvas.drawRect(0, 0, w, h * 0.65f, effectPaint);
                }
                break;
            case SNOW_DAY:
                drawSoftClouds(canvas, w, h, 0x44FFFFFF);
                drawSnow(canvas, w, h, dp, 0xDDF4F9FF);
                break;
            case SNOW_NIGHT:
                drawSoftClouds(canvas, w, h, 0x1CC8DCFA);
                drawSnow(canvas, w, h, dp, 0xCCEAF4FF);
                break;
        }
    }

    private void drawClearNightStars(Canvas c, int w, int h, float dp) {
        // Soft atmospheric horizon glow
        effectPaint.setStyle(Paint.Style.FILL);
        effectPaint.setShader(new RadialGradient(
                w * 0.8f, h * 0.35f - scrollParallaxPx, w * 0.7f,
                0x286C7AE8, 0x00273188, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, effectPaint);
        effectPaint.setShader(null);

        for (int i = 0; i < STAR_COUNT; i++) {
            float x = starX[i] * w;
            float y = starY[i] * h - scrollParallaxPx * (0.4f + (i % 3) * 0.25f);
            if (y < -20 || y > h * 0.75f) continue;
            float twinkle = 0.45f + 0.55f * (float) Math.sin(phase * 1.9f + starPhase[i]);
            int alpha = (int) (twinkle * (i < 6 ? 215 : 155));
            effectPaint.setColor(0xFFFFFFFF);
            effectPaint.setAlpha(alpha);
            if (i < 5) {
                // Pixel-style 4-point star sparkle
                float arm = starSize[i] * 7.5f * dp * (0.85f + 0.15f * twinkle);
                effectPaint.setStrokeWidth(1.2f * dp);
                effectPaint.setStyle(Paint.Style.STROKE);
                c.drawLine(x - arm, y, x + arm, y, effectPaint);
                c.drawLine(x, y - arm, x, y + arm, effectPaint);
                effectPaint.setStyle(Paint.Style.FILL);
                c.drawCircle(x, y, starSize[i] * 1.15f * dp, effectPaint);
            } else {
                effectPaint.setStyle(Paint.Style.FILL);
                c.drawCircle(x, y, starSize[i] * dp, effectPaint);
            }
        }
    }

    private void drawSunHalo(Canvas c, int w, int h) {
        effectPaint.setStyle(Paint.Style.FILL);
        effectPaint.setShader(new RadialGradient(
                w * 0.78f, h * 0.14f - scrollParallaxPx * 0.5f, w * 0.75f,
                0x55FFF2B8, 0x004DA3FF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.75f, effectPaint);
        effectPaint.setShader(null);
    }

    private void drawSoftClouds(Canvas c, int w, int h, int color) {
        effectPaint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < CLOUD_COUNT; i++) {
            float cx = cX[i] * w;
            float cy = cY[i] * h - scrollParallaxPx * (0.3f + i * 0.08f);
            float rad = cRad[i] * w;
            effectPaint.setShader(new RadialGradient(cx, cy, rad,
                    color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, rad, effectPaint);
        }
        effectPaint.setShader(null);
    }

    private void drawRain(Canvas c, int w, int h, float dp, int color) {
        effectPaint.setShader(null);
        effectPaint.setStyle(Paint.Style.STROKE);
        effectPaint.setStrokeCap(Paint.Cap.ROUND);
        effectPaint.setColor(color);
        for (int i = 0; i < PRECIP_COUNT; i++) {
            float x = pX[i] * w;
            float y = pY[i] * h;
            float len = (14f + pSize[i] * 14f) * dp;
            effectPaint.setStrokeWidth((0.9f + pSize[i] * 0.7f) * dp);
            c.drawLine(x, y, x - len * 0.14f, y + len, effectPaint);
        }
    }

    private void drawSnow(Canvas c, int w, int h, float dp, int color) {
        effectPaint.setShader(null);
        effectPaint.setStyle(Paint.Style.FILL);
        effectPaint.setColor(color);
        for (int i = 0; i < PRECIP_COUNT; i++) {
            float x = pX[i] * w;
            float y = pY[i] * h;
            float r = (1.6f + pSize[i] * 2.4f) * dp;
            effectPaint.setAlpha((int) (130 + pSize[i] * 80));
            c.drawCircle(x, y, r, effectPaint);
        }
    }

    private void ensureGradient(int w, int h) {
        if (cachedGradient != null && cachedW == w && cachedH == h && cachedMood == mood) return;
        cachedW = w;
        cachedH = h;
        cachedMood = mood;

        int[] colors;
        switch (mood) {
            case CLEAR_NIGHT:
                colors = new int[]{0xFF1A2264, 0xFF2B3593, 0xFF313EA5};
                break;
            case CLOUDY_NIGHT:
            case FOG_NIGHT:
                colors = new int[]{0xFF2A313D, 0xFF424B59, 0xFF566070};
                break;
            case RAIN_NIGHT:
                colors = new int[]{0xFF1D2736, 0xFF2D3C52, 0xFF394B63};
                break;
            case STORM:
                colors = new int[]{0xFF181C2A, 0xFF292E42, 0xFF363D54};
                break;
            case SNOW_NIGHT:
                colors = new int[]{0xFF253247, 0xFF3A4C66, 0xFF4D617D};
                break;
            case CLEAR_DAY:
                colors = new int[]{0xFF2F7BE6, 0xFF539BF5, 0xFF7BB8FA};
                break;
            case CLOUDY_DAY:
            case FOG_DAY:
                colors = new int[]{0xFFC9D2DC, 0xFFDDE3EA, 0xFFCFD6DF};
                break;
            case RAIN_DAY:
                colors = new int[]{0xFF45576D, 0xFF5E738C, 0xFF7287A1};
                break;
            case SNOW_DAY:
                colors = new int[]{0xFFCBD8E6, 0xFFDEE7F0, 0xFFD3DFEB};
                break;
            default:
                colors = new int[]{0xFF1A2264, 0xFF2B3593, 0xFF313EA5};
                break;
        }
        cachedGradient = new LinearGradient(0, 0, 0, h, colors, new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP);
    }
}
