package app.resona.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import app.resona.AppSettings
import app.resona.BuildConfig
import app.resona.core.player.ResonaPlaybackService
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Where an update is, for the banner and Settings. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val fraction: Float) : UpdateState
    data class Ready(val release: AppRelease) : UpdateState
    data class Installing(val release: AppRelease) : UpdateState
    data class Failed(val problem: UpdateProblem, val release: AppRelease? = null) : UpdateState
}

enum class UpdateProblem { NoConnection, BadFile, OtherSignature, InstallFailed }

/**
 * Updates the app from the project's GitHub releases, without an app store.
 *
 * Looks for a newer version when the app opens (at most every [CHECK_EVERY_MS]) and offers it. With
 * "Update automatically" on, the new version downloads by itself on an unmetered network and is
 * installed once the app is in the background and nothing plays (Android 12+; before that Android
 * always asks). Android asks the user to allow Resona to install apps the first time.
 *
 * A file is only handed to Android after it matches the release's SHA-256 and is this same app, newer,
 * and signed with the same key as the installed copy. The request says nothing about the user: no
 * id, no account, no device details. Off in debug builds, which have another package name.
 */
class AppUpdater(context: Context, private val settings: AppSettings) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }
    private val dir get() = File(app.cacheDir, "updates")
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    val enabled = !BuildConfig.DEBUG
    private var job: Job? = null
    private var foreground = false

    /** Android wants the user to confirm; shown at once in the foreground, else on the next open. */
    private var confirmation: Intent? = null

    /** When this run of the app last looked; [AppSettings.lastUpdateCheckMs] covers earlier ones. */
    private var checkedAtMs = 0L

    /** Waiting for the user to come back from Android's "install unknown apps" page. */
    private var installAfterPermission: AppRelease? = null

    fun onForeground() {
        foreground = true
        confirmation?.let { showConfirmation(it) }
        installAfterPermission?.let {
            installAfterPermission = null
            if (state.value is UpdateState.Ready && app.packageManager.mayInstall()) return install(it, silent = false)
        }
        if (enabled && settings.checkForUpdates && state.value.isResting() &&
            System.currentTimeMillis() - maxOf(checkedAtMs, settings.lastUpdateCheckMs) !in 0 until CHECK_EVERY_MS
        ) check(manual = false)
    }

    fun onBackground() {
        foreground = false
        val ready = state.value as? UpdateState.Ready ?: return
        if (settings.autoUpdate && canInstallSilently()) install(ready.release, silent = true)
    }

    private fun UpdateState.isResting() = this is UpdateState.Idle || this is UpdateState.UpToDate || this is UpdateState.Failed || this is UpdateState.Available

    fun check(manual: Boolean) {
        if (!enabled || job?.isActive == true) return
        val before = _state.value
        job = scope.launch {
            if (manual) _state.value = UpdateState.Checking
            try {
                val latest = withContext(Dispatchers.IO) { fetchLatest() }
                checkedAtMs = System.currentTimeMillis()
                val newer = latest != null && Releases.isNewer(latest.version, BuildConfig.VERSION_NAME)
                // An update still waiting is offered again the next time the app starts.
                if (!newer || latest?.version == settings.dismissedUpdate) settings.lastUpdateCheckMs = checkedAtMs
                if (latest == null || !newer) {
                    withContext(Dispatchers.IO) { dir.deleteRecursively() }
                    _state.value = UpdateState.UpToDate
                    return@launch
                }
                _state.value = UpdateState.Available(latest)
                if (settings.autoUpdate && isUnmetered()) fetch(latest)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                _state.value = if (manual) UpdateState.Failed(UpdateProblem.NoConnection) else before
            }
        }
    }

    /** The user chose to update: download, then install. */
    fun update(release: AppRelease) {
        if (!enabled || job?.isActive == true) return
        settings.dismissedUpdate = null
        job = scope.launch { if (fetch(release)) install(release, silent = false) }
    }

    fun install(release: AppRelease) = install(release, silent = false)

    fun dismiss(release: AppRelease) { settings.dismissedUpdate = release.version }

    private fun fetchLatest(): AppRelease? =
        http.newCall(Request.Builder().url(Releases.LATEST_URL).header("Accept", "application/vnd.github+json").header("User-Agent", "Resona").build())
            .execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                Releases.parse(r.body?.string().orEmpty())
            }

    private fun fileFor(release: AppRelease) = File(dir, "resona-${release.version}.apk")

    /** Downloads and checks [release]; true when it is ready to install. */
    private suspend fun fetch(release: AppRelease): Boolean {
        _state.value = UpdateState.Downloading(release, 0f)
        val problem = try {
            withContext(Dispatchers.IO) {
                val file = fileFor(release)
                if (!file.isFile || sha256(file) != release.sha256) download(release, file)
                val problem = when {
                    sha256(file) != release.sha256 -> UpdateProblem.BadFile
                    else -> inspect(file)
                }
                if (problem != null) file.delete()
                problem
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            UpdateProblem.NoConnection
        }
        _state.value = if (problem == null) UpdateState.Ready(release) else UpdateState.Failed(problem, release)
        return problem == null
    }

    private suspend fun download(release: AppRelease, target: File) {
        dir.deleteRecursively() // earlier versions
        dir.mkdirs()
        val part = File(dir, target.name + ".part")
        http.newCall(Request.Builder().url(release.apkUrl).header("User-Agent", "Resona").build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val input = r.body?.byteStream() ?: throw IOException("empty")
            part.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > release.sizeBytes) throw IOException("larger than announced")
                    out.write(buffer, 0, n)
                    _state.value = UpdateState.Downloading(release, total.toFloat() / release.sizeBytes)
                }
            }
        }
        if (!part.renameTo(target)) throw IOException("could not save")
    }

    /** This app, a later version, the same signing key; anything else is refused. */
    private fun inspect(file: File): UpdateProblem? {
        val pm = app.packageManager
        val update = pm.getPackageArchiveInfo(file.path, SIGNATURE_FLAGS) ?: return UpdateProblem.BadFile
        val installed = pm.getPackageInfo(app.packageName, SIGNATURE_FLAGS)
        if (update.packageName != app.packageName || code(update) <= code(installed)) return UpdateProblem.BadFile
        val ours = signers(installed)
        // Older Android versions can't always read an archive's signers; Android itself still
        // refuses an update signed with another key.
        val theirs = signers(update)
        return if (theirs.isNotEmpty() && ours.isNotEmpty() && ours != theirs) UpdateProblem.OtherSignature else null
    }

    private fun install(release: AppRelease, silent: Boolean) {
        val file = fileFor(release)
        if (!app.packageManager.mayInstall()) {
            if (!silent) {
                installAfterPermission = release
                askToAllowInstalls()
            }
            return
        }
        if (silent && ResonaPlaybackService.isPlaying) return
        _state.value = UpdateState.Installing(release)
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    // Checked again: time may have passed since the download.
                    if (sha256(file) != release.sha256 || inspect(file) != null) throw IOException("changed")
                    val installer = app.packageManager.packageInstaller
                    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                        setAppPackageName(app.packageName)
                        setSize(file.length())
                        if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    }
                    val id = installer.createSession(params)
                    installer.openSession(id).use { session ->
                        session.openWrite("resona.apk", 0, file.length()).use { out ->
                            file.inputStream().use { it.copyTo(out) }
                            session.fsync(out)
                        }
                        // Playback or the user may have come back while the file was copied.
                        if (silent && withContext(Dispatchers.Main) { foreground || ResonaPlaybackService.isPlaying }) {
                            session.abandon()
                            withContext(Dispatchers.Main) { _state.value = UpdateState.Ready(release) }
                            return@withContext
                        }
                        val result = Intent(app, UpdateResultReceiver::class.java).setPackage(app.packageName)
                        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                        session.commit(PendingIntent.getBroadcast(app, id, result, flags).intentSender)
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                _state.value = UpdateState.Failed(UpdateProblem.InstallFailed, release)
            }
        }
    }

    /** What Android answered. On success it restarts nothing: the app is simply replaced and closed. */
    internal fun onInstallResult(intent: Intent) {
        val release = (state.value as? UpdateState.Installing)?.release
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                if (foreground) showConfirmation(confirm) else confirmation = confirm
            }
            PackageInstaller.STATUS_SUCCESS -> _state.value = UpdateState.UpToDate
            PackageInstaller.STATUS_FAILURE_ABORTED -> release?.let { _state.value = UpdateState.Ready(it) }
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                _state.value = UpdateState.Failed(UpdateProblem.OtherSignature, release)
            else -> _state.value = UpdateState.Failed(UpdateProblem.InstallFailed, release)
        }
    }

    private fun showConfirmation(confirm: Intent) {
        confirmation = null
        runCatching { app.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun canInstallSilently() = Build.VERSION.SDK_INT >= 31 && app.packageManager.mayInstall()

    private fun PackageManager.mayInstall() = Build.VERSION.SDK_INT < 26 || canRequestPackageInstalls()

    /** Whether the user still has to allow Resona to install apps (Android's own setting). */
    fun needsPermission(): Boolean = enabled && !app.packageManager.mayInstall()

    fun askToAllowInstalls() {
        if (Build.VERSION.SDK_INT < 26) return
        val uri = Uri.parse("package:${app.packageName}")
        runCatching { app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            // Some TVs have only the general page.
            .recoverCatching { app.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun isUnmetered(): Boolean =
        (app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered == false

    private fun code(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()

    private fun signers(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else @Suppress("DEPRECATION") info.signatures
        return signatures.orEmpty().map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }.toSet()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return hex(digest.digest())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private companion object {
        const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
        @Suppress("DEPRECATION")
        val SIGNATURE_FLAGS = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    }
}

/** Android's answer to an install; not exported, so only the system (through our PendingIntent) reaches it. */
class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as? app.resona.ResonaApplication)?.dependencies?.appUpdater?.onInstallResult(intent)
    }
}
