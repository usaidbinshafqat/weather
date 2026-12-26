/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;
import sh.usaid.weather.core.WmoWeather;
import sh.usaid.weather.data.WeatherRepository;

/**
 * 4x1 Transparent At-a-Glance floating widget displaying live date, icon, temperature,
 * and condition or incoming rain alert over the wallpaper.
 */
public final class GlanceWeatherWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        WeatherRepository repo = new WeatherRepository(context);
        SavedLocation loc = WidgetHelper.primaryLocation(repo);
        WeatherSnapshot snap = loc != null ? repo.getCachedWeather(loc.id) : null;
        boolean metric = repo.isMetric();
        WidgetHelper.maybeRefreshInBackground(context, loc, snap);

        String dateStr = new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(new Date());

        for (int id : appWidgetIds) {
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_glance);
            rv.setTextViewText(R.id.widget_date, dateStr);
            if (loc != null && snap != null) {
                rv.setImageViewResource(R.id.widget_icon,
                        WidgetHelper.iconResFor(snap.wmoCode, snap.isDay));
                rv.setTextViewText(R.id.widget_temp, WmoWeather.formatTemp(snap.tempF, metric));
                String tail;
                if (!snap.alerts.isEmpty()) {
                    tail = "\u00B7 " + snap.alerts.get(0).event;
                } else if (snap.nowcast.hasPrecipitation) {
                    tail = "\u00B7 " + snap.nowcast.headline;
                } else {
                    tail = "\u00B7 " + snap.conditionText;
                }
                rv.setTextViewText(R.id.widget_cond, tail);
            } else {
                rv.setImageViewResource(R.id.widget_icon, R.drawable.w_partly_day);
                rv.setTextViewText(R.id.widget_temp, "--\u00B0");
                rv.setTextViewText(R.id.widget_cond, "\u00B7 Tap to load weather");
            }

            rv.setOnClickPendingIntent(R.id.widget_root, WidgetHelper.openAppIntent(context, 105));
            manager.updateAppWidget(id, rv);
        }
    }
}
