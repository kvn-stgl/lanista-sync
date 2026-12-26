package gdn.stieglitz.lanistasync.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.records.ExerciseSessionRecord
import gdn.stieglitz.lanistasync.R
import gdn.stieglitz.lanistasync.data.LedgerDay
import gdn.stieglitz.lanistasync.data.LedgerExercise
import gdn.stieglitz.lanistasync.data.LedgerSession
import gdn.stieglitz.lanistasync.data.LedgerSet
import gdn.stieglitz.lanistasync.data.LedgerStatus
import gdn.stieglitz.lanistasync.data.MetricKind
import gdn.stieglitz.lanistasync.sync.Mapper
import gdn.stieglitz.lanistasync.ui.theme.spacing
import java.time.OffsetDateTime

/** What a workout is about; a visit to the gym can be both. */
enum class WorkoutKind(@DrawableRes val icon: Int) {
    STRENGTH(R.drawable.ic_kind_strength), ENDURANCE(R.drawable.ic_kind_endurance)
}

/**
 * An exercise without a segment type. Entries from 0.1 have none for strength either; they are known
 * by their segments of type 0, which the app does not write, and there kg and repetitions mean strength.
 */
fun LedgerDay.isEndurance(ex: LedgerExercise): Boolean = ex.segment == null &&
    !(sessions.any { s -> s.segments.any { it.segmentType == 0 } } && ex.sets.any { it.trainingUnit == 0 && it.unit == "kg" })

val LedgerDay.sessions: List<LedgerSession> get() = listOfNotNull(hc) + moreSessions

val LedgerDay.kinds: Set<WorkoutKind>
    get() = exercises.map { if (isEndurance(it)) WorkoutKind.ENDURANCE else WorkoutKind.STRENGTH }.toSet()

/** Start and end of the whole visit (ISO 8601), null for entries without a session. */
val LedgerDay.timeRange: Pair<String, String>?
    get() = sessions.takeIf { it.isNotEmpty() }?.let { all ->
        all.map { it.start }.minBy { OffsetDateTime.parse(it).toInstant() } to all.map { it.end }.maxBy { OffsetDateTime.parse(it).toInstant() }
    }

/** Duration of an endurance set; null if it counts something else. */
private val LedgerSet.seconds: Long?
    get() = when (trainingUnit) {
        1 -> 1L
        2 -> 60L
        3 -> 3600L
        else -> null
    }?.let { ((count ?: 0) * it).coerceIn(0, Mapper.MAX_SET_SECONDS) }

/** The numbers of one or more workouts, strength and endurance apart. */
data class Figures(
    val exercises: Int = 0,
    val sets: Int = 0,
    val volumeKg: Double = 0.0,
    val enduranceSeconds: Long = 0,
    val distanceMeters: Double = 0.0,
) {
    val enduranceMinutes: Int get() = Math.round(enduranceSeconds / 60.0).toInt()

    operator fun plus(o: Figures) = Figures(exercises + o.exercises, sets + o.sets, volumeKg + o.volumeKg,
        enduranceSeconds + o.enduranceSeconds, distanceMeters + o.distanceMeters)
}

val LedgerDay.figures: Figures
    get() {
        val (endurance, strength) = exercises.partition(::isEndurance)
        return Figures(
            exercises = strength.size,
            sets = strength.sumOf { it.sets.size },
            volumeKg = strength.sumOf { it.volumeKg },
            enduranceSeconds = endurance.sumOf { e -> e.sets.sumOf { it.seconds ?: 0L } },
            distanceMeters = sessions.sumOf { it.distanceMeters },
        )
    }

/** Calories the machines measured. */
val LedgerDay.measuredKcal: Double
    get() = exercises.sumOf { e -> e.metrics.filter { it.kind == MetricKind.ENERGY }.sumOf { it.total ?: 0.0 } }

@Composable
fun workoutTitle(day: LedgerDay): String {
    val kinds = day.kinds
    return when {
        kinds.size > 1 -> stringResource(R.string.type_mixed)
        WorkoutKind.STRENGTH in kinds -> stringResource(R.string.type_strength)
        // One kind of machine has a name, several do not
        else -> day.sessions.map { it.type }.distinct().singleOrNull()?.takeIf { it != ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT }
            ?.let { exerciseTypeLabel(it) } ?: stringResource(R.string.type_endurance)
    }
}

/** "3 exercises · 9 sets · 4,125 kg" or "25 min · 3.2 km · 210 kcal" */
@Composable
fun figuresText(day: LedgerDay): String {
    val f = day.figures
    val kinds = day.kinds
    return buildList {
        if (kinds == setOf(WorkoutKind.STRENGTH)) add(pluralStringResource(R.plurals.exercises_count, f.exercises, f.exercises))
        if (f.sets > 0) add(pluralStringResource(R.plurals.sets_count, f.sets, f.sets))
        if (f.volumeKg > 0) add("${Fmt.num(f.volumeKg)} kg")
        if (f.enduranceSeconds > 0) add(pluralStringResource(R.plurals.minutes_short, f.enduranceMinutes, f.enduranceMinutes))
        if (f.distanceMeters > 0) add("${Fmt.num(f.distanceMeters / 1000)} km")
        // With strength exercises in the visit it would be only a part of the calories
        val measured = day.measuredKcal
        if (measured > 0 && kinds == setOf(WorkoutKind.ENDURANCE)) add("${Fmt.num(Math.round(measured).toDouble())} kcal")
        day.calories?.let { add("≈ ${Fmt.num(it.kcal)} kcal") }
    }.joinToString(" · ")
}

/** One workout in a list. The status only shows if the workout is not simply in Health Connect. */
@Composable
fun WorkoutCard(day: LedgerDay, modifier: Modifier = Modifier, showDate: Boolean = false, color: Color = MaterialTheme.colorScheme.surfaceContainerLow, onClick: () -> Unit) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction)
    ElevatedCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        interactionSource = interaction,
        colors = CardDefaults.elevatedCardColors(containerColor = color),
    ) {
        Row(Modifier.padding(spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            KindBadge(day.kinds)
            Spacer(Modifier.width(spacing.lg))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(workoutTitle(day), style = MaterialTheme.typography.titleMedium)
                val time = day.timeRange?.let { (start, end) ->
                    if (showDate) Fmt.time(start) else stringResource(R.string.time_range, Fmt.time(start), Fmt.time(end))
                }
                Text(
                    listOfNotNull(if (showDate) Fmt.dayShort(day.day) else null, time, stringResource(day.source.nameRes)).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                )
                val figures = figuresText(day)
                if (figures.isNotEmpty()) Text(figures, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                if (day.status != LedgerStatus.SYNCED) StatusPill(day.status)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = scheme.onSurfaceVariant)
        }
    }
}

/** Decorative: the title next to it says the same. */
@Composable
private fun KindBadge(kinds: Set<WorkoutKind>) {
    val scheme = MaterialTheme.colorScheme
    val endurance = kinds == setOf(WorkoutKind.ENDURANCE)
    Surface(shape = MaterialTheme.shapes.small, color = if (endurance) scheme.tertiaryContainer else scheme.primaryContainer) {
        Column(Modifier.size(48.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            WorkoutKind.entries.filter { it in kinds }.forEach {
                Icon(painterResource(it.icon), null, Modifier.size(if (kinds.size > 1) 20.dp else 28.dp),
                    tint = if (endurance) scheme.onTertiaryContainer else scheme.onPrimaryContainer)
            }
        }
    }
}
