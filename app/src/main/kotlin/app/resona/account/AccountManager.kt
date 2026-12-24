package app.resona.account

import android.content.Context
import app.resona.core.data.CredentialStore
import app.resona.core.model.ProviderId
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.catalog.AccountBlueprint
import app.resona.core.provider.catalog.ProviderAccount
import app.resona.core.provider.catalog.ProviderCatalog
import org.json.JSONObject
import java.util.UUID

data class AccountRecord(
    val id: String,
    val providerId: String,
    val baseUrl: String,
    val username: String,
    val displayName: String,
    val allowCleartext: Boolean = false,
    val extras: Map<String, String> = emptyMap(),
) {
    fun toProviderAccount() = ProviderAccount(
        id = id,
        providerId = ProviderId(providerId),
        displayName = displayName,
        baseUrl = baseUrl.ifBlank { null },
        username = username.ifBlank { null },
        allowCleartext = allowCleartext,
        extras = extras,
    )
}

/**
 * Owns the single active account for v0.x. Which backend it is for is stored alongside the URL and
 * username in plain prefs; the secret (password / token) is written only to [CredentialStore] under
 * an opaque handle. Every provider is reached through the [ProviderCatalog], so adding a backend
 * needs no change here.
 */
class AccountManager(
    context: Context,
    private val credentials: CredentialStore,
    private val catalog: ProviderCatalog,
) {
    private val prefs = context.applicationContext.getSharedPreferences("resona_account", Context.MODE_PRIVATE)

    fun current(): AccountRecord? {
        val id = prefs.getString(KEY_ID, null) ?: return null
        val providerId = prefs.getString(KEY_PROVIDER, DEFAULT_PROVIDER).orEmpty().ifBlank { DEFAULT_PROVIDER }
        val url = prefs.getString(KEY_URL, "").orEmpty()
        return AccountRecord(
            id = id,
            providerId = providerId,
            baseUrl = url,
            username = prefs.getString(KEY_USER, "").orEmpty(),
            displayName = prefs.getString(KEY_NAME, "").orEmpty().ifBlank { hostOf(url) },
            allowCleartext = prefs.getBoolean(KEY_CLEARTEXT, false),
            extras = readExtras(),
        )
    }

    fun providerFor(record: AccountRecord): MusicProvider? {
        val factory = catalog.factory(ProviderId(record.providerId)) ?: return null
        val secret = credentials.get(handle(record.id, record.providerId)) ?: return null
        return factory.create(record.toProviderAccount(), secret)
    }

    /** Verify a blueprint against the service, then persist it as the active account. */
    suspend fun signIn(blueprint: AccountBlueprint): SignInResult {
        val factory = catalog.factory(blueprint.providerId)
            ?: return SignInResult.Failed("Unknown provider")
        return when (val result = factory.verify(blueprint)) {
            is ProviderResult.Failure -> SignInResult.Failed(describe(result.reason, blueprint.baseUrl))
            is ProviderResult.Success -> {
                val verified = result.value
                val id = current()?.id ?: UUID.randomUUID().toString()
                val providerId = blueprint.providerId.value
                serverClient = null
                credentials.put(handle(id, providerId), verified.secret ?: blueprint.secret.orEmpty())
                val extras = blueprint.extras + verified.extras
                // A user-supplied account label wins over the host-derived name.
                val displayName = blueprint.extras["label"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: verified.displayName
                prefs.edit()
                    .putString(KEY_ID, id)
                    .putString(KEY_PROVIDER, providerId)
                    .putString(KEY_URL, verified.baseUrl ?: blueprint.baseUrl.orEmpty())
                    .putString(KEY_USER, verified.username ?: blueprint.username.orEmpty())
                    .putString(KEY_NAME, displayName)
                    .putBoolean(KEY_CLEARTEXT, blueprint.allowCleartext)
                    .putString(KEY_EXTRAS, JSONObject(extras as Map<*, *>).toString())
                    .apply()
                SignInResult.Success(
                    AccountRecord(
                        id = id,
                        providerId = providerId,
                        baseUrl = verified.baseUrl ?: blueprint.baseUrl.orEmpty(),
                        username = verified.username ?: blueprint.username.orEmpty(),
                        displayName = displayName,
                        allowCleartext = blueprint.allowCleartext,
                        extras = extras,
                    ),
                )
            }
        }
    }

    /**
     * The signed-in account with its secret, to hand to a TV ("Sign in with your phone"). Null for
     * accounts that only make sense on this device (a folder on the phone).
     */
    fun exportForPairing(): app.resona.pairing.PairedAccount? {
        val record = current() ?: return null
        if (record.baseUrl.isBlank() || record.providerId == "localfolder") return null
        val secret = credentials.get(handle(record.id, record.providerId)) ?: return null
        return app.resona.pairing.PairedAccount(
            providerId = record.providerId,
            baseUrl = record.baseUrl,
            username = record.username,
            secret = secret,
            allowCleartext = record.allowCleartext,
            // The server's own ids are looked up again on the TV.
            extras = record.extras - "userId",
        )
    }

    /** Signs in with an account handed over from a phone. */
    suspend fun signIn(paired: app.resona.pairing.PairedAccount): SignInResult = signIn(
        AccountBlueprint(
            providerId = ProviderId(paired.providerId),
            baseUrl = paired.baseUrl,
            username = paired.username,
            secret = paired.secret,
            allowCleartext = paired.allowCleartext,
            extras = paired.extras,
        ),
    )

    /**
     * The client for the signed-in Resona Server account (streams and artwork use it to keep their
     * media token fresh), or null for other backends. Reads the credential store: not on main.
     */
    fun serverClient(): app.resona.server.ResonaServerClient? {
        val record = current()?.takeIf { it.providerId == "resona_server" } ?: return null
        serverClient?.let { (forRecord, client) -> if (forRecord == record) return client }
        val client = (providerFor(record) as? app.resona.provider.ResonaServerProvider)?.client ?: return null
        serverClient = record to client
        return client
    }

    @Volatile private var serverClient: Pair<AccountRecord, app.resona.server.ResonaServerClient>? = null

    fun signOut() {
        serverClient = null
        current()?.let {
            credentials.remove(handle(it.id, it.providerId))
            credentials.remove(ServerSessions.handleFor(it.id))
        }
        prefs.edit().clear().apply()
    }

    private fun describe(reason: app.resona.core.provider.ProviderFailure, baseUrl: String?): String {
        val lan = baseUrl?.let { runCatching { java.net.URI(it).host }.getOrNull() }
            ?.let { runCatching { java.net.InetAddress.getByName(it).isSiteLocalAddress }.getOrDefault(false) } ?: false
        return when (reason) {
            is app.resona.core.provider.ProviderFailure.AuthenticationRequired -> "Wrong username or password"
            is app.resona.core.provider.ProviderFailure.Forbidden -> "This account isn't allowed in"
            is app.resona.core.provider.ProviderFailure.NotFound -> "No server responded at that address"
            is app.resona.core.provider.ProviderFailure.Unavailable ->
                if (lan) "Couldn't reach that address — check your phone is on the same Wi-Fi (turn mobile data off if the Wi-Fi has no internet)"
                else "Couldn't reach the server — check the address and your connection"
            is app.resona.core.provider.ProviderFailure.Transport -> {
                val hint = if (lan) "  ·  Is the phone on the same Wi-Fi as the server?" else ""
                "Couldn't reach the server: ${reason.detail}$hint"
            }
            is app.resona.core.provider.ProviderFailure.MalformedData ->
                if (reason.field == "cleartext") "This is an http:// address — tick \"Allow unencrypted HTTP\" to continue"
                else "The server sent something unexpected"
            is app.resona.core.provider.ProviderFailure.RateLimited -> "The server is rate-limiting — try again shortly"
            else -> reason.toString()
        }
    }

    private fun readExtras(): Map<String, String> = runCatching {
        val raw = prefs.getString(KEY_EXTRAS, null) ?: return emptyMap()
        val obj = JSONObject(raw)
        buildMap { obj.keys().forEach { put(it, obj.optString(it)) } }
    }.getOrDefault(emptyMap())

    /**
     * v0.1 stored the OpenSubsonic password under "subsonic:<id>"; keep that exact handle for that
     * provider so an existing install is not logged out. Everything else is "<providerId>:<id>".
     */
    private fun handle(id: String, providerId: String): String =
        if (providerId == DEFAULT_PROVIDER) "subsonic:$id" else "$providerId:$id"

    private fun hostOf(url: String): String =
        url.substringAfter("://", url).substringBefore('/').ifBlank { "Server" }

    private companion object {
        const val DEFAULT_PROVIDER = "opensubsonic"
        const val KEY_ID = "id"
        const val KEY_PROVIDER = "provider_id"
        const val KEY_URL = "url"
        const val KEY_USER = "user"
        const val KEY_NAME = "name"
        const val KEY_CLEARTEXT = "allow_cleartext"
        const val KEY_EXTRAS = "extras_json"
    }
}

sealed interface SignInResult {
    data class Success(val record: AccountRecord) : SignInResult
    data class Failed(val reason: String) : SignInResult
    data class InvalidInput(val reason: String) : SignInResult
}
