package app.resona.core.player.download

/**
 * Smart cache and managed offline collections (SEN-46). A managed collection is an album, artist
 * or playlist the user marked for offline playback; the cache keeps every track in it until the
 * user explicitly removes the collection.
 *
 * The collection is the authority: a track that belongs to one is never evicted by pressure, and
 * removing the collection removes every track in it in one transaction.
 */
object SmartCache {

    /** Kinds of managed offline collections. */
    enum class CollectionKind { Album, Artist, Playlist }

    /** A managed offline collection. */
    data class Collection(
        val id: String,
        val kind: CollectionKind,
        val name: String,
        val trackIds: Set<String>,
        val createdAtEpochMs: Long,
    )

    /** A request to keep a set of tracks offline. */
    data class KeepRequest(
        val collectionId: String,
        val kind: CollectionKind,
        val trackIds: Set<String>,
    )

    /**
     * Decide which tracks to prefetch when a collection is kept.
     *
     * Returns the ids that are not already downloaded, in stable order, so a caller can queue
     * them without re-deriving the set on every call.
     */
    fun toPrefetch(request: KeepRequest, alreadyDownloaded: Set<String>): List<String> =
        request.trackIds.sorted().filter { it !in alreadyDownloaded }

    /**
     * When a collection is removed, only tracks with no remaining collection owner may be removed.
     * Callers pass the collections that remain after removing [collection].
     */
    fun tracksToRemove(
        collection: Collection,
        remainingCollections: List<Collection>,
    ): Set<String> = collection.trackIds.filterTo(linkedSetOf()) { trackId ->
        !isKept(trackId, remainingCollections)
    }

    /** True when [trackId] belongs to any of the kept collections. */
    fun isKept(trackId: String, collections: List<Collection>): Boolean =
        collections.any { trackId in it.trackIds }
}
