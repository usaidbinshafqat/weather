/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

import java.util.List;

import sh.usaid.weather.core.WeatherModels.MinutePoint;
import sh.usaid.weather.core.WeatherModels.RainNowcast;

/**
 * Next-hour precipitation intensity bar chart card.
 * Displays 60 minute bars color-coded by intensity (light/moderate/heavy) with
 * clear "Rain starting in X min" / "Stopping in Y min" header.
 */
public final class RainNowcastView extends View {

    private RainNowcast nowcast;
    private boolean darkCard = true;
    private float textScale = 1.0f;

    public RainNowcastView(Context context) {
        super(context);
    }

    public void bind(RainNowcast nowcast, boolean darkCard) {
        bind(nowcast, darkCard, 1.0f);
    }

    public void bind(RainNowcast nowcast, boolean darkCard, float textScale) {
        this.nowcast = nowcast;
        this.darkCard = darkCard;
        this.textScale = Math.max(0.85f, Math.min(1.22f, textScale));
        requestLayout();
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = (int) ((186 + (textScale - 1.0f) * 28f) * getResources().getDisplayMetrics().density);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (nowcast == null || !nowcast.hasPrecipitation) return;
        float w = getWidth(), h = getHeight(), dp = getResources().getDisplayMetrics().density;

        int bg = darkCard ? 0xE80A0C10 : 0xF8FFFFFF;
        int primary = darkCard ? 0xFFF4F6FA : 0xFF14171C;
        int secondary = darkCard ? 0xFFAAB4C4 : 0xFF566070;
        int gridColor = darkCard ? 0x22FFFFFF : 0x1A000000;

        Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgP.setColor(bg);
        canvas.drawRoundRect(0, 0, w, h, 26 * dp, 26 * dp, bgP);

        float pad = 18 * dp;
        Paint headP = new Paint(Paint.ANTI_ALIAS_FLAG);
        headP.setColor(primary);
        headP.setTextSize(15.5f * textScale * dp);
        headP.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        canvas.drawText(nowcast.headline, pad, pad + 15 * textScale * dp, headP);

        Paint subP = new Paint(Paint.ANTI_ALIAS_FLAG);
        subP.setColor(secondary);
        subP.setTextSize(12.2f * textScale * dp);
        canvas.drawText(nowcast.subtext, pad, pad + 33 * textScale * dp, subP);

        // Chart bounds
        float chartTop = pad + 48 * textScale * dp;
        float chartBottom = h - 30 * textScale * dp;
        float chartLeft = pad;
        float chartRight = w - pad - 42 * textScale * dp;
        float chartH = Math.max(40 * dp, chartBottom - chartTop);

        // Horizontal intensity reference lines (Light / Mod / Heavy)
        Paint gridP = new Paint(Paint.ANTI_ALIAS_FLAG);
        gridP.setColor(gridColor);
        gridP.setStrokeWidth(1f * dp);
        gridP.setPathEffect(new DashPathEffect(new float[]{4 * dp, 4 * dp}, 0));

        Paint refLab = new Paint(Paint.ANTI_ALIAS_FLAG);
        refLab.setColor(secondary);
        refLab.setTextSize(10f * textScale * dp);

        float[] levels = {0.25f, 0.6f, 0.95f};
        String[] labels = {"Light", "Mod", "Heavy"};
        for (int i = 0; i < levels.length; i++) {
            float y = chartBottom - chartH * levels[i];
            canvas.drawLine(chartLeft, y, chartRight, y, gridP);
            canvas.drawText(labels[i], chartRight + 6 * dp, y + 3.5f * dp, refLab);
        }

        // Minute bars (grouped into 30 clean capsule bars = 2-min visual buckets for crispness)
        List<MinutePoint> pts = nowcast.points;
        int bars = 30;
        float slotW = (chartRight - chartLeft) / bars;
        float barW = Math.max(2.5f * dp, slotW * 0.66f);
        double scaleMax = Math.max(6.0, nowcast.peakMmPerHr * 1.15);

        Paint barP = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int b = 0; b < bars; b++) {
            int i0 = Math.min(pts.size() - 1, b * 2);
            int i1 = Math.min(pts.size() - 1, b * 2 + 1);
            double rate = (pts.get(i0).precipMmPerHr + pts.get(i1).precipMmPerHr) * 0.5;
            float frac = (float) Math.min(1.0, rate / scaleMax);
            float barH = rate >= 0.12 ? Math.max(4 * dp, frac * chartH) : 2 * dp;
            float left = chartLeft + b * slotW + (slotW - barW) * 0.5f;

            if (rate < 0.12) {
                barP.setColor(gridColor);
            } else if (nowcast.isSnow) {
                barP.setColor(rate >= 3.0 ? 0xFF8CCBFF : 0xFFC2E5FF);
            } else if (rate < 1.5) {
                barP.setColor(0xFF5FB4FF);
            } else if (rate < 5.0) {
                barP.setColor(0xFF2B7BFF);
            } else {
                barP.setColor(0xFF7B5CFF);
            }
            canvas.drawRoundRect(left, chartBottom - barH, left + barW, chartBottom,
                    barW * 0.5f, barW * 0.5f, barP);
        }

        // Time markers along bottom
        Paint timeP = new Paint(Paint.ANTI_ALIAS_FLAG);
        timeP.setColor(secondary);
        timeP.setTextSize(11f * textScale * dp);
        timeP.setFontFeatureSettings("tnum");
        String[] ticks = {"Now", "15m", "30m", "45m", "60m"};
        for (int i = 0; i < ticks.length; i++) {
            float tx = chartLeft + ((chartRight - chartLeft) * i) / 4f;
            if (i == 0) timeP.setTextAlign(Paint.Align.LEFT);
            else if (i == ticks.length - 1) timeP.setTextAlign(Paint.Align.RIGHT);
            else timeP.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(ticks[i], tx, h - 11 * dp, timeP);
        }
    }
}
