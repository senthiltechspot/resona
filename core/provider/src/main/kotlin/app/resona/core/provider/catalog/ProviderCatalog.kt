package app.resona.core.provider.catalog

import app.resona.core.model.ProviderId
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderResult

/**
 * Where every backend Resona can talk to is declared. A [ProviderDescriptor] is pure data — what the
 * thing is called, how you authenticate, how it can be found on a network — and a [ProviderFactory]
 * turns a stored account into a live [MusicProvider]. Adding a new backend is: write one factory,
 * register it. The connect UI, discovery and account storage are all descriptor-driven and need no
 * change per provider.
 */

/** The role a backend plays. The three metadata/recognition/scrobble kinds enrich a library rather
 *  than being one. */
enum class ProviderKind {
    /** A music server with its own API (Navidrome/OpenSubsonic, Jellyfin, Plex, Emby, Ampache…). */
    MusicServer,

    /** A file store walked as a tree of audio files (local folder, WebDAV, SMB, cloud drives). */
    FileStore,

    /** Streaming service with its own catalogue (Spotify, Tidal, Qobuz…) — subject to each ToS. */
    StreamingService,

    /** Fills in canonical tags, artwork and lyrics for tracks a library already has. */
    Metadata,

    /** Identifies a recording from a short audio sample. */
    Recognition,

    /** Receives "I played this" events (Last.fm, ListenBrainz). */
    ScrobbleSink,
}

/** How an account for a provider is authenticated. Drives the fields shown on the connect screen. */
sealed interface AuthModel {
    /** No credentials — an open API, or the bundled demo provider. */
    data object None : AuthModel

    /** Server URL + username + password. The overwhelmingly common self-hosted case. */
    data class UrlPassword(
        val urlLabel: String = "Server URL",
        val urlPlaceholder: String? = null,
        val usernameLabel: String = "Username",
        val allowCleartextToggle: Boolean = true,
        /** Show a field to name the account (otherwise it is named after the host). */
        val allowAccountLabel: Boolean = true,
        /** Show an opt-in to accept self-signed / invalid TLS certificates for this host. */
        val allowInsecureTlsToggle: Boolean = false,
        /** Show a "custom HTTP headers" field (reverse-proxy auth: Authelia, Cloudflare Access…). */
        val allowCustomHeaders: Boolean = false,
    ) : AuthModel

    /** A single opaque token or key (AudD, a ListenBrainz user token, a Last.fm session key). */
    data class Token(
        val label: String = "API token",
        val helpUrl: String? = null,
        val alsoNeedsUrl: Boolean = false,
    ) : AuthModel

    /** OAuth 2.0 authorization-code flow, run in a Custom Tab. */
    data class OAuth2(
        val authorizationEndpoint: String,
        val tokenEndpoint: String,
        val clientId: String,
        val scopes: List<String>,
        val usePkce: Boolean = true,
        /** Extra static query params for the authorization request (e.g. access_type=offline). */
        val authParams: Map<String, String> = emptyMap(),
    ) : AuthModel

    /** A device folder chosen through the system document picker (Storage Access Framework). */
    data object LocalFolder : AuthModel
}

/** A way to find servers of this kind on the local network. Several may apply to one provider. */
sealed interface DiscoveryHint {
    /** DNS-SD / mDNS service type, e.g. "_subsonic._tcp" — resolved with NsdManager. */
    data class Mdns(val serviceType: String, val secure: Boolean = false) : DiscoveryHint

    /** UDP: send [probe] to the broadcast address on [port]; a reply whose body contains
     *  [replyContains] is one of these servers (Jellyfin: 7359, Plex GDM: 32414). */
    class UdpBroadcast(
        val port: Int,
        val probe: ByteArray,
        val replyContains: String,
        val secure: Boolean = false,
    ) : DiscoveryHint

    /** SSDP M-SEARCH target for UPnP/DLNA media servers. */
    data class Ssdp(val searchTarget: String) : DiscoveryHint

    /** Last resort: probe these ports on every host on the subnet. */
    data class PortSweep(val ports: List<Int>, val secure: Boolean = false) : DiscoveryHint
}

