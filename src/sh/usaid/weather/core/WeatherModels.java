/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Immutable weather domain models shared by Open-Meteo, NOAA NWS, Pirate Weather,
 * on-device AI summaries, and UI views.
 */
public final class WeatherModels {

    private WeatherModels() {}

    public static final class SavedLocation {
        public final String id;
        public final String name;
        public final String region;
        public final String country;
        public final double lat;
        public final double lon;
        public final String timezone;
        public final boolean isCurrentLocation;

        public SavedLocation(String id, String name, String region, String country,
                double lat, double lon, String timezone, boolean isCurrentLocation) {
            this.id = id;
            this.name = name;
            this.region = region == null ? "" : region;
            this.country = country == null ? "" : country;
            this.lat = lat;
            this.lon = lon;
            this.timezone = timezone == null ? "auto" : timezone;
            this.isCurrentLocation = isCurrentLocation;
        }

        public String subtitle() {
            if (!region.isEmpty() && !country.isEmpty()) {
                return region + ", " + country;
            }
            if (!region.isEmpty()) return region;
            return country;
        }
    }

    public static final class MinutePoint {
        public final long epochSec;
        public final double precipMmPerHr;
        public final int precipProb;

        public MinutePoint(long epochSec, double precipMmPerHr, int precipProb) {
            this.epochSec = epochSec;
            this.precipMmPerHr = Math.max(0.0, precipMmPerHr);
            this.precipProb = Math.max(0, Math.min(100, precipProb));
        }
    }

    public static final class RainNowcast {
        public final boolean hasPrecipitation;
        public final boolean isSnow;
        public final boolean isMinuteResolution;
        public final String headline;
        public final String subtext;
        public final double peakMmPerHr;
        public final List<MinutePoint> points;

        public RainNowcast(boolean hasPrecipitation, boolean isSnow, boolean isMinuteResolution,
                String headline, String subtext, double peakMmPerHr, List<MinutePoint> points) {
            this.hasPrecipitation = hasPrecipitation;
            this.isSnow = isSnow;
            this.isMinuteResolution = isMinuteResolution;
            this.headline = headline;
            this.subtext = subtext;
            this.peakMmPerHr = peakMmPerHr;
            this.points = points == null ? new ArrayList<>() : points;
        }

        public static RainNowcast dry(boolean minuteRes) {
            return new RainNowcast(false, false, minuteRes,
                    "No precipitation expected in the next hour", "", 0.0, new ArrayList<>());
        }
    }

    public static final class HourlyPoint {
        public final long epochSec;
        public final String timeLabel;
        public final double tempF;
        public final double feelsLikeF;
        public final int precipProb;
        public final double precipMm;
        public final double windMph;
        public final int humidityPct;
        public final int wmoCode;
        public final boolean isDay;

        public HourlyPoint(long epochSec, String timeLabel, double tempF, double feelsLikeF,
                int precipProb, double precipMm, double windMph, int humidityPct,
                int wmoCode, boolean isDay) {
            this.epochSec = epochSec;
            this.timeLabel = timeLabel;
            this.tempF = tempF;
            this.feelsLikeF = feelsLikeF;
            this.precipProb = precipProb;
            this.precipMm = precipMm;
            this.windMph = windMph;
            this.humidityPct = humidityPct;
            this.wmoCode = wmoCode;
            this.isDay = isDay;
        }
    }

    public static final class DailyPoint {
        public final String dayLabel;
        public final String dateLabel;
        public final double highF;
        public final double lowF;
        public final int precipProb;
        public final double precipIn;
        public final double windMaxMph;
        public final double uvMax;
        public final int wmoCode;
        public final String conditionText;
        public final String sunriseText;
        public final String sunsetText;

        public DailyPoint(String dayLabel, String dateLabel, double highF, double lowF,
                int precipProb, double precipIn, double windMaxMph, double uvMax,
                int wmoCode, String conditionText, String sunriseText, String sunsetText) {
            this.dayLabel = dayLabel;
            this.dateLabel = dateLabel;
            this.highF = highF;
            this.lowF = lowF;
            this.precipProb = precipProb;
            this.precipIn = precipIn;
            this.windMaxMph = windMaxMph;
            this.uvMax = uvMax;
            this.wmoCode = wmoCode;
            this.conditionText = conditionText;
            this.sunriseText = sunriseText;
            this.sunsetText = sunsetText;
        }
    }

    public static final class WeatherAlert {
        public final String event;
        public final String headline;
        public final String description;
        public final String instruction;
        public final String severity;
        public final String sender;
        public final String expiresText;

