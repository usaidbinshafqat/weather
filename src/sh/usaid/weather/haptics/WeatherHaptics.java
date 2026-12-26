/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.haptics;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;

import java.util.Random;

import sh.usaid.weather.core.WmoWeather.SkyMood;

/**
 * Continuous, expressive weather haptics powered by Android's VibrationEffect.Composition
 * primitives (PRIMITIVE_LOW_TICK, PRIMITIVE_TICK, PRIMITIVE_THUD, PRIMITIVE_QUICK_RISE/FALL,
 * PRIMITIVE_SLOW_RISE).
 *
 * Plays ongoing organic textures while viewing a city:
 * - Rain / Drizzle: continuous randomized raindrop patters
 * - Thunderstorm: continuous heavy rain + chaotic, unpredictable thunder cracks & rolling booms
 * - Snow: continuous soft, airy crystalline taps
 * - Wind (>= 10 mph): periodic rising/falling breeze swells
 * - Cloudy / Fog: slow, gentle atmospheric drift pulses
 * - Clear day: subtle warm sunlit breathing swells
 * - Clear night: delicate sporadic star-twinkle micro-ticks
 */
public final class WeatherHaptics {

    private final Context context;
    private final Vibrator vibrator;
    private final Random random = new Random();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean enabled = true;

    private boolean ambientRunning = false;
    private SkyMood ambientMood = SkyMood.CLEAR_NIGHT;
    private double ambientWindMph = 0.0;

    private final Runnable ambientLoop = new Runnable() {
        @Override
        public void run() {
            if (!ambientRunning) return;
            if (!canVibrate()) {
                handler.postDelayed(this, 1200L);
                return;
            }
            long nextDelayMs = playAmbientBeat(ambientMood, ambientWindMph);
            if (ambientRunning) {
                handler.postDelayed(this, nextDelayMs);
            }
        }
    };

    private final Runnable thunderLoop = new Runnable() {
        @Override
        public void run() {
            if (!ambientRunning || ambientMood != SkyMood.STORM) return;
            if (canVibrate()) {
                playThunderRoll();
            }
            // Unpredictable thunder cadence: 2.2s to 5.4s between rolling rumbles
            long nextThunder = 2200L + random.nextInt(3200);
            if (ambientRunning && ambientMood == SkyMood.STORM) {
                handler.postDelayed(this, nextThunder);
            }
        }
    };

