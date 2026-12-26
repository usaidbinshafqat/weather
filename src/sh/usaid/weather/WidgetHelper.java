/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;
import sh.usaid.weather.core.WmoWeather;
import sh.usaid.weather.data.WeatherNetwork;
import sh.usaid.weather.data.WeatherRepository;

/**
 * Shared helpers for all 5 LeapWeather home-screen widgets:
 * icon mapping, location resolution, direct-to-city launch PendingIntent,
 * background refresh on stale cache, and broadcast fan-out across all widget classes.
 */
final class WidgetHelper {

    private static final ExecutorService REFRESH_POOL = Executors.newSingleThreadExecutor();
    private static final long STALE_MS = 25 * 60 * 1000L;

    @SuppressWarnings("rawtypes")
    static final Class[] ALL_PROVIDERS = {
            WeatherWidgetProvider.class,
            CompactWeatherWidgetProvider.class,
            HourlyWeatherWidgetProvider.class,
            DailyWeatherWidgetProvider.class,
            GlanceWeatherWidgetProvider.class
    };

    private WidgetHelper() {}

    static SavedLocation primaryLocation(WeatherRepository repo) {
        SavedLocation loc = repo.getCurrentLocation();
        if (loc != null) return loc;
        List<SavedLocation> saved = repo.getSavedLocations();
        return saved.isEmpty() ? null : saved.get(0);
    }

    static PendingIntent openAppIntent(Context context, int requestCode) {
        Intent open = new Intent(context, MainActivity.class);
        open.putExtra(MainActivity.EXTRA_OPEN_CURRENT, true);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context, requestCode, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static int iconResFor(int wmoCode, boolean isDay) {
        WmoWeather.IconKind kind = WmoWeather.iconKind(wmoCode, isDay);
        return switch (kind) {
            case CLEAR_DAY -> R.drawable.w_sun;
            case CLEAR_NIGHT -> R.drawable.w_moon;
            case PARTLY_CLOUDY_DAY -> R.drawable.w_partly_day;
            case PARTLY_CLOUDY_NIGHT -> R.drawable.w_partly_night;
            case CLOUDY -> R.drawable.w_cloud;
            case FOG -> R.drawable.w_fog;
            case DRIZZLE, RAIN, HEAVY_RAIN -> R.drawable.w_rain;
            case SNOW -> R.drawable.w_snow;
            case STORM -> R.drawable.w_storm;
        };
    }

    /** If cached data is stale (> 25 min), refreshes quietly in background and notifies all widgets. */
    static void maybeRefreshInBackground(Context context, SavedLocation loc, WeatherSnapshot snap) {
        if (loc == null) return;
        if (snap != null && System.currentTimeMillis() - snap.fetchedAtMillis < STALE_MS) return;
        Context app = context.getApplicationContext();
        REFRESH_POOL.execute(() -> {
            try {
                WeatherRepository repo = new WeatherRepository(app);
                WeatherNetwork.FetchResult res = WeatherNetwork.fetchWeather(
                        loc.lat, loc.lon, repo.getPirateApiKey());
                repo.cacheWeather(loc.id, res);
                notifyAllWidgets(app);
            } catch (Exception ignored) {
            }
        });
    }

    static void notifyAllWidgets(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        if (mgr == null) return;
        for (Class<?> cls : ALL_PROVIDERS) {
            int[] ids = mgr.getAppWidgetIds(new ComponentName(context, cls));
            if (ids != null && ids.length > 0) {
                Intent i = new Intent(context, cls);
                i.setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
                i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids);
                context.sendBroadcast(i);
            }
        }
    }
}
