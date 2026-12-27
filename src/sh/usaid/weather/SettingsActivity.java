/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import sh.usaid.weather.core.WeatherBriefing;
import sh.usaid.weather.data.LocalAiBridge;
import sh.usaid.weather.data.WeatherRepository;
import sh.usaid.weather.haptics.WeatherHaptics;
import sh.usaid.weather.ui.UiIcons;

/**
 * Settings screen for units, text size, on-device AI Weather Report,
 * continuous Weather Haptics previews, and optional 1-minute Pirate Weather nowcasting.
 */
public final class SettingsActivity extends Activity {

    private static final float[] TEXT_SCALES = {0.88f, 1.0f, 1.14f, 1.28f};
    private static final String[] TEXT_LABELS = {"Small", "Default", "Large", "Extra large"};

    private WeatherRepository repo;
    private WeatherHaptics haptics;
    private boolean darkUi;
    private int lastTopInset = 0;
    private int lastBottomInset = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repo = new WeatherRepository(this);
        haptics = new WeatherHaptics(this);
        haptics.setEnabled(repo.isHapticsEnabled());

        darkUi = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;

        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(0x00000000);
        w.setNavigationBarColor(0x00000000);

        rebuildUi();

        WindowInsetsController ctrl = getWindow().getInsetsController();
        if (ctrl != null) {
            int flags = darkUi ? 0
                    : (WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            ctrl.setSystemBarsAppearance(flags,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        haptics.stopAmbient();
    }

    private void rebuildUi() {
        int bgColor = darkUi ? 0xFF121316 : 0xFFFAFBF7;
        int cardBg = darkUi ? 0xFF1E2025 : 0xFFEFEFE8;
        int primary = darkUi ? 0xFFF2F4F8 : 0xFF1A1C19;
        int secondary = darkUi ? 0xFFAAB0BC : 0xFF565B54;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bgColor);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(18);
        content.setPadding(hPad, lastTopInset + dp(10), hPad, lastBottomInset + dp(28));

        // Top bar with Material arrow_back vector icon
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(0, dp(4), 0, dp(14));

        ImageView back = UiIcons.iconButton(this, R.drawable.ic_arrow_back, 24, 44, primary, "Back");
        back.setOnClickListener(v -> {
            haptics.playTick();
            finish();
        });
        topBar.addView(back);

        TextView title = new TextView(this);
        title.setText("Weather settings");
        title.setTextColor(primary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(22));
        title.setPadding(dp(6), 0, 0, 0);
        topBar.addView(title);
        content.addView(topBar);

        // 1. Units card
        LinearLayout unitCard = makeCard(cardBg);
        unitCard.addView(makeSwitchRow("Use metric units (\u00B0C, km/h, mm, hPa)",
                "Off uses \u00B0F, mph, in, inHg", repo.isMetric(), primary, secondary,
                checked -> {
                    repo.setMetric(checked);
                    repo.clearAiCache();
                    haptics.playTick();
                }));
        content.addView(unitCard);

        // Rain, snow and morning notifications, on their own page
        LinearLayout notifyCard = makeCard(cardBg);
        TextView notifyTitle = new TextView(this);
        notifyTitle.setText("Notifications");
        notifyTitle.setTextColor(primary);
        notifyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15.5f));
        notifyCard.addView(notifyTitle);
        TextView notifySub = new TextView(this);
        notifySub.setText("Rain, snow and the morning forecast");
        notifySub.setTextColor(secondary);
        notifySub.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        notifySub.setPadding(0, dp(2), 0, 0);
        notifyCard.addView(notifySub);
        notifyCard.setOnClickListener(v -> {
            haptics.playTick();
            startActivity(new Intent(this, NotificationSettingsActivity.class));
        });
        content.addView(notifyCard);

