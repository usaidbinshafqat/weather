/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.data;

import java.net.URLEncoder;
import java.util.List;
import java.util.Locale;

import sh.usaid.weather.core.PrecipPlanner;

/** The small request behind the rain and snow notifications: the next three hours, nothing else. */
public final class AlertForecast {

    private AlertForecast() {}

    public static List<PrecipPlanner.Step> fetch(double lat, double lon, String pirateKey) throws Exception {
        String forecast = WeatherNetwork.httpGet(String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                + "&current=weather_code&minutely_15=precipitation,snowfall&forecast_minutely_15=14"
                + "&precipitation_unit=inch&timeformat=unixtime&timezone=GMT", lat, lon),
                "application/json");
        String minutes = null;
        if (pirateKey != null && !pirateKey.trim().isEmpty()) {
            minutes = WeatherNetwork.safeHttpGet(String.format(Locale.US,
                    "https://api.pirateweather.net/forecast/%s/%.4f,%.4f"
                    + "?units=us&exclude=currently,hourly,daily,alerts,flags",
                    URLEncoder.encode(pirateKey.trim(), "UTF-8"), lat, lon), "application/json");
        }
        return PrecipPlanner.parse(forecast, minutes);
    }
}
