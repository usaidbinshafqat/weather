/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.core;

/**
 * WMO weather code mappings, icon kinds, sky moods, and human-friendly formatting helpers.
 */
public final class WmoWeather {

    private WmoWeather() {}

    public enum IconKind {
        CLEAR_DAY,
        CLEAR_NIGHT,
        PARTLY_CLOUDY_DAY,
        PARTLY_CLOUDY_NIGHT,
        CLOUDY,
        FOG,
        DRIZZLE,
        RAIN,
        HEAVY_RAIN,
        SNOW,
        STORM
    }

    public enum SkyMood {
        CLEAR_DAY,
        CLEAR_NIGHT,
        CLOUDY_DAY,
        CLOUDY_NIGHT,
        RAIN_DAY,
        RAIN_NIGHT,
        SNOW_DAY,
        SNOW_NIGHT,
        STORM,
        FOG_DAY,
        FOG_NIGHT
    }

    public static String conditionLabel(int wmoCode) {
        return switch (wmoCode) {
            case 0 -> "Clear";
            case 1 -> "Mostly clear";
            case 2 -> "Partly cloudy";
            case 3 -> "Cloudy";
            case 45, 48 -> "Foggy";
            case 51, 53, 55 -> "Drizzle";
            case 56, 57 -> "Freezing drizzle";
            case 61 -> "Light rain";
            case 63 -> "Rain";
            case 65 -> "Heavy rain";
            case 66, 67 -> "Freezing rain";
            case 71 -> "Light snow";
            case 73 -> "Snow";
            case 75 -> "Heavy snow";
            case 77 -> "Snow grains";
            case 80 -> "Light showers";
            case 81 -> "Showers";
            case 82 -> "Heavy showers";
            case 85, 86 -> "Snow showers";
            case 95 -> "Thunderstorm";
            case 96, 99 -> "Severe thunderstorm";
            default -> "Cloudy";
        };
    }

    public static IconKind iconKind(int wmoCode, boolean isDay) {
        return switch (wmoCode) {
            case 0 -> isDay ? IconKind.CLEAR_DAY : IconKind.CLEAR_NIGHT;
            case 1, 2 -> isDay ? IconKind.PARTLY_CLOUDY_DAY : IconKind.PARTLY_CLOUDY_NIGHT;
            case 3 -> IconKind.CLOUDY;
            case 45, 48 -> IconKind.FOG;
            case 51, 53, 55, 56, 57, 61, 80 -> IconKind.DRIZZLE;
            case 63, 66, 81 -> IconKind.RAIN;
            case 65, 67, 82 -> IconKind.HEAVY_RAIN;
            case 71, 73, 75, 77, 85, 86 -> IconKind.SNOW;
            case 95, 96, 99 -> IconKind.STORM;
            default -> IconKind.CLOUDY;
        };
    }

    public static SkyMood skyMood(int wmoCode, boolean isDay) {
        return switch (wmoCode) {
            case 0, 1 -> isDay ? SkyMood.CLEAR_DAY : SkyMood.CLEAR_NIGHT;
            case 2, 3 -> isDay ? SkyMood.CLOUDY_DAY : SkyMood.CLOUDY_NIGHT;
            case 45, 48 -> isDay ? SkyMood.FOG_DAY : SkyMood.FOG_NIGHT;
            case 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 ->
                    isDay ? SkyMood.RAIN_DAY : SkyMood.RAIN_NIGHT;
            case 71, 73, 75, 77, 85, 86 -> isDay ? SkyMood.SNOW_DAY : SkyMood.SNOW_NIGHT;
            case 95, 96, 99 -> SkyMood.STORM;
            default -> isDay ? SkyMood.CLOUDY_DAY : SkyMood.CLOUDY_NIGHT;
        };
    }

    public static boolean isSnowCode(int wmoCode) {
        return wmoCode == 71 || wmoCode == 73 || wmoCode == 75
                || wmoCode == 77 || wmoCode == 85 || wmoCode == 86;
    }

