package app.resona.server.tools

import app.resona.server.metadata.ToolPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * The external tools the server can use: `yt-dlp` (link import), `ffmpeg` (audio extraction,
 * video thumbnails) and `aria2c` (magnet links). Each is found, in order, at its environment
 * override, in `<data>/tools/` (installed from the dashboard), or on `PATH`.
 *
 * The dashboard can install `yt-dlp` (every platform) and `ffmpeg` (Linux and Windows) into
 * `<data>/tools/`. Downloads come only from the projects' own GitHub releases and are checked
 * against the SHA-256 sums published next to them before anything is made executable.
 */
class ToolManager(dataDir: File) {

    enum class Tool(val id: String, val envVar: String, val command: String, val versionFlag: String) {
        YT_DLP("yt-dlp", "RESONA_YTDLP_PATH", "yt-dlp", "--version"),
        FFMPEG("ffmpeg", "RESONA_FFMPEG_PATH", "ffmpeg", "-version"),
        ARIA2C("aria2c", "RESONA_ARIA2C_PATH", "aria2c", "--version"),
        ;

        companion object { fun of(id: String) = entries.firstOrNull { it.id == id } }
    }

    data class Status(
        val tool: Tool,
        val available: Boolean,
        val version: String?,
        /** "env", "managed" (installed from the dashboard) or "system" (on PATH). */
        val source: String?,
        val path: String,
        /** Whether the dashboard can install or update it on this platform. */
        val installable: Boolean,
        /** How to install it by hand when the dashboard can't. */
        val hint: String,
    )

