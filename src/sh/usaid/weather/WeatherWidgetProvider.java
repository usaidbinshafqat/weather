/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.widget.RemoteViews;

import sh.usaid.weather.core.WeatherBriefing;
import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;
import sh.usaid.weather.core.WmoWeather;
import sh.usaid.weather.data.WeatherRepository;

/**
 * 4x2 Weather & Report widget displaying live icon, temperature, city, condition,
 * Hi/Lo, and short weather report / alert / rain nowcast.
 */
public final class WeatherWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        WeatherRepository repo = new WeatherRepository(context);
        SavedLocation loc = WidgetHelper.primaryLocation(repo);
        WeatherSnapshot snap = loc != null ? repo.getCachedWeather(loc.id) : null;
        boolean metric = repo.isMetric();
        WidgetHelper.maybeRefreshInBackground(context, loc, snap);

        for (int id : appWidgetIds) {
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_weather);

            if (loc != null && snap != null) {
                rv.setImageViewResource(R.id.widget_icon,
                        WidgetHelper.iconResFor(snap.wmoCode, snap.isDay));
                rv.setTextViewText(R.id.widget_city, loc.name);
                rv.setTextViewText(R.id.widget_temp, WmoWeather.formatTemp(snap.tempF, metric));
                rv.setTextViewText(R.id.widget_cond, snap.conditionText + "  \u00B7  H "
                        + WmoWeather.formatTemp(snap.highF, metric)
                        + "  L " + WmoWeather.formatTemp(snap.lowF, metric));

                String line;
                if (!snap.alerts.isEmpty()) {
                    line = snap.alerts.get(0).event;
                } else if (snap.nowcast.hasPrecipitation) {
                    line = snap.nowcast.headline;
                } else if (snap.aiSummary != null && !snap.aiSummary.isEmpty()) {
                    line = snap.aiSummary;
                } else {
                    line = WeatherBriefing.buildInstantSummary(snap, metric, WeatherBriefing.STYLE_BRIEF);
                }
                rv.setTextViewText(R.id.widget_summary, line);
            } else {
                rv.setImageViewResource(R.id.widget_icon, R.drawable.w_partly_day);
                rv.setTextViewText(R.id.widget_city, "Weather");
                rv.setTextViewText(R.id.widget_temp, "--\u00B0");
                rv.setTextViewText(R.id.widget_cond, "Tap to load forecast");
                rv.setTextViewText(R.id.widget_summary, "Open Weather to set your location");
            }

            rv.setOnClickPendingIntent(R.id.widget_root, WidgetHelper.openAppIntent(context, 101));
            manager.updateAppWidget(id, rv);
        }
    }

    public static void notifyUpdate(Context context) {
        WidgetHelper.notifyAllWidgets(context);
    }
}
