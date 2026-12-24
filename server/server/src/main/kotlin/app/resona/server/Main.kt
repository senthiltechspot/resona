package app.resona.server

import app.resona.scanner.Scanner
import app.resona.server.auth.SessionManager
import app.resona.server.lyrics.LrcLibClient
import app.resona.server.lyrics.LyricsEngine
import app.resona.server.lyrics.LocalLrcFinder
import app.resona.server.metadata.MetadataEngine
import app.resona.server.metadata.MusicBrainzClient
import app.resona.server.metadata.ThumbnailSelector
import app.resona.server.routes.ServerApi
import app.resona.server.shared.ScanRoot
import app.resona.server.shared.ServerUser
import app.resona.server.sqlite.ServerStore
import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.mindrot.jbcrypt.BCrypt
import java.io.File
import java.util.UUID

fun main(args: Array<String>) {
    // Forgotten username or password: a one-time code for the running server, made here (only
    // someone with access to this machine can), then exit.
    if (args.contains("--recovery-code")) {
        val config = ServerConfig.fromArgs(args.filterNot { it == "--recovery-code" || it == "--tray" || it == "--no-tray" }.toTypedArray())
        val code = app.resona.server.auth.RecoveryCodes(config.dataDir).create()
        println(
            """
            |Recovery code: $code   (works once, for 30 minutes)
            |
            |Open  http://localhost:${config.port}/#/recover/$code
            |on this computer (or open Resona anywhere, choose "Forgot username or password?" and
            |type the code). You'll see the account names and can set a new password.
            """.trimMargin(),
        )
        return
    }
    // Double-clicked on a desktop (the macOS/Windows/Linux installers): run with a menu bar /
    // system tray icon that shows the status and what's left to set up. Headless: plain server.
    val tray = app.resona.server.desktop.DesktopTray.createIfWanted(args)
    val serverArgs = args.filterNot { it == "--tray" || it == "--no-tray" }.toTypedArray()
    if (tray != null) { tray.run(serverArgs); return }
    runBlocking { ServerApp(ServerConfig.fromArgs(serverArgs)).start() }
}

