package gdn.stieglitz.gymsync.ui

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import gdn.stieglitz.gymsync.R
import gdn.stieglitz.gymsync.data.AuthExpiredException
import gdn.stieglitz.gymsync.data.Issue
import gdn.stieglitz.gymsync.data.IssueKind
import gdn.stieglitz.gymsync.data.LanistaException
import gdn.stieglitz.gymsync.data.MfaRequiredException
import gdn.stieglitz.gymsync.data.LedgerMetric
import gdn.stieglitz.gymsync.data.MetricKind
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.SourceReport
import gdn.stieglitz.gymsync.data.SyncCounts
import gdn.stieglitz.gymsync.data.SyncOutcome
import gdn.stieglitz.gymsync.data.SyncReport
import gdn.stieglitz.gymsync.sync.Mapper
import gdn.stieglitz.gymsync.sync.NotLoggedInException
import java.io.IOException

/*
 * Turns the codes stored in the ledger and the sync report into text in the current UI language.
 * Nothing user-visible is stored as text, so switching the system language changes every screen.
 */

@StringRes
fun segmentLabelRes(type: Int): Int? = when (type) {
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_BENCH_PRESS -> R.string.seg_bench_press
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_SQUAT -> R.string.seg_squat
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_DEADLIFT -> R.string.seg_deadlift
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_LAT_PULL_DOWN -> R.string.seg_lat_pull_down
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_SHOULDER_PRESS -> R.string.seg_shoulder_press
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_PRESS -> R.string.seg_leg_press
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_CURL -> R.string.seg_leg_curl
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_EXTENSION -> R.string.seg_leg_extension
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_LUNGE -> R.string.seg_lunge
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_CRUNCH -> R.string.seg_crunch
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_PLANK -> R.string.seg_plank
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_BACK_EXTENSION -> R.string.seg_back_extension
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_HIP_THRUST -> R.string.seg_hip_thrust
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_PULL_UP -> R.string.seg_pull_up
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_LATERAL_RAISE -> R.string.seg_lateral_raise
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING -> R.string.seg_weightlifting
    // The app never writes UNKNOWN: 0 means the ledger entry is from version 0.1, which stored
    // the type as text. Health Connect has the real type; the next rewrite of the day restores it.
    ExerciseSegment.EXERCISE_SEGMENT_TYPE_UNKNOWN -> R.string.seg_not_recorded
    else -> null
}

@Composable
fun segmentLabel(type: Int): String = segmentLabelRes(type)?.let { stringResource(it) } ?: stringResource(R.string.type_n, type)

@Composable
fun exerciseTypeLabel(type: Int): String = when (type) {
    ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> stringResource(R.string.type_strength)
    ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> stringResource(R.string.type_bike)
    ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> stringResource(R.string.type_treadmill)
    ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE -> stringResource(R.string.type_stairs)
    ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> stringResource(R.string.type_elliptical)
    ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> stringResource(R.string.type_rower)
    ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT -> stringResource(R.string.type_other)
    else -> stringResource(R.string.type_n, type)
}

/** null for values that only have the name the machine gives them. */
@StringRes
fun metricLabel(kind: MetricKind): Int? = when (kind) {
    MetricKind.POWER -> R.string.metric_power
    MetricKind.HEART_RATE -> R.string.metric_heart_rate
    MetricKind.CADENCE -> R.string.metric_cadence
    MetricKind.SPEED -> R.string.metric_speed
    MetricKind.GRADE -> R.string.metric_grade
    MetricKind.LEVEL -> R.string.metric_level
    MetricKind.ASCENT -> R.string.metric_ascent
    MetricKind.FLOORS -> R.string.metric_floors
    MetricKind.ENERGY -> R.string.metric_energy
    MetricKind.MOVES -> R.string.metric_moves
    MetricKind.OTHER -> null
}

/** As precise as people read such a value: averages come with many decimals. */
fun metricNumber(kind: MetricKind, value: Double): String = when (kind) {
    MetricKind.SPEED, MetricKind.GRADE, MetricKind.LEVEL -> Fmt.num(Math.round(value * 10) / 10.0)
    MetricKind.OTHER -> Fmt.num(value)
    else -> Fmt.num(Math.round(value).toDouble())
}

/** With its unit, if it has one. */
fun metricText(m: LedgerMetric, value: Double): String =
    "${metricNumber(m.kind, value)} ${m.unit.ifEmpty { if (m.kind == MetricKind.ENERGY) "kcal" else "" }}".trim()

