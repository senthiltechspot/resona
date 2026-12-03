package app.resona.core.provider.jellyfin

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
 * Catalog entry for Jellyfin and Emby (same API surface). [clientForHost] supplies a network-pinned
 * client for a LAN host so it connects even when Wi-Fi has no internet; null for public hosts.
 */
class JellyfinProviderFactory(
    private val clientForHost: (String) -> okhttp3.OkHttpClient? = { null },
) : ProviderFactory {
    override val descriptor = ProviderDescriptor(
        id = ProviderId("jellyfin"),
        displayName = "Jellyfin / Emby",
        kind = ProviderKind.MusicServer,
        auth = AuthModel.UrlPassword(
            urlPlaceholder = "https://jellyfin.example.com",
            allowInsecureTlsToggle = true,
            allowCustomHeaders = true,
        ),
        tagline = "Your Jellyfin or Emby server",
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
            // Jellyfin answers a UDP "who is JellyfinServer?" broadcast on 7359 with its address.
            DiscoveryHint.UdpBroadcast(
                port = 7359,
                probe = "who is JellyfinServer?".toByteArray(Charsets.UTF_8),
                replyContains = "Address",
            ),
            DiscoveryHint.Mdns("_jellyfin._tcp"),
            DiscoveryHint.PortSweep(listOf(8096, 8920, 8097)),
        ),
    )

    override fun create(account: ProviderAccount, secret: String?): MusicProvider =
        JellyfinMusicProvider(
            config = JellyfinConfig(
                baseUrl = account.baseUrl.orEmpty(),
                username = account.username.orEmpty(),
                password = secret.orEmpty(),
                allowCleartext = account.allowCleartext,
                cachedUserId = account.extras["userId"],
                allowInsecureTls = account.extras["insecureTls"] == "true",
                extraHeaders = app.resona.core.provider.net.HttpOptions.parseHeaders(account.extras["headers"]),
            ),
            accountId = ProviderAccountId(account.id),
            displayName = account.displayName,
            httpClient = clientForHost(hostOf(account.baseUrl.orEmpty())),
        )

    override suspend fun verify(blueprint: AccountBlueprint): ProviderResult<VerifiedAccount> {
        val url = blueprint.baseUrl?.trim()?.trimEnd('/').orEmpty()
        val config = runCatching {
            JellyfinConfig(
                baseUrl = url,
                username = blueprint.username.orEmpty().trim(),
                password = blueprint.secret.orEmpty(),
                allowCleartext = blueprint.allowCleartext,
                allowInsecureTls = blueprint.extras["insecureTls"] == "true",
                extraHeaders = app.resona.core.provider.net.HttpOptions.parseHeaders(blueprint.extras["headers"]),
            )
        }.getOrElse { return ProviderResult.Failure(ProviderFailure.MalformedData(it.message)) }
        val probe = JellyfinMusicProvider(
            config, ProviderAccountId("probe"), hostOf(url),
            httpClient = clientForHost(hostOf(url)),
        )
        return when (val res = probe.connect()) {
            is ProviderResult.Failure -> res
            is ProviderResult.Success -> ProviderResult.Success(
                VerifiedAccount(
                    displayName = res.value.serverName ?: hostOf(url),
                    baseUrl = url,
                    username = blueprint.username.orEmpty().trim(),
                    serverVersion = res.value.version,
                    extras = probe.cachedUserId?.let { mapOf("userId" to it) } ?: emptyMap(),
                ),
            )
        }
    }

    private fun hostOf(url: String): String =
        url.substringAfter("://", url).substringBefore('/').ifBlank { "Jellyfin" }
}
