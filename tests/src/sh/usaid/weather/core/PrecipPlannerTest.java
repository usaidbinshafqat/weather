/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.core;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongFunction;

import sh.usaid.weather.core.PrecipPlanner.Event;
import sh.usaid.weather.core.PrecipPlanner.State;
import sh.usaid.weather.core.PrecipPlanner.Step;
import sh.usaid.weather.core.PrecipPlanner.Type;

/** Plays afternoons of weather with a check every 15 minutes. Runs on the host JVM, without JUnit. */
public final class PrecipPlannerTest {

    private static final long T0 = 1_800_000_000L;
    private static final LongFunction<String> CLOCK = s -> "+" + (s - T0) / 60;

    /** What it does at a minute: 0 dry, + rain, - snow (mm per hour). */
    private interface Sky {
        double at(long minute);
    }

    public static void main(String[] args) throws Exception {
        // Dry until 100, rain until 220
        expect(play(m -> m >= 100 && m < 220 ? 2 : 0, false, 0, 400, 15),
                "60 START 100-220", "195 STOP 220");
        // The same rain says nothing to the snow switch, and the other way round
        expect(play(m -> m >= 100 && m < 220 ? 2 : 0, true, 0, 400, 15));
        expect(play(m -> m >= 100 && m < 220 ? -2 : 0, false, 0, 400, 15));
        expect(play(m -> m >= 100 && m < 220 ? -2 : 0, true, 0, 400, 15),
                "60 START 100-220", "195 STOP 220");
        // A short shower gets one notification that has both times
        expect(play(m -> m >= 100 && m < 120 ? 2 : 0, false, 0, 400, 15), "60 START 100-120");
        // A 15 minute break is the same rain
        expect(play(m -> m >= 100 && m < 220 && (m < 150 || m >= 165) ? 2 : 0, false, 0, 400, 15),
                "60 START 100-220", "195 STOP 220");
        // Drizzle stays quiet, light snow doesn't
        expect(play(m -> m >= 100 && m < 220 ? 0.2 : 0, false, 0, 400, 15));
        expect(play(m -> m >= 100 && m < 220 ? -0.2 : 0, true, 0, 400, 15),
                "60 START 100-220", "195 STOP 220");
        // Rain that is already falling at the first check is no news, but its end is
        expect(play(m -> m < 100 ? 2 : 0, false, 0, 400, 15), "75 STOP 100");
        // Two hours without a check: no late "has stopped"
        expect(play(m -> m >= 100 && m < 220 ? 2 : 0, false, 0, 400, 150), "300 none");
        // Rain turns to snow
        Sky turn = m -> m >= 100 && m < 180 ? 2 : m >= 180 && m < 300 ? -2 : 0;
        expect(play(turn, false, 0, 500, 15), "60 START 100-180", "150 STOP 180");
        expect(play(turn, true, 0, 500, 15), "135 START 180-300", "270 STOP 300");

        testForecastChanges();
        testStateSurvives();
        testParse();
        testWords();
        System.out.println("ALL PrecipPlanner tests PASSED");
    }

    private static void testForecastChanges() {
        // Announced, then the forecast drops it: the notification goes away, and no new one for an hour
        State st = new State();
        Sky rain = m -> m >= 40 ? 2 : 0;
        Sky dry = m -> 0;
        check(Type.START, PrecipPlanner.check(steps(rain, 0), false, st, T0));
        check(Type.CANCEL, PrecipPlanner.check(steps(dry, 15), false, st, T0 + 15 * 60));
        check(null, PrecipPlanner.check(steps(rain, 30), false, st, T0 + 30 * 60));
        // But if it really rains after all, say so
        check(Type.START, PrecipPlanner.check(steps(rain, 45), false, st, T0 + 45 * 60));

        // "Stopping" was announced, then it goes on for two more hours: the new end is announced too
        st = new State();
        check(null, PrecipPlanner.check(steps(m -> m < 60 ? 2 : 0, 0), false, st, T0));
        check(Type.STOP, PrecipPlanner.check(steps(m -> m < 60 ? 2 : 0, 45), false, st, T0 + 45 * 60));
        Sky longer = m -> m < 180 ? 2 : 0;
        check(null, PrecipPlanner.check(steps(longer, 60), false, st, T0 + 60 * 60));
        check(Type.STOP, PrecipPlanner.check(steps(longer, 150), false, st, T0 + 150 * 60));

        // It ends without warning
        st = new State();
        check(null, PrecipPlanner.check(steps(m -> 2, 0), false, st, T0));
        Event e = PrecipPlanner.check(steps(dry, 15), false, st, T0 + 15 * 60);
        check(Type.STOP, e);
        equal("Rain has stopped", AlertText.precipTitle(e, false, T0 + 15 * 60, CLOCK));

        // No forecast is not a dry forecast
        st = new State();
        check(Type.START, PrecipPlanner.check(steps(rain, 0), false, st, T0));
        check(null, PrecipPlanner.check(new ArrayList<>(), false, st, T0 + 15 * 60));
    }

