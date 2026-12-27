# Weather

An open-source, zero-dependency, Pixel Weather-inspired Android weather app built with pure Android SDK views — no trackers, no ads, and no required API keys.

## Features

- **Zero-key global weather & maps:** Powered by [Open-Meteo](https://open-meteo.com/) (NOAA HRRR 3 km 15-min + ECMWF 10-day + US EPA Air Quality + Pollen + Global Geocoding), official [NOAA NWS](https://www.weather.gov/documentation/services-web-api) severe alerts, zero-key Esri street maps (with OpenStreetMap fallback), and [RainViewer](https://www.rainviewer.com/) live precipitation radar.
- **Optional 1-minute precipitation nowcast:** Paste a free [Pirate Weather](https://pirateweather.net/) API key (10,000 free calls/month) in Settings only if you want 1-minute precipitation timing instead of the default 15-minute NOAA HRRR intervals.
- **Material 3 Expressive UI & Graphics:** Adaptive Day/Night sky themes, animated twinkling stars, drifting clouds, rain streaks, lightning flashes, swaying snow, native Android Material Symbols vector icons, adaptive + monochrome themed launcher icon, adjustable text size, native pull-to-refresh, and custom Canvas geometric bento cards.
- **Continuous Organic Weather Haptics:** Android `VibrationEffect.Composition` haptic textures that run continuously for rain, lightning-synced rolling thunder, snow flurries, wind gusts, sunny swells, cloudy drift, and clear-night starlight.
- **Rain, Snow & Morning Notifications:** Proactive precipitation alerts and morning forecast notifications.
- **Live Animated Radar:** Full-screen interactive dark/light radar with RainViewer past-2h + forecast frames, play/pause, timeline scrubber, pan/zoom, and smooth over-zooming.
- **5 Material You Home-Screen Widgets:** Weather & Report (4×2), Compact Weather Pill (2×2), Hourly Forecast (4×2), 5-Day Forecast (4×3), and Transparent At-a-Glance Minimal (4×1).
- **Private On-Device Weather Reports:** Instant local summaries on any Android 13+ phone, and optional shared offline LLM summaries (Gemma 4 / Qwen 2.5) when built into a compatible ROM.

## Download

Grab the latest APK from the [Releases](https://github.com/usaidbinshafqat/weather/releases) page. Requires Android 13 (API 33) or newer.

## Building from Source

Zero Gradle or Maven dependencies — builds in ~10 seconds using only JDK 17+ and the Android SDK (`aapt2`, `javac`, `d8`, `zipalign`, `apksigner`):

```bash
./build-apk.sh
```

Outputs a signed APK under `build/Weather-*.apk`.

## License

Apache License 2.0 — see [LICENSE](LICENSE).
