# Hawa · هوا

An Android home-screen widget for air quality and weather in Egypt. The sky follows the time of day, and haze covers the pyramids as the air gets worse.

<p>
  <img src="docs/en-tall-dusk.png" width="344" alt="Tall widget at dusk: AQI gauge, temperature and a 24-hour air quality forecast">
  <img src="docs/en-small.png" width="160" alt="Small widget: AQI, level and temperature">
</p>
<p>
  <img src="docs/en-wide-day.png" width="344" alt="Wide widget by day, unhealthy air">
  <img src="docs/en-wide-night-good.png" width="344" alt="Wide widget at night, good air">
</p>
<p>
  <img src="docs/ar-wide-day.png" width="344" alt="Wide widget in Arabic, right to left">
  <img src="docs/en-strip.png" width="344" alt="One-row strip widget">
</p>

<sub>Rendered with sample data.</sub>

## Features

- US AQI on a colour gauge, with its level and a short tip
- Temperature, feels-like, today's high and low, humidity
- Hourly air quality forecast for the next 24 hours, with the cleanest time to go out (tall sizes)
- Resizable, from a one-row strip to a tall panel
- 21 Egyptian cities; no location permission
- Arabic and English, following the phone's language
- No ads, accounts, analytics or runtime libraries

## Setup

Needs Android 8.0 or later.

1. Build and install the app (below), then open it.
2. Tap **Get a free key**, sign in to IQAir and create a Community key.
3. Paste the key and tap **Save key**.
4. Tap **Add to Home screen**.

Without a key, or when IQAir has no station within 60 km, the AQI is an Open-Meteo model estimate and is labelled "Estimate".

If hourly updates stop, turn off battery restrictions for Hawa.

## Build

Needs JDK 17 or later and the Android SDK (platform 36).

```sh
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest   # tests; pictures of every size go to app/build/shots
```

The release build is signed with your local debug key, for sideloading only.

## Privacy

Your IQAir key is stored only on the phone and sent only to IQAir. The app sends the chosen city's coordinates to IQAir and Open-Meteo, and nothing else about you.

## Data

- Air quality: [IQAir AirVisual API](https://www.iqair.com/air-pollution-data-api)
- Weather, forecast and estimates: [Open-Meteo](https://open-meteo.com/) (CC BY 4.0)

This project is not affiliated with or endorsed by IQAir or Open-Meteo. Their own terms apply to their data. The tips are general information, not medical advice.

## License

[MIT-NC](LICENSE): the MIT terms, for non-commercial use only. For commercial use, ask first. The Alexandria font is under the [SIL Open Font License 1.1](FONT-LICENSE-OFL.txt).
