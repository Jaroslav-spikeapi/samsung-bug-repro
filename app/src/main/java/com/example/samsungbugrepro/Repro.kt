package com.example.samsungbugrepro

import android.app.Activity
import android.util.Log
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.error.HealthDataException
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.AggregateRequest
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.LocalTimeFilter
import com.samsung.android.sdk.health.data.request.LocalTimeGroup
import com.samsung.android.sdk.health.data.request.LocalTimeGroupUnit
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

const val TAG = "SHDRepro"

/**
 * Exact range that triggered the original crash on the user's device.
 *
 * In Europe/Berlin this range crosses the DST spring-forward boundary
 * (2026-03-29 02:00 -> 03:00) and contains a 15-minute aggregation bucket
 * [02:45 CET, 03:00 CEST) which collapses to an inverted instant range
 * [01:45Z, 01:00Z) inside the Samsung platform — that is what trips
 * the internal "End time can not be less than start time" check.
 */
private val START_LDT: LocalDateTime = LocalDateTime.of(2026, 3, 26, 0, 0)
private val END_LDT: LocalDateTime = LocalDateTime.of(2026, 4, 2, 0, 0)

private val REQUIRED_PERMISSIONS: Set<Permission> = setOf(
    Permission.of(DataTypes.STEPS, AccessType.READ),
    Permission.of(DataTypes.ACTIVITY_SUMMARY, AccessType.READ),
)

class Repro(activity: Activity) {

    private val store: HealthDataStore = HealthDataService.getStore(activity)
    private val activity = activity

    suspend fun environmentInfo(log: (String) -> Unit) {
        log("device default TZ = ${TimeZone.getDefault().id}")
        log("ZoneId.systemDefault = ${ZoneId.systemDefault()}")
        log("range = $START_LDT .. $END_LDT (LocalDateTime, no zone)")
        try {
            val granted = store.getGrantedPermissions(REQUIRED_PERMISSIONS)
                .map { "${it.dataType.name}/${it.accessType.name}" }
            log("granted permissions: $granted")
        } catch (e: HealthDataException) {
            log("getGrantedPermissions failed: ${e.errorCode} ${e.message}")
        }
    }

    suspend fun requestPermissions(log: (String) -> Unit) {
        try {
            val granted = store.getGrantedPermissions(REQUIRED_PERMISSIONS)
            val missing = REQUIRED_PERMISSIONS - granted
            if (missing.isEmpty()) {
                log("all permissions already granted")
                return
            }
            log("requesting: ${missing.map { it.dataType.name }}")
            val result = store.requestPermissions(missing, activity)
            log("after request, granted: ${result.map { it.dataType.name }}")
        } catch (e: HealthDataException) {
            log("requestPermissions failed: ${e.errorCode} ${e.message}")
        } catch (e: Exception) {
            log("requestPermissions unexpected error: ${e.javaClass.simpleName} ${e.message}")
        }
    }

    suspend fun runScenarios(log: (String) -> Unit) {
        log("---- All ActivitySummaryType.* aggregations with MINUTELY/15 ----")
        runOne(
            label = "ActivitySummaryType.TOTAL_DISTANCE",
            type = DataType.ActivitySummaryType.TOTAL_DISTANCE,
            unit = LocalTimeGroupUnit.MINUTELY,
            multiplier = 15,
            log = log,
        )
        runOne(
            label = "ActivitySummaryType.TOTAL_CALORIES_BURNED",
            type = DataType.ActivitySummaryType.TOTAL_CALORIES_BURNED,
            unit = LocalTimeGroupUnit.MINUTELY,
            multiplier = 15,
            log = log,
        )
        runOne(
            label = "ActivitySummaryType.TOTAL_ACTIVE_CALORIES_BURNED",
            type = DataType.ActivitySummaryType.TOTAL_ACTIVE_CALORIES_BURNED,
            unit = LocalTimeGroupUnit.MINUTELY,
            multiplier = 15,
            log = log,
        )
        runOne(
            label = "ActivitySummaryType.TOTAL_ACTIVE_TIME",
            type = DataType.ActivitySummaryType.TOTAL_ACTIVE_TIME,
            unit = LocalTimeGroupUnit.MINUTELY,
            multiplier = 15,
            log = log,
        )

        log("---- Controls ----")
        runOne(
            label = "StepsType.TOTAL @ MINUTELY/15 (control – different DataType)",
            type = DataType.StepsType.TOTAL,
            unit = LocalTimeGroupUnit.MINUTELY,
            multiplier = 15,
            log = log,
        )
        runOne(
            label = "ActivitySummaryType.TOTAL_CALORIES_BURNED @ HOURLY/1 (control – coarser group)",
            type = DataType.ActivitySummaryType.TOTAL_CALORIES_BURNED,
            unit = LocalTimeGroupUnit.HOURLY,
            multiplier = 1,
            log = log,
        )
    }

    private suspend fun <T : Any> runOne(
        label: String,
        type: com.samsung.android.sdk.health.data.data.AggregateOperation<T, AggregateRequest.LocalTimeBuilder<T>>,
        unit: LocalTimeGroupUnit,
        multiplier: Int,
        log: (String) -> Unit,
    ) {
        val filter = LocalTimeFilter.of(
            START_LDT,
            END_LDT,
            /* isInclusiveStart = */ true,
            /* isInclusiveEnd = */ false,
        )
        val request: AggregateRequest<T> = type.requestBuilder
            .setLocalTimeFilterWithGroup(filter, LocalTimeGroup.of(unit, multiplier))
            .build()
        log("→ $label, group=$unit/$multiplier")
        try {
            val response = store.aggregateData(request)
            log("  ✔ SUCCESS, ${response.dataList.size} buckets")
            Log.i(TAG, "$label SUCCESS, ${response.dataList.size} buckets")
        } catch (e: HealthDataException) {
            log("  ✘ FAILED ${e.javaClass.simpleName} code=${e.errorCode} message=${e.message}")
            Log.e(TAG, "$label FAILED", e)
        } catch (e: Exception) {
            log("  ✘ FAILED ${e.javaClass.simpleName} message=${e.message}")
            Log.e(TAG, "$label FAILED (non-HDX)", e)
        }
    }
}

/**
 * Convenience instant version of the same range for callers that want to mimic
 * the original code path (Instant produced by chunk calculator -> atZone -> LocalDateTime).
 */
@Suppress("unused")
fun rangeAsInstants(zone: ZoneId): Pair<Instant, Instant> {
    val start = START_LDT.atZone(zone).toInstant()
    val end = END_LDT.atZone(zone).toInstant()
    return start to end
}
