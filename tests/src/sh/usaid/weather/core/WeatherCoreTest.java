/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.core;

import java.util.ArrayList;
import java.util.List;

import sh.usaid.weather.core.WeatherModels.MinutePoint;
import sh.usaid.weather.core.WeatherModels.RainNowcast;
import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.core.WeatherModels.WeatherAlert;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;

/**
 * Self-contained unit test suite for Weather core logic (runnable on host JVM
 * with or without JUnit).
 */
public final class WeatherCoreTest {

    public static void main(String[] args) throws Exception {
        testNowcastStartingAndStopping();
        testNowcastDry();
        testQuarterHourlyExpansion();
        testWmoAndFormatting();
        testNwsAlertsAndGeocoding();
        testOpenMeteoAndPirateMerge();
        testBriefingPromptAndFallback();
        System.out.println("ALL Weather core tests PASSED (7/7)");
    }

    private static void testNowcastStartingAndStopping() {
        List<MinutePoint> pts = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            double rate = (i >= 12 && i < 36) ? 2.4 : 0.0;
            pts.add(new MinutePoint(1700000000L + i * 60L, rate, rate > 0 ? 80 : 5));
        }
        RainNowcast nc = RainNowcastEngine.analyze(pts, false, true);
        assertTrue(nc.hasPrecipitation, "should detect rain");
        assertTrue(nc.headline.contains("starting in 12 min"), "expected start 12m: " + nc.headline);
        assertTrue(nc.subtext.contains("36 min"), "expected stop 36m: " + nc.subtext);

