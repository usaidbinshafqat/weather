/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ScrollView;

/**
 * Pure Android SDK Pull-to-Refresh container wrapping a ScrollView with a smooth
 * Material 3 floating circular arc indicator, rubber-band pull resistance, and
 * threshold haptic feedback callback.
 */
public final class PullToRefreshLayout extends FrameLayout {

    private final ScrollView scrollView;
    private final FrameLayout indicatorPill;
    private final ArcSpinnerView spinnerView;
    private final int touchSlop;
    private final float triggerPx;
    private final float maxPullPx;

    private int topInsetPx = 0;
    private boolean dragging = false;
    private boolean refreshing = false;
    private boolean crossedThreshold = false;
    private float downX, downY, startY;

    private Runnable onRefreshListener;
    private Runnable onThresholdListener;

    public PullToRefreshLayout(Context context, ScrollView child) {
        super(context);
        this.scrollView = child;
        float dp = context.getResources().getDisplayMetrics().density;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.triggerPx = 74f * dp;
        this.maxPullPx = 126f * dp;

        addView(scrollView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        indicatorPill = new FrameLayout(context);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setShape(GradientDrawable.OVAL);
        pillBg.setColor(0xF5FFFFFF);
        indicatorPill.setBackground(pillBg);
        indicatorPill.setElevation(6f * dp);
        indicatorPill.setAlpha(0f);
        indicatorPill.setScaleX(0.7f);
        indicatorPill.setScaleY(0.7f);

        spinnerView = new ArcSpinnerView(context);
        int spSize = Math.round(24f * dp);
        LayoutParams spLp = new LayoutParams(spSize, spSize);
        spLp.gravity = Gravity.CENTER;
        indicatorPill.addView(spinnerView, spLp);

        int pillSize = Math.round(44f * dp);
        LayoutParams pillLp = new LayoutParams(pillSize, pillSize);
        pillLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        indicatorPill.setTranslationY(-pillSize);
        addView(indicatorPill, pillLp);
    }

    public void setTheme(boolean darkSurface) {
        GradientDrawable bg = (GradientDrawable) indicatorPill.getBackground();
        bg.setColor(darkSurface ? 0xF2242830 : 0xFAFFFFFF);
        spinnerView.setStrokeColor(darkSurface ? 0xFFE6ECF8 : 0xFF1A1E24);
    }

    public void setTopInset(int topPx) {
        this.topInsetPx = topPx;
        if (!dragging && !refreshing) {
            indicatorPill.setTranslationY(-indicatorPill.getLayoutParams().height);
        }
    }

    public void setOnRefreshListener(Runnable listener) {
        this.onRefreshListener = listener;
    }

    public void setOnThresholdListener(Runnable listener) {
        this.onThresholdListener = listener;
    }

    public void setRefreshing(boolean active) {
        if (this.refreshing == active) return;
        this.refreshing = active;
        float dp = getResources().getDisplayMetrics().density;
        if (active) {
            spinnerView.setSpinning(true);
            indicatorPill.animate()
                    .translationY(topInsetPx + 18f * dp)
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(200)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            scrollView.animate()
                    .translationY(0f)
                    .setDuration(220)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        } else {
            spinnerView.setSpinning(false);
            indicatorPill.animate()
                    .translationY(-indicatorPill.getLayoutParams().height)
                    .alpha(0f)
                    .scaleX(0.65f)
                    .scaleY(0.65f)
                    .setDuration(220)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            scrollView.animate()
                    .translationY(0f)
                    .setDuration(220)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (refreshing || scrollView.getScrollY() > 0) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                dragging = false;
                crossedThreshold = false;
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                if (dy > touchSlop && Math.abs(dy) > Math.abs(dx) * 1.25f && scrollView.getScrollY() == 0) {
                    dragging = true;
                    startY = ev.getY();
                    return true;
                }
                break;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!dragging) return super.onTouchEvent(ev);
        float dp = getResources().getDisplayMetrics().density;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                float rawDy = Math.max(0f, ev.getY() - startY);
                // Smooth logarithmic rubber-band resistance
                float damped = (float) (maxPullPx * (1.0 - Math.exp(-rawDy / (maxPullPx * 1.7))));
                float progress = Math.min(1f, damped / triggerPx);

                if (progress >= 1f && !crossedThreshold) {
                    crossedThreshold = true;
                    if (onThresholdListener != null) onThresholdListener.run();
                } else if (progress < 0.85f) {
                    crossedThreshold = false;
                }

                scrollView.setTranslationY(damped * 0.42f);
                indicatorPill.setTranslationY(topInsetPx - 36f * dp + damped * 0.88f);
                indicatorPill.setAlpha(Math.min(1f, progress * 1.25f));
                float scale = 0.72f + 0.28f * progress;
                indicatorPill.setScaleX(scale);
                indicatorPill.setScaleY(scale);
                spinnerView.setPullProgress(progress);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                dragging = false;
                if (crossedThreshold && onRefreshListener != null) {
                    setRefreshing(true);
                    onRefreshListener.run();
                } else {
                    indicatorPill.animate()
                            .translationY(-indicatorPill.getLayoutParams().height)
                            .alpha(0f)
                            .scaleX(0.7f)
                            .scaleY(0.7f)
                            .setDuration(200)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                    scrollView.animate()
                            .translationY(0f)
                            .setDuration(220)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                }
                return true;
            }
        }
        return true;
    }

    /** Crisp Material 3 circular arc progress spinner drawn natively. */
    private static final class ArcSpinnerView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private float pullProgress = 0f;
        private boolean spinning = false;
        private long spinStartMs = 0L;

        private final Runnable spinLoop = new Runnable() {
            @Override
            public void run() {
                if (!spinning) return;
                invalidate();
                postOnAnimation(this);
            }
        };

        ArcSpinnerView(Context ctx) {
            super(ctx);
            float dp = ctx.getResources().getDisplayMetrics().density;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.6f * dp);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xFF1A1E24);
        }

        void setStrokeColor(int color) {
            paint.setColor(color);
            invalidate();
        }

        void setPullProgress(float progress) {
            this.pullProgress = Math.max(0f, Math.min(1f, progress));
            invalidate();
        }

        void setSpinning(boolean active) {
            if (this.spinning == active) return;
            this.spinning = active;
            if (active) {
                spinStartMs = SystemClock.uptimeMillis();
                postOnAnimation(spinLoop);
            } else {
                removeCallbacks(spinLoop);
            }
            invalidate();
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            removeCallbacks(spinLoop);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float pad = paint.getStrokeWidth();
            oval.set(pad, pad, w - pad, h - pad);
            if (spinning) {
                float t = (SystemClock.uptimeMillis() - spinStartMs) / 1000f;
                float start = (t * 340f) % 360f;
                float sweep = 95f + 125f * (0.5f + 0.5f * (float) Math.sin(t * 4.2f));
                canvas.drawArc(oval, start, sweep, false, paint);
            } else {
                float start = -90f + pullProgress * 150f;
                float sweep = 30f + pullProgress * 255f;
                canvas.drawArc(oval, start, sweep, false, paint);
            }
        }
    }
}