        public WeatherAlert(String event, String headline, String description, String instruction,
                String severity, String sender, String expiresText) {
            this.event = event == null ? "Weather Alert" : event;
            this.headline = headline == null ? "" : headline;
            this.description = description == null ? "" : description;
            this.instruction = instruction == null ? "" : instruction;
            this.severity = severity == null ? "Moderate" : severity;
            this.sender = sender == null ? "National Weather Service" : sender;
            this.expiresText = expiresText == null ? "" : expiresText;
        }

        public String shortPreview() {
            String body = !description.isEmpty() ? description : headline;
            String clean = body.replace('\n', ' ').replaceAll("\\s+", " ").trim();
            if (clean.length() > 170) {
                return clean.substring(0, 167).trim() + "...";
            }
            return clean;
        }
    }

    public static final class WeatherSnapshot {
        public final long fetchedAtMillis;
        public final String timezone;
        public final int utcOffsetSeconds;
        public final String sourceLabel;

        public final double tempF;
        public final double feelsLikeF;
        public final double highF;
        public final double lowF;
        public final int wmoCode;
        public final String conditionText;
        public final boolean isDay;

        public final double precipInToday;
        public final double windMph;
        public final double windGustMph;
        public final int windDirDeg;
        public final int humidityPct;
        public final double dewPointF;
        public final double uvIndex;
        public final double visibilityMi;
        public final double pressureInHg;
        /** -1 falling, 0 steady, +1 rising */
        public final int pressureTrend;

        public final int aqiUs;
        /** -1 when unavailable, 0..4 scale matching Pixel Weather */
        public final int pollenGrass;
        public final int pollenTree;
        public final int pollenWeed;

        public final String sunriseText;
        public final String sunsetText;
        /** 0.0 at sunrise, 0.5 at solar noon, 1.0 at sunset; <0 or >1 at night */
        public final float solarProgress;

        public final RainNowcast nowcast;
        public final List<HourlyPoint> hourly;
        public final List<DailyPoint> daily;
        public final List<WeatherAlert> alerts;

        public String aiSummary;
        public String aiSource;

        public WeatherSnapshot(
                long fetchedAtMillis, String timezone, int utcOffsetSeconds, String sourceLabel,
                double tempF, double feelsLikeF, double highF, double lowF,
                int wmoCode, String conditionText, boolean isDay,
                double precipInToday, double windMph, double windGustMph, int windDirDeg,
                int humidityPct, double dewPointF, double uvIndex, double visibilityMi,
                double pressureInHg, int pressureTrend, int aqiUs,
                int pollenGrass, int pollenTree, int pollenWeed,
                String sunriseText, String sunsetText, float solarProgress,
                RainNowcast nowcast, List<HourlyPoint> hourly, List<DailyPoint> daily,
                List<WeatherAlert> alerts, String aiSummary, String aiSource) {
            this.fetchedAtMillis = fetchedAtMillis;
            this.timezone = timezone;
            this.utcOffsetSeconds = utcOffsetSeconds;
            this.sourceLabel = sourceLabel;
            this.tempF = tempF;
            this.feelsLikeF = feelsLikeF;
            this.highF = highF;
            this.lowF = lowF;
            this.wmoCode = wmoCode;
            this.conditionText = conditionText;
            this.isDay = isDay;
            this.precipInToday = precipInToday;
            this.windMph = windMph;
            this.windGustMph = windGustMph;
            this.windDirDeg = ((windDirDeg % 360) + 360) % 360;
            this.humidityPct = humidityPct;
            this.dewPointF = dewPointF;
            this.uvIndex = uvIndex;
            this.visibilityMi = visibilityMi;
            this.pressureInHg = pressureInHg;
            this.pressureTrend = pressureTrend;
            this.aqiUs = aqiUs;
            this.pollenGrass = pollenGrass;
            this.pollenTree = pollenTree;
            this.pollenWeed = pollenWeed;
            this.sunriseText = sunriseText;
            this.sunsetText = sunsetText;
            this.solarProgress = solarProgress;
            this.nowcast = nowcast != null ? nowcast : RainNowcast.dry(false);
            this.hourly = hourly != null ? hourly : new ArrayList<>();
            this.daily = daily != null ? daily : new ArrayList<>();
            this.alerts = alerts != null ? alerts : new ArrayList<>();
            this.aiSummary = aiSummary;
            this.aiSource = aiSource;
        }
    }
}
