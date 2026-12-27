/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Decides when to say that rain or snow is about to start or stop. Rain and snow are tracked apart,
 * each with its own {@link State}, so each can be switched off without affecting the other.
 *
 * <p>Pure logic without Android classes. All times are epoch seconds.
 */
public final class PrecipPlanner {

    private static final long MIN = 60L;

    /** A start is announced at most this long ahead. */
    static final long START_LEAD = 45 * MIN;
    /** A stop is announced at most this long ahead. */
    static final long STOP_LEAD = 30 * MIN;
    /** Shorter dry breaks count as the same rain. */
    static final long MIN_BREAK = 30 * MIN;
    /** After a longer pause between checks (phone off, no network), old state proves nothing. */
    static final long RECENT = 75 * MIN;
    private static final long START_COOLDOWN = 90 * MIN;
    private static final long AFTER_STOP_COOLDOWN = 30 * MIN;
    private static final long AFTER_CANCEL_COOLDOWN = 60 * MIN;

    /** Drizzle below this is not worth a notification. Snow counts from less, as melted water. */
    static final double RAIN_MM_HR = 0.3;
    static final double SNOW_MM_HR = 0.15;

    private PrecipPlanner() {}

    /** Precipitation between two moments. */
    public static final class Step {
        public final long start;
        public final long end;
        public final double mmPerHr;
        public final boolean snow;

        public Step(long start, long end, double mmPerHr, boolean snow) {
            this.start = start;
            this.end = end;
            this.mmPerHr = mmPerHr;
            this.snow = snow;
        }
    }

    public enum Type { START, STOP, CANCEL }

    public static final class Event {
        public final Type type;
        /** When it starts or stops. Not after now if it already has. */
        public final long at;
        /** START: when it ends. STOP: when it comes back. 0 if the forecast doesn't show it. */
        public final long next;
        public final double peakMmPerHr;

        Event(Type type, long at, long next, double peakMmPerHr) {
            this.type = type;
            this.at = at;
            this.next = next;
            this.peakMmPerHr = peakMmPerHr;
        }
    }

    /** What was already said. Saved between checks. */
    public static final class State {
        /** Announced or under way. */
        boolean active;
        boolean begun;
        boolean stopSaid;
        /** The end that was last announced. */
        long saidEnd;
        long lastCheck;
        long lastStart;
        long lastStop;
        long lastCancel;

        public String save() {
            return (active ? 1 : 0) + "," + (begun ? 1 : 0) + "," + (stopSaid ? 1 : 0) + "," + saidEnd
                    + "," + lastCheck + "," + lastStart + "," + lastStop + "," + lastCancel;
        }

        public static State load(String saved) {
            State s = new State();
            if (saved == null) return s;
            try {
                String[] p = saved.split(",");
                if (p.length != 8) return s;
                long[] v = new long[8];
                for (int i = 0; i < 8; i++) v[i] = Long.parseLong(p[i]);
                s.active = v[0] == 1;
                s.begun = v[1] == 1;
                s.stopSaid = v[2] == 1;
                s.saidEnd = v[3];
                s.lastCheck = v[4];
                s.lastStart = v[5];
                s.lastStop = v[6];
                s.lastCancel = v[7];
                return s;
            } catch (NumberFormatException e) {
                return new State();
            }
        }

        private void reset() {
            active = false;
            begun = false;
            stopSaid = false;
            saidEnd = 0;
        }
    }

    private static final class Run {
        final long start;
        long end;
        double peak;

        Run(Step s) {
            start = s.start;
            end = s.end;
            peak = s.mmPerHr;
        }
    }

    /** Returns what to tell the user now, or null. Updates the state. */
    public static Event check(List<Step> steps, boolean snow, State st, long now) {
        List<Step> ahead = new ArrayList<>();
        for (Step s : steps) {
            if (s.end > now) ahead.add(s);
        }
        // Without a forecast nothing is known, which is not the same as dry
        if (ahead.isEmpty()) return null;

        boolean recent = now - st.lastCheck <= RECENT;
        st.lastCheck = now;

        long horizon = ahead.get(ahead.size() - 1).end;
        List<Run> runs = runs(ahead, snow);
        Run run = runs.isEmpty() ? null : runs.get(0);
        long after = runs.size() > 1 ? runs.get(1).start : 0;

        if (run != null && run.start <= now) {
            return wetNow(st, run, after, horizon, recent, now);
        }

        if (st.active && st.begun) {
            if (run != null && run.start - now < MIN_BREAK) return null; // only a short break
            boolean tell = recent && !st.stopSaid;
            st.reset();
            if (!tell) return null;
            st.lastStop = now;
            return new Event(Type.STOP, now, run != null ? run.start : 0, 0);
        }
        if (st.active) {
            if (run != null && run.start - now <= 2 * START_LEAD) return null; // still coming
            st.reset();
            st.lastStart = 0;
            st.lastCancel = now;
            return new Event(Type.CANCEL, now, 0, 0);
        }
        if (run == null || run.start - now > START_LEAD
                || now - st.lastStart < START_COOLDOWN
                || now - st.lastStop < AFTER_STOP_COOLDOWN
                || now - st.lastCancel < AFTER_CANCEL_COOLDOWN) {
            return null;
        }
        return start(st, run, horizon, now);
    }

