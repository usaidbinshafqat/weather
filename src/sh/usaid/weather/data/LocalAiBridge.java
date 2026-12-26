/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather.data;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import sh.usaid.weather.core.WeatherBriefing;
import sh.usaid.weather.core.WeatherModels.WeatherSnapshot;

/**
 * Connects to the ROM's offline Gemma 4 E2B engine in LeapSummaries (via signature-protected
 * ModelProvider) when installed as a platform-signed ROM app. Gracefully falls back to
 * WeatherBriefing's instant on-device summary on standalone installs or before the model is
 * downloaded.
 */
public final class LocalAiBridge {

    private static final String TAG = "LeapWeatherAI";
    private static final Uri MODEL_PROVIDER = Uri.parse("content://org.lineageos.leapsummaries.model");

    private LocalAiBridge() {}

    public enum ModelStatus {
        READY,
        NOT_DOWNLOADED,
        UNAVAILABLE
    }

    public static final class AiResult {
        public final String text;
        public final String source;
        public final boolean usedGemma;

        public AiResult(String text, String source, boolean usedGemma) {
            this.text = text;
            this.source = source;
            this.usedGemma = usedGemma;
        }
    }

    public static ModelStatus getModelStatus(Context context) {
        try {
            Bundle state = context.getContentResolver().call(MODEL_PROVIDER, "state", null, null);
            if (state == null) return ModelStatus.UNAVAILABLE;
            return state.getBoolean("ready", false)
                    ? ModelStatus.READY
                    : ModelStatus.NOT_DOWNLOADED;
        } catch (SecurityException | IllegalArgumentException e) {
            return ModelStatus.UNAVAILABLE;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to query LeapSummaries model status", t);
            return ModelStatus.UNAVAILABLE;
        }
    }

    public static AiResult generateWeatherReport(
            Context context, String cityName, WeatherSnapshot snapshot,
            boolean metric, String style) {
        String fallback = WeatherBriefing.buildInstantSummary(snapshot, metric, style);
        if (getModelStatus(context) != ModelStatus.READY) {
            return new AiResult(fallback, "", false);
        }

        try {
            String prompt = WeatherBriefing.buildPrompt(cityName, snapshot, metric, style);
            Bundle extras = new Bundle();
            extras.putString("instructions", WeatherBriefing.INSTRUCTIONS);
            extras.putString("prompt", prompt);
            extras.putInt("max_tokens", 96);

            Bundle res = context.getContentResolver().call(MODEL_PROVIDER, "generate", null, extras);
            if (res != null) {
                String cleaned = WeatherBriefing.cleanModelOutput(res.getString("text"));
                if (cleaned != null) {
                    String tier = res.getString("tier", "balanced");
                    String modelName = "quick".equals(tier) ? "Qwen 2.5"
                            : ("thorough".equals(tier) ? "Gemma 4 E4B" : "Gemma 4 E2B");
                    return new AiResult(cleaned, modelName, true);
                }
            }
        } catch (SecurityException | IllegalArgumentException e) {
            Log.i(TAG, "Local LLM bridge unavailable, using instant summary: " + e.getMessage());
        } catch (Throwable t) {
            Log.w(TAG, "Local LLM generation failed, using instant summary", t);
        }
        return new AiResult(fallback, "", false);
    }

    /** Opens LeapSummariesSetup so the user can download Gemma 4 E2B directly if not yet downloaded. */
    public static boolean openModelSetup(Context context) {
        try {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(
                    "org.lineageos.leapsummaries.setup",
                    "org.lineageos.leapsummaries.setup.SetupActivity"));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
