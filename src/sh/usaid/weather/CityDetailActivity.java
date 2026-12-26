/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import sh.usaid.weather.core.WeatherBriefing;
import sh.usaid.weather.core.WeatherModels.DailyPoint;
import sh.usaid.weather.core.WeatherModels.HourlyPoint;
import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherAlert;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;
import sh.usaid.weather.core.WmoWeather;
import sh.usaid.weather.core.WmoWeather.SkyMood;
import sh.usaid.weather.data.LocalAiBridge;
import sh.usaid.weather.data.RadarFetcher;
import sh.usaid.weather.data.WeatherNetwork;
import sh.usaid.weather.data.WeatherRepository;
import sh.usaid.weather.haptics.WeatherHaptics;
import sh.usaid.weather.ui.AiGeneratingView;
import sh.usaid.weather.ui.ExpressiveMetricViews;
import sh.usaid.weather.ui.PullToRefreshLayout;
import sh.usaid.weather.ui.RadarMapView;
import sh.usaid.weather.ui.RainNowcastView;
import sh.usaid.weather.ui.UiIcons;
import sh.usaid.weather.ui.WeatherIcons;
import sh.usaid.weather.ui.WeatherSkyView;

/**
 * Full Pixel Weather-inspired City Detail screen with:
 * - Animated full-bleed Day/Night sky canvas + continuous organic weather haptics
 * - Native pull-to-refresh (no top refresh button)
 * - Centered Hero temperature, Feels like, and High/Low block
 * - Monochrome-icon AI Weather Report card with smooth generating shimmer animations
 * - Official National Weather Service severe alert card (expandable)
 * - Next-hour precipitation bar chart (when rain/snow incoming)
 * - Hourly forecast strip & 10-day vertical capsule pills
 * - Zero-key Esri + RainViewer live Weather Map preview card
 * - 2-column Material 3 Expressive geometric bento grid + Pollen stadium pill
 */
public final class CityDetailActivity extends Activity {

    public static final String EXTRA_ID = "id";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_REGION = "region";
    public static final String EXTRA_COUNTRY = "country";
    public static final String EXTRA_LAT = "lat";
    public static final String EXTRA_LON = "lon";
    public static final String EXTRA_IS_CURRENT = "is_current";

    private static final ExecutorService POOL = Executors.newCachedThreadPool();

    private WeatherRepository repo;
    private WeatherHaptics haptics;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private SavedLocation location;
    private WeatherSnapshot snapshot;
    private boolean resumed = false;
    private float lastTextScale = -1f;
    private boolean lastMetric = false;

    private WeatherSkyView skyView;
    private PullToRefreshLayout pullLayout;
    private ScrollView scrollView;
    private LinearLayout contentStack;
    private TextView updatedTv;
    private TextView saveBtn;
    private RadarMapView previewRadar;

    private TextView aiBodyTv;
    private TextView aiBadgeTv;
    private ImageView aiSparkleIv;
    private AiGeneratingView aiGeneratingView;
    private AnimatorSet sparklePulseAnim;
    private int aiGenerationToken = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repo = new WeatherRepository(this);
        haptics = new WeatherHaptics(this);
        haptics.setEnabled(repo.isHapticsEnabled());
        lastTextScale = repo.getTextScale();
        lastMetric = repo.isMetric();

        Intent i = getIntent();
        location = new SavedLocation(
                i.getStringExtra(EXTRA_ID),
                i.getStringExtra(EXTRA_NAME),
                i.getStringExtra(EXTRA_REGION),
                i.getStringExtra(EXTRA_COUNTRY),
                i.getDoubleExtra(EXTRA_LAT, 47.6062),
                i.getDoubleExtra(EXTRA_LON, -122.3321),
                "auto",
                i.getBooleanExtra(EXTRA_IS_CURRENT, false));

        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(0x00000000);
        w.setNavigationBarColor(0x00000000);

        FrameLayout root = new FrameLayout(this);
        skyView = new WeatherSkyView(this);
        skyView.setOnLightningListener(() -> {
            if (resumed) haptics.playThunderRoll();
        });
        root.addView(skyView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        scrollView = new ScrollView(this);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setOnScrollChangeListener((v, sx, sy, oldX, oldY) -> skyView.setScrollOffset(sy));

        contentStack = new LinearLayout(this);
        contentStack.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(16);
        contentStack.setPadding(hPad, dp(16), hPad, dp(42));
        scrollView.addView(contentStack);

        pullLayout = new PullToRefreshLayout(this, scrollView);
        pullLayout.setTheme(true);
        pullLayout.setOnThresholdListener(() -> haptics.playTick());
        pullLayout.setOnRefreshListener(() -> refreshFromNetwork(true));
        root.addView(pullLayout, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getInsets(WindowInsets.Type.systemBars()).top;
            int bottom = insets.getInsets(WindowInsets.Type.systemBars()).bottom;
            contentStack.setPadding(hPad, top + dp(8), hPad, bottom + dp(36));
            pullLayout.setTopInset(top);
            return insets;
        });