    val toolsDir = File(dataDir, "tools")
    private val os = System.getProperty("os.name").orEmpty().lowercase()
    private val arch = System.getProperty("os.arch").orEmpty().lowercase()
    private val isWindows = os.contains("win")
    private val isMac = os.contains("mac")
    private val isArm = arch.contains("aarch64") || arch.contains("arm64")
    private val http = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(15))
        .build()
    private val cache = ConcurrentHashMap<Tool, Pair<Long, Status>>()
    private val installing = ConcurrentHashMap.newKeySet<Tool>()

    init { refreshPaths() }

    private fun exe(name: String) = if (isWindows) "$name.exe" else name
    private fun managed(tool: Tool) = File(toolsDir, exe(tool.command))

    /** The command to run for [tool]. */
    fun path(tool: Tool): String {
        System.getenv(tool.envVar)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        managed(tool).takeIf { it.isFile && it.canExecute() }?.let { return it.absolutePath }
        return tool.command
    }

    private fun source(tool: Tool): String = when {
        !System.getenv(tool.envVar).isNullOrBlank() -> "env"
        managed(tool).let { it.isFile && it.canExecute() } -> "managed"
        else -> "system"
    }

    /** Points the metadata code (video thumbnails) at the current tool paths. */
    fun refreshPaths() {
        ToolPaths.ffmpeg = path(Tool.FFMPEG)
        ToolPaths.ytDlp = path(Tool.YT_DLP)
        ToolPaths.aria2c = path(Tool.ARIA2C)
        cache.clear()
    }

    /** Extra yt-dlp arguments so it finds an ffmpeg the server installed itself. */
    fun ytDlpFfmpegArgs(): List<String> =
        if (source(Tool.FFMPEG) == "system") emptyList() else listOf("--ffmpeg-location", path(Tool.FFMPEG))

    fun status(tool: Tool, fresh: Boolean = false): Status {
        val now = System.currentTimeMillis()
        if (!fresh) cache[tool]?.let { (at, s) -> if (now - at < TimeUnit.MINUTES.toMillis(2)) return s }
        val p = path(tool)
        val version = runVersion(p, tool.versionFlag)
        val s = Status(
            tool = tool,
            available = version != null,
            version = version,
            source = if (version != null) source(tool) else null,
            path = p,
            installable = installable(tool),
            hint = hint(tool),
        )
        cache[tool] = now to s
        return s
    }

    fun statuses(fresh: Boolean = false) = Tool.entries.map { status(it, fresh) }

    fun isInstalling(tool: Tool) = tool in installing

    private fun installable(tool: Tool) = when (tool) {
        Tool.YT_DLP -> ytDlpAsset() != null
        Tool.FFMPEG -> ffmpegAsset() != null
        Tool.ARIA2C -> false
    }

    private fun hint(tool: Tool) = when (tool) {
        Tool.YT_DLP -> if (isMac) "brew install yt-dlp" else if (isWindows) "winget install yt-dlp" else "Use “Install” here, or pip install yt-dlp"
        Tool.FFMPEG -> if (isMac) "brew install ffmpeg" else if (isWindows) "winget install ffmpeg" else "sudo apt install ffmpeg (or dnf install ffmpeg)"
        Tool.ARIA2C -> if (isMac) "brew install aria2" else if (isWindows) "winget install aria2.aria2" else "sudo apt install aria2 (or dnf install aria2)"
    }

    private fun runVersion(command: String, flag: String): String? = runCatching {
        val proc = ProcessBuilder(command, flag).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().use { r -> r.readLine() }
        if (!proc.waitFor(5, TimeUnit.SECONDS)) { proc.destroyForcibly(); return null }
        if (proc.exitValue() != 0) return null
        // "ffmpeg version 7.1 Copyright…" / "aria2 version 1.37.0" / "2026.11.23"
        out?.trim()?.removePrefix("ffmpeg version ")?.removePrefix("aria2 version ")?.substringBefore(" Copyright")
            ?.take(40)?.ifEmpty { "installed" } ?: "installed"
    }.getOrNull()

    // --- install / update ---------------------------------------------------------------------------

    private fun ytDlpAsset(): String? = when {
        isWindows -> if (isArm) "yt-dlp_arm64.exe" else "yt-dlp.exe"
        isMac -> "yt-dlp_macos"
        os.contains("linux") -> if (isArm) "yt-dlp_linux_aarch64" else "yt-dlp_linux"
        else -> null
    }

    private fun ffmpegAsset(): String? = when {
        isWindows -> if (isArm) "ffmpeg-master-latest-winarm64-gpl.zip" else "ffmpeg-master-latest-win64-gpl.zip"
        os.contains("linux") -> if (isArm) "ffmpeg-master-latest-linuxarm64-gpl.tar.xz" else "ffmpeg-master-latest-linux64-gpl.tar.xz"
        else -> null // macOS: no official static build; Homebrew is the way.
    }

    /**
     * Installs or updates [tool] in `<data>/tools/`. A yt-dlp the server can write to is updated
     * in place with `yt-dlp -U`. Returns the new version, or throws with a message for the admin.
     */
    suspend fun install(tool: Tool): String = withContext(Dispatchers.IO) {
        if (!installing.add(tool)) error("Already installing ${tool.id}")
        try {
            when (tool) {
                Tool.YT_DLP -> installYtDlp()
                Tool.FFMPEG -> installFfmpeg()
                Tool.ARIA2C -> error("Install aria2 with your system's package manager: ${hint(tool)}")
            }
            refreshPaths()
            status(tool, fresh = true).version ?: error("${tool.id} was installed but doesn't run on this system")
        } finally {
            installing.remove(tool)
        }
    }

    private fun installYtDlp() {
        // A yt-dlp we can write to (Docker's, or one installed earlier) updates itself.
        val current = File(path(Tool.YT_DLP)).takeIf { it.isAbsolute && it.isFile && it.canWrite() }
        if (current != null) {
            val proc = ProcessBuilder(current.absolutePath, "-U").redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            if (proc.waitFor(120, TimeUnit.SECONDS) && proc.exitValue() == 0) return
            proc.destroyForcibly()
            // Fall through to a fresh download when self-update isn't possible (e.g. a pip install).
            if (!out.contains("pip", ignoreCase = true) && source(Tool.YT_DLP) != "managed") return
        }
        val asset = ytDlpAsset() ?: error("yt-dlp can't be installed automatically here: ${hint(Tool.YT_DLP)}")
        val base = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/"
        val sums = String(download(base + "SHA2-256SUMS", 1_000_000))
        val bytes = download(base + asset, 80_000_000)
        verify(bytes, sums, asset)
        writeExecutable(managed(Tool.YT_DLP), bytes)
    }

    private fun installFfmpeg() {
        val asset = ffmpegAsset() ?: error("ffmpeg can't be installed automatically here: ${hint(Tool.FFMPEG)}")
        val base = "https://github.com/yt-dlp/FFmpeg-Builds/releases/latest/download/"
        val sums = String(download(base + "checksums.sha256", 1_000_000))
        val bytes = download(base + asset, 400_000_000)
        verify(bytes, sums, asset)
        toolsDir.mkdirs()
        val wanted = setOf(exe("ffmpeg"), exe("ffprobe"))
        if (asset.endsWith(".zip")) {
            ZipInputStream(bytes.inputStream()).use { zip ->
                generateSequence { zip.nextEntry }.forEach { e ->
                    val name = e.name.substringAfterLast('/')
                    if (!e.isDirectory && e.name.contains("/bin/") && name in wanted) writeExecutable(File(toolsDir, name), zip.readBytes())
                }
            }
        } else {
            // .tar.xz: the JDK has no xz support, so let tar unpack it into a scratch folder.
            val scratch = File(toolsDir, ".ffmpeg-unpack").apply { deleteRecursively(); mkdirs() }
            try {
                val archive = File(scratch, asset).apply { writeBytes(bytes) }
                val proc = ProcessBuilder("tar", "-xJf", archive.absolutePath, "-C", scratch.absolutePath)
                    .redirectErrorStream(true).start()
                val out = proc.inputStream.bufferedReader().readText()
                if (!proc.waitFor(180, TimeUnit.SECONDS) || proc.exitValue() != 0) {
                    error("Couldn’t unpack ffmpeg (needs tar and xz): ${out.lines().lastOrNull { it.isNotBlank() }.orEmpty()}")
                }
                scratch.walkTopDown().filter { it.isFile && it.parentFile.name == "bin" && it.name in wanted }
                    .forEach { writeExecutable(File(toolsDir, it.name), it.readBytes()) }
            } finally {
                scratch.deleteRecursively()
            }
        }
        if (!managed(Tool.FFMPEG).isFile) error("The ffmpeg download didn’t contain ffmpeg")
    }

    private fun download(url: String, maxBytes: Long): ByteArray {
        val req = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMinutes(10))
            .header("User-Agent", "resona-server").GET().build()
        val res = http.send(req, HttpResponse.BodyHandlers.ofInputStream())
        if (res.statusCode() != 200) { res.body().close(); error("Download failed (HTTP ${res.statusCode()})") }
        res.body().use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) error("Download is larger than expected; stopped")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    private fun writeExecutable(target: File, bytes: ByteArray) {
        target.parentFile.mkdirs()
        val tmp = File(target.parentFile, ".${target.name}.part")
        tmp.writeBytes(bytes)
        tmp.setExecutable(true, false)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) { tmp.delete(); error("Couldn’t write ${target.name} in ${target.parentFile}") }
        }
    }

    companion object {
        /** Checks [bytes] against the line for [name] in a `sha256sum`-style file. */
        fun verify(bytes: ByteArray, sums: String, name: String) {
            val expected = sums.lineSequence().map { it.trim().split(Regex("\\s+"), limit = 2) }
                .firstOrNull { it.size == 2 && it[1].removePrefix("*") == name }?.get(0)?.lowercase()
                ?: error("No published checksum for $name; not installing it")
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (actual != expected) error("Checksum mismatch for $name; not installing it")
        }
    }
}
