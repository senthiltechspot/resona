package app.resona.core.provider.subsonic

import app.resona.core.model.ProviderAccountId
import app.resona.core.model.ProviderId
import app.resona.core.provider.Capability
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.catalog.AccountBlueprint
import app.resona.core.provider.catalog.AuthModel
import app.resona.core.provider.catalog.DiscoveryHint
import app.resona.core.provider.catalog.ProviderAccount
import app.resona.core.provider.catalog.ProviderDescriptor
import app.resona.core.provider.catalog.ProviderFactory
import app.resona.core.provider.catalog.ProviderKind
import app.resona.core.provider.catalog.VerifiedAccount

/**
 * Catalog entry for every server that speaks the Subsonic / OpenSubsonic API: Navidrome, Airsonic
 * (Advanced), Gonic, Ampache, Funkwhale's Subsonic bridge, Nextcloud Music, and so on.
 *
 * [clientForHost] lets the app supply a network-pinned OkHttpClient for a LAN host (so a server on
 * a Wi-Fi with no internet is still reachable); it returns null for public hosts.
 */
class SubsonicProviderFactory(
    private val clientForHost: (String) -> okhttp3.OkHttpClient? = { null },
) : ProviderFactory {
    override val descriptor = ProviderDescriptor(
        id = ProviderId("opensubsonic"),
        displayName = "Navidrome / OpenSubsonic",
        kind = ProviderKind.MusicServer,
        auth = AuthModel.UrlPassword(
            urlPlaceholder = "https://music.example.com",
            allowInsecureTlsToggle = true,
            allowCustomHeaders = true,
        ),
        tagline = "Navidrome, Airsonic, Gonic, Ampache, Nextcloud Music — any Subsonic-API server",
        declaredCapabilities = ProviderCapabilities(
            browse = Capability.Supported,
            search = Capability.Supported,
            playlists = Capability.Supported,
            playlistWrite = Capability.Supported,
            favorites = Capability.Supported,
            lyrics = Capability.Supported,
            syncedLyrics = Capability.Supported,
            downloads = Capability.Supported,
            transcoding = Capability.Supported,
            scrobbling = Capability.Supported,
        ),
        discovery = listOf(
            DiscoveryHint.Mdns("_subsonic._tcp"),
            DiscoveryHint.PortSweep(listOf(4533, 4040, 8080, 3000, 4747, 8989)),
        ),
    )

    override fun create(account: ProviderAccount, secret: String?): MusicProvider {
        val creds = SubsonicCredentials(
            baseUrl = account.baseUrl.orEmpty(),
            username = account.username.orEmpty(),
            password = secret.orEmpty(),
            allowCleartext = account.allowCleartext,
            allowInsecureTls = account.extras["insecureTls"] == "true",
            extraHeaders = app.resona.core.provider.net.HttpOptions.parseHeaders(account.extras["headers"]),
        )
        return SubsonicMusicProvider(
            creds, ProviderAccountId(account.id), account.displayName,
            client = SubsonicClient(creds, clientForHost(hostOf(account.baseUrl.orEmpty()))),
        )
    }

    override suspend fun verify(blueprint: AccountBlueprint): ProviderResult<VerifiedAccount> {
        val url = blueprint.baseUrl?.trim()?.trimEnd('/').orEmpty()
        val creds = runCatching {
            SubsonicCredentials(
                baseUrl = url,
                username = blueprint.username.orEmpty().trim(),
                password = blueprint.secret.orEmpty(),
                allowCleartext = blueprint.allowCleartext,
                allowInsecureTls = blueprint.extras["insecureTls"] == "true",
                extraHeaders = app.resona.core.provider.net.HttpOptions.parseHeaders(blueprint.extras["headers"]),
            )
        }.getOrElse { return ProviderResult.Failure(ProviderFailure.MalformedData(it.message)) }
        val probe = SubsonicMusicProvider(
            creds, ProviderAccountId("probe"), hostOf(url),
            client = SubsonicClient(creds, clientForHost(hostOf(url))),
        )
        return when (val ping = probe.connect()) {
            is ProviderResult.Failure -> ping
            is ProviderResult.Success -> ProviderResult.Success(
                VerifiedAccount(
                    displayName = hostOf(url),
                    baseUrl = url,
                    username = blueprint.username.orEmpty().trim(),
                    serverVersion = ping.value.serverVersion ?: ping.value.version,
                ),
            )
        }
    }

    private fun hostOf(url: String): String =
        url.substringAfter("://", url).substringBefore('/').ifBlank { "Server" }
}
