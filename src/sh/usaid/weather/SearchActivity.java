/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.data.WeatherNetwork;
import sh.usaid.weather.data.WeatherRepository;
import sh.usaid.weather.haptics.WeatherHaptics;
import sh.usaid.weather.ui.UiIcons;

/**
 * Location Search Screen using Open-Meteo global geocoding (zero key)
 * with Material vector icons and user text scaling.
 */
public final class SearchActivity extends Activity {

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();

    private WeatherRepository repo;
    private WeatherHaptics haptics;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingSearch;
    private LinearLayout resultsContainer;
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

        int bgColor = darkUi ? 0xFF14161A : 0xFFEFEFE8;
        int primary = darkUi ? 0xFFF2F4F8 : 0xFF1A1C19;
        int secondary = darkUi ? 0xFFAAB0BC : 0xFF565B54;
        int divider = darkUi ? 0x22FFFFFF : 0x22000000;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bgColor);

        // Search top bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(8), dp(16), dp(8));

        ImageView back = UiIcons.iconButton(this, R.drawable.ic_arrow_back, 24, 44, primary, "Back");
        back.setOnClickListener(v -> {
            haptics.playTick();
            finish();
        });
        bar.addView(back);

        EditText searchInput = new EditText(this);
        searchInput.setHint("Search for a location");
        searchInput.setHintTextColor(secondary);
        searchInput.setTextColor(primary);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(17));
        searchInput.setBackground(null);
        searchInput.setSingleLine(true);
        searchInput.setPadding(dp(8), dp(6), dp(8), dp(6));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                scheduleSearch(s.toString());
            }
        });
        bar.addView(searchInput, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);

        View line = new View(this);
        line.setBackgroundColor(divider);
        root.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));

        ScrollView scroll = new ScrollView(this);
        resultsContainer = new LinearLayout(this);
        resultsContainer.setOrientation(LinearLayout.VERTICAL);
        resultsContainer.setPadding(dp(20), dp(14), dp(20), dp(24));
        scroll.addView(resultsContainer);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getInsets(WindowInsets.Type.systemBars()).top;
            int bottom = insets.getInsets(WindowInsets.Type.systemBars()).bottom;
            root.setPadding(0, top, 0, bottom);
            return insets;
        });

        setContentView(root);
        WindowInsetsController ctrl = getWindow().getInsetsController();
        if (ctrl != null) {
            int flags = darkUi ? 0
                    : (WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            ctrl.setSystemBarsAppearance(flags,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }

        showDefaultCurrentLocation();
        searchInput.requestFocus();
    }

    private void showDefaultCurrentLocation() {
        resultsContainer.removeAllViews();
        SavedLocation cur = repo.getCurrentLocation();
        if (cur != null) {
            TextView hdr = new TextView(this);
            hdr.setText("Current location");
            hdr.setTextColor(darkUi ? 0xFFAAB0BC : 0xFF565B54);
            hdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14));
            hdr.setPadding(0, dp(4), 0, dp(10));
            resultsContainer.addView(hdr);
            resultsContainer.addView(buildResultRow(cur));
        }
    }

    private void scheduleSearch(String query) {
        if (pendingSearch != null) mainHandler.removeCallbacks(pendingSearch);
        String trimmed = query.trim();
        if (trimmed.length() < 2) {
            showDefaultCurrentLocation();
            return;
        }
        pendingSearch = () -> POOL.execute(() -> {
            try {
                List<SavedLocation> hits = WeatherNetwork.searchLocations(trimmed);
                mainHandler.post(() -> renderResults(hits));
            } catch (Exception ignored) {
            }
        });
        mainHandler.postDelayed(pendingSearch, 260);
    }

    private void renderResults(List<SavedLocation> hits) {
        resultsContainer.removeAllViews();
        if (hits.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No locations found");
            empty.setTextColor(darkUi ? 0xFFAAB0BC : 0xFF565B54);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15));
            empty.setPadding(0, dp(16), 0, 0);
            resultsContainer.addView(empty);
            return;
        }
        for (SavedLocation loc : hits) {
            resultsContainer.addView(buildResultRow(loc));
        }
    }

    private View buildResultRow(SavedLocation loc) {
        int primary = darkUi ? 0xFFF2F4F8 : 0xFF1A1C19;
        int secondary = darkUi ? 0xFFAAB0BC : 0xFF565B54;

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView name = new TextView(this);
        name.setText(loc.name);
        name.setTextColor(primary);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(16.5f));
        col.addView(name);

        if (!loc.subtitle().isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(loc.subtitle());
            sub.setTextColor(secondary);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
            col.addView(sub);
        }
        row.addView(col, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Material pill "+" / checkmark icon button on right
        boolean alreadySaved = repo.isLocationSaved(loc.id);
        int iconTint = darkUi ? 0xFFEAF0E2 : 0xFFFFFFFF;
        ImageView addBtn = UiIcons.iconButton(this,
                alreadySaved ? R.drawable.ic_check : R.drawable.ic_add,
                20, 38, iconTint, alreadySaved ? "Saved" : "Save location");
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(darkUi ? 0xFF475040 : 0xFF565D4E);
        pill.setCornerRadius(dp(20));
        addBtn.setBackground(pill);
        addBtn.setOnClickListener(v -> {
            repo.addSavedLocation(loc);
            haptics.playConfirm();
            addBtn.setImageResource(R.drawable.ic_check);
        });
        row.addView(addBtn, new LinearLayout.LayoutParams(dp(50), dp(36)));

        row.setOnClickListener(v -> {
            haptics.playTick();
            Intent i = new Intent(this, CityDetailActivity.class);
            i.putExtra(CityDetailActivity.EXTRA_ID, loc.id);
            i.putExtra(CityDetailActivity.EXTRA_NAME, loc.name);
            i.putExtra(CityDetailActivity.EXTRA_REGION, loc.region);
            i.putExtra(CityDetailActivity.EXTRA_COUNTRY, loc.country);
            i.putExtra(CityDetailActivity.EXTRA_LAT, loc.lat);
            i.putExtra(CityDetailActivity.EXTRA_LON, loc.lon);
            i.putExtra(CityDetailActivity.EXTRA_IS_CURRENT, false);
            startActivity(i);
            finish();
        });
        return row;
    }

    private float sp(float baseSp) {
        return baseSp * repo.getTextScale();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
