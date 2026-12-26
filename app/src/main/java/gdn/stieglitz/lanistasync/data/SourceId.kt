package gdn.stieglitz.lanistasync.data

import kotlinx.serialization.Serializable

/**
 * The services trainings come from. Stored by name in the ledger and the sync report: never rename an entry.
 *
 * Lanista was the only source up to 0.1, so its data carries no source at all: [LANISTA] is the
 * default when the field is missing, and its storage keys are the bare names used back then.
 */
@Serializable
enum class SourceId {
    LANISTA,
    /** The source exists (TechnogymSource) but is not wired up yet: login and permissions are still missing in the UI */
    TECHNOGYM;

    /** Preference key for data that is kept per source. */
    fun storageKey(base: String): String = if (this == LANISTA) base else "${base}_${name.lowercase(java.util.Locale.ROOT)}"

    /** Key of a workout or weight in the ledger maps, unique across sources. */
    fun ledgerKey(key: String): String = if (this == LANISTA) key else "$name/$key"
}