        setContentView(root);

        snapshot = repo.getCachedWeather(location.id);
        if (snapshot != null) {
            renderSnapshot(snapshot, false);
        } else {
            renderLoadingState();
        }
        refreshFromNetwork(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        haptics.setEnabled(repo.isHapticsEnabled());
        skyView.startAnimation();

        float curScale = repo.getTextScale();
        boolean curMetric = repo.isMetric();
        if (snapshot != null && (curScale != lastTextScale || curMetric != lastMetric)) {
            lastTextScale = curScale;
            lastMetric = curMetric;
            renderSnapshot(snapshot, false);
        } else if (snapshot != null) {
            SkyMood mood = WmoWeather.skyMood(snapshot.wmoCode, snapshot.isDay);
            haptics.startAmbient(mood, snapshot.windMph);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        skyView.stopAnimation();
        haptics.stopAmbient();
        stopAiGeneratingAnimation();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        haptics.stopAmbient();
        stopAiGeneratingAnimation();
    }

    private void renderLoadingState() {
        contentStack.removeAllViews();
        addHeaderBar(false);
        TextView tv = new TextView(this);
        tv.setText("Loading forecast...");
        tv.setTextColor(0xFFE6ECF5);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(16));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, dp(120), 0, 0);
        contentStack.addView(tv);
    }

    private void renderSnapshot(WeatherSnapshot s, boolean forceAiRefresh) {
        SkyMood mood = WmoWeather.skyMood(s.wmoCode, s.isDay);
        boolean lightDay = WeatherSkyView.isLightDayMood(mood);
        boolean darkCards = !lightDay;

        ExpressiveMetricViews.setTextScale(repo.getTextScale());

        skyView.setMood(mood);
        pullLayout.setTheme(darkCards);
        applySystemBarAppearance(lightDay);

        if (resumed) {
            haptics.startAmbient(mood, s.windMph);
        }

        stopAiGeneratingAnimation();
        contentStack.removeAllViews();
        addHeaderBar(lightDay);

        boolean metric = repo.isMetric();
        int heroText = lightDay ? 0xFF101318 : 0xFFF4F6FA;
        int heroSub = lightDay ? 0xFF282E38 : 0xFFDCE4F2;
        int cardBg = darkCards ? 0xE80A0C10 : 0xF8FFFFFF;
        int cardPrimary = darkCards ? 0xFFF4F6FA : 0xFF14171C;
        int cardSecondary = darkCards ? 0xFFAAB4C4 : 0xFF4F5764;

        // Center Hero temperature, Feels like, and High/Low cleanly in the middle of the screen
        int screenH = getResources().getDisplayMetrics().heightPixels;
        boolean compact = getResources().getConfiguration().screenHeightDp < 520;
        int heroMinHeight = Math.round(screenH * (compact ? 0.44f : 0.50f));

        // 1. Centered Hero Temperature Section (tap to feel current weather signature)
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER);
        hero.setMinimumHeight(heroMinHeight);
        hero.setPadding(dp(8), dp(12), dp(8), dp(20));
        hero.setOnClickListener(v -> haptics.playWeatherSignature(mood, s.windMph));

        LinearLayout condRow = new LinearLayout(this);
        condRow.setOrientation(LinearLayout.HORIZONTAL);
        condRow.setGravity(Gravity.CENTER_VERTICAL);
        WeatherIcons.WeatherIconView heroIcon = new WeatherIcons.WeatherIconView(this);
        heroIcon.setIcon(WmoWeather.iconKind(s.wmoCode, s.isDay), !lightDay);
        condRow.addView(heroIcon, new LinearLayout.LayoutParams(dp(28), dp(28)));

        TextView condTv = new TextView(this);
        condTv.setText(s.conditionText);
        condTv.setTextColor(heroText);
        condTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(21));
        condTv.setPadding(dp(8), 0, 0, 0);
        condRow.addView(condTv);
        hero.addView(condRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        float heroTempScale = Math.min(1.18f, repo.getTextScale());
        TextView bigTemp = new TextView(this);
        bigTemp.setText(WmoWeather.formatTemp(s.tempF, metric));
        bigTemp.setTextColor(heroText);
        bigTemp.setTextSize(TypedValue.COMPLEX_UNIT_SP, (compact ? 76f : 106f) * heroTempScale);
        bigTemp.setFontFeatureSettings("tnum");
        bigTemp.setIncludeFontPadding(false);
        bigTemp.setGravity(Gravity.CENTER_HORIZONTAL);
        bigTemp.setPadding(dp(12), dp(4), 0, dp(4));
        hero.addView(bigTemp);

        TextView feelsTv = new TextView(this);
        feelsTv.setText("Feels like " + WmoWeather.formatTemp(s.feelsLikeF, metric));
        feelsTv.setTextColor(heroSub);
        feelsTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(17.5f));
        feelsTv.setFontFeatureSettings("tnum");
        feelsTv.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.addView(feelsTv);

        TextView hiLoTv = new TextView(this);
        hiLoTv.setText("High " + WmoWeather.formatTemp(s.highF, metric)
                + "  \u00B7  Low " + WmoWeather.formatTemp(s.lowF, metric));
        hiLoTv.setTextColor(heroSub);
        hiLoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(16.5f));
        hiLoTv.setFontFeatureSettings("tnum");
        hiLoTv.setGravity(Gravity.CENTER_HORIZONTAL);
        hiLoTv.setPadding(0, dp(6), 0, 0);
        hero.addView(hiLoTv);
        contentStack.addView(hero, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 2. AI Weather Report Card (monochrome sparkle + smooth generating shimmer)
        if (repo.isAiEnabled()) {
            contentStack.addView(buildAiReportCard(s, cardBg, cardPrimary, cardSecondary, darkCards));
            ensureAiSummary(s, forceAiRefresh);
        }

        // 3. Severe Weather Alert Card (NWS / Pirate Weather)
        if (!s.alerts.isEmpty()) {
            contentStack.addView(buildAlertCard(s.alerts.get(0), cardBg, cardPrimary, cardSecondary, darkCards));
        }

        // 4. Next-Hour Precipitation Nowcast Bar Chart (auto-appears when rain/snow incoming)
        if (s.nowcast.hasPrecipitation) {
            RainNowcastView nowcastView = new RainNowcastView(this);
            nowcastView.bind(s.nowcast, darkCards, repo.getTextScale());
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nLp.bottomMargin = dp(14);
            contentStack.addView(nowcastView, nLp);
        }

        // 5. Hourly Forecast Card
        if (!s.hourly.isEmpty()) {
            contentStack.addView(buildHourlyCard(s, metric, cardBg, cardPrimary, cardSecondary, darkCards));
        }

        // 6. 10-Day Forecast Capsule Card
        if (!s.daily.isEmpty()) {
            contentStack.addView(buildDailyCard(s, metric, cardBg, cardPrimary, cardSecondary, darkCards));
        }

        // 7. Live Weather Map Card (zero-key Esri + RainViewer)
        contentStack.addView(buildRadarPreviewCard(cardBg, cardPrimary, cardSecondary, darkCards));

        // 8. 2-Column Material 3 Expressive Bento Grid (8 signature cards)
        ExpressiveMetricViews.PrecipitationCardView precipCard = new ExpressiveMetricViews.PrecipitationCardView(this);
        precipCard.setDarkCard(darkCards);
        precipCard.bind(s.precipInToday, metric,
                s.nowcast.hasPrecipitation ? s.nowcast.headline : "Total rain for the day");

        ExpressiveMetricViews.WindCompassView windCard = new ExpressiveMetricViews.WindCompassView(this);
        windCard.setDarkCard(darkCards);
        windCard.bind(s.windMph, s.windDirDeg, metric);
        windCard.setOnClickListener(v -> {
            haptics.playWindGust(s.windGustMph);
            Toast.makeText(this, "Gusts up to " + WmoWeather.formatWindValue(s.windGustMph, metric)
                    + " " + WmoWeather.windUnit(metric), Toast.LENGTH_SHORT).show();
        });
        addBentoRow(precipCard, windCard);

        ExpressiveMetricViews.SunArcCardView sunCard = new ExpressiveMetricViews.SunArcCardView(this);
        sunCard.setDarkCard(darkCards);
        sunCard.bind(s.sunriseText, s.sunsetText, s.solarProgress);

        ExpressiveMetricViews.UvFlowerView uvCard = new ExpressiveMetricViews.UvFlowerView(this);
        uvCard.setDarkCard(darkCards);
        uvCard.bind(s.uvIndex);
        addBentoRow(sunCard, uvCard);

        ExpressiveMetricViews.AirQualityCardView aqiCard = new ExpressiveMetricViews.AirQualityCardView(this);
        aqiCard.setDarkCard(darkCards);
        aqiCard.bind(s.aqiUs);

        ExpressiveMetricViews.VisibilityCloudView visCard = new ExpressiveMetricViews.VisibilityCloudView(this);
        visCard.setDarkCard(darkCards);
        visCard.bind(s.visibilityMi, metric);
        addBentoRow(aqiCard, visCard);

        ExpressiveMetricViews.HumidityWaveView humCard = new ExpressiveMetricViews.HumidityWaveView(this);
        humCard.setDarkCard(darkCards);
        humCard.bind(s.humidityPct, s.dewPointF, metric);

        ExpressiveMetricViews.PressureGaugeView pressCard = new ExpressiveMetricViews.PressureGaugeView(this);
        pressCard.setDarkCard(darkCards);
        pressCard.bind(s.pressureInHg, s.pressureTrend, metric);
        addBentoRow(humCard, pressCard);

        // 9. Pollen Full-Width Stadium Pill
        if (s.pollenGrass >= 0 || s.pollenTree >= 0 || s.pollenWeed >= 0) {
            ExpressiveMetricViews.PollenPillView pollenCard = new ExpressiveMetricViews.PollenPillView(this);
            pollenCard.bind(s.pollenGrass, s.pollenTree, s.pollenWeed, darkCards);
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            pLp.bottomMargin = dp(18);
            contentStack.addView(pollenCard, pLp);
        }

        // Clean bottom weather source pill (pull down anywhere at top to refresh)
        TextView footer = new TextView(this);
        footer.setText(s.sourceLabel);
        footer.setTextColor(darkCards ? 0xFF152910 : 0xFF1A2E14);
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        footer.setPadding(dp(20), dp(10), dp(20), dp(10));
        GradientDrawable fBg = new GradientDrawable();
        fBg.setColor(0xFFDFF2D0);
        fBg.setCornerRadius(dp(24));
        footer.setBackground(fBg);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fLp.gravity = Gravity.CENTER_HORIZONTAL;
        fLp.topMargin = dp(6);
        fLp.bottomMargin = dp(10);
        contentStack.addView(footer, fLp);
    }

    private void addHeaderBar(boolean lightDay) {
        int textCol = lightDay ? 0xFF101318 : 0xFFF4F6FA;
        int subCol = lightDay ? 0xFF3A424E : 0xFFD2DBEC;

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(2), 0, dp(6));

        ImageView back = UiIcons.iconButton(this, R.drawable.ic_arrow_back, 24, 44, textCol, "Back");
        back.setOnClickListener(v -> {
            haptics.playTick();
            finish();
        });
        bar.addView(back);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(4), 0, 0, 0);

        TextView nameTv = new TextView(this);
        nameTv.setText(location.name);
        nameTv.setTextColor(textCol);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(20));
        titleCol.addView(nameTv);

        updatedTv = new TextView(this);
        updatedTv.setTextColor(subCol);
        updatedTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        if (snapshot != null) {
            SimpleDateFormat fmt = new SimpleDateFormat("h:mm a", Locale.US);
            updatedTv.setText("Updated " + fmt.format(new Date(snapshot.fetchedAtMillis)));
        } else {
            updatedTv.setText("Updating...");
        }
        titleCol.addView(updatedTv);
        bar.addView(titleCol, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Only show Save pill for unsaved searched locations — pull down to refresh!
        if (!location.isCurrentLocation && !repo.isLocationSaved(location.id)) {
            saveBtn = new TextView(this);
            saveBtn.setText("Save");
            saveBtn.setTextColor(0xFF1A1E16);
            saveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14));
            saveBtn.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            saveBtn.setPadding(dp(20), dp(10), dp(20), dp(10));
            GradientDrawable sBg = new GradientDrawable();
            sBg.setColor(0xFFD6DEC9);
            sBg.setCornerRadius(dp(24));
            saveBtn.setBackground(sBg);
            saveBtn.setOnClickListener(v -> {
                repo.addSavedLocation(location);
                haptics.playConfirm();
                saveBtn.setText("Saved");
                saveBtn.setEnabled(false);
            });
            bar.addView(saveBtn);
        }

        contentStack.addView(bar);
    }

    private View buildAiReportCard(WeatherSnapshot s, int cardBg, int primary, int secondary, boolean dark) {
        LinearLayout card = makeRoundedCard(cardBg, 26);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        // Clean monochrome Material AI sparkle icon (tinted to primary text color)
        aiSparkleIv = UiIcons.icon(this, R.drawable.ic_ai_sparkle, 19, primary);
        LinearLayout.LayoutParams spLp = (LinearLayout.LayoutParams) aiSparkleIv.getLayoutParams();
        spLp.rightMargin = dp(8);
        header.addView(aiSparkleIv, spLp);

        TextView title = new TextView(this);
        title.setText("Weather report");
        title.setTextColor(primary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14.5f));
        title.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        header.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        aiBadgeTv = new TextView(this);
        String badge = sanitizeAiBadge(s.aiSource);
        aiBadgeTv.setText(badge);
        aiBadgeTv.setVisibility(badge.isEmpty() ? View.GONE : View.VISIBLE);
        aiBadgeTv.setTextColor(secondary);
        aiBadgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        header.addView(aiBadgeTv);
        card.addView(header);

        aiGeneratingView = new AiGeneratingView(this);
        aiGeneratingView.setDarkCard(dark);
        aiGeneratingView.setVisibility(View.GONE);
        LinearLayout.LayoutParams genLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        genLp.topMargin = dp(10);
        card.addView(aiGeneratingView, genLp);

        aiBodyTv = new TextView(this);
        boolean hasCached = s.aiSummary != null && !s.aiSummary.isEmpty();
        aiBodyTv.setText(hasCached ? s.aiSummary : "");
        aiBodyTv.setVisibility(hasCached ? View.VISIBLE : View.GONE);
        aiBodyTv.setTextColor(primary);
        aiBodyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15f));
        aiBodyTv.setLineSpacing(dp(3), 1.0f);
        aiBodyTv.setPadding(0, dp(8), 0, 0);
        card.addView(aiBodyTv);

        card.setOnClickListener(v -> {
            haptics.playTick();
            ensureAiSummary(s, true);
        });
        return card;
    }

    private static String sanitizeAiBadge(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.isEmpty() || t.toLowerCase(Locale.US).contains("briefing")
                || t.equalsIgnoreCase("On-device")) {
            return "";
        }
        return t;
    }

    private void startAiGeneratingAnimation() {
        if (aiBodyTv != null) aiBodyTv.setVisibility(View.GONE);
        if (aiGeneratingView != null) {
            aiGeneratingView.setVisibility(View.VISIBLE);
            aiGeneratingView.startShimmer();
        }
        if (aiBadgeTv != null) {
            aiBadgeTv.setText("Generating...");
            aiBadgeTv.setVisibility(View.VISIBLE);
        }
        if (aiSparkleIv != null) {
            if (sparklePulseAnim != null) sparklePulseAnim.cancel();
            ObjectAnimator a = ObjectAnimator.ofFloat(aiSparkleIv, View.ALPHA, 1f, 0.35f, 1f);
            a.setRepeatCount(ValueAnimator.INFINITE);
            ObjectAnimator sx = ObjectAnimator.ofFloat(aiSparkleIv, View.SCALE_X, 1f, 1.18f, 0.92f, 1f);
            sx.setRepeatCount(ValueAnimator.INFINITE);
            ObjectAnimator sy = ObjectAnimator.ofFloat(aiSparkleIv, View.SCALE_Y, 1f, 1.18f, 0.92f, 1f);
            sy.setRepeatCount(ValueAnimator.INFINITE);
            ObjectAnimator rot = ObjectAnimator.ofFloat(aiSparkleIv, View.ROTATION, 0f, 18f, -12f, 0f);
            rot.setRepeatCount(ValueAnimator.INFINITE);
            sparklePulseAnim = new AnimatorSet();
            sparklePulseAnim.playTogether(a, sx, sy, rot);
            sparklePulseAnim.setDuration(1150L);
            sparklePulseAnim.setInterpolator(new AccelerateDecelerateInterpolator());
            sparklePulseAnim.start();
        }
    }

    private void stopAiGeneratingAnimation() {
        if (aiGeneratingView != null) {
            aiGeneratingView.stopShimmer();
            aiGeneratingView.setVisibility(View.GONE);
        }
        if (sparklePulseAnim != null) {
            sparklePulseAnim.cancel();
            sparklePulseAnim = null;
        }
        if (aiSparkleIv != null) {
            aiSparkleIv.setAlpha(1f);
            aiSparkleIv.setScaleX(1f);
            aiSparkleIv.setScaleY(1f);
            aiSparkleIv.setRotation(0f);
        }
    }

    private View buildAlertCard(WeatherAlert alert, int cardBg, int primary, int secondary, boolean dark) {
        LinearLayout card = makeRoundedCard(cardBg, 26);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));

        int alertCol = dark ? 0xFFFF8A75 : 0xFFC53929;
        LinearLayout titleRow = UiIcons.iconLabelRow(this, R.drawable.ic_warning, 19,
                alert.event, sp(16), alertCol, true);
        card.addView(titleRow);

        TextView body = new TextView(this);
        body.setText(alert.shortPreview());
        body.setTextColor(primary);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14));
        body.setLineSpacing(dp(2.5f), 1.0f);
        body.setPadding(0, dp(8), 0, dp(8));
        card.addView(body);

        TextView sender = new TextView(this);
        sender.setText(alert.sender);
        sender.setTextColor(secondary);
        sender.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        sender.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(sender);

        card.setOnClickListener(v -> {
            haptics.playTick();
            String full = alert.headline + "\n\n" + alert.description
                    + (alert.instruction.isEmpty() ? "" : "\n\nInstructions:\n" + alert.instruction);
            new AlertDialog.Builder(this)
                    .setTitle(alert.event)
                    .setMessage(full.trim())
                    .setPositiveButton("Close", null)
                    .show();
        });
        return card;
    }

    private View buildHourlyCard(WeatherSnapshot s, boolean metric,
            int cardBg, int primary, int secondary, boolean dark) {
        LinearLayout card = makeRoundedCard(cardBg, 26);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout header = UiIcons.iconLabelRow(this, R.drawable.ic_schedule, 18,
                "Hourly forecast", sp(15), primary, false);
        header.setPadding(dp(4), 0, 0, dp(12));
        card.addView(header);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);

        int count = Math.min(24, s.hourly.size());
        for (int i = 0; i < count; i++) {
            HourlyPoint h = s.hourly.get(i);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(dp(10), dp(4), dp(10), dp(4));

            TextView tTv = new TextView(this);
            tTv.setText(WmoWeather.formatTemp(h.tempF, metric));
            tTv.setTextColor(primary);
            tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15));
            tTv.setFontFeatureSettings("tnum");
            col.addView(tTv);

            WeatherIcons.WeatherIconView iv = new WeatherIcons.WeatherIconView(this);
            iv.setIcon(WmoWeather.iconKind(h.wmoCode, h.isDay), dark);
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(26), dp(26));
            ivLp.topMargin = dp(8);
            ivLp.bottomMargin = dp(4);
            col.addView(iv, ivLp);

            TextView pTv = new TextView(this);
            pTv.setText(h.precipProb >= 5 ? (h.precipProb + "%") : "");
            pTv.setTextColor(h.precipProb >= 40 ? 0xFF66B2FF : secondary);
            pTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
            pTv.setFontFeatureSettings("tnum");
            pTv.setMinHeight(dp(16));
            col.addView(pTv);

            TextView hrTv = new TextView(this);
            hrTv.setText(h.timeLabel);
            hrTv.setTextColor(i == 0 ? primary : secondary);
            hrTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
            hrTv.setPadding(0, dp(4), 0, 0);
            col.addView(hrTv);

            col.setOnClickListener(v -> {
                haptics.playTick();
                Toast.makeText(this, h.timeLabel + ": Feels like "
                        + WmoWeather.formatTemp(h.feelsLikeF, metric)
                        + " \u00B7 Wind " + WmoWeather.formatWindValue(h.windMph, metric)
                        + " " + WmoWeather.windUnit(metric)
                        + " \u00B7 Humidity " + h.humidityPct + "%", Toast.LENGTH_SHORT).show();
            });
            strip.addView(col);
        }

        hsv.addView(strip);
        card.addView(hsv);
        return card;
    }

    private View buildDailyCard(WeatherSnapshot s, boolean metric,
            int cardBg, int primary, int secondary, boolean dark) {
        LinearLayout card = makeRoundedCard(cardBg, 26);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout header = UiIcons.iconLabelRow(this, R.drawable.ic_calendar_today, 18,
                "10-day forecast", sp(15), primary, false);
        header.setPadding(dp(4), 0, 0, dp(12));
        card.addView(header);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);

        int pillW = dp(Math.max(64, Math.round(64 * repo.getTextScale())));
        for (int i = 0; i < s.daily.size(); i++) {
            DailyPoint d = s.daily.get(i);
            LinearLayout pill = new LinearLayout(this);
            pill.setOrientation(LinearLayout.VERTICAL);
            pill.setGravity(Gravity.CENTER_HORIZONTAL);
            pill.setPadding(dp(10), dp(14), dp(10), dp(14));

            GradientDrawable outline = new GradientDrawable();
            outline.setColor(0x00000000);
            outline.setCornerRadius(dp(34));
            outline.setStroke(dp(1), dark ? 0x33FFFFFF : 0x22000000);
            pill.setBackground(outline);

            TextView hiTv = new TextView(this);
            hiTv.setText(WmoWeather.formatTemp(d.highF, metric));
            hiTv.setTextColor(primary);
            hiTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15));
            hiTv.setFontFeatureSettings("tnum");
            pill.addView(hiTv);

            TextView loTv = new TextView(this);
            loTv.setText(WmoWeather.formatTemp(d.lowF, metric));
            loTv.setTextColor(secondary);
            loTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14));
            loTv.setFontFeatureSettings("tnum");
            pill.addView(loTv);

            WeatherIcons.WeatherIconView iv = new WeatherIcons.WeatherIconView(this);
            iv.setIcon(WmoWeather.iconKind(d.wmoCode, true), dark);
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(26), dp(26));
            ivLp.topMargin = dp(10);
            ivLp.bottomMargin = dp(8);
            pill.addView(iv, ivLp);

            TextView probTv = new TextView(this);
            probTv.setText(d.precipProb >= 5 ? (d.precipProb + "%") : "");
            probTv.setTextColor(d.precipProb >= 40 ? 0xFF66B2FF : secondary);
            probTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12));
            probTv.setFontFeatureSettings("tnum");
            probTv.setMinHeight(dp(18));
            pill.addView(probTv);

            TextView dayTv = new TextView(this);
            dayTv.setText(d.dayLabel);
            dayTv.setTextColor(i == 0 ? primary : secondary);
            dayTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13));
            dayTv.setPadding(0, dp(8), 0, 0);
            pill.addView(dayTv);

            TextView dateTv = new TextView(this);
            dateTv.setText(d.dateLabel);
            dateTv.setTextColor(secondary);
            dateTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12));
            dateTv.setFontFeatureSettings("tnum");
            pill.addView(dateTv);

            pill.setOnClickListener(v -> {
                haptics.playTick();
                String detail = d.conditionText + "\n\n"
                        + "High: " + WmoWeather.formatTemp(d.highF, metric)
                        + "  \u00B7  Low: " + WmoWeather.formatTemp(d.lowF, metric) + "\n"
                        + "Precipitation: " + d.precipProb + "% ("
                        + WmoWeather.formatPrecipValue(d.precipIn, metric) + " "
                        + WmoWeather.precipUnit(metric) + ")\n"
                        + "Max wind: " + WmoWeather.formatWindValue(d.windMaxMph, metric)
                        + " " + WmoWeather.windUnit(metric) + "\n"
                        + "Max UV: " + Math.round(d.uvMax) + " (" + WmoWeather.uvLabel(d.uvMax) + ")\n"
                        + "Sunrise: " + d.sunriseText + "  \u00B7  Sunset: " + d.sunsetText;
                new AlertDialog.Builder(this)
                        .setTitle(d.dayLabel + " \u00B7 " + d.dateLabel)
                        .setMessage(detail)
                        .setPositiveButton("Close", null)
                        .show();
            });

            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(pillW,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            pLp.rightMargin = dp(8);
            strip.addView(pill, pLp);
        }

        hsv.addView(strip);
        card.addView(hsv);
        return card;
    }

    private View buildRadarPreviewCard(int cardBg, int primary, int secondary, boolean dark) {
        LinearLayout card = makeRoundedCard(cardBg, 26);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), 0, dp(2), dp(12));

        LinearLayout titleRow = UiIcons.iconLabelRow(this, R.drawable.ic_map, 18,
                "Weather map", sp(15), primary, false);
        header.addView(titleRow, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        int accent = dark ? 0xFFA8C7FA : 0xFF1A56DB;
        TextView expand = new TextView(this);
        expand.setText("Live radar");
        expand.setTextColor(accent);
        expand.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        header.addView(expand);

        ImageView chev = UiIcons.icon(this, R.drawable.ic_chevron_right, 17, accent);
        LinearLayout.LayoutParams cLp = (LinearLayout.LayoutParams) chev.getLayoutParams();
        cLp.leftMargin = dp(2);
        header.addView(chev, cLp);
        card.addView(header);

        previewRadar = new RadarMapView(this);
        previewRadar.configure(location.lat, location.lon, 7, dark, false, 18f);
        card.addView(previewRadar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(168)));

        // Load latest live radar frame onto preview
        POOL.execute(() -> {
            RadarFetcher.RadarManifest m = RadarFetcher.fetchManifest();
            if (!m.frames.isEmpty()) {
                RadarFetcher.RadarFrame live = m.frames.get(0);
                for (RadarFetcher.RadarFrame f : m.frames) {
                    if (!f.isForecast) live = f;
                }
                final RadarFetcher.RadarFrame chosen = live;
                mainHandler.post(() -> {
                    if (previewRadar != null) previewRadar.setRadarFrame(m.host, chosen.path);
                });
            }
        });

        card.setOnClickListener(v -> {
            haptics.playTick();
            Intent intent = new Intent(this, RadarActivity.class);
            intent.putExtra(EXTRA_NAME, location.name);
            intent.putExtra(EXTRA_LAT, location.lat);
            intent.putExtra(EXTRA_LON, location.lon);
            intent.putExtra("dark", dark);
            startActivity(intent);
        });
        return card;
    }

    private void addBentoRow(View left, View right) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout.LayoutParams lpL = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lpL.rightMargin = dp(7);
        row.addView(left, lpL);

        LinearLayout.LayoutParams lpR = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lpR.leftMargin = dp(7);
        row.addView(right, lpR);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(14);
        contentStack.addView(row, rowLp);
    }

    private LinearLayout makeRoundedCard(int bgColor, int radiusDp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(radiusDp));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        card.setLayoutParams(lp);
        return card;
    }

    private void refreshFromNetwork(boolean userInitiated) {
        if (userInitiated && updatedTv != null) {
            updatedTv.setText("Updating...");
        }
        POOL.execute(() -> {
            try {
                WeatherNetwork.FetchResult res = WeatherNetwork.fetchWeather(
                        location.lat, location.lon, repo.getPirateApiKey());
                repo.cacheWeather(location.id, res);
                WeatherSnapshot fresh = repo.getCachedWeather(location.id);
                if (fresh == null) fresh = res.snapshot;
                final WeatherSnapshot finalSnap = fresh;
                WeatherWidgetProvider.notifyUpdate(this);
                mainHandler.post(() -> {
                    snapshot = finalSnap;
                    renderSnapshot(finalSnap, userInitiated);
                    pullLayout.setRefreshing(false);
                    if (userInitiated) haptics.playConfirm();
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    pullLayout.setRefreshing(false);
                    if (userInitiated) {
                        Toast.makeText(this, "Could not refresh weather", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void ensureAiSummary(WeatherSnapshot s, boolean forceRefresh) {
        if (!forceRefresh && s.aiSummary != null && !s.aiSummary.isEmpty()) return;
        final int token = ++aiGenerationToken;
        final long startedAt = SystemClock.uptimeMillis();
        startAiGeneratingAnimation();

        POOL.execute(() -> {
            LocalAiBridge.AiResult res = LocalAiBridge.generateWeatherReport(
                    this, location.name, s, repo.isMetric(), repo.getAiStyle());
            s.aiSummary = res.text;
            s.aiSource = res.source;
            if (res.usedGemma) {
                repo.cacheAiSummary(location.id, res.text, res.source);
            }
            // Keep shimmer visible long enough for a smooth, intentional reveal animation
            long elapsed = SystemClock.uptimeMillis() - startedAt;
            long remaining = Math.max(0L, 650L - elapsed);
            mainHandler.postDelayed(() -> {
                if (token != aiGenerationToken) return;
                stopAiGeneratingAnimation();
                if (aiBadgeTv != null) {
                    String badge = sanitizeAiBadge(res.source);
                    aiBadgeTv.setText(badge);
                    aiBadgeTv.setVisibility(badge.isEmpty() ? View.GONE : View.VISIBLE);
                }
                if (aiBodyTv != null) {
                    aiBodyTv.setText(res.text);
                    aiBodyTv.setAlpha(0f);
                    aiBodyTv.setVisibility(View.VISIBLE);
                    aiBodyTv.animate().alpha(1f).setDuration(260L).start();
                }
            }, remaining);
        });
    }

    private void applySystemBarAppearance(boolean lightBg) {
        WindowInsetsController ctrl = getWindow().getInsetsController();
        if (ctrl != null) {
            int flags = lightBg
                    ? (WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
                    : 0;
            ctrl.setSystemBarsAppearance(flags,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
    }

    private float sp(float baseSp) {
        return baseSp * repo.getTextScale();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
