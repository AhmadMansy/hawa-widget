# Hawa: Egypt air quality + weather widget (Android)

- Category M3, native exception: a home-screen widget must be native, so Kotlin + platform APIs, no runtime libraries.
- AQI: IQAir AirVisual `nearest_city` (free Community key, typed in the app, stored on the phone only; never commit a key). Stations over 60 km away are rejected.
- Temperature, hourly AQI forecast and the no-key fallback AQI ("Estimate"): Open-Meteo.
- `Renderer.kt` draws every widget size and the app's hero picture. `Data.kt` fetches, caches and parses. `AirWidget.kt` is the provider and the hourly job.
- `CITIES` and the `cities` string arrays share an index: only append.
- Test: `./gradlew testDebugUnitTest` (pictures go to `app/build/shots`; `HAWA_LIVE=1` adds the real network test).
- Build: `./gradlew assembleRelease`, signed with this PC's debug key (sideload only, not for Play).
