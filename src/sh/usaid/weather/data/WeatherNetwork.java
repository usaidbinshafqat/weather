/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.data;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.GZIPInputStream;

import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;
import sh.usaid.weather.core.WeatherParser;

/**
 * Network fetcher combining:
 * 1. Open-Meteo Forecast (HRRR 3km 15-min + ECMWF/best_match hourly & 10-day, zero key)
 * 2. Open-Meteo Air Quality (US EPA AQI + pollen, zero key)
 * 3. NOAA NWS active alerts for US coordinates (zero key)
 * 4. Optional Pirate Weather (Dark Sky 1-minute radar nowcasting when user supplies a free key)
 */
public final class WeatherNetwork {

    private static final String USER_AGENT = "Weather/1.1 (Android; open-source)";
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 12_000;

    private static final ExecutorService IO_POOL = Executors.newCachedThreadPool();

    private WeatherNetwork() {}

    public static final class FetchResult {
        public final WeatherSnapshot snapshot;
        public final String forecastJson;
        public final String aqiJson;
        public final String nwsJson;
        public final String pirateJson;

        public FetchResult(WeatherSnapshot snapshot, String forecastJson,
                String aqiJson, String nwsJson, String pirateJson) {
            this.snapshot = snapshot;
            this.forecastJson = forecastJson;
            this.aqiJson = aqiJson;
            this.nwsJson = nwsJson;
            this.pirateJson = pirateJson;
        }
    }

    public static FetchResult fetchWeather(double lat, double lon, String pirateApiKey) throws Exception {
        String forecastUrl = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,"
                + "precipitation,weather_code,pressure_msl,wind_speed_10m,wind_direction_10m,wind_gusts_10m"
                + "&minutely_15=precipitation,snowfall"
                + "&hourly=temperature_2m,relative_humidity_2m,dew_point_2m,apparent_temperature,"
                + "precipitation_probability,precipitation,weather_code,pressure_msl,visibility,"
                + "wind_speed_10m,uv_index,is_day"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,"
                + "uv_index_max,precipitation_sum,precipitation_probability_max,wind_speed_10m_max"
                + "&temperature_unit=fahrenheit&wind_speed_unit=mph&precipitation_unit=inch"
                + "&timezone=auto&forecast_days=10&forecast_minutely_15=8",
                lat, lon);

        String aqiUrl = String.format(Locale.US,
                "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.4f&longitude=%.4f"
                + "&current=us_aqi,alder_pollen,birch_pollen,grass_pollen,mugwort_pollen,ragweed_pollen"
                + "&timezone=auto",
                lat, lon);

        boolean inUsBounds = isInUsBounds(lat, lon);
        String nwsUrl = String.format(Locale.US,
                "https://api.weather.gov/alerts/active?point=%.4f,%.4f", lat, lon);

        boolean hasPirate = pirateApiKey != null && !pirateApiKey.trim().isEmpty();
        String pirateUrl = hasPirate ? String.format(Locale.US,
                "https://api.pirateweather.net/forecast/%s/%.4f,%.4f?units=us&exclude=hourly,daily,flags",
                URLEncoder.encode(pirateApiKey.trim(), "UTF-8"), lat, lon) : null;

        Future<String> forecastFut = IO_POOL.submit(() -> httpGet(forecastUrl, "application/json"));
        Future<String> aqiFut = IO_POOL.submit(() -> safeHttpGet(aqiUrl, "application/json"));
        Future<String> nwsFut = inUsBounds
                ? IO_POOL.submit(() -> safeHttpGet(nwsUrl, "application/geo+json"))
                : null;
        Future<String> pirateFut = hasPirate
                ? IO_POOL.submit(() -> safeHttpGet(pirateUrl, "application/json"))
                : null;

        String forecastJson = forecastFut.get();
        String aqiJson = aqiFut.get();
        String nwsJson = nwsFut != null ? nwsFut.get() : null;
        String pirateJson = pirateFut != null ? pirateFut.get() : null;

        WeatherSnapshot snap = WeatherParser.parseOpenMeteo(
                forecastJson, aqiJson, nwsJson, pirateJson, System.currentTimeMillis());
        return new FetchResult(snap, forecastJson, aqiJson, nwsJson, pirateJson);
    }

    public static List<SavedLocation> searchLocations(String query) throws IOException {
        String encoded = URLEncoder.encode(query.trim(), "UTF-8");
        String url = "https://geocoding-api.open-meteo.com/v1/search?name=" + encoded
                + "&count=12&language=en&format=json";
        String json = httpGet(url, "application/json");
        return WeatherParser.parseGeocoding(json);
    }

    public static String reverseGeocodeCity(double lat, double lon) {
        // BigDataCloud free client-side reverse geocode (no key) as fallback if Android Geocoder returns null
        String url = String.format(Locale.US,
                "https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=%.4f&longitude=%.4f&localityLanguage=en",
                lat, lon);
        String json = safeHttpGet(url, "application/json");
        if (json == null) return null;
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            String city = o.optString("city", "");
            if (city.isEmpty()) city = o.optString("locality", "");
            if (city.isEmpty()) city = o.optString("principalSubdivision", "");
            return city.isEmpty() ? null : city;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean isInUsBounds(double lat, double lon) {
        // Continental US + Alaska + Hawaii + Puerto Rico
        if (lat >= 24.0 && lat <= 50.0 && lon >= -125.0 && lon <= -66.0) return true;
        if (lat >= 51.0 && lat <= 72.0 && lon >= -170.0 && lon <= -129.0) return true;
        if (lat >= 18.0 && lat <= 23.0 && lon >= -161.0 && lon <= -154.0) return true;
        return lat >= 17.5 && lat <= 18.6 && lon >= -67.5 && lon <= -65.2;
    }

    public static String safeHttpGet(String urlStr, String accept) {
        try {
            return httpGet(urlStr, accept);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static String httpGet(String urlStr, String accept) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept", accept);
        conn.setRequestProperty("Accept-Encoding", "gzip");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + " for " + urlStr);
            }
            InputStream stream = conn.getInputStream();
            if ("gzip".equalsIgnoreCase(conn.getContentEncoding())) {
                stream = new GZIPInputStream(stream);
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder(4096);
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
                return sb.toString();
            }
        } finally {
            conn.disconnect();
        }
    }
}
