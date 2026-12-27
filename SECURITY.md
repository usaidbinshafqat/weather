# Security Policy

## Reporting a Vulnerability

If you discover a security or privacy issue in **Weather**, please do not open a public issue with exploit details.

Instead, report it privately via GitHub's **Security → Advisories → Report a vulnerability** page on this repository (`usaidbinshafqat/weather`).

Please include:
- A clear description of the issue and affected component
- Steps to reproduce (or a minimal proof of concept)
- Android version and device model, if relevant

## Privacy & Permissions Scope

- Weather contains no trackers, analytics SDKs, or ads.
- Network requests are limited to Open-Meteo, NOAA NWS, BigDataCloud (fallback reverse geocode), Esri / OpenStreetMap tiles, RainViewer radar, and optional user-configured Pirate Weather.
- Location is only accessed when explicitly granted by the user.
