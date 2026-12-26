/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.core;

import java.util.ArrayList;
import java.util.List;

import sh.usaid.weather.core.WeatherModels.MinutePoint;
import sh.usaid.weather.core.WeatherModels.RainNowcast;

/**
 * Dark Sky-style next-hour precipitation nowcast analyzer.
 * Works with both Pirate Weather 1-minute radar data and Open-Meteo 15-minute HRRR data.
 */
public final class RainNowcastEngine {

    /** Minimum intensity (mm/hr) considered measurable precipitation. */
    public static final double THRESHOLD_MM_HR = 0.15;

    private RainNowcastEngine() {}

    /**
     * Smoothly expands 15-minute Open-Meteo HRRR buckets (mm per 15 min) into 60 1-minute points
     * (mm/hr) so the chart and countdown logic work identically across sources.
     */
    public static List<MinutePoint> expandQuarterHourly(
            long[] bucketEpochs, double[] bucketMmPer15Min, int[] bucketProb) {
        List<MinutePoint> out = new ArrayList<>(60);
        if (bucketEpochs == null || bucketMmPer15Min == null || bucketEpochs.length == 0) {
            return out;
        }
        int n = bucketEpochs.length;
        for (int m = 0; m < 60; m++) {
            double pos = m / 15.0;
            int idx0 = Math.min((int) Math.floor(pos), n - 1);
            int idx1 = Math.min(idx0 + 1, n - 1);
            double frac = pos - idx0;

            double rate0 = bucketMmPer15Min[idx0] * 4.0;
            double rate1 = bucketMmPer15Min[idx1] * 4.0;
            double rate = rate0 + (rate1 - rate0) * frac;

            int p0 = (bucketProb != null && idx0 < bucketProb.length) ? bucketProb[idx0] : (rate0 > THRESHOLD_MM_HR ? 70 : 0);
            int p1 = (bucketProb != null && idx1 < bucketProb.length) ? bucketProb[idx1] : (rate1 > THRESHOLD_MM_HR ? 70 : 0);
            int prob = (int) Math.round(p0 + (p1 - p0) * frac);

            out.add(new MinutePoint(bucketEpochs[0] + m * 60L, rate, prob));
        }
        return out;
    }

    public static RainNowcast analyze(List<MinutePoint> points, boolean isSnow, boolean isMinuteResolution) {
        if (points == null || points.isEmpty()) {
            return RainNowcast.dry(isMinuteResolution);
        }

        int count = Math.min(points.size(), 60);
        int firstWet = -1;
        int lastWet = -1;
        double peak = 0.0;
        int wetCount = 0;

        for (int i = 0; i < count; i++) {
            MinutePoint p = points.get(i);
            if (p.precipMmPerHr >= THRESHOLD_MM_HR) {
                if (firstWet == -1) firstWet = i;
                lastWet = i;
                wetCount++;
            }
            if (p.precipMmPerHr > peak) {
                peak = p.precipMmPerHr;
            }
        }

        if (firstWet == -1 || peak < THRESHOLD_MM_HR) {
            return RainNowcast.dry(isMinuteResolution);
        }

        String intensityWord = intensityLabel(peak, isSnow);
        String noun = isSnow ? "snow" : "rain";
        String headline;
        String subtext;

        boolean rainingNow = firstWet <= 2;
        if (rainingNow) {
            // Find first dry run of at least 4 consecutive minutes after current rain
            int stopsAt = findDryRunStart(points, firstWet, count, 4);
            if (stopsAt == -1) {
                headline = capitalize(intensityWord) + " for the next hour";
                subtext = isMinuteResolution
                        ? "Radar nowcast · steady through the hour"
                        : "HRRR 15-min nowcast · steady through the hour";
            } else {
                int mins = Math.max(3, stopsAt);
                headline = capitalize(intensityWord) + " stopping in " + mins + " min";
                int resumesAt = findWetAfter(points, stopsAt + 3, count);
                if (resumesAt != -1) {
                    subtext = "May briefly return around " + resumesAt + " min";
                } else {
                    subtext = "Dry conditions expected afterward";
                }
            }
        } else {
            int stopsAt = findDryRunStart(points, firstWet, count, 4);
            if (stopsAt != -1 && stopsAt > firstWet + 3) {
                headline = capitalize(intensityWord) + " starting in " + firstWet + " min";
                subtext = "Expected to ease around " + stopsAt + " min from now";
            } else {
                headline = capitalize(intensityWord) + " starting in " + firstWet + " min";
                subtext = wetCount >= 30
                        ? "Continuing through the rest of the hour"
                        : "Brief " + noun + " passing through";
            }
        }

        return new RainNowcast(true, isSnow, isMinuteResolution, headline, subtext,
                peak, points.subList(0, count));
    }

    private static int findDryRunStart(List<MinutePoint> pts, int fromIdx, int count, int minDryLen) {
        int dryStreak = 0;
        for (int i = fromIdx; i < count; i++) {
            if (pts.get(i).precipMmPerHr < THRESHOLD_MM_HR) {
                dryStreak++;
                if (dryStreak >= minDryLen) {
                    return i - minDryLen + 1;
                }
            } else {
                dryStreak = 0;
            }
        }
        return -1;
    }

    private static int findWetAfter(List<MinutePoint> pts, int fromIdx, int count) {
        for (int i = fromIdx; i < count; i++) {
            if (pts.get(i).precipMmPerHr >= THRESHOLD_MM_HR) return i;
        }
        return -1;
    }

    public static String intensityLabel(double mmPerHr, boolean isSnow) {
        String noun = isSnow ? "snow" : "rain";
        if (mmPerHr < 0.8) return "light " + noun;
        if (mmPerHr < 3.5) return noun;
        if (mmPerHr < 8.0) return "moderate " + noun;
        return "heavy " + noun;
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
