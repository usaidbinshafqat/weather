/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import sh.usaid.weather.core.WeatherModels.DailyPoint;
import sh.usaid.weather.core.WeatherModels.HourlyPoint;
import sh.usaid.weather.core.WeatherModels.MinutePoint;
import sh.usaid.weather.core.WeatherModels.RainNowcast;
import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherAlert;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;

/**
 * Pure JSON parsers for Open-Meteo Forecast, Open-Meteo Air Quality, Open-Meteo Geocoding,
 * NOAA NWS active alerts, and optional Pirate Weather (Dark Sky-compatible) responses.
 */
public final class WeatherParser {

    private WeatherParser() {}

    public static WeatherSnapshot parseOpenMeteo(
            String forecastJson, String aqiJson, String nwsAlertsJson,
            String pirateJson, long nowMillis) throws JSONException {

        JSONObject root = new JSONObject(forecastJson);
        String timezone = root.optString("timezone", "UTC");
        int utcOffsetSec = root.optInt("utc_offset_seconds", 0);
        TimeZone tz = TimeZone.getTimeZone(timezone);
        if ("GMT".equals(tz.getID()) && utcOffsetSec != 0) {
            int hrs = utcOffsetSec / 3600;
            int mins = Math.abs((utcOffsetSec % 3600) / 60);
            tz = TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:%02d", hrs, mins));
        }

        JSONObject cur = root.getJSONObject("current");
        double tempF = cur.optDouble("temperature_2m", 60.0);
        double feelsLikeF = cur.optDouble("apparent_temperature", tempF);
        int humidityPct = (int) Math.round(cur.optDouble("relative_humidity_2m", 50.0));
        int wmoCode = cur.optInt("weather_code", 0);
        boolean isDay = cur.optInt("is_day", 1) == 1;
        double windMph = cur.optDouble("wind_speed_10m", 0.0);
        double windGustMph = cur.optDouble("wind_gusts_10m", windMph);
        int windDirDeg = (int) Math.round(cur.optDouble("wind_direction_10m", 0.0));
        double pressureHpa = cur.optDouble("pressure_msl",
                cur.optDouble("surface_pressure", 1013.25));
        double pressureInHg = pressureHpa / 33.8639;
        long currentEpoch = parseIsoOrEpoch(cur.opt("time"), tz, nowMillis / 1000L);

        // Parse hourly
        List<HourlyPoint> hourly = new ArrayList<>();
        double dewPointF = tempF - ((100.0 - humidityPct) / 5.0) * 1.8;
        double visibilityMi = 10.0;
        double uvNow = 0.0;
        int pressureTrend = 0;

        JSONObject hrObj = root.optJSONObject("hourly");
        if (hrObj != null) {
            JSONArray times = hrObj.optJSONArray("time");
            JSONArray temps = hrObj.optJSONArray("temperature_2m");
            JSONArray feels = hrObj.optJSONArray("apparent_temperature");
            JSONArray probs = hrObj.optJSONArray("precipitation_probability");
            JSONArray precips = hrObj.optJSONArray("precipitation");
            JSONArray winds = hrObj.optJSONArray("wind_speed_10m");
            JSONArray hums = hrObj.optJSONArray("relative_humidity_2m");
            JSONArray dews = hrObj.optJSONArray("dew_point_2m");
            JSONArray vis = hrObj.optJSONArray("visibility");
            JSONArray uvs = hrObj.optJSONArray("uv_index");
            JSONArray press = hrObj.optJSONArray("pressure_msl");
            JSONArray codes = hrObj.optJSONArray("weather_code");
            JSONArray isDays = hrObj.optJSONArray("is_day");

            if (times != null) {
                int startIdx = findCurrentIndex(times, currentEpoch, tz);
                if (startIdx >= 0) {
                    if (dews != null && !dews.isNull(startIdx)) dewPointF = dews.optDouble(startIdx, dewPointF);
                    if (vis != null && !vis.isNull(startIdx)) {
                        visibilityMi = Math.min(10.0, vis.optDouble(startIdx, 16093.0) / 1609.34);
                    }
                    if (uvs != null && !uvs.isNull(startIdx)) uvNow = uvs.optDouble(startIdx, 0.0);
                    if (press != null && startIdx + 3 < press.length()
                            && !press.isNull(startIdx) && !press.isNull(startIdx + 3)) {
                        double diff = press.optDouble(startIdx + 3) - press.optDouble(startIdx);
                        if (diff > 1.2) pressureTrend = 1;
                        else if (diff < -1.2) pressureTrend = -1;
                    }

                    SimpleDateFormat hrFmt = new SimpleDateFormat("ha", Locale.US);
                    hrFmt.setTimeZone(tz);
                    int end = Math.min(times.length(), startIdx + 36);
                    for (int i = startIdx; i < end; i++) {
                        long ep = parseIsoOrEpoch(times.opt(i), tz, currentEpoch + (i - startIdx) * 3600L);
                        String label = (i == startIdx) ? "Now" : hrFmt.format(new Date(ep * 1000L));
                        hourly.add(new HourlyPoint(
                                ep, label,
                                optDouble(temps, i, tempF),
                                optDouble(feels, i, optDouble(temps, i, tempF)),
                                (int) Math.round(optDouble(probs, i, 0)),
                                optDouble(precips, i, 0.0),
                                optDouble(winds, i, windMph),
                                (int) Math.round(optDouble(hums, i, humidityPct)),
                                codes != null ? codes.optInt(i, wmoCode) : wmoCode,
                                isDays != null ? isDays.optInt(i, isDay ? 1 : 0) == 1 : isDay
                        ));
                    }
                }
            }
        }

        // Parse 10-day daily
        List<DailyPoint> daily = new ArrayList<>();
        double highF = tempF;
        double lowF = tempF;
        double precipInToday = 0.0;
        String sunriseText = "7:00 AM";
        String sunsetText = "6:00 PM";
        float solarProgress = isDay ? 0.5f : -0.1f;

        JSONObject dayObj = root.optJSONObject("daily");
        if (dayObj != null) {
            JSONArray times = dayObj.optJSONArray("time");
            JSONArray highs = dayObj.optJSONArray("temperature_2m_max");
            JSONArray lows = dayObj.optJSONArray("temperature_2m_min");
            JSONArray probs = dayObj.optJSONArray("precipitation_probability_max");
            JSONArray precipSums = dayObj.optJSONArray("precipitation_sum");
            JSONArray windMax = dayObj.optJSONArray("wind_speed_10m_max");
            JSONArray uvMax = dayObj.optJSONArray("uv_index_max");
            JSONArray codes = dayObj.optJSONArray("weather_code");
            JSONArray sunrises = dayObj.optJSONArray("sunrise");
            JSONArray sunsets = dayObj.optJSONArray("sunset");

            if (times != null) {
                SimpleDateFormat dayNameFmt = new SimpleDateFormat("EEE", Locale.US);
                dayNameFmt.setTimeZone(tz);
                SimpleDateFormat dateFmt = new SimpleDateFormat("M/d", Locale.US);
                dateFmt.setTimeZone(tz);
                SimpleDateFormat sunFmt = new SimpleDateFormat("h:mm a", Locale.US);
                sunFmt.setTimeZone(tz);

                int days = Math.min(times.length(), 10);
                for (int i = 0; i < days; i++) {
                    long dayEp = parseDateOrEpoch(times.opt(i), tz, currentEpoch + i * 86400L);
                    double hi = optDouble(highs, i, tempF);
                    double lo = optDouble(lows, i, tempF);
                    int prob = (int) Math.round(optDouble(probs, i, 0));
                    double pIn = optDouble(precipSums, i, 0.0);
                    double wMax = optDouble(windMax, i, windMph);
                    double uMax = optDouble(uvMax, i, uvNow);
                    int dCode = codes != null ? codes.optInt(i, wmoCode) : wmoCode;

                    long srEp = sunrises != null ? parseIsoOrEpoch(sunrises.opt(i), tz, 0L) : 0L;
                    long ssEp = sunsets != null ? parseIsoOrEpoch(sunsets.opt(i), tz, 0L) : 0L;
                    String srStr = srEp > 0 ? sunFmt.format(new Date(srEp * 1000L)) : "7:00 AM";
                    String ssStr = ssEp > 0 ? sunFmt.format(new Date(ssEp * 1000L)) : "6:00 PM";

                    if (i == 0) {
                        highF = hi;
                        lowF = lo;
                        precipInToday = pIn;
                        sunriseText = srStr;
                        sunsetText = ssStr;
                        if (srEp > 0 && ssEp > srEp) {
                            solarProgress = (float) (currentEpoch - srEp) / (float) (ssEp - srEp);
                        }
                    }

                    String dayLabel = (i == 0) ? "Today" : dayNameFmt.format(new Date(dayEp * 1000L));
                    String dateLabel = dateFmt.format(new Date(dayEp * 1000L));
                    daily.add(new DailyPoint(
                            dayLabel, dateLabel, hi, lo, prob, pIn, wMax, uMax,
                            dCode, WmoWeather.conditionLabel(dCode), srStr, ssStr));
                }
            }
        }

        // Parse 15-min HRRR precipitation nowcast from Open-Meteo
        RainNowcast nowcast = RainNowcast.dry(false);
        String sourceLabel = "Open-Meteo · HRRR";
        JSONObject min15 = root.optJSONObject("minutely_15");
        if (min15 != null) {
            JSONArray mTimes = min15.optJSONArray("time");
            JSONArray mPrecip = min15.optJSONArray("precipitation");
            JSONArray mSnow = min15.optJSONArray("snowfall");
            if (mTimes != null && mPrecip != null && mTimes.length() > 0) {
                int start = findCurrentIndex(mTimes, currentEpoch, tz);
                int count = Math.min(5, mTimes.length() - start);
                if (count > 0) {
                    long[] epochs = new long[count];
                    double[] mm15 = new double[count];
                    // What falls next decides the word, not what the sky does now
                    Boolean snowNext = null;
                    for (int i = 0; i < count; i++) {
                        epochs[i] = parseIsoOrEpoch(mTimes.opt(start + i), tz, currentEpoch + i * 900L);
                        // Open-Meteo returns precipitation in inches when precipitation_unit=inch
                        mm15[i] = optDouble(mPrecip, start + i, 0.0) * 25.4;
                        if (snowNext == null && mSnow != null && !mSnow.isNull(start + i)
                                && mm15[i] * 4 >= RainNowcastEngine.THRESHOLD_MM_HR) {
                            snowNext = mSnow.optDouble(start + i, 0.0) > 0;
                        }
                    }
                    boolean snow = snowNext != null ? snowNext : WmoWeather.isSnowCode(wmoCode);
                    List<MinutePoint> expanded = RainNowcastEngine.expandQuarterHourly(epochs, mm15, null);
                    nowcast = RainNowcastEngine.analyze(expanded, snow, false);
                }
            }
        }

        // Parse Air Quality & Pollen
        int aqiUs = -1;
        int pollenGrass = -1;
        int pollenTree = -1;
        int pollenWeed = -1;
        if (aqiJson != null && !aqiJson.isEmpty()) {
            try {
                JSONObject aq = new JSONObject(aqiJson);
                JSONObject aqCur = aq.optJSONObject("current");
                if (aqCur != null && !aqCur.isNull("us_aqi")) {
                    aqiUs = (int) Math.round(aqCur.optDouble("us_aqi", -1));
                }
                if (aqCur != null) {
                    pollenGrass = pollenToLevel(aqCur.optDouble("grass_pollen", Double.NaN));
                    double tree = maxValid(aqCur.optDouble("birch_pollen", Double.NaN),
                            aqCur.optDouble("alder_pollen", Double.NaN));
                    pollenTree = pollenToLevel(tree);
                    double weed = maxValid(aqCur.optDouble("ragweed_pollen", Double.NaN),
                            aqCur.optDouble("mugwort_pollen", Double.NaN));
                    pollenWeed = pollenToLevel(weed);
                }
            } catch (JSONException ignored) {
                // Keep AQI/pollen as unavailable
            }
        }

        // Parse NOAA NWS Alerts
        List<WeatherAlert> alerts = parseNwsAlerts(nwsAlertsJson);

        // Optional Pirate Weather overlay: upgrades to true 1-minute radar-backed Dark Sky nowcast
        if (pirateJson != null && !pirateJson.isEmpty()) {
            try {
                JSONObject pw = new JSONObject(pirateJson);
                JSONObject pwMin = pw.optJSONObject("minutely");
                if (pwMin != null) {
                    JSONArray data = pwMin.optJSONArray("data");
                    if (data != null && data.length() >= 15) {
                        List<MinutePoint> pts = new ArrayList<>(60);
                        boolean anySnow = WmoWeather.isSnowCode(wmoCode);
                        for (int i = 0; i < Math.min(60, data.length()); i++) {
                            JSONObject p = data.getJSONObject(i);
                            long t = p.optLong("time", currentEpoch + i * 60L);
                            // units=us gives inches/hr; convert to mm/hr
                            double mmHr = p.optDouble("precipIntensity", 0.0) * 25.4;
                            int prob = (int) Math.round(p.optDouble("precipProbability", 0.0) * 100.0);
                            if ("snow".equalsIgnoreCase(p.optString("precipType"))) anySnow = true;
                            pts.add(new MinutePoint(t, mmHr, prob));
                        }
                        nowcast = RainNowcastEngine.analyze(pts, anySnow, true);
                        sourceLabel = "Pirate Weather · Radar";
                    }
                }
                if (alerts.isEmpty()) {
                    JSONArray pwAlerts = pw.optJSONArray("alerts");
                    if (pwAlerts != null) {
                        for (int i = 0; i < pwAlerts.length(); i++) {
                            JSONObject a = pwAlerts.getJSONObject(i);
                            alerts.add(new WeatherAlert(
                                    a.optString("title", "Weather Alert"),
                                    a.optString("title", ""),
                                    a.optString("description", ""),
                                    "",
                                    a.optString("severity", "Advisory"),
                                    "Weather Service",
                                    ""));
                        }
                    }
                }
            } catch (JSONException ignored) {
                // Keep Open-Meteo nowcast
            }
        }

        WeatherSnapshot snap = new WeatherSnapshot(
                nowMillis, timezone, utcOffsetSec, sourceLabel,
                tempF, feelsLikeF, highF, lowF,
                wmoCode, WmoWeather.conditionLabel(wmoCode), isDay,
                precipInToday, windMph, windGustMph, windDirDeg,
                humidityPct, dewPointF, uvNow, visibilityMi,
                pressureInHg, pressureTrend, aqiUs,
                pollenGrass, pollenTree, pollenWeed,
                sunriseText, sunsetText, solarProgress,
                nowcast, hourly, daily, alerts, null, null);
        return snap;
    }

