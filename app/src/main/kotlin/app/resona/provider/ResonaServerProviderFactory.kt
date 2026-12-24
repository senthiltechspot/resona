package app.resona.provider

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
import app.resona.core.provider.net.HttpOptions
import app.resona.server.ResonaCleartextNotAllowedException
import app.resona.server.ResonaServerClient
import app.resona.server.ResonaServerHttpException
import java.io.IOException

/** Registers the self-hosted Resona Server as a connectable provider (P-F). */
class ResonaServerProviderFactory(
    private val clientForHost: (String) -> okhttp3.OkHttpClient? = { null },
    /** Where the account with this id keeps its server session between launches. */
    private val sessionsFor: (String) -> app.resona.server.SessionStore? = { null },
    /** This install's id and name for history and "Playing on …" (lazy: read from settings). */
    private val device: () -> app.resona.core.provider.PlaybackDevice = { app.resona.core.provider.PlaybackDevice("android-unknown-device", "Android") },
) : ProviderFactory {

    override val descriptor = ProviderDescriptor(
        id = ProviderId("resona_server"),
        displayName = "Resona Server",
        kind = ProviderKind.MusicServer,
        auth = AuthModel.UrlPassword(
            urlLabel = "Server URL",
            urlPlaceholder = "https://music.example.com",
            allowCleartextToggle = true,
            allowInsecureTlsToggle = true,
            allowCustomHeaders = true,
        ),
        tagline = "Your own self-hosted Resona Server — files, lyrics, users, streaming",
        declaredCapabilities = ProviderCapabilities(
            browse = Capability.Supported,
            search = Capability.Supported,
            lyrics = Capability.Supported,
            syncedLyrics = Capability.Supported,
            downloads = Capability.Supported,
        ),
        discovery = listOf(
            // Servers from 0.2.13 on answer this; the sweep finds older ones.
            DiscoveryHint.UdpBroadcast(port = 8169, probe = "who is ResonaServer?".toByteArray(Charsets.UTF_8), replyContains = "resona-server"),
            DiscoveryHint.PortSweep(listOf(8169, 4533)),
        ),
    )

    override fun create(account: ProviderAccount, secret: String?): MusicProvider {
        val baseUrl = account.baseUrl.orEmpty().trim().trimEnd('/').ifBlank { "http://127.0.0.1:8169" }
        val host = hostOf(baseUrl)
        return ResonaServerProvider(
            client = ResonaServerClient(
                rawBaseUrl = baseUrl,
                username = account.username.orEmpty(),
                password = secret.orEmpty(),
                allowCleartext = account.allowCleartext,
                allowInsecureTls = account.extras["insecureTls"] == "true",
                extraHeaders = HttpOptions.parseHeaders(account.extras["headers"]),
                httpClient = clientForHost(host),
                sessions = sessionsFor(account.id),
            ),
            accountId = ProviderAccountId(account.id),
            displayName = account.displayName,
            device = device,
        )
    }

    override suspend fun verify(blueprint: AccountBlueprint): ProviderResult<VerifiedAccount> {
        val baseUrl = blueprint.baseUrl?.trim().orEmpty().trimEnd('/').takeIf { it.isNotEmpty() }
            ?: return ProviderResult.Failure(ProviderFailure.MalformedData("baseUrl"))
        val username = blueprint.username?.trim().orEmpty().takeIf { it.isNotEmpty() }
            ?: return ProviderResult.Failure(ProviderFailure.AuthenticationRequired)
        val password = blueprint.secret?.takeIf { it.isNotBlank() }
            ?: return ProviderResult.Failure(ProviderFailure.AuthenticationRequired)
        // SEC-2/SEC-16: plain http is refused unless the user opted in for this server.
        if (runCatching { java.net.URI(baseUrl).scheme?.lowercase() }.getOrNull() == "http" && !blueprint.allowCleartext) {
            return ProviderResult.Failure(ProviderFailure.MalformedData("cleartext"))
        }
        val host = hostOf(baseUrl)
        try {
            ResonaServerClient.login(
                baseUrl = baseUrl,
                username = username,
                password = password,
                http = clientForHost(host) ?: okhttp3.OkHttpClient(),
                allowCleartext = blueprint.allowCleartext,
                allowInsecureTls = blueprint.extras["insecureTls"] == "true",
                extraHeaders = HttpOptions.parseHeaders(blueprint.extras["headers"]),
            )
        } catch (_: ResonaCleartextNotAllowedException) {
            return ProviderResult.Failure(ProviderFailure.MalformedData("cleartext"))
        } catch (e: ResonaServerHttpException) {
            return when (e.status) {
                401, 400 -> ProviderResult.Failure(ProviderFailure.AuthenticationRequired)
                403 -> ProviderResult.Failure(ProviderFailure.Forbidden)
                404 -> ProviderResult.Failure(ProviderFailure.NotFound)
                429 -> ProviderResult.Failure(ProviderFailure.RateLimited(null))
                in 500..599 -> ProviderResult.Failure(ProviderFailure.Unavailable)
                else -> ProviderResult.Failure(ProviderFailure.Transport(e.message ?: "Resona server error"))
            }
        } catch (e: IOException) {
            return ProviderResult.Failure(ProviderFailure.Transport(app.resona.core.provider.errorDetail(e)))
        } catch (t: Throwable) {
            return ProviderResult.Failure(ProviderFailure.Transport(t.message ?: "Resona server error"))
        }
        // Leave `secret = null` so AccountManager stores the user's password in KeystoreCredentialStore
        // (matching Jellyfin/Subsonic) and ResonaServerClient refreshes short-lived tokens automatically.
        return ProviderResult.Success(
            VerifiedAccount(
                displayName = host,
                baseUrl = baseUrl,
                username = username,
            ),
        )
    }

    private fun hostOf(url: String): String =
        url.substringAfter("://", url).substringBefore('/').substringBefore(':').ifBlank { "Server" }
}
