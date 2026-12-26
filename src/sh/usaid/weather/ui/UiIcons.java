/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Helper for creating crisp Material Symbols vector ImageViews and icon+label headers.
 */
public final class UiIcons {

    private UiIcons() {}

    public static ImageView icon(Context ctx, int drawableRes, int sizeDp, int tintColor) {
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(drawableRes);
        iv.setImageTintList(ColorStateList.valueOf(tintColor));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int px = dp(ctx, sizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        return iv;
    }

    public static ImageView iconButton(Context ctx, int drawableRes, int iconSizeDp,
            int touchSizeDp, int tintColor, String contentDesc) {
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(drawableRes);
        iv.setImageTintList(ColorStateList.valueOf(tintColor));
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = dp(ctx, Math.max(0, (touchSizeDp - iconSizeDp) / 2f));
        iv.setPadding(pad, pad, pad, pad);
        iv.setContentDescription(contentDesc);
        int touchPx = dp(ctx, touchSizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(touchPx, touchPx));
        return iv;
    }

    public static LinearLayout iconLabelRow(Context ctx, int drawableRes, int iconSizeDp,
            String text, float textSp, int color, boolean bold) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        ImageView iv = icon(ctx, drawableRes, iconSizeDp, color);
        LinearLayout.LayoutParams ivLp = (LinearLayout.LayoutParams) iv.getLayoutParams();
        ivLp.rightMargin = dp(ctx, 8);
        row.addView(iv, ivLp);

        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        if (bold) tv.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        row.addView(tv);
        return row;
    }

    public static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