data class ServerConfig(
    val host: String = "127.0.0.1",
    val port: Int = 8169,
    val dataDir: File = File(System.getProperty("user.home"), ".resona/server"),
    val scanRoots: List<ScanRoot> = emptyList(),
    val adminUser: String? = null,
    val adminPassword: String? = null,
    /** With [adminPassword]: reset that account's password on startup and invalidate its sessions. */
    val resetAdminPassword: Boolean = false,
    /** Allow importing media from links with yt-dlp. Off by default (copyright and store-policy risk). */
    val enableLinkImport: Boolean = false,
) {
    companion object {
        private fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

        /** Placeholders from docs and examples, and the most-guessed passwords. */
        private val WEAK_PASSWORDS = setOf(
            "change-me", "changeme", "change_me", "password", "password1", "admin", "administrator",
            "resona", "resona-admin", "12345678", "123456789", "qwertyui", "letmein1",
        )

        /** Why [password] can't be used for an admin account, or null when it's acceptable. */
        fun adminPasswordProblem(password: String): String? = when {
            password.length < 8 -> "it is shorter than 8 characters"
            password.lowercase() in WEAK_PASSWORDS -> "it is a placeholder or a commonly guessed password"
            password.toSet().size < 4 -> "it uses too few different characters"
            else -> null
        }

        private val USAGE = """
            Resona server — self-hosted music & video streaming.

            Usage: resona-server [options]

              --host <host>              Bind address (default 127.0.0.1, env RESONA_HOST)
              --port <port>              Port (default 8169, env RESONA_PORT)
              --data-dir <dir>           Database + uploads directory (env RESONA_DATA_DIR)
              --scan-root <dir>          Media folder to scan (repeatable, env RESONA_SCAN_ROOTS)
              --webdav-url <url>         WebDAV library to scan (env RESONA_WEBDAV_URL)
              --webdav-user <user>       WebDAV username (env RESONA_WEBDAV_USER)
              --webdav-pass <pass>       WebDAV password (env RESONA_WEBDAV_PASS)
              --admin-user <user>        Bootstrap admin username (env RESONA_ADMIN_USER)
              --admin-password <pass>    Bootstrap admin password (env RESONA_ADMIN_PASSWORD)
              --reset-admin-password     Reset that account's password on startup (needs --admin-password,
                                         env RESONA_RESET_ADMIN_PASSWORD=1)
              --recovery-code            Forgot a username or password? Prints a one-time code and link
                                         for the running server (same --data-dir), then exits
              --enable-link-import       Allow importing media from links with yt-dlp (off by default,
                                         env RESONA_ENABLE_LINK_IMPORT=1)
              --tray / --no-tray         Force or turn off the menu bar / system tray icon (on by
                                         default when started from a desktop installer)
              --help                     Show this help

            Web player: http://<host>:<port>/   Dashboard: http://<host>:<port>/dashboard
        """.trimIndent()

        fun fromArgs(args: Array<String>): ServerConfig {
            if (args.contains("--help") || args.contains("-h")) {
                println(USAGE)
                kotlin.system.exitProcess(0)
            }
            var host = env("RESONA_HOST") ?: "127.0.0.1"
            var port = env("RESONA_PORT")?.toIntOrNull() ?: 8169
            var dataDir = File(env("RESONA_DATA_DIR") ?: File(System.getProperty("user.home"), ".resona/server").path)
            val roots = mutableListOf<ScanRoot>()
            env("RESONA_SCAN_ROOTS")?.split(File.pathSeparator)
                ?.filter { it.isNotBlank() }
                ?.forEach { roots += ScanRoot.Local(File(it)) }
            var adminUser: String? = env("RESONA_ADMIN_USER")
            var adminPassword: String? = env("RESONA_ADMIN_PASSWORD")
            var resetAdminPassword = env("RESONA_RESET_ADMIN_PASSWORD")?.lowercase() in setOf("1", "true", "yes")
            var enableLinkImport = env("RESONA_ENABLE_LINK_IMPORT")?.lowercase() in setOf("1", "true", "yes")
            var webdavUrl: String? = env("RESONA_WEBDAV_URL")
            var webdavUser: String? = env("RESONA_WEBDAV_USER")
            var webdavPass: String? = env("RESONA_WEBDAV_PASS")
            var i = 0
            fun next(): String { i++; return args[i] }
            while (i < args.size) {
                when (args[i]) {
                    "--host" -> host = next()
                    "--port" -> port = next().toInt()
                    "--data-dir" -> dataDir = File(next())
                    "--scan-root" -> roots += ScanRoot.Local(File(next()))
                    "--webdav-url" -> webdavUrl = next()
                    "--webdav-user" -> webdavUser = next()
                    "--webdav-pass" -> webdavPass = next()
                    "--admin-user" -> adminUser = next()
                    "--admin-password" -> adminPassword = next()
                    "--reset-admin-password" -> resetAdminPassword = true
                    "--enable-link-import" -> enableLinkImport = true
                    else -> throw IllegalArgumentException("Unknown argument: ${args[i]} (try --help)")
                }
                i++
            }
            if (webdavUrl != null) roots += ScanRoot.WebDav(webdavUrl, webdavUser, webdavPass)
            return ServerConfig(host, port, dataDir, roots, adminUser, adminPassword, resetAdminPassword, enableLinkImport)
        }
    }
}

class ServerApp(val config: ServerConfig) {
    /** What the desktop tray wants to hear about. All callbacks are optional. */
    interface Listener {
        fun onListening() {}
    }

    /** True until the first account is created (in the browser, or from RESONA_ADMIN_PASSWORD). */
    val needsSetup: Boolean get() = store.users().isEmpty()
    var listener: Listener? = null

    /** Available once [start] has set the server up. */
    @Volatile var api: ServerApi? = null
        private set

