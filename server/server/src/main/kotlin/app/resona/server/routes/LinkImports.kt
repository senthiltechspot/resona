package app.resona.server.routes

import app.resona.server.http.respondJson
import app.resona.server.shared.ScanRoot
import app.resona.server.shared.ServerUser
import app.resona.server.tools.ToolManager
import app.resona.server.tools.ToolManager.Tool
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Importing media from a link, as background jobs the dashboard follows:
 *
 * - a direct file link (`https://…/song.flac`) is downloaded as is, no tools needed;
 * - a page on YouTube, Dailymotion, Vimeo, SoundCloud, Bandcamp and the ~1,800 other sites
 *   yt-dlp supports is downloaded with yt-dlp (DRM services such as Spotify can't be);
 * - a magnet link is downloaded with aria2c, then the media files in it are added.
 *
 * Every http(s) hop is checked so links can't reach the server's own network. Only media the
 * user has the right to keep should be imported; the feature stays off until an admin turns it on.
 */
internal class LinkImports(private val api: ServerApi, private val tools: ToolManager) {

    enum class Source { DIRECT, SITE, MAGNET }

    class Job(
        val id: String,
        val userId: String,
        val username: String,
        val label: String,
        val source: Source,
        val format: String,
        val startedAtMs: Long = System.currentTimeMillis(),
    ) {
        @Volatile var state = "queued" // queued, running, done, error, cancelled
        @Volatile var progress: Double? = null
        @Volatile var detail: String? = null
        @Volatile var message: String? = null
        @Volatile var files: List<String> = emptyList()
        @Volatile var finishedAtMs: Long? = null
        @Volatile var process: Process? = null
        @Volatile var cancelled = false

        fun json() = jsonOf(
            "id" to id, "username" to username, "label" to label, "source" to source.name.lowercase(),
            "format" to format, "state" to state, "progress" to progress, "detail" to detail,
            "message" to message, "files" to JsonArray(files.map { JsonPrimitive(it) }),
            "startedAtMs" to startedAtMs, "finishedAtMs" to finishedAtMs,
        )
    }

    private val jobs = ConcurrentHashMap<String, Job>()
    private val slots = Semaphore(2)
    private val http = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER) // each hop is checked by hand
        .connectTimeout(Duration.ofSeconds(20))
        .build()

    val enabled: Boolean get() = api.config.enableLinkImport || api.store.setting(SETTING_ENABLED) == "true"

    fun install(route: Route) = with(route) {
        post("/api/tracks/import") {
            val user = with(api) { call.authenticated() } ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@post }
            if (!enabled) {
                call.respondJson(HttpStatusCode.Forbidden, errorJson("Link import is turned off. An admin can turn it on in Server settings."))
                return@post
            }
            val raw = call.parameters["url"]?.trim().orEmpty()
            val format = call.parameters["format"]?.lowercase()?.takeIf { it in setOf("audio", "video", "both") } ?: "audio"
            val source = withContext(Dispatchers.IO) { classify(raw) }.getOrElse {
                call.respondJson(HttpStatusCode.BadRequest, errorJson(it.message ?: "Invalid link")); return@post
            }
            val missing = when (source) {
                Source.SITE -> Tool.YT_DLP.takeUnless { tools.status(it).available }
                Source.MAGNET -> Tool.ARIA2C.takeUnless { tools.status(it).available }
                Source.DIRECT -> null
            }
            if (missing != null) {
                val why = if (missing == Tool.YT_DLP) "Links to video and music sites need yt-dlp" else "Magnet links need aria2"
                call.respondJson(HttpStatusCode.Conflict, errorJson("$why, which isn’t installed on the server. ${tools.status(missing).hint}."))
                return@post
            }
            val job = Job(UUID.randomUUID().toString(), user.id, user.username, label(raw, source), source, format)
            jobs[job.id] = job
            prune()
            api.application.launch(Dispatchers.IO) { run(job, raw) }
            call.respondJson(HttpStatusCode.Accepted, job.json())
        }

        get("/api/imports") {
            val user = with(api) { call.authenticated() } ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val visible = jobs.values.filter { user.role == ServerUser.ROLE_ADMIN || it.userId == user.id }.sortedByDescending { it.startedAtMs }
            call.respondJson(HttpStatusCode.OK, jsonOf(
                "enabled" to enabled,
                "lockedOn" to api.config.enableLinkImport,
                "ytDlp" to tools.status(Tool.YT_DLP).available,
                "ffmpeg" to tools.status(Tool.FFMPEG).available,
                "aria2c" to tools.status(Tool.ARIA2C).available,
                "jobs" to JsonArray(visible.map { it.json() }),
            ))
        }

        // Cancels a running import, or clears a finished one from the list.
        delete("/api/imports/{id}") {
            val user = with(api) { call.authenticated() } ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@delete }
            val job = jobs[call.parameters["id"].orEmpty()]?.takeIf { user.role == ServerUser.ROLE_ADMIN || it.userId == user.id }
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Import not found")); return@delete }
            if (job.state == "queued" || job.state == "running") {
                job.cancelled = true
                job.process?.let { p -> p.descendants().forEach { it.destroyForcibly() }; p.destroyForcibly() }
            } else {
                jobs.remove(job.id)
            }
            call.respondJson(HttpStatusCode.OK, job.json())
        }
    }

    private fun prune() {
        val finished = jobs.values.filter { it.finishedAtMs != null }.sortedByDescending { it.finishedAtMs }
        finished.drop(MAX_FINISHED).forEach { jobs.remove(it.id) }
    }

    // --- running a job ------------------------------------------------------------------------------

    private suspend fun run(job: Job, raw: String) = slots.withPermit {
        if (job.cancelled) { finish(job, "cancelled", "Cancelled"); return@withPermit }
        job.state = "running"
        val result = runCatching {
            when (job.source) {
                Source.DIRECT -> listOf(downloadDirect(job, raw))
                Source.SITE -> downloadWithYtDlp(job, raw)
                Source.MAGNET -> downloadMagnet(job, raw)
            }
        }
        if (job.cancelled) { finish(job, "cancelled", "Cancelled"); return@withPermit }
        result.fold(
            onSuccess = { files ->
                val tracks = files.flatMap { api.scanner.scanRoot(ScanRoot.Local(it)) }.distinctBy { it.id }
                if (tracks.isEmpty()) {
                    finish(job, "error", "Downloaded, but there was no playable audio or video in it")
                    api.activity.record("library", "Import from a link had no media", job.username, level = "warn")
                    return@fold
                }
                api.store.upsertTracks(tracks)
                api.application.launch { api.enrich(tracks) }
                // New videos get their light streaming copies (audio-only, 720p) in the background.
                if (tracks.any { api.streamVariants.eligible(it) }) api.streamVariants.schedule(api.store.tracks())
                job.files = files.map { it.name }
                job.progress = 1.0
                finish(job, "done", "Added ${tracks.size} " + if (tracks.size == 1) "item" else "items")
                api.activity.record("library", "Imported “${files.first().name}”" + (if (files.size > 1) " and ${files.size - 1} more" else "") + " from a link", job.username)
            },
            onFailure = { t ->
                finish(job, "error", t.message ?: "Import failed")
                api.activity.record("library", "Import from a link failed", job.username, level = "warn")
            },
        )
    }

    private fun finish(job: Job, state: String, message: String) {
        job.state = state
        job.message = message
        job.detail = null
        job.process = null
        job.finishedAtMs = System.currentTimeMillis()
    }

    // --- direct files --------------------------------------------------------------------------------

    private fun downloadDirect(job: Job, raw: String): File {
        var uri = URI(raw)
        var response: HttpResponse<java.io.InputStream>? = null
        for (hop in 0..MAX_REDIRECTS) {
            checkHttpUrl(uri)?.let { error(it) }
            val res = http.send(
                HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(2)).header("User-Agent", "resona-server").GET().build(),
                HttpResponse.BodyHandlers.ofInputStream(),
            )
            if (res.statusCode() in 300..399) {
                res.body().close()
                val next = res.headers().firstValue("location").orElse(null) ?: error("The link redirected nowhere")
                uri = uri.resolve(next)
                continue
            }
            if (res.statusCode() != 200) { res.body().close(); error("The link answered HTTP ${res.statusCode()}") }
            response = res
            break
        }
        val res = response ?: error("Too many redirects")
        val type = res.headers().firstValue("content-type").orElse("").substringBefore(';').trim().lowercase()
        val length = res.headers().firstValueAsLong("content-length").orElse(-1)
        val max = maxBytes()
        if (length > max) { res.body().close(); error("The file is larger than the ${max / MB} MB limit") }
        val name = fileName(res.headers().firstValue("content-disposition").orElse(null), uri, type)
            ?: run { res.body().close(); error("That link isn’t an audio or video file") }
        val dir = File(api.uploadsDir, "links").apply { mkdirs() }
        val target = unique(File(dir, name))
        val part = File(dir, ".${target.name}.part")
        try {
            res.body().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    var total = 0L
                    while (true) {
                        if (job.cancelled) error("Cancelled")
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > max) error("The file is larger than the ${max / MB} MB limit")
                        out.write(buf, 0, n)
                        job.progress = if (length > 0) total.toDouble() / length else null
                        job.detail = "${total / MB} MB" + if (length > 0) " of ${length / MB} MB" else ""
                    }
                }
            }
            if (!part.renameTo(target)) error("Couldn’t save the file")
        } finally {
            part.delete()
        }
        return target
    }

    // --- yt-dlp sites ---------------------------------------------------------------------------------

    private fun downloadWithYtDlp(job: Job, raw: String): List<File> {
        // "both" (older clients) means one MP4: it plays as a video, as music (audio only) and with lyrics,
        // so a second MP3 copy of the same thing would only clutter the library.
        val kinds = when (job.format) { "video", "both" -> listOf("video"); else -> listOf("audio") }
        val outDir = File(api.uploadsDir, "youtube").apply { mkdirs() }
        val isYouTube = URI(raw).host.orEmpty().lowercase().let { it.endsWith("youtube.com") || it.endsWith("youtu.be") }
        // The YouTube id in the name lets the server find the video's own thumbnail later.
        val template = if (isYouTube) "%(title).180B [%(id)s].%(ext)s" else "%(title).180B.%(ext)s"
        return kinds.mapIndexed { i, kind ->
            val cmd = mutableListOf(tools.path(Tool.YT_DLP), "--no-playlist", "--newline", "--progress", "--no-colors",
                "--print", "after_move:filepath")
            cmd += tools.ytDlpFfmpegArgs()
            cmd += if (kind == "audio") {
                listOf("-f", "bestaudio/best", "-x", "--audio-format", "mp3", "--audio-quality", "0", "--embed-thumbnail", "--embed-metadata")
            } else {
                // Prefer H.264 + AAC up to 1080p: plays (and seeks) instantly on every phone and TV.
                // The site's "best" is often 4K AV1/VP9, three times the size and decoded in software.
                listOf("-f", "bv*+ba/b", "-S", "vcodec:h264,res:1080,acodec:m4a", "--merge-output-format", "mp4", "--embed-thumbnail", "--embed-metadata")
            }
            // `--` ends option parsing so a crafted link can never act as a flag.
            cmd += listOf("-o", File(outDir, template).absolutePath, "--", raw)
            var produced: File? = null
            val tail = ArrayDeque<String>()
            // A video is fetched as two files (picture, then sound) and then merged: count them so
            // the bar runs once from 0 to 100 instead of twice, and never jumps back.
            val parts = if (kind == "video") 2 else 1
            var part = -1
            runTool(job, cmd, timeoutSeconds("RESONA_YTDLP_TIMEOUT_SECONDS", 1800)) { line ->
                val m = YTDLP_PROGRESS.find(line)
                if (line.startsWith("[download] Destination:")) part = minOf(part + 1, parts - 1)
                if (m != null) {
                    val pct = m.groupValues[1].toDouble() / 100
                    val within = (maxOf(part, 0) + pct) / parts
                    // Leave the last 3% for merging and tagging.
                    val overall = (i + within * 0.97) / kinds.size
                    job.progress = maxOf(job.progress ?: 0.0, overall)
                    job.detail = (if (kinds.size > 1) "${kind.replaceFirstChar { it.uppercase() }}: " else "") +
                        (if (parts > 1) (if (part <= 0) "Video " else "Audio ") else "") + line.removePrefix("[download]").trim()
                } else if (line.startsWith("[Merger]") || line.startsWith("[ExtractAudio]") || line.startsWith("[EmbedThumbnail]") || line.startsWith("[Metadata]")) {
                    job.detail = "Finishing…"
                } else {
                    val f = File(line.trim())
                    if (f.isAbsolute && f.isFile && f.canonicalPath.startsWith(outDir.canonicalPath)) produced = f
                    else if (line.isNotBlank()) { tail.addLast(line.trim()); if (tail.size > 3) tail.removeFirst() }
                }
            }.let { code ->
                if (code != 0) error(ytDlpError(tail.toList(), code))
            }
            produced ?: error("yt-dlp finished without a playable file" + if (!tools.status(Tool.FFMPEG).available) " (ffmpeg isn’t installed)" else "")
        }
    }

    private fun ytDlpError(tail: List<String>, code: Int): String {
        val last = tail.lastOrNull { it.startsWith("ERROR") } ?: tail.lastOrNull()
        return when {
            last == null -> "yt-dlp stopped (code $code)"
            last.contains("Unsupported URL", ignoreCase = true) -> "That site isn’t supported. Try a direct link to the file."
            last.contains("DRM", ignoreCase = true) -> "That media is DRM-protected and can’t be downloaded."
            last.contains("Sign in", ignoreCase = true) || last.contains("confirm you", ignoreCase = true) ->
                "The site asked to sign in or prove you’re not a bot. Updating yt-dlp in Server settings often fixes this."
            else -> last.removePrefix("ERROR:").trim().take(300)
        }
    }

    // --- magnet links ---------------------------------------------------------------------------------

    private fun downloadMagnet(job: Job, raw: String): List<File> {
        val base = File(api.uploadsDir, "torrents").apply { mkdirs() }
        val dir = File(base, job.id.take(8)).apply { mkdirs() }
        val cmd = listOf(
            tools.path(Tool.ARIA2C), "--dir=${dir.absolutePath}", "--seed-time=0", "--follow-torrent=mem",
            "--summary-interval=1", "--console-log-level=warn", "--download-result=hide", "--enable-color=false",
            "--bt-stop-timeout=600", "--max-overall-upload-limit=64K", "--", raw,
        )
        val tail = ArrayDeque<String>()
        val code = runTool(job, cmd, timeoutSeconds("RESONA_TORRENT_TIMEOUT_SECONDS", 6 * 3600)) { line ->
            val m = ARIA_PROGRESS.find(line)
            if (m != null) {
                job.progress = m.groupValues[3].toDouble() / 100
                job.detail = "${m.groupValues[1]} of ${m.groupValues[2]}"
            } else if (line.isNotBlank()) {
                tail.addLast(line.trim()); if (tail.size > 3) tail.removeFirst()
            }
        }
        if (code != 0) { dir.deleteRecursively(); error("The torrent download stopped: " + (tail.lastOrNull() ?: "aria2c code $code").take(300)) }
        val media = dir.walkTopDown().filter { it.isFile && it.extension.lowercase() in MEDIA_EXTENSIONS }.toList()
        if (media.isEmpty()) { dir.deleteRecursively(); error("The torrent had no audio or video files") }
        return listOf(dir)
    }

    // --- helpers --------------------------------------------------------------------------------------

    /** Runs a tool, feeding each output line to [onLine]. Returns the exit code. */
    private fun runTool(job: Job, cmd: List<String>, timeoutSeconds: Long, onLine: (String) -> Unit): Int {
        val proc = try {
            ProcessBuilder(cmd).redirectErrorStream(true).start()
        } catch (t: Throwable) {
            error("Couldn’t start ${File(cmd.first()).name}: ${t.message}")
        }
        job.process = proc
        val reader = Thread {
            runCatching { proc.inputStream.bufferedReader().forEachLine { l -> l.split('\r').forEach(onLine) } }
        }.apply { isDaemon = true; start() }
        val done = proc.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!done) {
            proc.descendants().forEach { it.destroyForcibly() }
            proc.destroyForcibly()
            error("Timed out after ${timeoutSeconds / 60} minutes")
        }
        reader.join(2000)
        if (job.cancelled) error("Cancelled")
        return proc.exitValue()
    }

    private fun maxBytes() = (System.getenv("RESONA_IMPORT_MAX_MB")?.toLongOrNull()?.takeIf { it > 0 } ?: 8192L) * MB

    private fun timeoutSeconds(env: String, default: Long) = System.getenv(env)?.toLongOrNull()?.takeIf { it > 0 } ?: default

    private fun unique(f: File): File {
        if (!f.exists()) return f
        val stem = f.nameWithoutExtension; val ext = f.extension
        return generateSequence(2) { it + 1 }.map { File(f.parentFile, "$stem ($it).$ext") }.first { !it.exists() }
    }

    private fun label(raw: String, source: Source): String = when (source) {
        Source.MAGNET -> magnetName(raw) ?: "Magnet link"
        else -> runCatching { URI(raw).let { it.host + it.rawPath.take(60) } }.getOrDefault(raw.take(80))
    }

    companion object {
        const val SETTING_ENABLED = "link_import"
        private const val MB = 1024L * 1024L
        private const val MAX_REDIRECTS = 5
        private const val MAX_FINISHED = 30
        private val YTDLP_PROGRESS = Regex("""\[download]\s+([\d.]+)%""")
        private val ARIA_PROGRESS = Regex("""\[#\w+\s+([\d.]+\w*B)/([\d.]+\w*B)\((\d+)%\)""")
        private val MAGNET = Regex("""^magnet:\?(?:.*&)?xt=urn:bt(?:ih|mh):[A-Za-z0-9]+""", RegexOption.IGNORE_CASE)

        val MEDIA_EXTENSIONS = setOf(
            "mp3", "m4a", "m4b", "aac", "flac", "wav", "ogg", "oga", "opus", "aiff", "aif", "wma", "ape", "wv", "alac", "mpc",
            "dsf", "dff", "mp4", "m4v", "mkv", "webm", "mov", "avi",
        )
        private val TYPE_EXTENSIONS = mapOf(
            "audio/mpeg" to "mp3", "audio/mp3" to "mp3", "audio/mp4" to "m4a", "audio/x-m4a" to "m4a", "audio/aac" to "aac",
            "audio/flac" to "flac", "audio/x-flac" to "flac", "audio/wav" to "wav", "audio/x-wav" to "wav", "audio/ogg" to "ogg",
            "audio/opus" to "opus", "audio/webm" to "webm", "video/mp4" to "mp4", "video/webm" to "webm",
            "video/x-matroska" to "mkv", "video/quicktime" to "mov",
        )

        /**
         * What kind of link this is, or why it can't be imported. http(s) links to a file with a
         * media extension download directly; other pages go to yt-dlp, unless the server answers
         * with an audio/video type (then they download directly too).
         */
        fun classify(raw: String): Result<Source> = runCatching {
            if (raw.isEmpty()) error("Paste a link first")
            if (raw.startsWith("-")) error("Invalid link")
            if (raw.startsWith("magnet:", ignoreCase = true)) {
                if (!MAGNET.containsMatchIn(raw)) error("That magnet link has no torrent hash")
                return@runCatching Source.MAGNET
            }
            val uri = runCatching { URI(raw) }.getOrNull() ?: error("That doesn’t look like a link")
            checkHttpUrl(uri)?.let { error(it) }
            val ext = uri.path.orEmpty().substringAfterLast('/').substringAfterLast('.', "").lowercase()
            if (ext in MEDIA_EXTENSIONS) Source.DIRECT else Source.SITE
        }

        /** Null when [uri] is a public http(s) address; otherwise why it isn't allowed. */
        fun checkHttpUrl(uri: URI): String? {
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return "Only http(s) and magnet links can be imported"
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return "The link has no host"
            val addrs = runCatching { InetAddress.getAllByName(host).toList() }.getOrNull() ?: return null // yt-dlp will report it
            if (addrs.any { isPrivate(it) }) return "Links to private or local network addresses aren’t allowed"
            return null
        }

        private fun isPrivate(a: InetAddress): Boolean =
            a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress || a.isMulticastAddress ||
                (a is Inet6Address && (a.address[0].toInt() and 0xFE) == 0xFC) || // fc00::/7 unique local
                (a.address.size == 4 && (a.address[0].toInt() and 0xFF) == 100 && (a.address[1].toInt() and 0xC0) == 64) // 100.64/10 CGNAT (Tailscale)

        fun magnetName(raw: String): String? =
            raw.substringAfter('?', "").split('&').firstOrNull { it.startsWith("dn=") }
                ?.let { runCatching { URLDecoder.decode(it.removePrefix("dn="), Charsets.UTF_8) }.getOrNull() }
                ?.take(120)?.ifBlank { null }

        /** A safe file name from the response, or null when it isn't audio/video. */
        fun fileName(disposition: String?, uri: URI, type: String): String? {
            val fromHeader = disposition?.let { Regex("""filename\*?=(?:UTF-8'')?"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
                ?.let { runCatching { URLDecoder.decode(it, Charsets.UTF_8) }.getOrDefault(it) }
            val fromPath = uri.path.orEmpty().substringAfterLast('/').let { runCatching { URLDecoder.decode(it, Charsets.UTF_8) }.getOrDefault(it) }
            var name = (fromHeader ?: fromPath).replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim().trimStart('.').take(180)
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext !in MEDIA_EXTENSIONS) {
                val byType = TYPE_EXTENSIONS[type] ?: return null
                name = (name.ifBlank { "download" }) + "." + byType
            }
            return name.ifBlank { null }
        }
    }
}