    private static Event wetNow(State st, Run run, long after, long horizon, boolean recent, long now) {
        if (!st.active) {
            Event e = recent && now - st.lastStart >= START_COOLDOWN
                    && now - st.lastStop >= AFTER_STOP_COOLDOWN ? start(st, run, horizon, now) : null;
            st.active = true;
            st.begun = true;
            if (e != null) return e;
        }
        st.begun = true;
        // It goes on for clearly longer than announced, so the real end is news again
        if (st.stopSaid && run.end > st.saidEnd + MIN_BREAK) st.stopSaid = false;
        if (st.stopSaid || run.end >= horizon || run.end - now > STOP_LEAD) return null;
        st.stopSaid = true;
        st.saidEnd = run.end;
        st.lastStop = now;
        return new Event(Type.STOP, run.end, after, run.peak);
    }

    private static Event start(State st, Run run, long horizon, long now) {
        long end = run.end < horizon ? run.end : 0;
        st.active = true;
        st.begun = run.start <= now;
        st.lastStart = now;
        // A short shower gets one notification, which already says when it ends
        st.stopSaid = end != 0 && end - Math.max(now, run.start) <= STOP_LEAD;
        st.saidEnd = st.stopSaid ? end : 0;
        return new Event(Type.START, Math.max(now, run.start), end, run.peak);
    }

    private static List<Run> runs(List<Step> steps, boolean snow) {
        List<Run> out = new ArrayList<>();
        for (Step s : steps) {
            if (s.snow != snow || s.mmPerHr < (snow ? SNOW_MM_HR : RAIN_MM_HR)) continue;
            Run last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && s.start - last.end < MIN_BREAK) {
                last.end = s.end;
                last.peak = Math.max(last.peak, s.mmPerHr);
            } else {
                out.add(new Run(s));
            }
        }
        return out;
    }

    /**
     * Reads Open-Meteo's 15-minute steps (inches, timeformat=unixtime). With a Pirate Weather key,
     * its minutes replace the first hour.
     */
    public static List<Step> parse(String openMeteoJson, String pirateJson) throws JSONException {
        JSONObject root = new JSONObject(openMeteoJson);
        JSONObject cur = root.optJSONObject("current");
        boolean snowNow = cur != null && WmoWeather.isSnowCode(cur.optInt("weather_code", 0));
        JSONObject m = root.getJSONObject("minutely_15");
        JSONArray times = m.getJSONArray("time");
        JSONArray precip = m.getJSONArray("precipitation");
        JSONArray snowfall = m.optJSONArray("snowfall");

        List<Step> minutes = parsePirate(pirateJson, snowNow);
        long from = minutes.isEmpty() ? 0 : minutes.get(minutes.size() - 1).end;

        List<Step> out = new ArrayList<>(minutes);
        for (int i = 0; i < times.length() && i < precip.length(); i++) {
            // The value is the sum of the 15 minutes before its time
            long end = times.getLong(i);
            long start = Math.max(from, end - 15 * MIN);
            if (end <= start || precip.isNull(i)) continue;
            boolean snow = snowfall != null && i < snowfall.length() && !snowfall.isNull(i)
                    ? snowfall.getDouble(i) > 0 : snowNow;
            out.add(new Step(start, end, precip.getDouble(i) * 25.4 * 4, snow));
        }
        return out;
    }

    private static List<Step> parsePirate(String json, boolean snowNow) {
        if (json == null || json.isEmpty()) return Collections.emptyList();
        try {
            JSONObject minutely = new JSONObject(json).optJSONObject("minutely");
            JSONArray data = minutely != null ? minutely.optJSONArray("data") : null;
            if (data == null || data.length() < 15) return Collections.emptyList();
            List<Step> out = new ArrayList<>();
            for (int i = 0; i < data.length(); i++) {
                JSONObject p = data.getJSONObject(i);
                long t = p.getLong("time");
                String type = p.optString("precipType", "");
                boolean snow = type.isEmpty() || "none".equals(type) ? snowNow : "snow".equals(type);
                out.add(new Step(t, t + MIN, p.optDouble("precipIntensity", 0) * 25.4, snow));
            }
            return out;
        } catch (JSONException e) {
            return Collections.emptyList();
        }
    }
}
