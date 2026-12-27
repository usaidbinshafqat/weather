/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the morning forecast, and sets the alarms again after a restart, update or clock change. */
public final class WeatherAlertReceiver extends BroadcastReceiver {

    static final String ACTION_MORNING = "sh.usaid.weather.MORNING";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_MORNING.equals(intent.getAction()) && new AlertPrefs(context).isMorningOn()) {
            WeatherAlerts.startMorningJob(context);
        }
        WeatherAlerts.sync(context);
    }
}
