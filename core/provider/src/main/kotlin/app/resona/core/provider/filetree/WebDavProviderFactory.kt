package app.resona.core.provider.filetree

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
import app.resona.core.provider.errorDetail
import app.resona.core.provider.net.HttpOptions

/**
 * WebDAV share as a music library — Nextcloud/ownCloud, a NAS, Apache mod_dav, `rclone serve webdav`.
 * Tags are read from the folder layout (…/Artist/Album/Title); embedded-tag reading over HTTP can
 * be added later without touching this.
 */
class WebDavProviderFactory(
    private val clientForHost: (String) -> okhttp3.OkHttpClient? = { null },
) : ProviderFactory {
    override val descriptor = ProviderDescriptor(
        id = ProviderId("webdav"),
        displayName = "WebDAV",
        kind = ProviderKind.FileStore,
        auth = AuthModel.UrlPassword(
            urlLabel = "WebDAV URL",
            urlPlaceholder = "https://cloud.example.com/remote.php/dav/files/me/Music",
            allowInsecureTlsToggle = true,
            allowCustomHeaders = true,
        ),
        tagline = "Nextcloud, ownCloud, a NAS, or any WebDAV folder of music",
        declaredCapabilities = ProviderCapabilities(
            browse = Capability.Supported,
            search = Capability.Supported,
            downloads = Capability.Supported,
        ),
        discovery = listOf(
            DiscoveryHint.Mdns("_webdav._tcp"),
            DiscoveryHint.Mdns("_webdavs._tcp", secure = true),
            DiscoveryHint.PortSweep(listOf(80, 443, 5005, 8080, 8443, 2078, 2079)),
        ),
    )

    override fun create(account: ProviderAccount, secret: String?): MusicProvider =
        FileTreeLibraryProvider(
            source = WebDavFileSource(
                baseUrl = account.baseUrl.orEmpty(),
                username = account.username.orEmpty(),
                password = secret.orEmpty(),
                allowCleartext = account.allowCleartext,
                allowInsecureTls = account.extras["insecureTls"] == "true",
                extraHeaders = HttpOptions.parseHeaders(account.extras["headers"]),
                httpClient = clientForHost(hostOfUrl(account.baseUrl.orEmpty())),
            ),
            tagReader = NoTagReader,
            accountId = ProviderAccountId(account.id),
            displayName = account.displayName,
            id = ProviderId("webdav"),
        )

    override suspend fun verify(blueprint: AccountBlueprint): ProviderResult<VerifiedAccount> {
        val url = blueprint.baseUrl?.trim()?.trimEnd('/').orEmpty()
        if (url.isBlank()) return ProviderResult.Failure(ProviderFailure.MalformedData("url"))
        val source = WebDavFileSource(
            baseUrl = url,
            username = blueprint.username.orEmpty().trim(),
            password = blueprint.secret.orEmpty(),
            allowCleartext = blueprint.allowCleartext,
            allowInsecureTls = blueprint.extras["insecureTls"] == "true",
            extraHeaders = HttpOptions.parseHeaders(blueprint.extras["headers"]),
            httpClient = clientForHost(hostOfUrl(url)),
        )
        try {
            source.verifyRoot()
        } catch (w: WebDavException) {
            return ProviderResult.Failure(w.failure)
        } catch (t: Throwable) {
            return ProviderResult.Failure(ProviderFailure.Transport(errorDetail(t)))
        }
        return ProviderResult.Success(
            VerifiedAccount(
                displayName = url.toHost(),
                baseUrl = url,
                username = blueprint.username.orEmpty().trim(),
            ),
        )
    }

    private fun String.toHost(): String =
        substringAfter("://", this).substringBefore('/').ifBlank { "WebDAV" }

    private fun hostOfUrl(url: String): String =
        url.substringAfter("://", url).substringBefore('/').substringBefore(':')
}
