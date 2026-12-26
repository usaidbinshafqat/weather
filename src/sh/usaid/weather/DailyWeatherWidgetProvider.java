/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.widget.RemoteViews;

import sh.usaid.weather.core.WeatherModels.DailyPoint;
import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;
import sh.usaid.weather.core.WmoWeather;
import sh.usaid.weather.data.WeatherRepository;

/**
 * 4x3 5-Day Forecast widget displaying current weather header + 5 daily forecast columns.
 */
public final class DailyWeatherWidgetProvider extends AppWidgetProvider {

    private static final int[] LBL_IDS = {R.id.d0_lbl, R.id.d1_lbl, R.id.d2_lbl, R.id.d3_lbl, R.id.d4_lbl};
    private static final int[] ICON_IDS = {R.id.d0_icon, R.id.d1_icon, R.id.d2_icon, R.id.d3_icon, R.id.d4_icon};
    private static final int[] POP_IDS = {R.id.d0_pop, R.id.d1_pop, R.id.d2_pop, R.id.d3_pop, R.id.d4_pop};
    private static final int[] HI_IDS = {R.id.d0_hi, R.id.d1_hi, R.id.d2_hi, R.id.d3_hi, R.id.d4_hi};
    private static final int[] LO_IDS = {R.id.d0_lo, R.id.d1_lo, R.id.d2_lo, R.id.d3_lo, R.id.d4_lo};

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        WeatherRepository repo = new WeatherRepository(context);
        SavedLocation loc = WidgetHelper.primaryLocation(repo);
        WeatherSnapshot snap = loc != null ? repo.getCachedWeather(loc.id) : null;
        boolean metric = repo.isMetric();
        WidgetHelper.maybeRefreshInBackground(context, loc, snap);

        for (int id : appWidgetIds) {
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_daily);
            if (loc != null && snap != null) {
                rv.setImageViewResource(R.id.widget_icon,
                        WidgetHelper.iconResFor(snap.wmoCode, snap.isDay));
                rv.setTextViewText(R.id.widget_city, loc.name);
                rv.setTextViewText(R.id.widget_temp, WmoWeather.formatTemp(snap.tempF, metric));
                rv.setTextViewText(R.id.widget_cond, snap.conditionText + "  \u00B7  H "
                        + WmoWeather.formatTemp(snap.highF, metric)
                        + "  L " + WmoWeather.formatTemp(snap.lowF, metric));

                for (int i = 0; i < 5; i++) {
                    if (i < snap.daily.size()) {
                        DailyPoint d = snap.daily.get(i);
                        rv.setTextViewText(LBL_IDS[i], d.dayLabel);
                        rv.setImageViewResource(ICON_IDS[i], WidgetHelper.iconResFor(d.wmoCode, true));
                        rv.setTextViewText(POP_IDS[i], d.precipProb >= 10 ? (d.precipProb + "%") : "");
                        rv.setTextViewText(HI_IDS[i], WmoWeather.formatTemp(d.highF, metric));
                        rv.setTextViewText(LO_IDS[i], WmoWeather.formatTemp(d.lowF, metric));
                    } else {
                        rv.setTextViewText(LBL_IDS[i], "");
                        rv.setTextViewText(POP_IDS[i], "");
                        rv.setTextViewText(HI_IDS[i], "--\u00B0");
                        rv.setTextViewText(LO_IDS[i], "--\u00B0");
                    }
                }
            } else {
                rv.setTextViewText(R.id.widget_city, "5-day forecast");
                rv.setTextViewText(R.id.widget_temp, "--\u00B0");
                rv.setTextViewText(R.id.widget_cond, "Tap to load forecast");
            }

            rv.setOnClickPendingIntent(R.id.widget_root, WidgetHelper.openAppIntent(context, 104));
            manager.updateAppWidget(id, rv);
        }
    }
}
