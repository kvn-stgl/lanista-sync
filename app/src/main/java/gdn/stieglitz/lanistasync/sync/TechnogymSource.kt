package gdn.stieglitz.lanistasync.sync

import gdn.stieglitz.lanistasync.data.LanistaApi
import gdn.stieglitz.lanistasync.data.SourceId
import gdn.stieglitz.lanistasync.data.TechnogymApi
import gdn.stieglitz.lanistasync.data.TechnogymCardioLog
import gdn.stieglitz.lanistasync.data.TechnogymCredentials
import gdn.stieglitz.lanistasync.data.TechnogymException
import gdn.stieglitz.lanistasync.data.TechnogymHistoryItem
import gdn.stieglitz.lanistasync.data.TechnogymServerException
import gdn.stieglitz.lanistasync.data.TechnogymSession
import java.time.LocalDate

/** Technogym (mywellness): one workout per visit, identified by its idCr. */
class TechnogymSource(private val api: TechnogymApi, private val storage: SyncStorage) : TrainingSource {
    override val id = SourceId.TECHNOGYM

    /** The stored "token" holds the credentials: Technogym's own token lasts only an hour. */
    override suspend fun connect(): SourceSession? = storage.token(id)
        ?.let { Session(api.login(LanistaApi.json.decodeFromString<TechnogymCredentials>(it))) }

    override suspend fun logout() = storage.clearToken(id)

    override fun sessionId(key: String) = TechnogymMapper.sessionId(key, 1)
    /** Never written: Technogym brings its own calories, so there is no estimate */
    override fun calorieId(key: String) = "technogym-estimate-$key"
    override fun weightId(id: String) = "technogym-weight-$id"

    private inner class Session(private val session: TechnogymSession) : SourceSession {
        override var requests = 1 // the login
            private set

        /**
         * Asks for [CHUNK_DAYS] at a time, because one answer may hold no more than [PAGE] workouts.
         * According to one source the server ignores the period and always sends the latest [PAGE];
         * both cases are recognised by the dates.
         */
        override suspend fun overview(start: LocalDate, end: LocalDate): SourceOverview {
            val items = LinkedHashMap<String, OverviewItem>()
            var coveredFrom = start
            var to = end
            while (to >= start) {
                val from = maxOf(start, to.minusDays(CHUNK_DAYS - 1))
                val page = api.history(session, from, to).also { requests++ }.items
                for (w in page) {
                    if (w.type == TechnogymHistoryItem.WORKOUT && w.day in start..end) {
                        // Leaving it out would look as if it had been deleted
                        val idCr = w.idCr ?: throw TechnogymException("ActivityHistory: workout without ID")
                        items[idCr.toString()] = OverviewItem(idCr.toString(), w.day.toString(), signature(w))
                    }
                }
                val oldest = page.minOfOrNull { it.day }
                // Full page: older workouts may be missing, possibly even some of its oldest day
                if (page.size >= PAGE && oldest != null && oldest >= from) coveredFrom = maxOf(coveredFrom, oldest.plusDays(1))
                if (page.any { it.day !in from..to }) {
                    if (page.size >= PAGE && oldest != null && oldest >= start) coveredFrom = maxOf(coveredFrom, oldest.plusDays(1))
                    break // period ignored: more requests would bring the same answer
                }
                to = from.minusDays(1)
            }
            return SourceOverview(items.values.toList(), coveredFrom)
        }

        /** A workout the server cannot deliver is skipped and tried again on the next run; the others go on. */
        override suspend fun fetch(item: OverviewItem): RawWorkout = try {
            load(item)
        } catch (e: TechnogymException) {
            RawWorkout { _, _ -> throw IllegalStateException(e.message, e) }
        } catch (e: TechnogymServerException) {
            RawWorkout { _, _ -> throw IllegalStateException(e.message, e) }
        }

        private suspend fun load(item: OverviewItem): RawWorkout {
            val partition = TechnogymApi.partition(LocalDate.parse(item.day))
            val workout = api.workout(session, item.key.toLong(), partition).also { requests++ }
            val logs = mutableMapOf<String, TechnogymCardioLog>()
            for (e in workout.physicalActivities) {
                if (!e.isCardio || e.performedPhysicalActivity == null) continue
                val analyticsId = TechnogymMapper.analyticsId(e) ?: continue
                try {
                    logs[analyticsId] = api.cardioLog(session, analyticsId).also { requests++ }
                } catch (_: TechnogymException) {
                    // Not every machine records a log; the summary is still worth transferring (already logged)
                }
            }
            return RawWorkout { zone, now -> TechnogymMapper.map(item, workout, logs, zone, now) }
        }

        /** Not known yet how to read body measurements, see docs/API-TECHNOGYM.md */
        override suspend fun weights() = emptyList<SourceWeight>()
    }

    private companion object {
        const val PAGE = 20
        const val CHUNK_DAYS = 30L

        /** Kept in the sync state: any change here makes every workout look changed once */
        fun signature(w: TechnogymHistoryItem) =
            "${w.calories}|${w.moves}|${w.totalDurationInMinutes}|${w.numberOfExerciseDoneWithGroups}"
    }
}