        // Raining now, stopping in 18 min
        List<MinutePoint> pts2 = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            double rate = (i < 18) ? 0.5 : 0.0;
            pts2.add(new MinutePoint(1700000000L + i * 60L, rate, rate > 0 ? 70 : 0));
        }
        RainNowcast nc2 = RainNowcastEngine.analyze(pts2, true, true);
        assertTrue(nc2.hasPrecipitation && nc2.isSnow, "should detect snow");
        assertTrue(nc2.headline.contains("stopping in 18 min"), "expected snow stop 18m: " + nc2.headline);
    }

    private static void testNowcastDry() {
        List<MinutePoint> pts = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            pts.add(new MinutePoint(1700000000L + i * 60L, 0.02, 5));
        }
        RainNowcast nc = RainNowcastEngine.analyze(pts, false, false);
        assertTrue(!nc.hasPrecipitation, "trace moisture should stay dry");
    }

    private static void testQuarterHourlyExpansion() {
        long[] epochs = {1700000000L, 1700000900L, 1700001800L, 1700002700L};
        double[] mm15 = {0.0, 0.6, 1.2, 0.0};
        List<MinutePoint> expanded = RainNowcastEngine.expandQuarterHourly(epochs, mm15, null);
        assertTrue(expanded.size() == 60, "expected 60 points");
        assertTrue(expanded.get(30).precipMmPerHr > 4.0, "expected ~4.8 mm/hr peak at 30m");
    }

    private static void testWmoAndFormatting() {
        assertTrue("32\u00B0".equals(WmoWeather.formatTemp(32.0, false)), "32F");
        assertTrue("0\u00B0".equals(WmoWeather.formatTemp(32.0, true)), "0C");
        assertTrue("E".equals(WmoWeather.cardinalDirection(90)), "East");
        assertTrue("SE".equals(WmoWeather.cardinalDirection(135)), "SE");
        assertTrue("Moderate air quality".equals(WmoWeather.aqiLabel(78)), "AQI 78");
    }

    private static void testNwsAlertsAndGeocoding() {
        String nws = "{\"features\":[{\"properties\":{\"event\":\"Coastal Flood Warning\","
                + "\"headline\":\"COASTAL FLOOD WARNING REMAINS IN EFFECT\","
                + "\"description\":\"Significant coastal flooding expected.\","
                + "\"instruction\":\"Avoid low-lying roads.\",\"severity\":\"Severe\","
                + "\"senderName\":\"National Weather Service\"}}]}";
        List<WeatherAlert> alerts = WeatherParser.parseNwsAlerts(nws);
        assertTrue(alerts.size() == 1, "1 alert");
        assertTrue("Coastal Flood Warning".equals(alerts.get(0).event), "event match");

        String geo = "{\"results\":[{\"name\":\"Islamabad\",\"admin1\":\"Islamabad\","
                + "\"country\":\"Pakistan\",\"latitude\":33.7215,\"longitude\":73.0433,\"timezone\":\"Asia/Karachi\"}]}";
        List<SavedLocation> locs = WeatherParser.parseGeocoding(geo);
        assertTrue(locs.size() == 1 && "Islamabad".equals(locs.get(0).name), "geocoding match");
    }

    private static void testOpenMeteoAndPirateMerge() throws Exception {
        String om = "{"
                + "\"timezone\":\"America/Los_Angeles\",\"utc_offset_seconds\":-28800,"
                + "\"current\":{\"time\":\"2026-12-26T03:40\",\"temperature_2m\":43.2,"
                + "\"relative_humidity_2m\":71,\"apparent_temperature\":39.1,\"is_day\":0,"
                + "\"precipitation\":0.02,\"weather_code\":3,\"pressure_msl\":1007.5,"
                + "\"wind_speed_10m\":7.0,\"wind_direction_10m\":90,\"wind_gusts_10m\":14.0},"
                + "\"minutely_15\":{\"time\":[\"2026-12-26T03:30\",\"2026-12-26T03:45\"],\"precipitation\":[0.0,0.03]},"
                + "\"hourly\":{\"time\":[\"2026-12-26T03:00\",\"2026-12-26T04:00\"],"
                + "\"temperature_2m\":[43.0,44.0],\"apparent_temperature\":[39.0,40.0],"
                + "\"precipitation_probability\":[15,50],\"precipitation\":[0.0,0.05],"
                + "\"wind_speed_10m\":[7.0,9.0],\"relative_humidity_2m\":[71,78],"
                + "\"dew_point_2m\":[35.0,36.0],\"visibility\":[16093,14000],"
                + "\"uv_index\":[0.0,0.0],\"pressure_msl\":[1007.5,1006.0],"
                + "\"weather_code\":[3,61],\"is_day\":[0,0]},"
                + "\"daily\":{\"time\":[\"2026-12-26\",\"2026-12-27\"],"
                + "\"temperature_2m_max\":[47.0,50.0],\"temperature_2m_min\":[43.0,43.0],"
                + "\"precipitation_probability_max\":[85,40],\"precipitation_sum\":[0.49,0.12],"
                + "\"wind_speed_10m_max\":[14.0,10.0],\"uv_index_max\":[1.0,2.0],"
                + "\"weather_code\":[61,3],\"sunrise\":[\"2026-12-26T07:57\",\"2026-12-27T07:57\"],"
                + "\"sunset\":[\"2026-12-26T16:23\",\"2026-12-27T16:24\"]}}";
        String aqi = "{\"current\":{\"us_aqi\":53,\"grass_pollen\":0,\"birch_pollen\":0,\"ragweed_pollen\":0}}";

        WeatherSnapshot snap = WeatherParser.parseOpenMeteo(om, aqi, null, null, 1798285200000L);
        assertTrue(Math.round(snap.tempF) == 43, "temp 43");
        assertTrue(snap.aqiUs == 53, "aqi 53");
        assertTrue(snap.daily.size() == 2, "2 daily rows");
        assertTrue(snap.hourly.size() == 2, "2 hourly rows");
        assertTrue(snap.nowcast.hasPrecipitation, "HRRR minutely_15 should detect rain");
        assertTrue(!snap.nowcast.isSnow, "rain, not snow");

        // Snow on its way while the sky is only cloudy
        String snowy = om.replace("\"precipitation\":[0.0,0.03]}", "\"precipitation\":[0.0,0.03],\"snowfall\":[0.0,0.3]}");
        snap = WeatherParser.parseOpenMeteo(snowy, aqi, null, null, 1798285200000L);
        assertTrue(snap.nowcast.isSnow, "snow that starts later is called snow");
    }

    private static void testBriefingPromptAndFallback() throws Exception {
        String om = "{"
                + "\"timezone\":\"America/New_York\",\"utc_offset_seconds\":-18000,"
                + "\"current\":{\"time\":\"2026-12-26T03:40\",\"temperature_2m\":30.0,"
                + "\"relative_humidity_2m\":60,\"apparent_temperature\":27.0,\"is_day\":0,"
                + "\"precipitation\":0.0,\"weather_code\":0,\"pressure_msl\":1018.0,"
                + "\"wind_speed_10m\":5.0,\"wind_direction_10m\":270,\"wind_gusts_10m\":8.0},"
                + "\"hourly\":{\"time\":[\"2026-12-26T04:00\"],\"temperature_2m\":[29.0],"
                + "\"apparent_temperature\":[26.0],\"precipitation_probability\":[5],"
                + "\"precipitation\":[0.0],\"wind_speed_10m\":[5.0],\"relative_humidity_2m\":[60],"
                + "\"dew_point_2m\":[20.0],\"visibility\":[16093],\"uv_index\":[0.0],"
                + "\"pressure_msl\":[1018.0],\"weather_code\":[0],\"is_day\":[0]},"
                + "\"daily\":{\"time\":[\"2026-12-26\"],\"temperature_2m_max\":[52.0],"
                + "\"temperature_2m_min\":[27.0],\"precipitation_probability_max\":[10],"
                + "\"precipitation_sum\":[0.0],\"wind_speed_10m_max\":[9.0],\"uv_index_max\":[3.0],"
                + "\"weather_code\":[0],\"sunrise\":[\"2026-12-26T07:35\"],\"sunset\":[\"2026-12-26T17:20\"]}}";
        WeatherSnapshot snap = WeatherParser.parseOpenMeteo(om, null, null, null, 1798274400000L);
        String prompt = WeatherBriefing.buildPrompt("Anderson", snap, false, WeatherBriefing.STYLE_OUTFIT);
        assertTrue(prompt.contains("Anderson") && prompt.contains("30\u00B0"), "prompt contains city & temp");
        String summary = WeatherBriefing.buildInstantSummary(snap, false, WeatherBriefing.STYLE_OUTFIT);
        assertTrue(summary.contains("winter coat") || summary.contains("Bundle up"), "cold outfit advice: " + summary);
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("Assertion failed: " + msg);
    }
}
