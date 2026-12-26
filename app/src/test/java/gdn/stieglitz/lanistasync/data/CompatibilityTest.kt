package gdn.stieglitz.lanistasync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Data written by 0.1 (only Lanista, no source field) must keep working after an update. */
class CompatibilityTest {
    @Test fun `ledger from 0_1_1 reads as Lanista entries under the same keys`() {
        val old = """{"days":{"2026-12-15":{"day":"2026-12-15","status":"SYNCED","syncedAtMs":1,"exercises":[
            {"exerciseId":"1-101","name":"Bankdrücken","segment":4,"sets":[{"lanistaId":"9001","time":"2026-12-15T17:32:00+01:00",
            "count":12,"value":60.0,"unit":"kg","rawExecutionDate":null,"rawLastChange":null,"rawRound":12}]}]}},
            "weights":{"w1":{"lanistaId":"w1","date":"2026-12-14","kg":82.4,"status":"SYNCED","syncedAtMs":1,"clientRecordId":"lanista-weight-w1"}},
            "version":2}"""
        val ledger = LanistaApi.json.decodeFromString<Ledger>(old)
        val (key, day) = ledger.days.entries.single()
        assertEquals(SourceId.LANISTA, day.source)
        assertEquals(key, day.id)
        assertEquals("9001", day.exercises.single().sets.single().id)
        val (weightKey, weight) = ledger.weights.entries.single()
        assertEquals(weightKey, weight.ledgerId)
        // and still under the old field name, so nothing needs a migration
        assertTrue("\"lanistaId\":\"9001\"" in LanistaApi.json.encodeToString(ledger))
    }

    @Test fun `sync state and report from 0_1_1 still decode`() {
        val state = LanistaApi.json.decodeFromString<SyncState>("""{"days":{"2026-12-15":"2|0.0|0|0|1"}}""")
        assertEquals("2026-12-15", state.dayOf("2026-12-15"))
        val report = LanistaApi.json.decodeFromString<SyncReport>("""{"finishedAtEpochMs":1,"ok":true,"outcome":"SUCCESS"}""")
        assertTrue(report.sources.isEmpty())
    }

    @Test fun `storage keys of Lanista are the ones from 0_1`() {
        assertEquals("sync_state", SourceId.LANISTA.storageKey("sync_state"))
        assertEquals("sync_state_technogym", SourceId.TECHNOGYM.storageKey("sync_state"))
    }
}
