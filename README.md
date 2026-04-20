# Samsung Health Data SDK 1.1.0 — DST aggregation bug repro

Standalone Android project that reproduces the following platform error:

```
com.samsung.android.sdk.health.data.error.PlatformInternalException:
    9003: 1001: End time can not be less than start time
```

emitted from `HealthDataStore.aggregateData()` for `DataType.ActivitySummaryType.*`
when the requested `LocalTimeFilter` range crosses a DST spring-forward
transition and the `LocalTimeGroup` granularity is `MINUTELY/15`.

## Environment

- Samsung Health Data SDK: **1.1.0** (`samsung-health-data-api-1.1.0.aar` is
  bundled in `app/libs/`)
- Samsung Health app: requires 6.30.2 or later (per Samsung release notes)
- minSdk: 29, compileSdk/targetSdk: 35
- Tested device timezones: **Europe/Vilnius** and **Europe/Berlin** (any zone
  that observes the 2026-03-29 spring-forward transition will reproduce)

The SDK AAR is included in the project so no extra repository configuration is
required to build.

## How to build / run

1. Open the `samsung-bug-repro/` folder in Android Studio (or run from CLI).
2. Plug in a Samsung device with Samsung Health installed and signed in.
3. Set the device system timezone to a zone that observes DST on 2026-03-29
   (e.g. **Europe/Vilnius** or **Europe/Berlin**).
4. Build & install: `./gradlew :app:installDebug`
5. Launch the app, tap **Request permissions**, grant *Steps* and
   *Activity summary*.
6. Tap **Run repro**.

The app prints the result of every scenario both on screen and to logcat with
tag `SHDRepro`.

## What the app does

For the fixed local-time range
`[2026-03-26T00:00, 2026-04-02T00:00)` (which contains the DST spring-forward
transition on 2026-03-29) the app builds the same kind of aggregation request
that the production code builds:

```kotlin
val filter = LocalTimeFilter.of(
    LocalDateTime.of(2026, 3, 26, 0, 0),
    LocalDateTime.of(2026, 4, 2, 0, 0),
    /* isInclusiveStart = */ true,
    /* isInclusiveEnd = */ false,
)
val request = DataType.ActivitySummaryType.TOTAL_CALORIES_BURNED.requestBuilder
    .setLocalTimeFilterWithGroup(filter, LocalTimeGroup.of(LocalTimeGroupUnit.MINUTELY, 15))
    .build()
healthDataStore.aggregateData(request) // → PlatformInternalException 9003: 1001
```

It runs the request for every `ActivitySummaryType.*` aggregation plus two
controls.

### Observed result on a Samsung device, timezone `Europe/Vilnius`, Samsung Health Data SDK 1.1.0

| # | DataType                                          | Group         | Result                                                        |
| - | ------------------------------------------------- | ------------- | ------------------------------------------------------------- |
| 1 | `ActivitySummaryType.TOTAL_DISTANCE`              | `MINUTELY/15` | succeeds (4 buckets)                                          |
| 2 | `ActivitySummaryType.TOTAL_CALORIES_BURNED`       | `MINUTELY/15` | **fails** `PlatformInternalException 9003: 1001 "End time can not be less than start time"` |
| 3 | `ActivitySummaryType.TOTAL_ACTIVE_CALORIES_BURNED`| `MINUTELY/15` | succeeds (4 buckets)                                          |
| 4 | `ActivitySummaryType.TOTAL_ACTIVE_TIME`           | `MINUTELY/15` | (run on your device — please report)                          |
| 5 | `StepsType.TOTAL`                                 | `MINUTELY/15` | succeeds (4 buckets)                                          |
| 6 | `ActivitySummaryType.TOTAL_CALORIES_BURNED`       | `HOURLY/1`    | succeeds (workaround)                                         |

So the same range fails for `TOTAL_CALORIES_BURNED` while succeeding for
`TOTAL_DISTANCE` and `TOTAL_ACTIVE_CALORIES_BURNED`. Switching only the
`LocalTimeGroup` to `HOURLY/1` makes the failing call succeed, which suggests
the platform's sub-bucketing is sensitive both to the chosen aggregation field
and to the DST-collapsed `MINUTELY` buckets.

## Why we believe this is a platform bug

The `LocalTimeFilter` we pass is well-formed: `start (2026-03-26T00:00) <
end (2026-04-02T00:00)` and `LocalTimeFilter.of(...)` itself accepts it without
throwing. The `9003: 1001 "End time can not be less than start time"` error is
raised **inside** the platform after our well-formed request reaches it.

Our hypothesis is that during sub-bucketing the platform converts each
`MINUTELY/15` bucket from local time to instants in the device timezone. The
bucket `[02:45 CET, 03:00 CEST)` on 2026-03-29 collapses (because of the DST
spring-forward at 02:00→03:00) to the inverted instant range `[01:45Z, 01:00Z)`,
which then trips the platform's internal start ≤ end check.

This matches the observation that:
- Switching the granularity to `HOURLY/1` makes the error disappear, because
  the gap collapses to a 0-duration bucket instead of inverting.
- `StepsType.TOTAL` does not appear to be sub-bucketed the same way and does
  not fail.
- The error never surfaces for date ranges that do not cross a DST transition.
- Within `ActivitySummaryType.*` only some aggregations fail, which is
  consistent with the failure depending on which sub-buckets actually contain
  any data on the device (the inverted DST bucket only trips the check when
  the platform has to materialize it).

## Workaround we've adopted in our SDK

Until the platform handles DST gaps for `MINUTELY` aggregations of
`ActivitySummaryType.*`, we detect ranges that cross a `ZoneId.rules`
transition and downgrade the group to `HOURLY/1` for those ranges only.
