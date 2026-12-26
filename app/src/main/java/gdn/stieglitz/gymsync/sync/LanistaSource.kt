package gdn.stieglitz.gymsync.sync

import gdn.stieglitz.gymsync.data.LanistaApi
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.TimelineItem
import java.time.LocalDate
import java.util.Locale

/** Lanista: one workout per training day, so the day is the key. */
class LanistaSource(
    private val api: LanistaApi,
    private val storage: SyncStorage,
    private val titles: Mapper.Titles,
    private val language: String = Locale.getDefault().language.uppercase(Locale.ROOT).ifBlank { "DE" },
) : TrainingSource {
    override val id = SourceId.LANISTA

    override suspend fun connect(): SourceSession? = storage.token(id)?.let { Session(it) }
    override suspend fun logout() = storage.clearToken(id)

    override fun sessionId(key: String) = Mapper.sessionId(key)
    override fun calorieId(key: String) = Mapper.calorieId(key)
    override fun weightId(id: String) = Mapper.weightId(id)

    private inner class Session(private val token: String) : SourceSession {
        override var requests = 0
            private set

        override suspend fun overview(start: LocalDate, end: LocalDate): SourceOverview {
            val items = mutableListOf<TimelineItem>()
            val coveredFrom = readTimeline(start, end, items)
            return SourceOverview(
                items.filter { (it.sets ?: 0) > 0 || (it.cardio ?: 0) > 0 || (it.cardioSeconds ?: 0) > 0 }
                    .map { OverviewItem(key = it.day, day = it.day, signature = signature(it)) },
                coveredFrom,
            )
        }

        /** Daily overview, sorted descending (verified live). Returns the day from which it is complete. */
        private suspend fun readTimeline(start: LocalDate, end: LocalDate, out: MutableList<TimelineItem>): LocalDate {
            var cursor: String? = null
            var oldest = end
            repeat(MAX_PAGES) {
                val page = api.timeline(token, PAGE_SIZE, cursor).also { requests++ }
                val days = page.items.mapNotNull { item -> Mapper.parseDate(item.day)?.let { it to item } }
                days.filter { (d, _) -> d in start..end }.forEach { out += it.second }
                if (!page.hasMore || page.nextCursor == null) return start
                if (days.isEmpty() || days.minOf { it.first } < start) return start
                oldest = days.minOf { it.first }
                cursor = page.nextCursor
            }
            return oldest
        }

        override suspend fun fetch(item: OverviewItem): RawWorkout {
            val sets = api.dayDetails(token, item.day).also { requests++ }
            val names = storage.exerciseNames(id).toMutableMap()
            val unknown = sets.mapNotNull { it.exercise_id }.distinct().filter { it !in names }
            unknown.forEach { exercise ->
                api.exercise(token, exercise, language).also { requests++ }?.name?.let { names[exercise] = it }
            }
            if (unknown.isNotEmpty()) storage.saveExerciseNames(id, names)
            return RawWorkout { zone, now ->
                Mapper.mapDay(item.day, sets, names, zone, version = now, titles)?.let {
                    MappedWorkout(it, Mapper.describeDay(item.day, sets, names, zone, it, LedgerStatus.SYNCED, now))
                }
            }
        }

        override suspend fun weights(): List<SourceWeight> = api.weights(token).also { requests++ }
            .mapNotNull { w -> Mapper.parseDate(w.record_date)?.let { SourceWeight(w.id, it, w.value) } }
    }

    private companion object {
        const val PAGE_SIZE = 21
        const val MAX_PAGES = 60

        /** Kept in the sync state: any change here makes every day look changed once */
        fun signature(i: TimelineItem) = "${i.sets}|${i.weight}|${i.cardio}|${i.cardioSeconds}|${i.workouts}"
    }
}
