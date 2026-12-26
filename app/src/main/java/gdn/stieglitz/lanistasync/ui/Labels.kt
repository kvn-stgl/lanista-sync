package gdn.stieglitz.lanistasync.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import gdn.stieglitz.lanistasync.R
import gdn.stieglitz.lanistasync.data.AuthExpiredException
import gdn.stieglitz.lanistasync.data.Issue
import gdn.stieglitz.lanistasync.data.IssueKind
import gdn.stieglitz.lanistasync.data.LanistaException
import gdn.stieglitz.lanistasync.data.SyncOutcome
import gdn.stieglitz.lanistasync.data.SyncReport
import gdn.stieglitz.lanistasync.sync.Mapper
import gdn.stieglitz.lanistasync.sync.NotLoggedInException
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
    ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT -> stringResource(R.string.type_other)
    else -> stringResource(R.string.type_n, type)
}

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
        val c = r.counts
        buildList {
            if (c != null) {
                add(pluralStringResource(R.plurals.report_days_written, c.daysWritten, c.daysWritten))
                if (c.daysDeleted > 0) add(pluralStringResource(R.plurals.report_days_deleted, c.daysDeleted, c.daysDeleted))
                if (c.daysUnchanged > 0) add(pluralStringResource(R.plurals.report_days_unchanged, c.daysUnchanged, c.daysUnchanged))
                if (c.weightsWritten > 0) add(pluralStringResource(R.plurals.report_weights_changed, c.weightsWritten, c.weightsWritten))
                if (c.weightsDeleted > 0) add(pluralStringResource(R.plurals.report_weights_deleted, c.weightsDeleted, c.weightsDeleted))
                if (c.daysSkipped > 0) add(pluralStringResource(R.plurals.report_days_skipped, c.daysSkipped, c.daysSkipped))
            }
            if (r.weightMissing) add(stringResource(R.string.report_no_weight))
        }.joinToString(", ")
    }
    SyncOutcome.HC_UNAVAILABLE -> stringResource(R.string.report_hc_unavailable)
    SyncOutcome.PERMISSIONS_MISSING -> stringResource(R.string.report_permissions_missing)
    SyncOutcome.NOT_LOGGED_IN -> stringResource(R.string.report_not_logged_in)
    SyncOutcome.AUTH_EXPIRED -> stringResource(R.string.report_auth_expired)
    SyncOutcome.NETWORK_ERROR -> stringResource(R.string.report_network, r.detail.orEmpty())
    SyncOutcome.ERROR -> stringResource(R.string.report_error, r.detail.orEmpty())
    null -> ""
}

/** User-facing text for an error from login, preview or a Health Connect read. */
@Composable
fun errorText(e: Throwable): String = when (e) {
    is AuthExpiredException -> stringResource(R.string.report_auth_expired)
    is NotLoggedInException -> stringResource(R.string.report_not_logged_in)
    is LanistaException -> stringResource(R.string.error_lanista, e.message.orEmpty())
    is IOException -> stringResource(R.string.error_network, e.message ?: e.javaClass.simpleName)
    else -> stringResource(R.string.report_error, "${e.javaClass.simpleName}: ${e.message}")
}

@Composable
fun daysText(days: Int): String =
    if (days == 365) stringResource(R.string.one_year) else pluralStringResource(R.plurals.days_count, days, days)