    public static List<WeatherAlert> parseNwsAlerts(String nwsJson) {
        List<WeatherAlert> list = new ArrayList<>();
        if (nwsJson == null || nwsJson.isEmpty()) return list;
        try {
            JSONObject root = new JSONObject(nwsJson);
            JSONArray features = root.optJSONArray("features");
            if (features == null) return list;
            for (int i = 0; i < features.length(); i++) {
                JSONObject props = features.getJSONObject(i).optJSONObject("properties");
                if (props == null) continue;
                String event = props.optString("event", "Weather Alert");
                String headline = props.optString("headline", event);
                String desc = props.optString("description", "");
                String instr = props.optString("instruction", "");
                String sev = props.optString("severity", "Moderate");
                String sender = props.optString("senderName", "National Weather Service");
                String expires = props.optString("expires", "");
                list.add(new WeatherAlert(event, headline, desc, instr, sev, sender, expires));
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    public static List<SavedLocation> parseGeocoding(String json) {
        List<SavedLocation> results = new ArrayList<>();
        if (json == null || json.isEmpty()) return results;
        try {
            JSONObject root = new JSONObject(json);
            JSONArray arr = root.optJSONArray("results");
            if (arr == null) return results;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String name = o.optString("name", "");
                String admin1 = o.optString("admin1", "");
                String country = o.optString("country", "");
                double lat = o.optDouble("latitude", 0.0);
                double lon = o.optDouble("longitude", 0.0);
                String tz = o.optString("timezone", "auto");
                String id = String.format(Locale.US, "%.4f,%.4f", lat, lon);
                if (!name.isEmpty()) {
                    results.add(new SavedLocation(id, name, admin1, country, lat, lon, tz, false));
                }
            }
        } catch (JSONException ignored) {
        }
        return results;
    }

    private static double optDouble(JSONArray arr, int idx, double def) {
        if (arr == null || idx < 0 || idx >= arr.length() || arr.isNull(idx)) return def;
        return arr.optDouble(idx, def);
    }

    private static double maxValid(double a, double b) {
        if (Double.isNaN(a)) return b;
        if (Double.isNaN(b)) return a;
        return Math.max(a, b);
    }

    private static int pollenToLevel(double grainsPerM3) {
        if (Double.isNaN(grainsPerM3)) return -1;
        if (grainsPerM3 < 1.0) return 0;
        if (grainsPerM3 < 15.0) return 1;
        if (grainsPerM3 < 50.0) return 2;
        if (grainsPerM3 < 150.0) return 3;
        return 4;
    }

    /** The last step that has begun, so the list doesn't skip ahead from half past. */
    private static int findCurrentIndex(JSONArray times, long currentEpoch, TimeZone tz) {
        int best = 0;
        for (int i = 0; i < times.length(); i++) {
            long ep = parseIsoOrEpoch(times.opt(i), tz, 0L);
            if (ep <= currentEpoch) {
                best = i;
            } else {
                break;
            }
        }
        return best;
    }

    static long parseIsoOrEpoch(Object val, TimeZone tz, long fallback) {
        if (val instanceof Number) return ((Number) val).longValue();
        if (!(val instanceof String)) return fallback;
        String s = (String) val;
        if (s.length() == 16 && s.charAt(10) == 'T') {
            try {
                SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
                fmt.setTimeZone(tz);
                Date d = fmt.parse(s);
                if (d != null) return d.getTime() / 1000L;
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    static long parseDateOrEpoch(Object val, TimeZone tz, long fallback) {
        if (val instanceof Number) return ((Number) val).longValue();
        if (!(val instanceof String)) return fallback;
        String s = (String) val;
        if (s.length() == 10) {
            try {
                SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
                fmt.setTimeZone(tz);
                Date d = fmt.parse(s);
                if (d != null) {
                    Calendar c = Calendar.getInstance(tz);
                    c.setTime(d);
                    c.set(Calendar.HOUR_OF_DAY, 12);
                    return c.getTimeInMillis() / 1000L;
                }
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }
}