    public static boolean isRainCode(int wmoCode) {
        return (wmoCode >= 51 && wmoCode <= 67) || (wmoCode >= 80 && wmoCode <= 82);
    }

    public static boolean isStormCode(int wmoCode) {
        return wmoCode == 95 || wmoCode == 96 || wmoCode == 99;
    }

    /** Map Pirate Weather icon names to WMO codes so the entire UI stays unified. */
    public static int pirateIconToWmo(String icon, double precipIntensityMmHr) {
        if (icon == null) return 3;
        return switch (icon) {
            case "clear-day", "clear-night" -> 0;
            case "partly-cloudy-day", "partly-cloudy-night" -> 2;
            case "cloudy", "wind" -> 3;
            case "fog" -> 45;
            case "rain" -> precipIntensityMmHr >= 6.0 ? 65 : (precipIntensityMmHr < 1.2 ? 61 : 63);
            case "sleet" -> 66;
            case "snow" -> precipIntensityMmHr >= 4.0 ? 75 : 73;
            case "thunderstorm" -> 95;
            default -> 3;
        };
    }

    public static String cardinalDirection(int deg) {
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        int idx = (int) Math.round((((deg % 360) + 360) % 360) / 45.0) % 8;
        return dirs[idx];
    }

    public static String uvLabel(double uv) {
        int rounded = (int) Math.round(uv);
        if (rounded <= 2) return "Low";
        if (rounded <= 5) return "Moderate";
        if (rounded <= 7) return "High";
        if (rounded <= 10) return "Very high";
        return "Extreme";
    }

    public static String aqiLabel(int aqi) {
        if (aqi < 0) return "Unavailable";
        if (aqi <= 50) return "Good air quality";
        if (aqi <= 100) return "Moderate air quality";
        if (aqi <= 150) return "Sensitive groups";
        if (aqi <= 200) return "Unhealthy";
        if (aqi <= 300) return "Very unhealthy";
        return "Hazardous";
    }

    public static String pollenLabel(int level) {
        return switch (level) {
            case 0 -> "None";
            case 1 -> "Low";
            case 2 -> "Moderate";
            case 3 -> "High";
            case 4 -> "Very high";
            default -> "None";
        };
    }

    public static String formatTemp(double tempF, boolean metric) {
        double v = metric ? (tempF - 32.0) * 5.0 / 9.0 : tempF;
        return Math.round(v) + "\u00B0";
    }

    public static int displayTempValue(double tempF, boolean metric) {
        double v = metric ? (tempF - 32.0) * 5.0 / 9.0 : tempF;
        return (int) Math.round(v);
    }

    public static String formatWindValue(double mph, boolean metric) {
        double v = metric ? mph * 1.60934 : mph;
        return String.valueOf(Math.round(v));
    }

    public static String windUnit(boolean metric) {
        return metric ? "km/h" : "mph";
    }

    public static String formatPrecipValue(double inches, boolean metric) {
        if (metric) {
            double mm = inches * 25.4;
            if (mm < 0.05) return "0";
            return String.format(java.util.Locale.US, mm >= 10 ? "%.0f" : "%.1f", mm);
        } else {
            if (inches < 0.005) return "0";
            if (inches < 0.1) return String.format(java.util.Locale.US, "%.2f", inches);
            return String.format(java.util.Locale.US, "%.2f", inches).replaceAll("0$", "");
        }
    }

    public static String precipUnit(boolean metric) {
        return metric ? "mm" : "in";
    }

    public static String formatVisibilityValue(double miles, boolean metric) {
        double v = metric ? miles * 1.60934 : miles;
        return String.valueOf(Math.round(v));
    }

    public static String visibilityUnit(boolean metric) {
        return metric ? "km" : "mi";
    }

    public static String formatPressureValue(double inHg, boolean metric) {
        if (metric) {
            double hPa = inHg * 33.8639;
            return String.format(java.util.Locale.US, "%.0f", hPa);
        }
        return String.format(java.util.Locale.US, "%.2f", inHg);
    }

    public static String pressureUnit(boolean metric) {
        return metric ? "hPa" : "inHg";
    }
}
