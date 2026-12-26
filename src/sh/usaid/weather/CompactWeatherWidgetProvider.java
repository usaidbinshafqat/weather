/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.widget.RemoteViews;

import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;
import sh.usaid.weather.core.WmoWeather;
import sh.usaid.weather.data.WeatherRepository;

/**
 * 2x2 Compact Material You Weather pill widget (also ideal for the Razr cover screen).
 */
public final class CompactWeatherWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        WeatherRepository repo = new WeatherRepository(context);
        SavedLocation loc = WidgetHelper.primaryLocation(repo);
        WeatherSnapshot snap = loc != null ? repo.getCachedWeather(loc.id) : null;
        boolean metric = repo.isMetric();
        WidgetHelper.maybeRefreshInBackground(context, loc, snap);

        for (int id : appWidgetIds) {
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_compact);
            if (loc != null && snap != null) {
                rv.setImageViewResource(R.id.widget_icon,
                        WidgetHelper.iconResFor(snap.wmoCode, snap.isDay));
                rv.setTextViewText(R.id.widget_temp, WmoWeather.formatTemp(snap.tempF, metric));
                rv.setTextViewText(R.id.widget_city, loc.name);
                rv.setTextViewText(R.id.widget_cond,
                        snap.nowcast.hasPrecipitation ? snap.nowcast.headline : snap.conditionText);
                rv.setTextViewText(R.id.widget_hilo,
                        "H " + WmoWeather.formatTemp(snap.highF, metric)
                                + "  L " + WmoWeather.formatTemp(snap.lowF, metric));
            } else {
                rv.setImageViewResource(R.id.widget_icon, R.drawable.w_partly_day);
                rv.setTextViewText(R.id.widget_temp, "--\u00B0");
                rv.setTextViewText(R.id.widget_city, "Weather");
                rv.setTextViewText(R.id.widget_cond, "Tap to load");
                rv.setTextViewText(R.id.widget_hilo, "");
            }

            rv.setOnClickPendingIntent(R.id.widget_root, WidgetHelper.openAppIntent(context, 102));
            manager.updateAppWidget(id, rv);
        }
    }
}
