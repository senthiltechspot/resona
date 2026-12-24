package app.resona.update

import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** A published version of the app, with the APK to install. */
data class AppRelease(val version: String, val apkUrl: String, val sizeBytes: Long, val sha256: String, val pageUrl: String)

/** Reads GitHub's "latest release" answer and compares versions. Pure, so it can be unit-tested. */
object Releases {
    const val LATEST_URL = "https://api.github.com/repos/senthiltechspot/resona/releases/latest"
    private const val REPOSITORY_PATH = "/senthiltechspot/resona/"
    private val APK = Regex("resona-android-[0-9][0-9A-Za-z.\\-]*\\.apk")
    private val SHA256 = Regex("sha256:([0-9a-fA-F]{64})")

    /**
     * The release with its Android APK, or null when it has none that is safe to install: the file
     * must come from this project's own releases over HTTPS and carry a SHA-256 to check against.
     */
    fun parse(json: String): AppRelease? {
        val release = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
        if (release.text("draft") == "true" || release.text("prerelease") == "true") return null
        val version = release.text("tag_name")?.removePrefix("v")?.takeIf { parts(it) != null } ?: return null
        val apk = (release["assets"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .firstOrNull { APK.matches(it.text("name").orEmpty()) } ?: return null
        val url = apk.text("browser_download_url")?.takeIf(::isOurs) ?: return null
        val sha256 = SHA256.matchEntire(apk.text("digest").orEmpty())?.groupValues?.get(1)?.lowercase() ?: return null
        val size = (apk["size"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 } ?: return null
        return AppRelease(version, url, size, sha256, release.text("html_url")?.takeIf(::isOurs) ?: "https://github.com${REPOSITORY_PATH}releases")
    }

    private fun isOurs(url: String): Boolean = runCatching {
        val uri = URI(url)
        uri.scheme == "https" && uri.host == "github.com" && uri.userInfo == null && uri.path.startsWith(REPOSITORY_PATH, ignoreCase = true)
    }.getOrDefault(false)

    /** Whether [candidate] is a later version than [installed] (`0.2.13` > `0.2.9`). */
    fun isNewer(candidate: String, installed: String): Boolean {
        val a = parts(candidate) ?: return false
        val b = parts(installed) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parts(version: String): List<Int>? =
        version.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.isNotEmpty() }

    private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
}
