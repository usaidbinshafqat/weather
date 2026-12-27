/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.text.format.DateFormat;

import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.function.LongFunction;

import sh.usaid.weather.core.AlertText;
import sh.usaid.weather.core.PrecipPlanner;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;

/** Schedules the background checks and shows the weather notifications. */
final class WeatherAlerts {

    static final int JOB_CHECK = 1;
    static final int JOB_MORNING = 2;

    static final String CHANNEL_RAIN = "rain";
    static final String CHANNEL_SNOW = "snow";
    static final String CHANNEL_MORNING = "morning";

    private static final int ID_RAIN = 1;
    private static final int ID_SNOW = 2;
    private static final int ID_MORNING = 3;

    private static final long CHECK_EVERY_MS = 15 * 60 * 1000L;
    private static final long HOUR_MS = 60 * 60 * 1000L;

    private WeatherAlerts() {}

    static boolean allowed(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        return nm != null && nm.areNotificationsEnabled();
    }

    /** Asks for the permission the first time the app opens, then brings the schedule up to date. */
    static void onAppOpened(Activity activity, int requestCode) {
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED && new AlertPrefs(activity).takeFirstAsk()) {
            activity.requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, requestCode);
        }
        sync(activity);
    }

    /** Starts or stops the background work to match the switches. Safe to call at any time. */
    static void sync(Context context) {
        AlertPrefs prefs = new AlertPrefs(context);
        boolean allowed = allowed(context);
        createChannels(context);

        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        if (allowed && (prefs.isOn(false) || prefs.isOn(true))) {
            // Scheduling again would restart the 15 minutes
            if (jobs.getPendingJob(JOB_CHECK) == null) {
                jobs.schedule(new JobInfo.Builder(JOB_CHECK, jobService(context))
                        .setPeriodic(CHECK_EVERY_MS)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPersisted(true)
                        .build());
            }
        } else {
            jobs.cancel(JOB_CHECK);
        }

        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent alarm = PendingIntent.getBroadcast(context, 0,
                new Intent(context, WeatherAlertReceiver.class)
                        .setAction(WeatherAlertReceiver.ACTION_MORNING),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (allowed && prefs.isMorningOn()) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    nextMorning(prefs.getMorningMinute(), System.currentTimeMillis()), alarm);
        } else {
            alarms.cancel(alarm);
            jobs.cancel(JOB_MORNING);
        }
    }

    static void startMorningJob(Context context) {
        context.getSystemService(JobScheduler.class).schedule(
                new JobInfo.Builder(JOB_MORNING, jobService(context))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setBackoffCriteria(60_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                        .build());
    }

    static long nextMorning(int minuteOfDay, long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        c.set(Calendar.MINUTE, minuteOfDay % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= now) c.add(Calendar.DAY_OF_YEAR, 1);
        return c.getTimeInMillis();
    }

    /** From 10 PM to 7 AM, rain and snow don't make a sound and are checked less often. */
    static boolean isNight(long millis) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        int hour = c.get(Calendar.HOUR_OF_DAY);
        return hour >= 22 || hour < 7;
    }

    static boolean checkDue(AlertPrefs prefs, long now) {
        long since = now - prefs.getLastCheck();
        // Five minutes less than an hour, because the job never runs at exact times
        return !isNight(now) || since < 0 || since >= HOUR_MS - 5 * 60 * 1000L;
    }

    static void showPrecip(Context context, List<PrecipPlanner.Step> steps, String place, long nowMs) {
        AlertPrefs prefs = new AlertPrefs(context);
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        LongFunction<String> clock = clock(context);
        long now = nowMs / 1000;
        for (boolean snow : new boolean[]{false, true}) {
            if (!prefs.isOn(snow)) continue;
            PrecipPlanner.State state = prefs.getState(snow);
            PrecipPlanner.Event e = PrecipPlanner.check(steps, snow, state, now);
            prefs.setState(snow, state);
            if (e == null) continue;
            int id = snow ? ID_SNOW : ID_RAIN;
            if (e.type == PrecipPlanner.Type.CANCEL) {
                nm.cancel(id);
                continue;
            }
            Notification.Builder b = builder(context, snow ? CHANNEL_SNOW : CHANNEL_RAIN, id, place,
                    AlertText.precipTitle(e, snow, now, clock), AlertText.precipText(e, snow, clock))
                    .setSmallIcon(snow ? R.drawable.w_snow : R.drawable.w_rain)
                    // Old news by then
                    .setTimeoutAfter(Math.max(0, e.at * 1000 - nowMs) + 2 * HOUR_MS);
            if (isNight(nowMs)) {
                // The framework's way to post one silent notification on a channel with sound
                b.setGroup("night").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY);
            }
            nm.notify(id, b.build());
        }
    }

    static void showMorning(Context context, WeatherSnapshot s, String place, boolean metric, long nowMs) {
        String text = AlertText.morningText(s, metric, nowMs / 1000,
                nextMorning(0, nowMs) / 1000, clock(context));
        int code = s.daily.isEmpty() ? s.wmoCode : s.daily.get(0).wmoCode;
        context.getSystemService(NotificationManager.class).notify(ID_MORNING,
                builder(context, CHANNEL_MORNING, ID_MORNING, place, AlertText.morningTitle(s, metric), text)
                        .setSmallIcon(WidgetHelper.iconResFor(code, true))
                        .setTimeoutAfter(6 * HOUR_MS)
                        .build());
    }

    static void cancelPrecip(Context context, boolean snow) {
        context.getSystemService(NotificationManager.class).cancel(snow ? ID_SNOW : ID_RAIN);
    }

    private static Notification.Builder builder(Context context, String channel, int id, String place,
            String title, String text) {
        return new Notification.Builder(context, channel)
                .setContentTitle(title)
                .setContentText(text)
                .setSubText(place)
                .setCategory(Notification.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setContentIntent(WidgetHelper.openAppIntent(context, 100 + id));
    }

    private static void createChannels(Context context) {
        context.getSystemService(NotificationManager.class).createNotificationChannels(List.of(
                new NotificationChannel(CHANNEL_RAIN, "Rain", NotificationManager.IMPORTANCE_DEFAULT),
                new NotificationChannel(CHANNEL_SNOW, "Snow", NotificationManager.IMPORTANCE_DEFAULT),
                new NotificationChannel(CHANNEL_MORNING, "Morning forecast",
                        NotificationManager.IMPORTANCE_DEFAULT)));
    }

    private static LongFunction<String> clock(Context context) {
        java.text.DateFormat format = DateFormat.getTimeFormat(context);
        return sec -> format.format(new Date(sec * 1000));
    }

    private static ComponentName jobService(Context context) {
        return new ComponentName(context, WeatherAlertJob.class);
    }
}
