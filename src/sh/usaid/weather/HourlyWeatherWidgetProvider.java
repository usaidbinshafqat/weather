/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.widget.RemoteViews;

import sh.usaid.weather.core.WeatherModels.HourlyPoint;
import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;
import sh.usaid.weather.core.WmoWeather;
import sh.usaid.weather.data.WeatherRepository;

/**
 * 4x2 Hourly Forecast widget showing current conditions + the next 5 hourly slots.
 */
public final class HourlyWeatherWidgetProvider extends AppWidgetProvider {

    private static final int[] TEMP_IDS = {R.id.h0_temp, R.id.h1_temp, R.id.h2_temp, R.id.h3_temp, R.id.h4_temp};
    private static final int[] ICON_IDS = {R.id.h0_icon, R.id.h1_icon, R.id.h2_icon, R.id.h3_icon, R.id.h4_icon};
    private static final int[] POP_IDS = {R.id.h0_pop, R.id.h1_pop, R.id.h2_pop, R.id.h3_pop, R.id.h4_pop};
    private static final int[] LBL_IDS = {R.id.h0_lbl, R.id.h1_lbl, R.id.h2_lbl, R.id.h3_lbl, R.id.h4_lbl};

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        WeatherRepository repo = new WeatherRepository(context);
        SavedLocation loc = WidgetHelper.primaryLocation(repo);
        WeatherSnapshot snap = loc != null ? repo.getCachedWeather(loc.id) : null;
        boolean metric = repo.isMetric();
        WidgetHelper.maybeRefreshInBackground(context, loc, snap);

        for (int id : appWidgetIds) {
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_hourly);
            if (loc != null && snap != null) {
                rv.setImageViewResource(R.id.widget_icon,
                        WidgetHelper.iconResFor(snap.wmoCode, snap.isDay));
                rv.setTextViewText(R.id.widget_city, loc.name + "  \u00B7  " + snap.conditionText);
                rv.setTextViewText(R.id.widget_temp, WmoWeather.formatTemp(snap.tempF, metric));

                for (int i = 0; i < 5; i++) {
                    if (i < snap.hourly.size()) {
                        HourlyPoint h = snap.hourly.get(i);
                        rv.setTextViewText(TEMP_IDS[i], WmoWeather.formatTemp(h.tempF, metric));
                        rv.setImageViewResource(ICON_IDS[i], WidgetHelper.iconResFor(h.wmoCode, h.isDay));
                        rv.setTextViewText(POP_IDS[i], h.precipProb >= 10 ? (h.precipProb + "%") : "");
                        rv.setTextViewText(LBL_IDS[i], h.timeLabel);
                    } else {
                        rv.setTextViewText(TEMP_IDS[i], "--\u00B0");
                        rv.setTextViewText(POP_IDS[i], "");
                        rv.setTextViewText(LBL_IDS[i], "");
                    }
                }
            } else {
                rv.setTextViewText(R.id.widget_city, "Hourly forecast");
                rv.setTextViewText(R.id.widget_temp, "--\u00B0");
            }

            rv.setOnClickPendingIntent(R.id.widget_root, WidgetHelper.openAppIntent(context, 103));
            manager.updateAppWidget(id, rv);
        }
    }
}