/**
 * Everything the app needs to know about one backend without instantiating it.
 */
data class ProviderDescriptor(
    val id: ProviderId,
    val displayName: String,
    val kind: ProviderKind,
    val auth: AuthModel,
    /** One line under the name in the picker. */
    val tagline: String = "",
    /** What the provider can do — for the picker and for pre-sync capability gating. */
    val declaredCapabilities: ProviderCapabilities = ProviderCapabilities(),
    val discovery: List<DiscoveryHint> = emptyList(),
    /** Where a user gets an API key / registers an OAuth app, shown as a help link. */
    val setupHelpUrl: String? = null,
    /** false = integration not finished; hidden from the picker unless developer options are on. */
    val stable: Boolean = true,
    /**
     * Announced but not connectable yet — shown in the picker, greyed out, with a "Coming soon"
     * note. Used for backends that still need legal/ToS review or an OAuth client registration
     * (cloud drives, commercial streaming). No [ProviderFactory] is registered for these.
     */
    val comingSoon: Boolean = false,
)

/** What the connect screen collected, before it is verified or persisted. */
data class AccountBlueprint(
    val providerId: ProviderId,
    val baseUrl: String? = null,
    val username: String? = null,
    /** password, API token, or an OAuth refresh token depending on the [AuthModel]. */
    val secret: String? = null,
    val allowCleartext: Boolean = false,
    /** Provider-specific non-secret values (a Plex server machine id, a Drive folder id…). */
    val extras: Map<String, String> = emptyMap(),
)

/** A persisted account, minus its secret (which lives only in the CredentialStore). */
data class ProviderAccount(
    val id: String,
    val providerId: ProviderId,
    val displayName: String,
    val baseUrl: String? = null,
    val username: String? = null,
    val allowCleartext: Boolean = false,
    val extras: Map<String, String> = emptyMap(),
)

/** Result of verifying a blueprint against the live service. */
data class VerifiedAccount(
    val displayName: String,
    val baseUrl: String? = null,
    val username: String? = null,
    /** Stored back as the account secret if the flow rotated it (e.g. OAuth exchanged a code). */
    val secret: String? = null,
    val serverVersion: String? = null,
    val extras: Map<String, String> = emptyMap(),
)

/** Builds live providers for one descriptor and checks credentials before they are saved. */
interface ProviderFactory {
    val descriptor: ProviderDescriptor

    /** A live provider for [account]; [secret] is the credential blob from the CredentialStore. */
    fun create(account: ProviderAccount, secret: String?): MusicProvider

    /** Check [blueprint] against the service. Success carries the values to persist. */
    suspend fun verify(blueprint: AccountBlueprint): ProviderResult<VerifiedAccount>
}

/**
 * Backends announced but deliberately not connectable yet. Empty for now: cloud drives need an
 * OAuth client registration and a legal/ToS review before they can ship, so they are not shown at
 * all rather than teased. Re-populate this when one is ready and register its factory.
 */
object AnnouncedProviders {
    val all: List<ProviderDescriptor> = emptyList()
}

/** The registry. One instance, built from the list of compiled-in factories. */
interface ProviderCatalog {
    val descriptors: List<ProviderDescriptor>
    fun factory(id: ProviderId): ProviderFactory?
    fun descriptor(id: ProviderId): ProviderDescriptor?

    /** Connectable backends (a factory exists), plus the announced "coming soon" ones for display. */
    fun visibleDescriptors(includeUnstable: Boolean): List<ProviderDescriptor> =
        descriptors.filter { includeUnstable || it.stable || it.comingSoon }
}

class DefaultProviderCatalog(
    factories: List<ProviderFactory>,
    announced: List<ProviderDescriptor> = AnnouncedProviders.all,
) : ProviderCatalog {
    private val byId = factories.associateBy { it.descriptor.id.value }
    override val descriptors: List<ProviderDescriptor> = factories.map { it.descriptor } + announced
    override fun factory(id: ProviderId): ProviderFactory? = byId[id.value]
    override fun descriptor(id: ProviderId): ProviderDescriptor? =
        byId[id.value]?.descriptor ?: descriptors.firstOrNull { it.id.value == id.value }
}