        // 2. Text size card (instant live update across the whole app)
        LinearLayout textCard = makeCard(cardBg);
        TextView textTitle = new TextView(this);
        textTitle.setText("Text size");
        textTitle.setTextColor(primary);
        textTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15.5f));
        textTitle.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        textCard.addView(textTitle);

        TextView textPreview = new TextView(this);
        textPreview.setText("72\u00B0 \u00B7 Partly cloudy \u00B7 Feels like 70\u00B0");
        textPreview.setTextColor(secondary);
        textPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        textPreview.setPadding(0, dp(6), 0, dp(12));
        textCard.addView(textPreview);

        HorizontalScrollView sizeScroll = new HorizontalScrollView(this);
        sizeScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout sizeRow = new LinearLayout(this);
        sizeRow.setOrientation(LinearLayout.HORIZONTAL);
        float currentScale = repo.getTextScale();
        for (int i = 0; i < TEXT_SCALES.length; i++) {
            final float scaleVal = TEXT_SCALES[i];
            boolean sel = Math.abs(currentScale - scaleVal) < 0.04f;
            TextView chip = new TextView(this);
            chip.setText(TEXT_LABELS[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
            chip.setPadding(dp(14), dp(9), dp(14), dp(9));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(18));
            bg.setColor(sel ? (darkUi ? 0xFF334A2B : 0xFFD9F5C7)
                    : (darkUi ? 0xFF2B2E35 : 0xFFE2E4DC));
            chip.setBackground(bg);
            chip.setTextColor(sel ? (darkUi ? 0xFFD9F5C7 : 0xFF14280D)
                    : (darkUi ? 0xFFD0D6E0 : 0xFF2C312B));
            chip.setOnClickListener(v -> {
                repo.setTextScale(scaleVal);
                haptics.playTick();
                rebuildUi();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            sizeRow.addView(chip, lp);
        }
        sizeScroll.addView(sizeRow);
        textCard.addView(sizeScroll);
        content.addView(textCard);

        // 3. AI Weather Report card
        LinearLayout aiCard = makeCard(cardBg);
        aiCard.addView(makeSwitchRow("AI Weather Report",
                "Uses the ROM's local Gemma / Qwen model when downloaded",
                repo.isAiEnabled(), primary, secondary,
                checked -> {
                    repo.setAiEnabled(checked);
                    haptics.playTick();
                }));

        LocalAiBridge.ModelStatus status = LocalAiBridge.getModelStatus(this);
        TextView modelStatus = new TextView(this);
        String statusMsg = switch (status) {
            case READY -> "Model status: Local AI model ready (shared with Notification summaries)";
            case NOT_DOWNLOADED -> "Model status: Not downloaded yet \u2014 tap below to download a model";
            case UNAVAILABLE -> "Model status: Standalone mode (instant local summaries active)";
        };
        modelStatus.setText(statusMsg);
        modelStatus.setTextColor(secondary);
        modelStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        modelStatus.setPadding(0, dp(8), 0, dp(8));
        aiCard.addView(modelStatus);

        if (status == LocalAiBridge.ModelStatus.NOT_DOWNLOADED) {
            TextView dlBtn = makePillButton("Download local AI model", darkUi);
            dlBtn.setOnClickListener(v -> {
                haptics.playTick();
                if (!LocalAiBridge.openModelSetup(this)) {
                    Toast.makeText(this, "Open Settings > Notifications > Notification summaries",
                            Toast.LENGTH_LONG).show();
                }
            });
            aiCard.addView(dlBtn);
        }

        TextView styleLbl = new TextView(this);
        styleLbl.setText("Report style");
        styleLbl.setTextColor(primary);
        styleLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14));
        styleLbl.setPadding(0, dp(10), 0, dp(8));
        aiCard.addView(styleLbl);

        HorizontalScrollView styleScroll = new HorizontalScrollView(this);
        styleScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout styleRow = new LinearLayout(this);
        styleRow.setOrientation(LinearLayout.HORIZONTAL);
        String[][] styles = {
                {WeatherBriefing.STYLE_BALANCED, "Balanced"},
                {WeatherBriefing.STYLE_COMMUTE, "Commute"},
                {WeatherBriefing.STYLE_OUTFIT, "Outfit"},
                {WeatherBriefing.STYLE_BRIEF, "Brief"}
        };
        TextView[] styleChips = new TextView[styles.length];
        for (int i = 0; i < styles.length; i++) {
            final int idx = i;
            TextView chip = new TextView(this);
            chip.setText(styles[i][1]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
            chip.setPadding(dp(13), dp(8), dp(13), dp(8));
            styleChips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            styleRow.addView(chip, lp);
            chip.setOnClickListener(v -> {
                repo.setAiStyle(styles[idx][0]);
                repo.clearAiCache();
                haptics.playTick();
                refreshStyleChips(styleChips, styles, styles[idx][0]);
            });
        }
        refreshStyleChips(styleChips, styles, repo.getAiStyle());
        styleScroll.addView(styleRow);
        aiCard.addView(styleScroll);
        content.addView(aiCard);

        // 4. Weather Haptics card + live preview chips for all weather states
        LinearLayout hapCard = makeCard(cardBg);
        hapCard.addView(makeSwitchRow("Continuous weather haptics",
                "Ongoing raindrop patters, rolling thunder, snow, wind, sun, and night textures while viewing a city",
                repo.isHapticsEnabled(), primary, secondary,
                checked -> {
                    repo.setHapticsEnabled(checked);
                    haptics.setEnabled(checked);
                    if (checked) haptics.playConfirm();
                }));

        HorizontalScrollView hapScroll = new HorizontalScrollView(this);
        hapScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout previewRow = new LinearLayout(this);
        previewRow.setOrientation(LinearLayout.HORIZONTAL);
        previewRow.setPadding(0, dp(10), 0, 0);
        addHapticPreviewChip(previewRow, "Rain", () -> haptics.playRainPatter(false));
        addHapticPreviewChip(previewRow, "Thunder", () -> haptics.playThunderRoll());
        addHapticPreviewChip(previewRow, "Snow", () -> haptics.playSnowFlurry());
        addHapticPreviewChip(previewRow, "Wind", () -> haptics.playWindGust(20.0));
        addHapticPreviewChip(previewRow, "Sunny", () -> haptics.playSunnyPulse());
        addHapticPreviewChip(previewRow, "Cloudy", () -> haptics.playCloudDrift());
        addHapticPreviewChip(previewRow, "Night", () -> haptics.playStarlightTwinkle());
        hapScroll.addView(previewRow);
        hapCard.addView(hapScroll);
        content.addView(hapCard);

        // 5. Optional 1-Minute Precipitation Nowcast Key (no "Dark Sky" branding — clear explanation)
        LinearLayout srcCard = makeCard(cardBg);
        TextView srcTitle = new TextView(this);
        srcTitle.setText("1-minute precipitation nowcast (optional)");
        srcTitle.setTextColor(primary);
        srcTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15.5f));
        srcTitle.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        srcCard.addView(srcTitle);

        TextView srcDesc = new TextView(this);
        srcDesc.setText("Maps, live radar, forecasts, and NWS alerts work out of the box with no API key "
                + "(powered by Open-Meteo 15-minute NOAA HRRR + ECMWF, Esri, and RainViewer). "
                + "Only add a free Pirate Weather key (10,000 calls/month) if you want higher-resolution "
                + "1-minute precipitation timing instead of 15-minute intervals.");
        srcDesc.setTextColor(secondary);
        srcDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13));
        srcDesc.setPadding(0, dp(6), 0, dp(10));
        srcCard.addView(srcDesc);

        EditText keyInput = new EditText(this);
        keyInput.setHint("Pirate Weather API key (optional)");
        keyInput.setText(repo.getPirateApiKey());
        keyInput.setTextColor(primary);
        keyInput.setHintTextColor(secondary);
        keyInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14));
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        keyInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(darkUi ? 0xFF14161A : 0xFFFFFFFF);
        inputBg.setCornerRadius(dp(14));
        keyInput.setBackground(inputBg);
        srcCard.addView(keyInput, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout keyBtnRow = new LinearLayout(this);
        keyBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        keyBtnRow.setGravity(Gravity.CENTER_VERTICAL);
        keyBtnRow.setPadding(0, dp(10), 0, 0);

        TextView saveKeyBtn = makePillButton("Save key", darkUi);
        saveKeyBtn.setOnClickListener(v -> {
            repo.setPirateApiKey(keyInput.getText().toString());
            haptics.playConfirm();
            Toast.makeText(this, keyInput.getText().toString().trim().isEmpty()
                    ? "Using Open-Meteo + NWS (no key required)"
                    : "Pirate Weather key saved", Toast.LENGTH_SHORT).show();
        });
        keyBtnRow.addView(saveKeyBtn);

        int linkCol = darkUi ? 0xFFA8C7FA : 0xFF1A56DB;
        LinearLayout getKeyRow = new LinearLayout(this);
        getKeyRow.setOrientation(LinearLayout.HORIZONTAL);
        getKeyRow.setGravity(Gravity.CENTER_VERTICAL);
        getKeyRow.setPadding(dp(16), dp(10), dp(8), dp(10));

        TextView getKeyTv = new TextView(this);
        getKeyTv.setText("Get free key");
        getKeyTv.setTextColor(linkCol);
        getKeyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
        getKeyRow.addView(getKeyTv);

        ImageView openIcon = UiIcons.icon(this, R.drawable.ic_open_in_new, 16, linkCol);
        LinearLayout.LayoutParams oLp = (LinearLayout.LayoutParams) openIcon.getLayoutParams();
        oLp.leftMargin = dp(4);
        getKeyRow.addView(openIcon, oLp);

        getKeyRow.setOnClickListener(v -> {
            haptics.playTick();
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://pirateweather.net")));
        });
        keyBtnRow.addView(getKeyRow);
        srcCard.addView(keyBtnRow);
        content.addView(srcCard);

        scroll.addView(content);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            lastTopInset = insets.getInsets(WindowInsets.Type.systemBars()).top;
            lastBottomInset = insets.getInsets(WindowInsets.Type.systemBars()).bottom;
            content.setPadding(hPad, lastTopInset + dp(10), hPad, lastBottomInset + dp(28));
            return insets;
        });

        setContentView(scroll);
    }

    private void refreshStyleChips(TextView[] chips, String[][] styles, String active) {
        for (int i = 0; i < chips.length; i++) {
            boolean sel = styles[i][0].equals(active);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(18));
            bg.setColor(sel ? (darkUi ? 0xFF334A2B : 0xFFD9F5C7)
                    : (darkUi ? 0xFF2B2E35 : 0xFFE2E4DC));
            chips[i].setBackground(bg);
            chips[i].setTextColor(sel ? (darkUi ? 0xFFD9F5C7 : 0xFF14280D)
                    : (darkUi ? 0xFFD0D6E0 : 0xFF2C312B));
        }
    }

    private void addHapticPreviewChip(LinearLayout parent, String label, Runnable action) {
        TextView chip = new TextView(this);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        chip.setTextColor(darkUi ? 0xFFE2E8F0 : 0xFF1F2420);
        chip.setPadding(dp(13), dp(8), dp(13), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(darkUi ? 0xFF2B2E35 : 0xFFE2E4DC);
        chip.setBackground(bg);
        chip.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        parent.addView(chip, lp);
    }

    private LinearLayout makeCard(int bgColor) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(24));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        card.setLayoutParams(lp);
        return card;
    }

    private View makeSwitchRow(String title, String sub, boolean initial,
            int primary, int secondary, java.util.function.Consumer<Boolean> onToggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(primary);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15.5f));
        col.addView(t);

        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(secondary);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        s.setPadding(0, dp(2), dp(10), 0);
        col.addView(s);
        row.addView(col, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((b, isChecked) -> onToggle.accept(isChecked));
        row.addView(sw);
        return row;
    }

    private TextView makePillButton(String text, boolean dark) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(dark ? 0xFFD9F5C7 : 0xFF14280D);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
        tv.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        tv.setPadding(dp(18), dp(10), dp(18), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? 0xFF334A2B : 0xFFD9F5C7);
        bg.setCornerRadius(dp(20));
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tv.setLayoutParams(lp);
        return tv;
    }

    private float sp(float baseSp) {
        return baseSp * repo.getTextScale();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
