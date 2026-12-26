/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.core;

import java.util.Locale;

import sh.usaid.weather.core.WeatherModels.DailyPoint;
import sh.usaid.weather.core.WeatherModels.HourlyPoint;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;

/**
 * Builds concise prompts for the ROM's local Gemma 4 E2B model (via LeapSummaries)
 * and provides an instant, high-quality deterministic on-device weather briefing
 * when the model is unavailable or still generating.
 */
public final class WeatherBriefing {

    public static final String STYLE_BALANCED = "balanced";
    public static final String STYLE_COMMUTE = "commute";
    public static final String STYLE_OUTFIT = "outfit";
    public static final String STYLE_BRIEF = "brief";

    public static final String INSTRUCTIONS =
            "You write a warm, practical 2-sentence weather briefing for a phone's Weather app. "
            + "Use ONLY facts given in the weather data. Never invent temperatures, times, or alerts. "
            + "Keep it under 38 words, plain text, no bullet points, no markdown, no greeting.";

    private WeatherBriefing() {}

    public static String buildPrompt(String cityName, WeatherSnapshot s, boolean metric, String style) {
        StringBuilder sb = new StringBuilder();
        sb.append("Style: ");
        if (STYLE_COMMUTE.equals(style)) {
            sb.append("focus on rain timing, visibility, wind, and travel impact.\n");
        } else if (STYLE_OUTFIT.equals(style)) {
            sb.append("focus on what to wear, feels-like temperature, and comfort.\n");
        } else if (STYLE_BRIEF.equals(style)) {
            sb.append("ultra-short single sentence under 20 words.\n");
        } else {
            sb.append("balanced everyday summary of current conditions and what changes next.\n");
        }

        sb.append("City: ").append(cityName).append('\n');
        sb.append("Now: ").append(WmoWeather.formatTemp(s.tempF, metric))
                .append(" (feels like ").append(WmoWeather.formatTemp(s.feelsLikeF, metric))
                .append("), ").append(s.conditionText).append('\n');
        sb.append("Today: High ").append(WmoWeather.formatTemp(s.highF, metric))
                .append(", Low ").append(WmoWeather.formatTemp(s.lowF, metric));
        if (s.precipInToday >= 0.02) {
            sb.append(", daily precip ").append(WmoWeather.formatPrecipValue(s.precipInToday, metric))
                    .append(' ').append(WmoWeather.precipUnit(metric));
        }
        sb.append('\n');
        sb.append("Wind: ").append(WmoWeather.formatWindValue(s.windMph, metric)).append(' ')
                .append(WmoWeather.windUnit(metric)).append(" from ")
                .append(WmoWeather.cardinalDirection(s.windDirDeg));
        if (s.windGustMph > s.windMph + 8) {
            sb.append(", gusts ").append(WmoWeather.formatWindValue(s.windGustMph, metric));
        }
        sb.append(", Humidity ").append(s.humidityPct).append("%, UV ")
                .append(Math.round(s.uvIndex)).append('\n');

        if (s.nowcast.hasPrecipitation) {
            sb.append("Next hour: ").append(s.nowcast.headline).append('\n');
        }
        if (!s.alerts.isEmpty()) {
            sb.append("Active alert: ").append(s.alerts.get(0).event).append('\n');
        }

        // Next 6 hours snapshot
        if (s.hourly.size() > 1) {
            sb.append("Next hours: ");
            int limit = Math.min(7, s.hourly.size());
            for (int i = 1; i < limit; i++) {
                HourlyPoint h = s.hourly.get(i);
                sb.append(h.timeLabel).append(' ')
                        .append(WmoWeather.formatTemp(h.tempF, metric));
                if (h.precipProb >= 25) {
                    sb.append('(').append(h.precipProb).append("%)");
                }
                if (i + 1 < limit) sb.append(", ");
            }
            sb.append('\n');
        }

        if (s.daily.size() > 1) {
            DailyPoint tomorrow = s.daily.get(1);
            sb.append("Tomorrow: ").append(tomorrow.conditionText)
                    .append(", high ").append(WmoWeather.formatTemp(tomorrow.highF, metric))
                    .append(", low ").append(WmoWeather.formatTemp(tomorrow.lowF, metric));
            if (tomorrow.precipProb >= 30) {
                sb.append(", ").append(tomorrow.precipProb).append("% rain");
            }
        }
        return sb.toString();
    }

