/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * Smooth Material 3 monochrome shimmer skeleton shown inside the Weather Report card
 * while an AI summary is being generated.
 */
public final class AiGeneratingView extends View {

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean darkCard = true;
    private boolean animating = false;
    private long startMs = 0L;

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            if (!animating) return;
            invalidate();
            postOnAnimation(this);
        }
    };

    public AiGeneratingView(Context context) {
        super(context);
    }

    public void setDarkCard(boolean dark) {
        this.darkCard = dark;
        invalidate();
    }

    public void startShimmer() {
        if (!animating) {
            animating = true;
            startMs = SystemClock.uptimeMillis();
            postOnAnimation(loop);
        }
    }

    public void stopShimmer() {
        animating = false;
        removeCallbacks(loop);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopShimmer();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = Math.round(62f * getResources().getDisplayMetrics().density);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float dp = getResources().getDisplayMetrics().density;
        if (w <= 0) return;

        float elapsed = (SystemClock.uptimeMillis() - startMs) / 1000f;
        float sweepX = ((elapsed * 1.15f) % 2.0f - 0.5f) * w;
        float band = w * 0.45f;

        int base = darkCard ? 0x26FFFFFF : 0x18000000;
        int peak = darkCard ? 0x5CFFFFFF : 0x3E000000;

        barPaint.setShader(new LinearGradient(
                sweepX - band, 0f, sweepX + band, 0f,
                new int[]{base, peak, base},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP));

        float barH = 12f * dp;
        float r = 6f * dp;
        float gap = 10f * dp;
        float[] widths = {0.96f, 0.88f, 0.62f};
        for (int i = 0; i < widths.length; i++) {
            float top = i * (barH + gap) + 4f * dp;
            canvas.drawRoundRect(0f, top, w * widths[i], top + barH, r, r, barPaint);
        }
    }
}
