/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;
import sh.usaid.weather.core.WmoWeather;
import sh.usaid.weather.data.WeatherNetwork;
import sh.usaid.weather.data.WeatherRepository;
import sh.usaid.weather.haptics.WeatherHaptics;
import sh.usaid.weather.ui.PullToRefreshLayout;
import sh.usaid.weather.ui.UiIcons;
import sh.usaid.weather.ui.WeatherIcons;

/**
 * Pixel Weather-inspired Locations Home Screen:
 * - "Weather" title + Android Material Settings vector icon button top-right
 * - Pull-to-refresh across all locations
 * - "Current location" & "Saved locations" pill cards with Material vector icons
 * - Large Material 3 Expressive rounded-square Search FAB bottom-right
 */
public final class MainActivity extends Activity {

    public static final String EXTRA_OPEN_CURRENT = "open_current";

    private static final int REQ_LOCATION = 1001;
    private static final ExecutorService POOL = Executors.newCachedThreadPool();

    private WeatherRepository repo;
    private WeatherHaptics haptics;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private PullToRefreshLayout pullLayout;
    private TextView titleTv;
    private LinearLayout listContainer;
    private boolean darkUi;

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

        setContentView(buildLayout());
        applySystemBarAppearance();

        ensureLocationPermission();
        maybeOpenCurrentFromIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        maybeOpenCurrentFromIntent(intent);
    }

    private void maybeOpenCurrentFromIntent(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_OPEN_CURRENT, false)) return;
        intent.removeExtra(EXTRA_OPEN_CURRENT);
        SavedLocation target = WidgetHelper.primaryLocation(repo);
        if (target != null) {
            openDetail(target, target.isCurrentLocation);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        haptics.setEnabled(repo.isHapticsEnabled());
        if (titleTv != null) {
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(26));
        }
        renderList();
        refreshAllLocations(false);
    }

    private void applySystemBarAppearance() {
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

    private View buildLayout() {
        int bgColor = darkUi ? 0xFF121316 : 0xFFFAFBF7;
        int primaryText = darkUi ? 0xFFF2F4F8 : 0xFF1A1C19;
        int fabBg = darkUi ? 0xFF334A2B : 0xFFD9F5C7;
        int fabFg = darkUi ? 0xFFD9F5C7 : 0xFF14280D;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bgColor);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(18);
        content.setPadding(hPad, dp(14), hPad, dp(124));

        // Top bar: "Weather" + Material Settings vector icon button
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(4), dp(8), dp(4), dp(14));

        titleTv = new TextView(this);
        titleTv.setText("Weather");
        titleTv.setTextColor(primaryText);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(26));
        titleTv.setTypeface(Typeface.DEFAULT);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(titleTv, titleLp);

        ImageView settingsBtn = UiIcons.iconButton(this, R.drawable.ic_settings, 22, 44,
                primaryText, "Weather settings");
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setShape(GradientDrawable.OVAL);
        btnBg.setColor(darkUi ? 0xFF23262C : 0xFFEAECE4);
        settingsBtn.setBackground(btnBg);
        settingsBtn.setOnClickListener(v -> {
            haptics.playTick();
            startActivity(new Intent(this, SettingsActivity.class));
        });
        topBar.addView(settingsBtn);
        content.addView(topBar);

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(listContainer);

        scroll.addView(content);

        pullLayout = new PullToRefreshLayout(this, scroll);
        pullLayout.setTheme(darkUi);
        pullLayout.setOnThresholdListener(() -> haptics.playTick());
        pullLayout.setOnRefreshListener(() -> refreshAllLocations(true));
        root.addView(pullLayout, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Large Material 3 Expressive rounded-square Search FAB (84dp)
        FrameLayout fab = new FrameLayout(this);
        GradientDrawable fabBgDrawable = new GradientDrawable();
        fabBgDrawable.setColor(fabBg);
        fabBgDrawable.setCornerRadius(dp(28));
        fab.setBackground(fabBgDrawable);
        fab.setElevation(dp(8));
        fab.setContentDescription("Search for a location");

        ImageView searchIcon = UiIcons.icon(this, R.drawable.ic_search, 36, fabFg);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(dp(36), dp(36));
        iconLp.gravity = Gravity.CENTER;
        fab.addView(searchIcon, iconLp);

        fab.setOnClickListener(v -> {
            haptics.playTick();
            startActivity(new Intent(this, SearchActivity.class));
        });

        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(84), dp(84));
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.setMargins(0, 0, dp(22), dp(24));
        root.addView(fab, fabLp);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getInsets(WindowInsets.Type.systemBars()).top;
            int bottom = insets.getInsets(WindowInsets.Type.systemBars()).bottom;
            content.setPadding(hPad, top + dp(10), hPad, bottom + dp(120));
            pullLayout.setTopInset(top);
            fabLp.bottomMargin = bottom + dp(22);
            fab.setLayoutParams(fabLp);
            return insets;
        });

        return root;
    }

    private void renderList() {
        listContainer.removeAllViews();
        int secondaryText = darkUi ? 0xFFB0B6C0 : 0xFF494E47;

        SavedLocation current = repo.getCurrentLocation();
        addSectionHeader(R.drawable.ic_my_location, "Current location", secondaryText);
        if (current != null) {
            listContainer.addView(buildLocationPill(current, repo.getCachedWeather(current.id), true));
        } else {
            listContainer.addView(buildEmptyCurrentCard());
        }

        List<SavedLocation> saved = repo.getSavedLocations();
        addSectionHeader(R.drawable.ic_location_on, "Saved locations", secondaryText);
        if (saved.isEmpty()) {
            TextView hint = new TextView(this);
            hint.setText("Tap the search button below to add cities around the world.");
            hint.setTextColor(secondaryText);
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14));
            hint.setPadding(dp(8), dp(8), dp(8), dp(16));
            listContainer.addView(hint);
        } else {
            for (SavedLocation loc : saved) {
                listContainer.addView(buildLocationPill(loc, repo.getCachedWeather(loc.id), false));
            }
        }
    }

    private void addSectionHeader(int iconRes, String label, int color) {
        LinearLayout row = UiIcons.iconLabelRow(this, iconRes, 17, label, sp(14), color, false);
        row.setPadding(dp(4), dp(14), dp(4), dp(10));
        listContainer.addView(row);
    }

    private View buildEmptyCurrentCard() {
        int cardBg = darkUi ? 0xFF202227 : 0xFFEAEBE4;
        int primary = darkUi ? 0xFFF2F4F8 : 0xFF1A1C19;
        int secondary = darkUi ? 0xFFAAB0BC : 0xFF565B54;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(20), dp(22), dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardBg);
        bg.setCornerRadius(dp(36));
        card.setBackground(bg);

        TextView t = new TextView(this);
        t.setText("Finding your location...");
        t.setTextColor(primary);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(17));
        card.addView(t);

        TextView sub = new TextView(this);
        sub.setText("Grant location permission or search a city below");
        sub.setTextColor(secondary);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13));
        sub.setPadding(0, dp(4), 0, 0);
        card.addView(sub);

        card.setOnClickListener(v -> ensureLocationPermission());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private View buildLocationPill(SavedLocation loc, WeatherSnapshot snap, boolean isCurrent) {
        int pillBg = darkUi ? 0xFF202227 : 0xFFEAEBE4;
        int badgeBg = darkUi ? 0xFF2D3138 : 0xFFFFFFFF;
        int primary = darkUi ? 0xFFF2F4F8 : 0xFF1A1C19;
        int secondary = darkUi ? 0xFFB0B6C0 : 0xFF494E47;
        int alertColor = darkUi ? 0xFFFF8A75 : 0xFFB3381F;

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(22), dp(14));

        GradientDrawable pill = new GradientDrawable();
        pill.setColor(pillBg);
        pill.setCornerRadius(dp(42));
        row.setBackground(pill);

        // Circular white/dark icon badge on left
        FrameLayout badge = new FrameLayout(this);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(badgeBg);
        badge.setBackground(circle);

        WeatherIcons.WeatherIconView iconView = new WeatherIcons.WeatherIconView(this);
        if (snap != null) {
            iconView.setIcon(WmoWeather.iconKind(snap.wmoCode, snap.isDay), darkUi);
        } else {
            iconView.setIcon(WmoWeather.IconKind.CLOUDY, darkUi);
        }
        int pad = dp(11);
        iconView.setPadding(pad, pad, pad, pad);
        badge.addView(iconView, new FrameLayout.LayoutParams(dp(54), dp(54)));
        row.addView(badge, new LinearLayout.LayoutParams(dp(54), dp(54)));

        // Middle text column
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), 0, dp(10), 0);

        TextView cityTv = new TextView(this);
        cityTv.setText(loc.name);
        cityTv.setTextColor(primary);
        cityTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(19));
        cityTv.setMaxLines(1);
        cityTv.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(cityTv);

        boolean metric = repo.isMetric();
        if (snap != null && !snap.alerts.isEmpty()) {
            LinearLayout alertRow = new LinearLayout(this);
            alertRow.setOrientation(LinearLayout.HORIZONTAL);
            alertRow.setGravity(Gravity.CENTER_VERTICAL);

            ImageView warnIv = UiIcons.icon(this, R.drawable.ic_warning, 14, alertColor);
            LinearLayout.LayoutParams wLp = (LinearLayout.LayoutParams) warnIv.getLayoutParams();
            wLp.rightMargin = dp(5);
            alertRow.addView(warnIv, wLp);

            TextView condTv = new TextView(this);
            condTv.setText(snap.alerts.get(0).event);
            condTv.setTextColor(alertColor);
            condTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
            condTv.setMaxLines(1);
            condTv.setEllipsize(TextUtils.TruncateAt.END);
            alertRow.addView(condTv);
            col.addView(alertRow);
        } else {
            TextView condTv = new TextView(this);
            condTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
            condTv.setMaxLines(1);
            condTv.setEllipsize(TextUtils.TruncateAt.END);
            condTv.setText(snap != null
                    ? (snap.nowcast.hasPrecipitation ? snap.nowcast.headline : snap.conditionText)
                    : "Updating...");
            condTv.setTextColor(secondary);
            col.addView(condTv);
        }

        TextView hiLoTv = new TextView(this);
        hiLoTv.setTextColor(secondary);
        hiLoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
        hiLoTv.setFontFeatureSettings("tnum");
        if (snap != null) {
            hiLoTv.setText(WmoWeather.formatTemp(snap.highF, metric) + " "
                    + WmoWeather.formatTemp(snap.lowF, metric));
        } else {
            hiLoTv.setText("--\u00B0 --\u00B0");
        }
        col.addView(hiLoTv);

        row.addView(col, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Big temperature on right
        TextView tempTv = new TextView(this);
        tempTv.setText(snap != null ? WmoWeather.formatTemp(snap.tempF, metric) : "--\u00B0");
        tempTv.setTextColor(primary);
        tempTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(30));
        tempTv.setFontFeatureSettings("tnum");
        row.addView(tempTv);

        row.setOnClickListener(v -> {
            haptics.playTick();
            openDetail(loc, isCurrent);
        });

        if (!isCurrent) {
            row.setOnLongClickListener(v -> {
                haptics.playTick();
                new AlertDialog.Builder(this)
                        .setTitle(loc.name)
                        .setMessage("Remove from saved locations?")
                        .setPositiveButton("Remove", (d, which) -> {
                            repo.removeSavedLocation(loc.id);
                            renderList();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                return true;
            });
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        row.setLayoutParams(lp);
        return row;
    }

    private void openDetail(SavedLocation loc, boolean isCurrent) {
        Intent i = new Intent(this, CityDetailActivity.class);
        i.putExtra(CityDetailActivity.EXTRA_ID, loc.id);
        i.putExtra(CityDetailActivity.EXTRA_NAME, loc.name);
        i.putExtra(CityDetailActivity.EXTRA_REGION, loc.region);
        i.putExtra(CityDetailActivity.EXTRA_COUNTRY, loc.country);
        i.putExtra(CityDetailActivity.EXTRA_LAT, loc.lat);
        i.putExtra(CityDetailActivity.EXTRA_LON, loc.lon);
        i.putExtra(CityDetailActivity.EXTRA_IS_CURRENT, isCurrent);
        startActivity(i);
    }

    private void ensureLocationPermission() {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
            }, REQ_LOCATION);
        } else {
            resolveCurrentLocation();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] perms, int[] results) {
        super.onRequestPermissionsResult(requestCode, perms, results);
        if (requestCode == REQ_LOCATION && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED) {
            resolveCurrentLocation();
        }
    }

    private void resolveCurrentLocation() {
        POOL.execute(() -> {
            try {
                LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
                if (lm == null) return;
                Location best = null;
                for (String prov : lm.getProviders(true)) {
                    try {
                        Location l = lm.getLastKnownLocation(prov);
                        if (l != null && (best == null || l.getTime() > best.getTime())) {
                            best = l;
                        }
                    } catch (SecurityException ignored) {
                    }
                }
                if (best == null) return;
                double lat = best.getLatitude();
                double lon = best.getLongitude();

                String city = null;
                try {
                    Geocoder geo = new Geocoder(this, Locale.getDefault());
                    List<Address> addrs = geo.getFromLocation(lat, lon, 1);
                    if (addrs != null && !addrs.isEmpty()) {
                        Address a = addrs.get(0);
                        city = a.getLocality();
                        if (city == null) city = a.getSubAdminArea();
                        if (city == null) city = a.getAdminArea();
                    }
                } catch (Exception ignored) {
                }
                // About 1 km is enough for a forecast, so the exact place stays on the phone.
                lat = Math.round(lat * 100) / 100.0;
                lon = Math.round(lon * 100) / 100.0;
                if (city == null || city.isEmpty()) {
                    city = WeatherNetwork.reverseGeocodeCity(lat, lon);
                }
                if (city == null || city.isEmpty()) city = "Current location";

                SavedLocation cur = new SavedLocation("current", city, "", "", lat, lon, "auto", true);
                repo.setCurrentLocation(cur);
                fetchAndCache(cur, false);
            } catch (Exception ignored) {
            }
        });
    }

    private void refreshAllLocations(boolean force) {
        POOL.execute(() -> {
            SavedLocation cur = repo.getCurrentLocation();
            if (cur != null) fetchAndCache(cur, force);
            for (SavedLocation loc : repo.getSavedLocations()) {
                fetchAndCache(loc, force);
            }
            if (force) {
                mainHandler.post(() -> {
                    if (pullLayout != null) pullLayout.setRefreshing(false);
                    haptics.playConfirm();
                });
            }
        });
    }

    private void fetchAndCache(SavedLocation loc, boolean force) {
        try {
            WeatherSnapshot cached = repo.getCachedWeather(loc.id);
            if (!force && cached != null && System.currentTimeMillis() - cached.fetchedAtMillis < 10 * 60 * 1000L) {
                return;
            }
            WeatherNetwork.FetchResult res = WeatherNetwork.fetchWeather(
                    loc.lat, loc.lon, repo.getPirateApiKey());
            repo.cacheWeather(loc.id, res);
            WeatherWidgetProvider.notifyUpdate(this);
            mainHandler.post(this::renderList);
        } catch (Exception ignored) {
        }
    }

    private float sp(float baseSp) {
        return baseSp * repo.getTextScale();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
