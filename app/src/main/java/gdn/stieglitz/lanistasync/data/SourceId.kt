package gdn.stieglitz.lanistasync.data

import kotlinx.serialization.Serializable

/**
 * The services trainings come from. Stored by name in the ledger and the sync report: never rename an entry.
 *
 * Lanista was the only source up to 0.1, so its data carries no source at all: [LANISTA] is the
 * default when the field is missing, and its storage keys are the bare names used back then.
 */
@Serializable
enum class SourceId(
    /** If two services have the same training, the one with the higher rank goes to Health Connect (see [Duplicates]) */
    val rank: Int,
) {
    LANISTA(0),
    /** Preferred, because its machines measure what Lanista leaves to the user's notes */
    TECHNOGYM(1);

    /** Preference key for data that is kept per source. */
    fun storageKey(base: String): String = if (this == LANISTA) base else "${base}_${name.lowercase(java.util.Locale.ROOT)}"

    /** Key of a workout or weight in the ledger maps, unique across sources. */
    fun ledgerKey(key: String): String = if (this == LANISTA) key else "$name/$key"
}

/** Whether the user has connected a service. */
enum class ServiceState {
    NOT_CONNECTED,
    CONNECTED,
    /** Was connected, but the service no longer accepts the stored login, or it became unreadable */
    LOGIN_NEEDED,
    /** The user disconnected it and what the app wrote for it is being deleted */
    DISCONNECTING,
}
