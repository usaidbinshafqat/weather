/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.Manifest;
import android.app.Activity;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Calendar;
import java.util.function.Consumer;

import sh.usaid.weather.data.WeatherRepository;
import sh.usaid.weather.ui.UiIcons;

/** Switches for the rain, snow and morning notifications. */
public final class NotificationSettingsActivity extends Activity {

    private static final int REQ_NOTIFICATIONS = 1;
    private static final int REQ_BACKGROUND_LOCATION = 2;

    private WeatherRepository repo;
    private AlertPrefs prefs;
    private LinearLayout content;
    private int bgColor;
    private int cardColor;
    private int primary;
    private int secondary;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repo = new WeatherRepository(this);
        prefs = new AlertPrefs(this);

        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bgColor = dark ? 0xFF121316 : 0xFFFAFBF7;
        cardColor = dark ? 0xFF1E2025 : 0xFFEFEFE8;
        primary = dark ? 0xFFF2F4F8 : 0xFF1A1C19;
        secondary = dark ? 0xFFAAB0BC : 0xFF565B54;

        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(0x00000000);
        w.setNavigationBarColor(0x00000000);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bgColor);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(10), dp(18), dp(28));
        scroll.addView(content);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            content.setPadding(dp(18) + bars.left, dp(10) + bars.top,
                    dp(18) + bars.right, dp(28) + bars.bottom);
            return insets;
        });
        setContentView(scroll);

        WindowInsetsController ctrl = w.getInsetsController();
        if (ctrl != null) {
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            ctrl.setSystemBarsAppearance(dark ? 0 : light, light);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The permissions can change while the system's own page is open
        WeatherAlerts.sync(this);
        render();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] perms, int[] results) {
        super.onRequestPermissionsResult(requestCode, perms, results);
        WeatherAlerts.sync(this);
        render();
    }

    private void render() {
        content.removeAllViews();

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, dp(4), 0, dp(14));
        ImageView back = UiIcons.iconButton(this, R.drawable.ic_arrow_back, 24, 44, primary, "Back");
        back.setOnClickListener(v -> finish());
        top.addView(back);
        TextView title = text("Notifications", 22, primary);
        title.setPadding(dp(6), 0, 0, 0);
        top.addView(title);
        content.addView(top);

        if (!WeatherAlerts.allowed(this)) {
            LinearLayout blocked = card();
            blocked.addView(row("Notifications are off for Weather",
                    "Tap to allow them. Until then, nothing below can reach you.", this::allowNotifications));
            content.addView(blocked);
        }

        LinearLayout precip = card();
        precip.addView(switchRow("Rain", "When it is about to start, and when it stops",
                prefs.isOn(false), on -> setPrecip(false, on)));
        precip.addView(switchRow("Snow", "When it is about to start, and when it stops",
                prefs.isOn(true), on -> setPrecip(true, on)));
        precip.addView(note("Checked every 15 minutes. Between 10 PM and 7 AM it is checked every hour, "
                + "without a sound. Times can be off by about 15 minutes."));
        content.addView(precip);

        LinearLayout morning = card();
        morning.addView(switchRow("Morning forecast", "The day's weather, once every morning",
                prefs.isMorningOn(), on -> {
                    prefs.setMorningOn(on);
                    WeatherAlerts.sync(this);
                    if (on && !WeatherAlerts.allowed(this)) allowNotifications();
                    render();
                }));
        if (prefs.isMorningOn()) {
            morning.addView(row("Time", formatMinute(prefs.getMorningMinute()), this::pickTime));
        }
        content.addView(morning);

        LinearLayout more = card();
        boolean follows = CurrentPlace.allowedInBackground(this);
        more.addView(row("Follow me while traveling", follows
                ? "On. The city changes when you travel, even if the app is closed."
                : "Off. The city changes only when you open the app. To turn it on, choose "
                        + "\u201CAllow all the time\u201D for location.", this::changeFollow));
        more.addView(row("Sound and pop-ups", "Android's settings for these notifications",
                this::openSystemSettings));
        content.addView(more);
    }

    private void setPrecip(boolean snow, boolean on) {
        prefs.setOn(snow, on);
        if (!on) WeatherAlerts.cancelPrecip(this, snow);
        WeatherAlerts.sync(this);
        if (on && !WeatherAlerts.allowed(this)) allowNotifications();
    }

    private void allowNotifications() {
        // After a second "no", Android stops asking and answers for the user
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && (prefs.takeFirstAsk()
                || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        } else {
            openSystemSettings();
        }
    }

    private void openSystemSettings() {
        startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    private void changeFollow() {
        boolean foreground = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (foreground && !CurrentPlace.allowedInBackground(this)) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION},
                    REQ_BACKGROUND_LOCATION);
        } else {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        }
    }

    private void pickTime() {
        int minute = prefs.getMorningMinute();
        new TimePickerDialog(this, (view, h, m) -> {
            prefs.setMorningMinute(h * 60 + m);
            WeatherAlerts.sync(this);
            render();
        }, minute / 60, minute % 60, DateFormat.is24HourFormat(this)).show();
    }

    private String formatMinute(int minuteOfDay) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        c.set(Calendar.MINUTE, minuteOfDay % 60);
        return DateFormat.getTimeFormat(this).format(c.getTime());
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(8), dp(18), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardColor);
        bg.setCornerRadius(dp(24));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        card.setLayoutParams(lp);
        return card;
    }

    private View row(String title, String sub, Runnable onTap) {
        LinearLayout col = labels(title, sub);
        col.setMinimumHeight(dp(48));
        col.setOnClickListener(v -> onTap.run());
        return col;
    }

    private View switchRow(String title, String sub, boolean on, Consumer<Boolean> onToggle) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(labels(title, sub), new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setContentDescription(title);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, checked) -> onToggle.accept(checked));
        row.addView(sw);
        row.setOnClickListener(v -> sw.toggle());
        return row;
    }

    private LinearLayout labels(String title, String sub) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.setPadding(0, dp(8), dp(10), dp(8));
        col.addView(text(title, 15.5f, primary));
        TextView s = text(sub, 12.5f, secondary);
        s.setPadding(0, dp(2), 0, 0);
        col.addView(s);
        return col;
    }

    private View note(String words) {
        TextView t = text(words, 12.5f, secondary);
        t.setPadding(0, dp(4), 0, dp(8));
        return t;
    }

    private TextView text(String words, float size, int color) {
        TextView t = new TextView(this);
        t.setText(words);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size * repo.getTextScale());
        return t;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
