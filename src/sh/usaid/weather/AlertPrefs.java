/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.content.Context;
import android.content.SharedPreferences;

import sh.usaid.weather.core.PrecipPlanner;

/** The switches for the weather notifications, and what was already announced. */
final class AlertPrefs {

    private static final String RAIN = "rain";
    private static final String SNOW = "snow";
    private static final String MORNING = "morning";
    private static final String MORNING_MINUTE = "morning_minute";
    private static final String ASKED = "asked_permission";
    private static final String LAST_CHECK = "last_check";

    private final SharedPreferences prefs;

    AlertPrefs(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences("leap_weather_alerts", Context.MODE_PRIVATE);
    }

    boolean isOn(boolean snow) {
        return prefs.getBoolean(snow ? SNOW : RAIN, true);
    }

    void setOn(boolean snow, boolean on) {
        prefs.edit().putBoolean(snow ? SNOW : RAIN, on).remove(stateKey(snow)).apply();
    }

    boolean isMorningOn() {
        return prefs.getBoolean(MORNING, false);
    }

    void setMorningOn(boolean on) {
        prefs.edit().putBoolean(MORNING, on).apply();
    }

    /** Minutes after midnight, 7:30 at first. */
    int getMorningMinute() {
        return prefs.getInt(MORNING_MINUTE, 7 * 60 + 30);
    }

    void setMorningMinute(int minute) {
        prefs.edit().putInt(MORNING_MINUTE, minute).apply();
    }

    PrecipPlanner.State getState(boolean snow) {
        return PrecipPlanner.State.load(prefs.getString(stateKey(snow), null));
    }

    void setState(boolean snow, PrecipPlanner.State state) {
        prefs.edit().putString(stateKey(snow), state.save()).apply();
    }

    long getLastCheck() {
        return prefs.getLong(LAST_CHECK, 0);
    }

    void setLastCheck(long millis) {
        prefs.edit().putLong(LAST_CHECK, millis).apply();
    }

    /** True once, so the app doesn't ask for the permission on every start. */
    boolean takeFirstAsk() {
        if (prefs.getBoolean(ASKED, false)) return false;
        prefs.edit().putBoolean(ASKED, true).apply();
        return true;
    }

    private static String stateKey(boolean snow) {
        return snow ? "state_snow" : "state_rain";
    }
}