    private val store = ServerStore(config.dataDir)
    private val sessions = SessionManager(store)
    private val scanner = Scanner()
    private val log = ServerLog("resona-server")
    private val metadataEngine = MetadataEngine(store, MusicBrainzClient(), ThumbnailSelector(store), log)
    private val lyricsEngine = LyricsEngine(store, LocalLrcFinder, LrcLibClient(), log)

    suspend fun start() {
        bootstrapAdmin()
        val server = embeddedServer(CIO, host = config.host, port = config.port) { }
        val api = ServerApi(
            store, sessions, scanner, config, log, server.application,
            enrich = { newTracks ->
                metadataEngine.enrich(newTracks)
                lyricsEngine.enrich(newTracks)
            },
            enrichLyrics = { lyricsEngine.enrich(it) },
            enrichMetadata = { metadataEngine.enrich(it) },
        )
        api.routes()
        this.api = api
        // Scan all roots (user-configured + uploads) in the background so the server is reachable
        // immediately; until the scan finishes it serves the library from the last run. Enrichment
        // (public APIs, slow) then runs in the background too (engines skip tracks with data).
        server.application.launch {
            runCatching { api.scanLibrary("startup") }.onFailure { log.warn("startup scan failed: ${it.message}") }
        }
        Runtime.getRuntime().addShutdownHook(Thread { server.stop() })
        // Binds the port (throws when it is taken), then blocks the main thread until the server
        // is stopped, so the process stays up (engine threads are daemons).
        server.start(wait = false)
        log.info("listening on http://${config.host}:${config.port} (data: ${config.dataDir})")
        val discovery = app.resona.server.net.LanDiscovery(config.host, config.port, log).also { it.start() }
        listener?.onListening()
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            discovery.close()
        }
    }

    /** A one-time recovery code for a forgotten username or password (desktop tray). */
    fun recoveryCode(): String {
        log.info("recovery code made from the desktop app")
        return app.resona.server.auth.RecoveryCodes(config.dataDir).create()
    }

    private fun bootstrapAdmin() {
        // A configured admin password is only used for a new admin or a reset: refuse weak ones then.
        val willUsePassword = store.users().isEmpty() || config.resetAdminPassword
        config.adminPassword?.takeIf { willUsePassword }?.let { pw ->
            ServerConfig.adminPasswordProblem(pw)?.let { why ->
                System.err.println("Refusing to start: the admin password (--admin-password / RESONA_ADMIN_PASSWORD) can't be used because $why. Choose a stronger one, or leave it unset and create the admin account in your browser.")
                kotlin.system.exitProcess(2)
            }
        }
        val existing = store.users()
        if (existing.isEmpty()) {
            val password = config.adminPassword
            if (password == null) {
                // No made-up credentials: whoever sets the server up creates the account in the browser.
                log.info("no accounts yet: open http://localhost:${config.port}/ to create the admin account")
                return
            }
            val username = config.adminUser ?: "admin"
            val user = ServerUser(id = "user-" + UUID.randomUUID(), username = username, role = ServerUser.ROLE_ADMIN, createdAtMs = System.currentTimeMillis())
            store.createUser(user, BCrypt.hashpw(password, BCrypt.gensalt()))
            log.info("admin user '$username' created")
            return
        }
        if (!config.resetAdminPassword) {
            log.info("existing users: ${existing.joinToString { it.username }} (forgot a password? run resona-server --recovery-code)")
            return
        }
        val password = config.adminPassword
        if (password == null) {
            log.warn("--reset-admin-password requires --admin-password or RESONA_ADMIN_PASSWORD")
            return
        }
        val username = config.adminUser
            ?: existing.firstOrNull { it.role == ServerUser.ROLE_ADMIN }?.username
            ?: existing.first().username
        val target = store.userByUsername(username)
        if (target == null) {
            log.warn("cannot reset password: user '$username' not found")
            return
        }
        store.updateUserPassword(target.id, BCrypt.hashpw(password, BCrypt.gensalt()))
        store.deleteSessionsForUser(target.id)
        log.info("password reset for '$username' (existing sessions invalidated)")
    }

}

// (ServerLog lives in :server:shared now — engines import it from there.)
