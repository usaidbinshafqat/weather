/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.util.Log;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import sh.usaid.weather.core.PrecipPlanner;
import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.data.AlertForecast;
import sh.usaid.weather.data.WeatherNetwork;
import sh.usaid.weather.data.WeatherRepository;

/** Gets the forecast in the background for the rain, snow and morning notifications. */
public final class WeatherAlertJob extends JobService {

    private static final String TAG = "WeatherAlertJob";
    private static final long MORNING_TOO_LATE_MS = 3 * 60 * 60 * 1000L;

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();

    private Future<?> check;
    private Future<?> morning;

    @Override
    public boolean onStartJob(JobParameters params) {
        boolean isMorning = params.getJobId() == WeatherAlerts.JOB_MORNING;
        if (!WeatherAlerts.allowed(this)) return false;
        if (!isMorning && !WeatherAlerts.checkDue(new AlertPrefs(this), System.currentTimeMillis())) {
            return false;
        }
        Future<?> work = POOL.submit(() -> {
            boolean retry = false;
            try {
                if (isMorning) {
                    morning();
                } else {
                    check();
                }
            } catch (Exception e) {
                // The message can hold the address with the place in it, so only the kind is logged
                Log.w(TAG, "No forecast: " + e.getClass().getSimpleName());
                retry = isMorning;
            }
            jobFinished(params, retry);
        });
        if (isMorning) {
            morning = work;
        } else {
            check = work;
        }
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        boolean isMorning = params.getJobId() == WeatherAlerts.JOB_MORNING;
        Future<?> work = isMorning ? morning : check;
        if (work != null) work.cancel(true);
        return isMorning;
    }

    private void check() throws Exception {
        WeatherRepository repo = new WeatherRepository(this);
        SavedLocation place = place(repo);
        if (place == null) return;
        List<PrecipPlanner.Step> steps = AlertForecast.fetch(place.lat, place.lon, repo.getPirateApiKey());
        long now = System.currentTimeMillis();
        new AlertPrefs(this).setLastCheck(now);
        WeatherAlerts.showPrecip(this, steps, place.name, now);
    }

    private void morning() throws Exception {
        AlertPrefs prefs = new AlertPrefs(this);
        long now = System.currentTimeMillis();
        long planned = WeatherAlerts.nextMorning(prefs.getMorningMinute(), now) - 24 * 60 * 60 * 1000L;
        if (!prefs.isMorningOn() || now - planned > MORNING_TOO_LATE_MS) return;
        WeatherRepository repo = new WeatherRepository(this);
        SavedLocation place = place(repo);
        if (place == null) return;
        WeatherNetwork.FetchResult res =
                WeatherNetwork.fetchWeather(place.lat, place.lon, repo.getPirateApiKey());
        repo.cacheWeather(place.id, res);
        WeatherWidgetProvider.notifyUpdate(this);
        WeatherAlerts.showMorning(this, res.snapshot, place.name, repo.isMetric(), now);
    }

    private SavedLocation place(WeatherRepository repo) {
        SavedLocation moved = CurrentPlace.updateInBackground(this, repo);
        return moved != null ? moved : WidgetHelper.primaryLocation(repo);
    }
}
