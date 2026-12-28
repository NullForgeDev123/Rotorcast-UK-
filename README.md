# Rotorcast UK 2

[Download the Android APK](https://github.com/NullForgeDev123/Rotorcast-UK-/releases/download/v2.0/Rotorcast-UK-2.0.apk) · [Release and SHA-256 checksum](https://github.com/NullForgeDev123/Rotorcast-UK-/releases/tag/v2.0)

Rotorcast shows seven days of UK weather, opening on tomorrow. Search by town or postcode, or choose **Use my location**. Tap the date or drone to change it, and tap any hour for weather details and the reason behind its rating.

Requires Android 8 or later and an internet connection. Version 2 installs alongside [version 1](https://github.com/NullForgeDev123/Rotorcast-UK-/releases/tag/v1.0) because the first build used a one-off signing key. Look for **Rotorcast UK 2**.

## Weather outlook

The app looks for the longest remaining stretch of full daylight hours with dry weather, precipitation risk below 20%, visibility of at least 5 km, temperatures within the aircraft operating range, no fog or nearby thunderstorm hours and winds within the planning cap. A tie goes to the lower peak gust. Missing data rules an hour out.

| Drone | DJI wind resistance | App planning cap |
| --- | ---: | ---: |
| [DJI Mavic Mini (Mini 1)](https://www.dji.com/mavic-mini/specs) | 8 m/s | 12 mph |
| [DJI Mini 4 Pro](https://www.dji.com/mini-4-pro/specs) | 10.7 m/s | 16 mph |
| [DJI Mini 5 Pro](https://www.dji.com/mini-5-pro/specs) | 12 m/s | 18 mph |
| [DJI Air 3S](https://www.dji.com/air-3s/specs) | 12 m/s | 18 mph |
| [DJI Neo](https://www.dji.com/neo/specs) | 8 m/s | 12 mph |
| [DJI Avata 2](https://www.dji.com/avata-2/specs) | 10.7 m/s | 16 mph |
| Other | Unknown | Weather only |

The caps are planning margins chosen for this app. They apply to estimated wind at 10 m and 80 m and gusts at 10 m. The app rounds wind up to whole mph. Where UK Met Office model data is available, the app uses the higher 10 m wind, gust and precipitation estimates from the two feeds. A difference of 6 mph or more in 10 m wind or gusts rules out an hour. The feeds can share model data.

**Weather guidance only.** Check conditions at the flying site, [Met Office warnings](https://weather.metoffice.gov.uk/warnings-and-advice/uk-warnings), [airspace and temporary restrictions](https://nats-uk.ead-it.com/cms-nats/opencms/en/uas-restriction-zones/) and the [CAA Drone Code](https://www.caa.co.uk/drones/open-category/drone-code/) before every flight.

## Data and privacy

GPS is optional and requested only in the foreground. Only the drone choice is saved. The app sends coordinates rounded to two decimal places and town queries to [Open-Meteo](https://open-meteo.com/). Postcode lookups use [postcodes.io](https://postcodes.io/). Town data comes from [GeoNames](https://www.geonames.org/). Hourly values are processed from [Best Match](https://open-meteo.com/en/docs) and [UK Met Office models](https://open-meteo.com/en/docs/ukmo-api) via Open-Meteo under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

## Development

Use JDK 17, Gradle 8.9 and Android SDK 35. Run `gradle :app:testDebugUnitTest :app:assembleDebug`. The Android workflow also runs a phone smoke test on an emulator.

The release workflow bootstraps version 2.0. Keep the private signing backup out of Git. Any future in-place release must use the same signing key and a higher version code.