    private static void testStateSurvives() {
        State st = new State();
        PrecipPlanner.check(steps(m -> m >= 40 ? 2 : 0, 0), false, st, T0);
        equal(st.save(), State.load(st.save()).save());
        equal(new State().save(), State.load("broken").save());
        equal(new State().save(), State.load(null).save());
    }

    private static void testParse() throws Exception {
        String om = "{\"current\":{\"weather_code\":0},\"minutely_15\":{"
                + "\"time\":[" + T0 + "," + (T0 + 900) + "," + (T0 + 1800) + "],"
                + "\"precipitation\":[0.0,0.02,null],\"snowfall\":[0.0,0.2,0.0]}}";
        List<Step> steps = PrecipPlanner.parse(om, null);
        equal(2, steps.size());
        equal(T0, steps.get(1).start);
        equal(T0 + 900, steps.get(1).end);
        equal(true, steps.get(1).snow);
        equal(203, (int) Math.round(steps.get(1).mmPerHr * 100));

        StringBuilder minutes = new StringBuilder("{\"minutely\":{\"data\":[");
        for (int i = 0; i < 20; i++) {
            minutes.append(i == 0 ? "" : ",").append("{\"time\":").append(T0 + i * 60)
                    .append(",\"precipIntensity\":0.1,\"precipType\":\"rain\"}");
        }
        steps = PrecipPlanner.parse(om, minutes + "]}}");
        equal(20, steps.size());
        equal(false, steps.get(0).snow);
        equal(2, PrecipPlanner.parse(om, "not json").size());
    }

    private static void testWords() {
        State st = new State();
        Event e = PrecipPlanner.check(steps(m -> m >= 40 && m < 100 ? 9 : 0, 0), false, st, T0);
        equal("Heavy rain starting around +40", AlertText.precipTitle(e, false, T0, CLOCK));
        equal("Until about +100", AlertText.precipText(e, false, CLOCK));
    }

    private static List<String> play(Sky sky, boolean snow, int from, int to, int every) {
        List<String> said = new ArrayList<>();
        State st = new State();
        for (int m = from; m <= to; m += every) {
            Event e = PrecipPlanner.check(steps(sky, m), snow, st, T0 + m * 60L);
            if (e == null) continue;
            said.add(m + " " + e.type + " " + (e.at - T0) / 60
                    + (e.type == Type.START && e.next != 0 ? "-" + (e.next - T0) / 60 : ""));
        }
        return said;
    }

    /** Five-minute steps for the next three hours. */
    private static List<Step> steps(Sky sky, long minute) {
        List<Step> out = new ArrayList<>();
        for (long m = minute; m < minute + 180; m += 5) {
            double v = sky.at(m);
            out.add(new Step(T0 + m * 60, T0 + (m + 5) * 60, Math.abs(v), v < 0));
        }
        return out;
    }

    private static void expect(List<String> got, String... want) {
        if (want.length == 1 && want[0].endsWith("none")) want = new String[0];
        equal(List.of(want).toString(), got.toString());
    }

    private static void check(Type want, Event got) {
        equal(want, got == null ? null : got.type);
    }

    private static void equal(Object want, Object got) {
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            throw new AssertionError("expected " + want + ", got " + got);
        }
    }
}
