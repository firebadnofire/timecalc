# TimeCalc

TimeCalc is an offline Android calculator for dates, times, and durations, developed by Archuserorg. Its application ID is `org.archuser.timecalc` and it requires Android 8.0 (API 26) or later.

<p>
  <a href="https://archuser.org/timecalc.apk">
    <img src="readme-assets/badge_obtainium.png" alt="Get it on Obtainium" width="188" height="56" valign="middle">
  </a>
  <a href="https://github.com/firebadnofire/timecalc/releases">
    <img src="readme-assets/badge-apk.png" alt="Download APK" width="145" height="56" valign="middle">
  </a>
</p>


- **Date** adds or subtracts calendar years, months, weeks, and days.
- **Time** works with hours, minutes, and seconds, and shows how many days earlier or later the result falls.
- **Date & time** combines calendar and elapsed-time operations in the system time zone.

Choose **Dynamic** to calculate from the system clock or **Static** to pick a starting point. Add operations in the order you want them applied. Tap the sign to switch between adding and subtracting, or tap the unit to change it. The result updates as you edit. The copy icon copies the formatted result.

<details>
<summary>Screenshots</summary>

| Date | Time | Date & time |
| --- | --- | --- |
| <img src="readme-assets/date.png" alt="Date mode adds 14 days to December 22, 2026, yielding January 5, 2027" width="230"> | <img src="readme-assets/time.png" alt="Time mode adds nine hours to an evening start and shows the result one day later" width="230"> | <img src="readme-assets/date-and-time.png" alt="Date and time mode adds two calendar days and subtracts three hours" width="230"> |

</details>

## Build and install

Open this directory in Android Studio with JDK 25, Android SDK Platform 37.2, and Android SDK Build Tools 36.0.0. The repository uses the Gradle 9.6 wrapper and Android Gradle Plugin 9.5.3. The app targets API 37. On Windows, use `.\gradlew.bat` in place of `bash ./gradlew`.

```sh
bash ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

An unsigned local release build uses `bash ./gradlew :app:assembleRelease :app:lintRelease`. See [the Forgejo workflow guide](.forgejo/docs/android.md) for signing, artifacts, and release setup.

## Architecture

The single activity renders Jetpack Compose with Material 3 and collects a ViewModel's `StateFlow` while started. The activity samples the clock on second boundaries in the foreground and refreshes immediately on return. A small local SharedPreferences record stores the selected mode, each mode's starting point, and its operation list. The app uses no network permissions or background services.

The pure Kotlin calculation engine accepts a `Clock` and a zone provider. JVM tests exercise the engine without Android, including fixed-clock and daylight saving scenarios. AndroidX Activity and Lifecycle provide the host and lifecycle integration. The Compose BOM aligns the UI libraries.

## Calculation semantics

- Operations run in displayed order. Each operation takes a nonnegative whole number and its own sign. An unfinished, invalid, or out-of-range step suspends the result until it is corrected.
- Calendar arithmetic uses `java.time` date-based units. January 31 plus one month yields the last day of February. Adding a year to February 29 clamps to February 28 in a non-leap year.
- In Date & time mode, calendar operations use local dates and times. Hours, minutes, and seconds advance the underlying instant. Across a spring DST transition, one calendar day and 24 elapsed hours can differ by an hour.
- In an overlap, a newly picked Date & time starts at the earlier offset. Freezing a dynamic starting point preserves its offset when valid. A picked time in a DST gap resolves forward by the gap. Static values retain their local date and time when the system zone changes.
- Time mode uses 24-hour day boundaries independently of DST, preserving the signed day offset through each step. Time display uses the system's 12-hour or 24-hour preference. Dates, times, and day counts use the system locale. The initial interface copy ships in English.

## License

Copyright © 2026 Archuserorg. TimeCalc is licensed under the [GNU General Public License, version 3 or later](LICENSE).