    public WeatherHaptics(Context context) {
        this.context = context.getApplicationContext();
        VibratorManager vm = (VibratorManager) this.context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
        this.vibrator = vm != null ? vm.getDefaultVibrator() : null;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) stopAmbient();
    }

    /** Starts continuous ambient weather haptics until stopAmbient() is called (e.g. onPause). */
    public void startAmbient(SkyMood mood, double windMph) {
        this.ambientMood = mood;
        this.ambientWindMph = windMph;
        handler.removeCallbacks(ambientLoop);
        handler.removeCallbacks(thunderLoop);
        if (!enabled) {
            ambientRunning = false;
            return;
        }
        ambientRunning = true;
        handler.postDelayed(ambientLoop, 180L);
        if (mood == SkyMood.STORM) {
            handler.postDelayed(thunderLoop, 850L + random.nextInt(1400));
        }
    }

    /** Immediately stops all ambient haptic loops and cancels any in-flight vibration. */
    public void stopAmbient() {
        ambientRunning = false;
        handler.removeCallbacks(ambientLoop);
        handler.removeCallbacks(thunderLoop);
        if (vibrator != null) {
            try {
                vibrator.cancel();
            } catch (Exception ignored) {
            }
        }
    }

    private boolean canVibrate() {
        if (!enabled || vibrator == null || !vibrator.hasVibrator()) return false;
        try {
            int sys = Settings.System.getInt(context.getContentResolver(),
                    Settings.System.HAPTIC_FEEDBACK_ENABLED, 1);
            return sys != 0;
        } catch (Exception ignored) {
            return true;
        }
    }

    /** Crisp micro-tick for 10-day pill taps, pull-to-refresh threshold, and controls. */
    public void playTick() {
        if (!canVibrate()) return;
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) {
                vibrator.vibrate(VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.45f)
                        .compose());
            } else {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK));
            }
        } catch (Exception ignored) {
        }
    }

    /** Crisp double-tap confirmation when refresh completes or a location is saved. */
    public void playConfirm() {
        if (!canVibrate()) return;
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
                vibrator.vibrate(VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.4f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.68f, 55)
                        .compose());
            } else {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK));
            }
        } catch (Exception ignored) {
        }
    }

    /** One-shot expressive weather signature (used on Hero tap or Settings preview). */
    public void playWeatherSignature(SkyMood mood, double windMph) {
        if (!canVibrate()) return;
        switch (mood) {
            case RAIN_DAY:
            case RAIN_NIGHT:
                playRainPatter(false);
                break;
            case STORM:
                playThunderstorm();
                break;
            case SNOW_DAY:
            case SNOW_NIGHT:
                playSnowFlurry();
                break;
            case CLEAR_DAY:
                if (windMph >= 12.0) playWindGust(windMph);
                else playSunnyPulse();
                break;
            case CLEAR_NIGHT:
                if (windMph >= 12.0) playWindGust(windMph);
                else playStarlightTwinkle();
                break;
            case CLOUDY_DAY:
            case CLOUDY_NIGHT:
            case FOG_DAY:
            case FOG_NIGHT:
            default:
                if (windMph >= 10.0) playWindGust(windMph);
                else playCloudDrift();
                break;
        }
    }

    /** Fires one beat of the continuous weather loop and returns delay until the next beat. */
    private long playAmbientBeat(SkyMood mood, double windMph) {
        switch (mood) {
            case RAIN_DAY:
            case RAIN_NIGHT:
                playRainBurst(false);
                return 320L + random.nextInt(380);
            case STORM:
                playRainBurst(true);
                return 220L + random.nextInt(260);
            case SNOW_DAY:
            case SNOW_NIGHT:
                playSnowDriftBeat();
                return 520L + random.nextInt(540);
            case CLEAR_DAY:
                if (windMph >= 12.0 && random.nextInt(3) != 0) {
                    playWindGust(windMph);
                    return 1700L + random.nextInt(1200);
                }
                playSunnyPulse();
                return 2100L + random.nextInt(1300);
            case CLEAR_NIGHT:
                if (windMph >= 12.0 && random.nextInt(3) == 0) {
                    playWindGust(windMph);
                    return 1900L + random.nextInt(1200);
                }
                playStarlightTwinkle();
                return 1700L + random.nextInt(1400);
            case CLOUDY_DAY:
            case CLOUDY_NIGHT:
            case FOG_DAY:
            case FOG_NIGHT:
            default:
                if (windMph >= 10.0 && random.nextBoolean()) {
                    playWindGust(windMph);
                    return 1600L + random.nextInt(1100);
                }
                playCloudDrift();
                return 1650L + random.nextInt(1150);
        }
    }

    /** Continuous organic raindrop cluster (short 3-5 drop micro-patter that chains seamlessly). */
    private void playRainBurst(boolean heavy) {
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) {
                VibrationEffect.Composition c = VibrationEffect.startComposition();
                int drops = heavy ? (4 + random.nextInt(3)) : (3 + random.nextInt(3));
                for (int i = 0; i < drops; i++) {
                    boolean sharp = heavy ? (random.nextInt(3) == 0) : (random.nextInt(5) == 0);
                    int prim = sharp
                            ? VibrationEffect.Composition.PRIMITIVE_TICK
                            : VibrationEffect.Composition.PRIMITIVE_LOW_TICK;
                    float scale = (heavy ? 0.30f : 0.18f) + random.nextFloat() * (heavy ? 0.36f : 0.26f);
                    int delay = i == 0 ? 0 : (35 + random.nextInt(heavy ? 65 : 95));
                    c.addPrimitive(prim, Math.min(0.75f, scale), delay);
                }
                vibrator.vibrate(c.compose());
            } else {
                long[] timings = heavy
                        ? new long[]{0, 12, 55, 10, 48, 14, 62, 10}
                        : new long[]{0, 10, 85, 9, 72, 11};
                int[] amps = heavy
                        ? new int[]{0, 62, 0, 44, 0, 74, 0, 48}
                        : new int[]{0, 38, 0, 28, 0, 44};
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amps, -1));
            }
        } catch (Exception ignored) {
        }
    }

    /** Longer raindrop patter preview for Settings or single-tap feedback. */
    public void playRainPatter(boolean heavy) {
        if (!canVibrate()) return;
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) {
                VibrationEffect.Composition c = VibrationEffect.startComposition();
                int drops = heavy ? 10 : 8;
                for (int i = 0; i < drops; i++) {
                    int prim = (i % 3 == 0 && heavy)
                            ? VibrationEffect.Composition.PRIMITIVE_TICK
                            : VibrationEffect.Composition.PRIMITIVE_LOW_TICK;
                    float scale = (heavy ? 0.35f : 0.22f) + random.nextFloat() * 0.32f;
                    int delay = i == 0 ? 0 : (45 + random.nextInt(heavy ? 70 : 100));
                    c.addPrimitive(prim, Math.min(0.8f, scale), delay);
                }
                vibrator.vibrate(c.compose());
            } else {
                long[] timings = {0, 12, 80, 10, 65, 14, 95, 10, 75, 12, 85, 10};
                int[] amps = {0, 52, 0, 36, 0, 62, 0, 40, 0, 48, 0, 34};
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amps, -1));
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Unpredictable, expressive thunder rumble — randomly varies between:
     * 0) Sharp lightning crack + booming double thud + fading tail
     * 1) Rolling distant triple rumble that swells and echoes
     * 2) Sudden heavy double boom + crackling rain burst
     */
    public void playThunderRoll() {
        if (!canVibrate()) return;
        int variant = random.nextInt(3);
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD)
                    && supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK)) {
                VibrationEffect.Composition c = VibrationEffect.startComposition();
                if (variant == 0) {
                    // Sharp crack -> heavy boom -> rolling aftershock
                    c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.85f)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.95f, 45)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.72f, 80)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.42f, 115)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.28f, 95);
                } else if (variant == 1) {
                    // Swelling rolling thunder across the sky
                    if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE)
                            && supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL)) {
                        c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.65f)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.90f, 35)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.55f, 90)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.60f, 65)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.34f, 120);
                    } else {
                        c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.55f)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.92f, 75)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.62f, 95)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.35f, 130);
                    }
                } else {
                    // Chaotic double strike + crackle
                    c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.60f)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.88f, 30)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.45f, 45)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f, 60)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.50f, 110)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.30f, 85);
                }
                vibrator.vibrate(c.compose());
            } else {
                long[] timings = variant == 0
                        ? new long[]{0, 22, 45, 110, 55, 85, 70, 60}
                        : new long[]{0, 65, 40, 135, 65, 95, 80, 55};
                int[] amps = variant == 0
                        ? new int[]{0, 200, 0, 235, 0, 155, 0, 85}
                        : new int[]{0, 130, 0, 240, 0, 165, 0, 75};
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amps, -1));
            }
        } catch (Exception ignored) {
        }
    }

    /** Rain burst leading directly into a dramatic thunder roll (preview & Hero tap). */
    public void playThunderstorm() {
        if (!canVibrate()) return;
        playThunderRoll();
    }

    /** Delicate single/double snowflake crystalline beat for continuous snow mode. */
    private void playSnowDriftBeat() {
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) {
                VibrationEffect.Composition c = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.16f + random.nextFloat() * 0.12f);
                if (random.nextBoolean()) {
                    c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                            0.14f + random.nextFloat() * 0.12f, 140 + random.nextInt(150));
                }
                vibrator.vibrate(c.compose());
            } else {
                vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 8, 160, 8}, new int[]{0, 24, 0, 22}, -1));
            }
        } catch (Exception ignored) {
        }
    }

    /** Ultra-soft, slow crystalline taps evoking drifting snowflakes. */
    public void playSnowFlurry() {
        if (!canVibrate()) return;
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) {
                VibrationEffect.Composition c = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.18f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.25f, 165)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.16f, 205)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.23f, 175);
                vibrator.vibrate(c.compose());
            } else {
                long[] timings = {0, 10, 170, 10, 200, 10};
                int[] amps = {0, 28, 0, 34, 0, 26};
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amps, -1));
            }
        } catch (Exception ignored) {
        }
    }

    /** Smooth rising-and-falling breeze pulse scaled by wind speed. */
    public void playWindGust() {
        playWindGust(16.0);
    }

    public void playWindGust(double windMph) {
        if (!canVibrate()) return;
        float strength = (float) Math.max(0.32, Math.min(0.85, windMph / 28.0));
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE)
                    && supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL)) {
                VibrationEffect.Composition c = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, strength)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, strength * 0.78f, 80);
                vibrator.vibrate(c.compose());
            } else {
                int peak = (int) (strength * 140);
                long[] timings = {0, 45, 35, 65, 35, 45};
                int[] amps = {0, peak / 2, peak * 3 / 4, peak, peak * 2 / 3, peak / 3};
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amps, -1));
            }
        } catch (Exception ignored) {
        }
    }

    /** Warm, gentle sunlit breathing swell for clear/sunny skies. */
    public void playSunnyPulse() {
        if (!canVibrate()) return;
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE)) {
                vibrator.vibrate(VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, 0.24f)
                        .compose());
            } else if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) {
                vibrator.vibrate(VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.20f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.26f, 110)
                        .compose());
            } else {
                vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 35, 30, 25}, new int[]{0, 22, 34, 18}, -1));
            }
        } catch (Exception ignored) {
        }
    }

    /** Slow, soft atmospheric cloud/fog drift pulse. */
    public void playCloudDrift() {
        if (!canVibrate()) return;
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE)
                    && supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) {
                vibrator.vibrate(VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, 0.20f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.18f, 130)
                        .compose());
            } else if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) {
                vibrator.vibrate(VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.20f)
                        .compose());
            } else {
                vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 28, 80, 18}, new int[]{0, 26, 0, 20}, -1));
            }
        } catch (Exception ignored) {
        }
    }

    /** Delicate starry micro-twinkle pair for clear night skies. */
    public void playStarlightTwinkle() {
        if (!canVibrate()) return;
        try {
            if (supportsPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) {
                vibrator.vibrate(VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.16f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.22f, 120 + random.nextInt(140))
                        .compose());
            } else {
                vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 8, 130, 8}, new int[]{0, 22, 0, 28}, -1));
            }
        } catch (Exception ignored) {
        }
    }

    private boolean supportsPrimitive(int primitiveId) {
        if (vibrator == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false;
        return vibrator.areAllPrimitivesSupported(primitiveId);
    }
}