    /** Clean, natural instant briefing used before Gemma 4 responds or on non-ROM standalone installs. */
    public static String buildInstantSummary(WeatherSnapshot s, boolean metric, String style) {
        StringBuilder sb = new StringBuilder();
        String nowTemp = WmoWeather.formatTemp(s.tempF, metric);
        String highTemp = WmoWeather.formatTemp(s.highF, metric);
        String lowTemp = WmoWeather.formatTemp(s.lowF, metric);

        if (!s.alerts.isEmpty()) {
            sb.append(s.alerts.get(0).event).append(" in effect. ");
        }

        if (s.nowcast.hasPrecipitation) {
            sb.append(s.nowcast.headline).append(". ");
        } else {
            // Find next rainy hour in the next 12h if any
            HourlyPoint nextWet = findNextWetHour(s);
            if (nextWet != null) {
                sb.append(s.conditionText).append(" at ").append(nowTemp)
                        .append(", with rain likely around ").append(nextWet.timeLabel).append(". ");
            } else {
                sb.append(s.conditionText).append(" and ").append(nowTemp)
                        .append(" right now, reaching ").append(highTemp)
                        .append(" with a low of ").append(lowTemp).append(". ");
            }
        }

        if (STYLE_BRIEF.equals(style)) {
            return sb.toString().trim();
        }

        if (STYLE_OUTFIT.equals(style)) {
            sb.append(outfitLine(s, metric));
        } else if (STYLE_COMMUTE.equals(style)) {
            sb.append(commuteLine(s, metric));
        } else {
            // Balanced second sentence
            double feelGap = Math.abs(s.tempF - s.feelsLikeF);
            if (s.windMph >= 16) {
                sb.append("Breezy at ").append(WmoWeather.formatWindValue(s.windMph, metric))
                        .append(' ').append(WmoWeather.windUnit(metric))
                        .append(", making it feel like ")
                        .append(WmoWeather.formatTemp(s.feelsLikeF, metric)).append('.');
            } else if (feelGap >= 4.5) {
                sb.append("Feels closer to ")
                        .append(WmoWeather.formatTemp(s.feelsLikeF, metric))
                        .append(" with ").append(s.humidityPct).append("% humidity.");
            } else if (s.uvIndex >= 6.0) {
                sb.append("UV is ").append(WmoWeather.uvLabel(s.uvIndex).toLowerCase(Locale.US))
                        .append(" — sunglasses and sunscreen are worth bringing.");
            } else if (s.precipInToday >= 0.15) {
                sb.append("Keep an umbrella handy with ")
                        .append(WmoWeather.formatPrecipValue(s.precipInToday, metric)).append(' ')
                        .append(WmoWeather.precipUnit(metric)).append(" expected today.");
            } else {
                sb.append(outfitLine(s, metric));
            }
        }
        return sb.toString().trim();
    }

    private static HourlyPoint findNextWetHour(WeatherSnapshot s) {
        int limit = Math.min(12, s.hourly.size());
        for (int i = 1; i < limit; i++) {
            HourlyPoint h = s.hourly.get(i);
            if (h.precipProb >= 45) return h;
        }
        return null;
    }

    private static String outfitLine(WeatherSnapshot s, boolean metric) {
        if (s.feelsLikeF <= 34) {
            return "Bundle up with a heavy winter coat and warm layers.";
        } else if (s.feelsLikeF <= 50) {
            return "A jacket or sweater will keep you comfortable outside.";
        } else if (s.feelsLikeF <= 65) {
            return "Comfortable for a light layer, especially after sunset.";
        } else if (s.feelsLikeF <= 80) {
            return "Mild and comfortable — light clothes are all you need.";
        } else {
            return "Warm out — breathable fabrics and water will help.";
        }
    }

    private static String commuteLine(WeatherSnapshot s, boolean metric) {
        if (s.visibilityMi < 4.0) {
            return "Reduced visibility at " + WmoWeather.formatVisibilityValue(s.visibilityMi, metric)
                    + " " + WmoWeather.visibilityUnit(metric) + " — allow extra time.";
        }
        if (s.nowcast.hasPrecipitation || s.precipInToday >= 0.1) {
            return "Wet roads likely; pack rain gear for trips out.";
        }
        if (s.windGustMph >= 24) {
            return "Gusty winds up to " + WmoWeather.formatWindValue(s.windGustMph, metric)
                    + " " + WmoWeather.windUnit(metric) + " on exposed roads.";
        }
        return "Clear travel conditions with good visibility ("
                + WmoWeather.formatVisibilityValue(s.visibilityMi, metric)
                + " " + WmoWeather.visibilityUnit(metric) + ").";
    }

    public static String cleanModelOutput(String raw) {
        if (raw == null) return null;
        String s = raw.replaceAll("\\*+", "")
                .replaceAll("^\"|\"$", "")
                .replace('\n', ' ')
                .replaceAll("\\s+", " ")
                .trim();
        if (s.length() < 12) return null;
        if (s.length() > 280) {
            int cut = s.lastIndexOf('.', 275);
            if (cut > 60) s = s.substring(0, cut + 1);
            else s = s.substring(0, 275).trim() + "...";
        }
        return s;
    }
}
