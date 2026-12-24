package app.resona.server.streaming

import app.resona.server.ServerLog
import app.resona.server.shared.ServerTrack
import app.resona.server.shared.TrackKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Lighter copies of video tracks for streaming, made with ffmpeg and kept in `<data>/streams/`:
 *
 * - **audio**: just the sound of a video (AAC in MP4, copied without re-encoding when it already is
 *   AAC or MP3). Playing a music video "as a song" then sends ~5 MB instead of 100+ MB.
 * - **video**: H.264/AAC at most 1280×720, ~2.5 Mbit/s, moov first ("faststart"). Starts at once
 *   on any phone or TV, including sources in AV1/VP9 or 4K that phones can only decode in software.
 *
 * - **low**: ~96 kbit/s AAC of any song or video's sound, for slow connections (a 30 MB FLAC becomes
 *   ~3 MB). Made only when a player asks for it; files already near that size are sent as they are.
 *
 * All are plain files served with byte ranges, so seeking, caching and every client work as with
 * the original. The originals are never touched. A copy is keyed by the track id plus the source
 * file's size and modification time, so editing or replacing a file makes a fresh copy.
 *
 * Audio copies take a second or two and are also made on demand; video copies are made one at a
 * time in the background, at low priority, after each library scan.
 */
class StreamVariants(
    dataDir: File,
    private val ffmpegPath: () -> String,
    private val log: ServerLog,
    private val scope: CoroutineScope,
) {
    enum class Kind(val id: String, val fileName: String, val mimeType: String) {
        AUDIO("audio", "audio.m4a", "audio/mp4"),
        VIDEO("video", "video-720p.mp4", "video/mp4"),
        LOW("low", "audio-low.m4a", "audio/mp4"),
        ;

        companion object { fun of(id: String?) = entries.firstOrNull { it.id == id?.lowercase() } }
    }

    /** What the dashboard and clients see about the background work. */
    data class Status(
        val enabled: Boolean,
        val running: Boolean,
        val videos: Int,
        val audioReady: Int,
        val videoReady: Int,
        val failed: Int,
        val currentTitle: String?,
        val currentKind: String?,
        /** 0..1 for the item being made, when ffmpeg reports it. */
        val currentProgress: Double?,
        val bytesOnDisk: Long,
    )

    val root = File(dataDir, "streams")
    private val enabled = System.getenv("RESONA_STREAM_OPTIMIZE")?.lowercase() !in setOf("0", "false", "off", "no")
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<File?>>()
    private val failedKeys = ConcurrentHashMap.newKeySet<String>()
    private val workerLock = Mutex()
    private var worker: Job? = null

    @Volatile private var videos: List<ServerTrack> = emptyList()
    @Volatile private var running = false
    @Volatile private var currentTitle: String? = null
    @Volatile private var currentKind: Kind? = null
    @Volatile private var currentProgress: Double? = null

    /** Whether [track] can have a [kind] copy: any local file for LOW (unless already small), else videos. */
    private fun canMake(track: ServerTrack, kind: Kind): Boolean = when (kind) {
        Kind.LOW -> track.kind == TrackKind.LOCAL && track.durationMs > 0 && File(track.path).isFile &&
            track.sizeBytes * 8 / track.durationMs > LOW_WORTH_KBPS // bits per ms = kbit/s
        else -> eligible(track)
    }

    /** A local video file: the only tracks that get copies made ahead of time. */
    fun eligible(track: ServerTrack): Boolean =
        track.kind == TrackKind.LOCAL && track.mimeType?.startsWith("video/") == true && File(track.path).isFile

    /** The finished copy, or null while it doesn't exist (yet). */
    fun ready(track: ServerTrack, kind: Kind): File? =
        if (!canMake(track, kind)) null else File(dirFor(track), kind.fileName).takeIf { it.isFile && it.length() > 0 }

    /**
     * The copy, made now if needed (callers wait; concurrent callers share one ffmpeg run). Null when
     * it can't be made (no ffmpeg, a broken file): stream the original then.
     */
    suspend fun ensure(track: ServerTrack, kind: Kind): File? {
        if (!canMake(track, kind) || !enabled) return null
        ready(track, kind)?.let { return it }
        val key = keyFor(track, kind)
        if (key in failedKeys) return null
        val mine = CompletableDeferred<File?>()
        val existing = inFlight.putIfAbsent(key, mine)
        if (existing != null) return existing.await()
        return try {
            val out = withContext(Dispatchers.IO) { build(track, kind) }
            if (out == null) failedKeys += key
            mine.complete(out)
            out
        } catch (t: Throwable) {
            mine.complete(null)
            throw t
        } finally {
            inFlight.remove(key)
        }
    }

    /** After a scan: drop copies of files that are gone or changed, then make the missing ones. */
    fun schedule(tracks: List<ServerTrack>) {
        val list = tracks.filter { eligible(it) }
        videos = list
        failedKeys.clear()
        scope.launch(Dispatchers.IO) {
            runCatching { removeStale(tracks.filter { it.kind == TrackKind.LOCAL }) }.onFailure { log.warn("stream copies: cleanup failed: ${it.message}") }
        }
        if (!enabled || list.isEmpty()) return
        scope.launch {
            workerLock.withLock {
                worker?.cancel()
                worker = scope.launch(Dispatchers.IO) { work(list) }
            }
        }
    }

    fun status(): Status {
        val list = videos
        return Status(
            enabled = enabled,
            running = running,
            videos = list.size,
            audioReady = list.count { ready(it, Kind.AUDIO) != null },
            videoReady = list.count { ready(it, Kind.VIDEO) != null },
            failed = failedKeys.size,
            currentTitle = currentTitle,
            currentKind = currentKind?.id,
            currentProgress = currentProgress,
            bytesOnDisk = if (root.isDirectory) root.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L,
        )
    }

    /** Track ids whose [kind] copy is ready. */
    fun readyIds(kind: Kind): List<String> = videos.filter { ready(it, kind) != null }.map { it.id }

    // --- work ---------------------------------------------------------------------------------------

    private suspend fun work(list: List<ServerTrack>) {
        running = true
        try {
            // Sound first for everything (seconds each), then pictures (minutes each).
            for (kind in listOf(Kind.AUDIO, Kind.VIDEO)) {
                for (track in list) {
                    if (ready(track, kind) != null) continue
                    currentTitle = track.title; currentKind = kind; currentProgress = null
                    runCatching { ensure(track, kind) }.onFailure { log.warn("stream copy failed for ${track.id}: ${it.message}") }
                }
            }
        } finally {
            running = false; currentTitle = null; currentKind = null; currentProgress = null
        }
    }

    private fun build(track: ServerTrack, kind: Kind): File? {
        val source = File(track.path)
        val dir = dirFor(track).apply { mkdirs() }
        val out = File(dir, kind.fileName)
        val tmp = File(dir, kind.fileName + ".part")
        val started = System.currentTimeMillis()
        val ok = when (kind) {
            Kind.AUDIO -> {
                val codec = probeAudioCodec(source)
                // AAC and MP3 fit in MP4 as they are: no re-encoding, done in about a second.
                (codec in setOf("aac", "mp3") && runFfmpeg(audioArgs(source, tmp, copy = true), track, kind)) ||
                    runFfmpeg(audioArgs(source, tmp, copy = false), track, kind)
            }
            Kind.VIDEO -> runFfmpeg(videoArgs(source, tmp), track, kind)
            Kind.LOW -> runFfmpeg(lowArgs(source, tmp), track, kind)
        }
        if (!ok || !tmp.isFile || tmp.length() == 0L) { tmp.delete(); return null }
        if (!tmp.renameTo(out)) { tmp.delete(); return null }
        log.info("stream copy ${kind.id} ready for “${track.title}”: ${out.length() / 1024} KB in ${(System.currentTimeMillis() - started) / 1000}s")
        return out
    }

    private fun audioArgs(source: File, tmp: File, copy: Boolean): List<String> = listOf(
        "-i", source.absolutePath, "-map", "0:a:0", "-vn", "-sn", "-dn",
    ) + (if (copy) listOf("-c:a", "copy") else listOf("-c:a", "aac", "-b:a", "192k")) + listOf(
        "-map_metadata", "0", "-movflags", "+faststart", "-f", "mp4", tmp.absolutePath,
    )

    private fun lowArgs(source: File, tmp: File): List<String> = listOf(
        "-i", source.absolutePath, "-map", "0:a:0", "-vn", "-sn", "-dn",
        "-c:a", "aac", "-b:a", "96k", "-ac", "2",
        "-map_metadata", "0", "-movflags", "+faststart", "-f", "mp4", tmp.absolutePath,
    )

    private fun videoArgs(source: File, tmp: File): List<String> = listOf(
        // `V` (not `v`) skips cover pictures that some files carry as an extra "video" stream.
        "-i", source.absolutePath, "-map", "0:V:0", "-map", "0:a:0?", "-sn", "-dn",
        "-vf", "scale=w='min(1280,iw)':h='min(720,ih)':force_original_aspect_ratio=decrease:force_divisible_by=2",
        "-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-maxrate", "2500k", "-bufsize", "5000k",
        "-profile:v", "high", "-pix_fmt", "yuv420p",
        "-c:a", "aac", "-b:a", "160k", "-ac", "2",
        "-map_metadata", "0", "-movflags", "+faststart", "-f", "mp4", tmp.absolutePath,
    )

    /** Runs ffmpeg at low priority, following its progress. True when it exits cleanly. */
    private fun runFfmpeg(args: List<String>, track: ServerTrack, kind: Kind): Boolean {
        val cmd = mutableListOf<String>()
        if (NICE.canExecute()) cmd += listOf(NICE.absolutePath, "-n", "15")
        cmd += listOf(ffmpegPath(), "-hide_banner", "-nostdin", "-y", "-loglevel", "error", "-progress", "pipe:1", "-nostats")
        cmd += args
        val proc = runCatching { ProcessBuilder(cmd).redirectErrorStream(true).start() }
            .getOrElse { log.warn("stream copies: can't start ffmpeg: ${it.message}"); return false }
        val totalUs = track.durationMs * 1000.0
        val tail = ArrayDeque<String>()
        val reader = Thread {
            runCatching {
                proc.inputStream.bufferedReader().forEachLine { line ->
                    if (line.startsWith("out_time_us=") || line.startsWith("out_time_ms=")) {
                        val us = line.substringAfter('=').toLongOrNull()
                        if (us != null && totalUs > 0 && currentKind == kind && currentTitle == track.title) {
                            currentProgress = (us / totalUs).coerceIn(0.0, 1.0)
                        }
                    } else if ('=' !in line && line.isNotBlank()) {
                        synchronized(tail) { tail.addLast(line); if (tail.size > 3) tail.removeFirst() }
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        val finished = proc.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)
        if (!finished) proc.destroyForcibly()
        reader.join(2_000)
        val ok = finished && proc.exitValue() == 0
        if (!ok) log.warn("stream copy ${kind.id} for “${track.title}” failed: " + synchronized(tail) { tail.joinToString(" | ") }.take(300))
        return ok
    }

    private fun probeAudioCodec(source: File): String? {
        val ffmpeg = File(ffmpegPath())
        val probe = if (ffmpeg.isAbsolute) File(ffmpeg.parentFile, ffmpeg.name.replace("ffmpeg", "ffprobe")).absolutePath else "ffprobe"
        return runCatching {
            val p = ProcessBuilder(probe, "-v", "error", "-select_streams", "a:0", "-show_entries", "stream=codec_name", "-of", "csv=p=0", source.absolutePath)
                .redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            if (p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0) out.lines().firstOrNull()?.trim()?.lowercase() else null
        }.getOrNull()
    }

    private fun removeStale(current: List<ServerTrack>) {
        if (!root.isDirectory) return
        val keep = current.map { dirFor(it).name }.toSet()
        root.listFiles()?.filter { it.isDirectory && it.name !in keep }?.forEach { it.deleteRecursively() }
        // Leftovers of runs cut short by a restart.
        root.walkTopDown().filter { it.isFile && it.name.endsWith(".part") && it.parentFile.name !in inFlight.keys.map { k -> k.substringBefore('/') } }
            .forEach { it.delete() }
    }

    private fun dirFor(track: ServerTrack): File {
        val f = File(track.path)
        val digest = MessageDigest.getInstance("SHA-256").digest("${track.id}|${f.length()}|${f.lastModified()}".toByteArray())
        return File(root, digest.take(12).joinToString("") { "%02x".format(it) })
    }

    private fun keyFor(track: ServerTrack, kind: Kind) = dirFor(track).name + "/" + kind.id

    private companion object {
        val NICE = File("/usr/bin/nice")
        const val TIMEOUT_MINUTES = 90L
        /** Below this overall bitrate a LOW copy wouldn't save enough to be worth making. */
        const val LOW_WORTH_KBPS = 140L
    }
}
