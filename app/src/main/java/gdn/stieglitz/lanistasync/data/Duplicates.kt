package gdn.stieglitz.lanistasync.data

import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlinx.serialization.Serializable

/** What goes to Health Connect if two services have the same training. Stored by name: never rename an entry. */
@Serializable
enum class DuplicateChoice {
    /** Only the workout of the service with the higher [SourceId.rank]; the default */
    PREFERRED,
    /** Only that of the other service */
    OTHER,
    BOTH,
}

/**
 * Finds trainings that two services both have, from the ledger alone.
 *
 * The workout of the service with the lower rank is the one that yields. It is a duplicate if more
 * than half of its sets fall into sessions of the same kind (strength or endurance) of better
 * services, and those have a comparable number of sets: a treadmill in one service and dumbbells in the other are two parts of one visit, not
 * the same thing twice. Sets are compared, not the whole range, because for Lanista a workout is a
 * whole day, which can hold a second visit.
 *
 * Choices are stored by the [LedgerDay.id] of the yielding workout.
 */
object Duplicates {
    /** Sets are often saved a little after they were done */
    private val TOLERANCE: Duration = Duration.ofMinutes(15)

    private val LedgerDay.present get() = status == LedgerStatus.SYNCED || status == LedgerStatus.PREVIEW

    /** The workouts that must not be in Health Connect because their duplicate is. */
    fun held(days: Map<String, LedgerDay>, choices: Map<String, DuplicateChoice>): Set<String> =
        days.values.filter { it.present && isHeld(it, days, choices) }.map { it.id }.toSet()

    /**
     * Whether [entry] stays out of Health Connect. Never true unless the workout that replaces it is
     * there, so a training does not vanish while the other service cannot be read.
     */
    fun isHeld(entry: LedgerDay, days: Map<String, LedgerDay>, choices: Map<String, DuplicateChoice>): Boolean {
        val near = near(entry, days)
        if (choice(entry, choices) == DuplicateChoice.PREFERRED && matches(entry, near.filter { it.present }).isNotEmpty()) return true
        return near.any { other ->
            other.present && other.source.rank < entry.source.rank && choice(other, choices) == DuplicateChoice.OTHER &&
                replaces(entry, matches(other, near(other, days).filter { it.id != entry.id } + entry))
        }
    }

    /**
     * Whether the yielding workout behind [matches] can stand in for [better]: it has at least half of
     * its sets, or nothing fits it better. A second visit it barely touches stays.
     */
    private fun replaces(better: LedgerDay, matches: List<Match>): Boolean {
        val own = matches.firstOrNull { it.workout.id == better.id } ?: return false
        return own.sets * 2 >= better.strengthSets() || own.sets == matches.maxOf { it.sets }
    }

    /** The yielding workout of the pair that [entry] belongs to (possibly itself) and the better ones; null if it has no duplicate. */
    fun pair(entry: LedgerDay, days: Map<String, LedgerDay>): Pair<LedgerDay, List<LedgerDay>>? {
        if (entry.status == LedgerStatus.DELETED) return null
        return (listOf(entry) + near(entry, days)).firstNotNullOfOrNull { candidate ->
            matches(candidate, near(candidate, days)).takeIf { m -> m.isNotEmpty() && (candidate.id == entry.id || m.any { it.workout.id == entry.id }) }
                ?.let { m -> candidate to m.map { it.workout } }
        }
    }

    fun choice(entry: LedgerDay, choices: Map<String, DuplicateChoice>) = choices[entry.id] ?: DuplicateChoice.PREFERRED

    /** Workouts of other services on the same day or the ones next to it. */
    private fun near(entry: LedgerDay, days: Map<String, LedgerDay>): List<LedgerDay> {
        val date = LocalDate.parse(entry.day)
        val around = (-1L..1L).map { date.plusDays(it).toString() }
        return days.values.filter { it.source != entry.source && it.status != LedgerStatus.DELETED && it.day in around }
    }

    /** A better workout and how many sets of the yielding one it holds */
    private class Match(val workout: LedgerDay, val sets: Int)

    /** Those of [others] with a higher rank that together hold most sets of [entry]; empty if they do not. */
    private fun matches(entry: LedgerDay, others: List<LedgerDay>): List<Match> {
        val sets = entry.exercises.flatMap { e -> e.sets.map { OffsetDateTime.parse(it.time).toInstant() to (e.segment == null) } }
        if (sets.isEmpty()) return emptyList()
        val covered = mutableSetOf<Int>()
        val matches = others.filter { it.source.rank > entry.source.rank }.mapNotNull { other ->
            val sessions = other.sessions()
            val hits = sets.indices.filter { i ->
                val (time, endurance) = sets[i]
                sessions.any {
                    it.endurance == endurance &&
                        time >= OffsetDateTime.parse(it.start).toInstant() - TOLERANCE &&
                        time <= OffsetDateTime.parse(it.end).toInstant() + TOLERANCE
                }
            }
            // One machine between fifteen sets of dumbbells is at the same time, but not the same training
            val (cardio, strength) = hits.partition { sets[it].second }
            val same = cardio + if (other.strengthSets() * 2 >= strength.size) strength else emptyList()
            covered += same
            if (same.isEmpty()) null else Match(other, same.size)
        }
        return if (covered.size * 2 > sets.size) matches else emptyList()
    }

    private fun LedgerDay.sessions() = listOfNotNull(hc) + moreSessions
    private fun LedgerDay.strengthSets() = sessions().filter { !it.endurance }.sumOf { it.segments.size }
}