@Composable
fun issueText(issue: Issue): String = when (issue.kind) {
    IssueKind.LOAD_IN_NOTES -> stringResource(R.string.issue_load_in_notes)
    IssueKind.INTENSITY_IN_NOTES -> stringResource(R.string.issue_intensity_in_notes)
    IssueKind.MUSCLE_GROUP -> stringResource(R.string.issue_muscle_group)
    IssueKind.ROUND_FIELD -> stringResource(R.string.issue_round_field)
    IssueKind.DURATION_ASSUMED -> stringResource(R.string.issue_duration_assumed, "${Mapper.DEFAULT_SET_SECONDS} s")
    IssueKind.DURATION_CAPPED -> stringResource(R.string.issue_duration_capped, issue.setId.orEmpty(),
        "${Mapper.MAX_SET_SECONDS / 3600} h", issue.value.orEmpty())
    IssueKind.MACHINE_VALUES_IN_NOTES -> stringResource(R.string.issue_machine_values_in_notes)
    IssueKind.SPEED_IMPLAUSIBLE -> stringResource(R.string.issue_speed_implausible)
    IssueKind.DISTANCE_IMPLAUSIBLE -> stringResource(R.string.issue_distance_implausible, issue.setId.orEmpty(),
        Fmt.num(issue.value?.toDoubleOrNull()))
}

/** One line describing the last sync run. Empty for reports from 0.1, which carried only German text. */
@Composable
fun reportText(r: SyncReport): String = when (r.outcome) {
    SyncOutcome.SUCCESS -> {
        buildList {
            r.counts?.let { addAll(countTexts(it, R.plurals.report_days_written)) }
            if (r.weightMissing) add(stringResource(R.string.report_no_weight))
        }.joinToString(", ")
    }
    SyncOutcome.HC_UNAVAILABLE -> stringResource(R.string.report_hc_unavailable)
    SyncOutcome.PERMISSIONS_MISSING -> stringResource(R.string.report_permissions_missing)
    SyncOutcome.NOT_LOGGED_IN -> stringResource(R.string.report_not_logged_in)
    // Reports without sources are from a time when Lanista was the only one
    SyncOutcome.AUTH_EXPIRED, SyncOutcome.MFA_REQUIRED, SyncOutcome.NETWORK_ERROR, SyncOutcome.ERROR ->
        sourceErrorText(r.sources.firstOrNull { it.outcome == r.outcome }?.source ?: SourceId.LANISTA, r.outcome, r.detail)
    null -> ""
}

/** How the last sync went for one service. */
@Composable
fun sourceReportText(r: SourceReport): String {
    val c = r.counts
    if (r.outcome != SyncOutcome.SUCCESS || c == null) return sourceErrorText(r.source, r.outcome, r.detail)
    return countTexts(c, R.plurals.report_trainings_written).joinToString(", ")
}

@Composable
private fun countTexts(c: SyncCounts, @PluralsRes written: Int): List<String> = buildList {
    add(pluralStringResource(written, c.daysWritten, c.daysWritten))
    if (c.daysDeleted > 0) add(pluralStringResource(R.plurals.report_days_deleted, c.daysDeleted, c.daysDeleted))
    if (c.daysUnchanged > 0) add(pluralStringResource(R.plurals.report_days_unchanged, c.daysUnchanged, c.daysUnchanged))
    if (c.weightsWritten > 0) add(pluralStringResource(R.plurals.report_weights_changed, c.weightsWritten, c.weightsWritten))
    if (c.weightsDeleted > 0) add(pluralStringResource(R.plurals.report_weights_deleted, c.weightsDeleted, c.weightsDeleted))
    if (c.daysSkipped > 0) add(pluralStringResource(R.plurals.report_days_skipped, c.daysSkipped, c.daysSkipped))
}

@Composable
private fun sourceErrorText(source: SourceId, outcome: SyncOutcome, detail: String?): String {
    val name = stringResource(source.nameRes)
    return when (outcome) {
        SyncOutcome.AUTH_EXPIRED -> stringResource(R.string.report_auth_expired, name)
        SyncOutcome.MFA_REQUIRED -> stringResource(R.string.error_mfa, name)
        SyncOutcome.NETWORK_ERROR -> stringResource(R.string.report_network, name, detail.orEmpty())
        else -> stringResource(R.string.report_error, detail.orEmpty())
    }
}

/** After a failed login, a refusal means wrong credentials, not an expired login. */
@Composable
fun loginErrorText(e: Throwable, source: SourceId): String =
    if (e is AuthExpiredException && e !is MfaRequiredException) stringResource(R.string.login_wrong) else errorText(e, source)

/** User-facing text for an error from login, preview or a Health Connect read. [source] is the service it came from, if any. */
@Composable
fun errorText(e: Throwable, source: SourceId = SourceId.LANISTA): String = when (e) {
    is MfaRequiredException -> stringResource(R.string.error_mfa, stringResource(source.nameRes))
    is AuthExpiredException -> stringResource(R.string.report_auth_expired, stringResource(source.nameRes))
    is NotLoggedInException -> stringResource(R.string.report_not_logged_in)
    is LanistaException -> stringResource(R.string.error_lanista, e.message.orEmpty())
    is IOException -> stringResource(R.string.error_network, stringResource(source.nameRes), e.message ?: e.javaClass.simpleName)
    else -> stringResource(R.string.report_error, "${e.javaClass.simpleName}: ${e.message}")
}

@Composable
fun daysText(days: Int): String =
    if (days == 365) stringResource(R.string.one_year) else pluralStringResource(R.plurals.days_count, days, days)
