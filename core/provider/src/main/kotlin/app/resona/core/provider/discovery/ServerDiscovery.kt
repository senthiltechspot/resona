package app.resona.core.provider.discovery

import app.resona.core.model.ProviderId
import app.resona.core.provider.catalog.DiscoveryHint
import kotlinx.coroutines.flow.Flow

/** A music server found on the local network, ready to pre-fill the connect form. */
data class DiscoveredServer(
    /** The provider it belongs to, when the discovery method identifies it; null for a bare host. */
    val providerId: ProviderId?,
    val name: String,
    val host: String,
    val port: Int,
    val secure: Boolean = false,
) {
    val baseUrl: String get() = "${if (secure) "https" else "http"}://$host:$port"
}

/**
 * Finds servers on the current network. The platform implementation lives in the app module (it
 * needs NsdManager and raw sockets); this interface keeps the rest of the codebase testable.
 */
interface ServerDiscovery {
    /**
     * Scans for servers matching [hints] (usually the union of every stable descriptor's hints, or
     * one descriptor's when the user picked a provider first). Emits each server as it is found and
     * keeps running until the collector cancels.
     */
    fun discover(hints: List<DiscoveryHint>): Flow<DiscoveredServer>
}

/** A no-op used in tests and when discovery is unavailable. */
object NoServerDiscovery : ServerDiscovery {
    override fun discover(hints: List<DiscoveryHint>): Flow<DiscoveredServer> =
        kotlinx.coroutines.flow.emptyFlow()
}
