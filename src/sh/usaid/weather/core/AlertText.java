/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.core;

import java.util.List;
import java.util.function.LongFunction;

import sh.usaid.weather.core.PrecipPlanner.Event;
import sh.usaid.weather.core.PrecipPlanner.Type;
import sh.usaid.weather.core.WeatherModels.DailyPoint;
import sh.usaid.weather.core.WeatherModels.HourlyPoint;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;

/** Words for the weather notifications. The clock turns epoch seconds into the phone's time format. */
public final class AlertText {

    private static final int LIKELY_PERCENT = 50;

    private AlertText() {}

    public static String precipTitle(Event e, boolean snow, long now, LongFunction<String> clock) {
        boolean soon = e.at - now <= 5 * 60;
        if (e.type == Type.START) {
            String what = RainNowcastEngine.intensityLabel(e.peakMmPerHr, snow);
            what = Character.toUpperCase(what.charAt(0)) + what.substring(1);
            return what + (soon ? " starting now" : " starting around " + clock.apply(e.at));
        }
        String what = snow ? "Snow" : "Rain";
        if (e.at <= now) return what + " has stopped";
        return what + (soon ? " stopping now" : " stopping around " + clock.apply(e.at));
    }

    public static String precipText(Event e, boolean snow, LongFunction<String> clock) {
        if (e.type == Type.START) {
            return e.next != 0 ? "Until about " + clock.apply(e.next)
                    : "It keeps going for at least the next few hours";
        }
        return e.next != 0 ? "More " + (snow ? "snow" : "rain") + " around " + clock.apply(e.next)
                : "No more " + (snow ? "snow" : "rain") + " in the next few hours";
    }

    public static String morningTitle(WeatherSnapshot s, boolean metric) {
        String condition = s.daily.isEmpty() ? s.conditionText : s.daily.get(0).conditionText;
        return condition + ", high " + WmoWeather.formatTemp(s.highF, metric)
                + ", low " + WmoWeather.formatTemp(s.lowF, metric);
    }

    /** @param dayEnd epoch seconds of the coming midnight */
    public static String morningText(WeatherSnapshot s, boolean metric, long now, long dayEnd,
            LongFunction<String> clock) {
        String text = WmoWeather.formatTemp(s.tempF, metric) + " now. ";
        HourlyPoint wet = firstWetHour(s.hourly, now, dayEnd);
        if (wet != null) {
            String what = WmoWeather.isSnowCode(wet.wmoCode) ? "Snow" : "Rain";
            return text + what + " likely "
                    + (wet.epochSec - 3600 <= now ? "now." : "from " + clock.apply(wet.epochSec - 3600) + ".");
        }
        DailyPoint today = s.daily.isEmpty() ? null : s.daily.get(0);
        if (today != null && today.precipProb >= 20) {
            return text + today.precipProb + "% chance of "
                    + (WmoWeather.isSnowCode(today.wmoCode) ? "snow." : "rain.");
        }
        return text + "No rain or snow expected.";
    }

    /** Open-Meteo's chance of rain at an hour is for the 60 minutes before it. */
    private static HourlyPoint firstWetHour(List<HourlyPoint> hours, long now, long dayEnd) {
        for (HourlyPoint h : hours) {
            if (h.epochSec > now && h.epochSec <= dayEnd && h.precipProb >= LIKELY_PERCENT) return h;
        }
        return null;
    }
}
