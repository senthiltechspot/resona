package app.resona.server.desktop

import app.resona.server.ServerApp
import app.resona.server.ServerConfig
import app.resona.server.routes.ServerApi
import app.resona.server.shared.ScanRoot
import app.resona.server.tools.ToolManager
import kotlinx.coroutines.runBlocking
import java.awt.AWTEvent
import java.awt.BasicStroke
import java.awt.CheckboxMenuItem
import java.awt.Color
import java.awt.Desktop
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.awt.GradientPaint
import java.awt.GraphicsEnvironment
import java.awt.Menu
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.datatransfer.StringSelection
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.image.BaseMultiResolutionImage
import java.awt.image.BufferedImage
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.PrintStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.net.URL
import java.util.Properties
import javax.swing.JOptionPane
import javax.swing.UIManager
import kotlin.concurrent.thread

/**
 * The desktop face of Resona Server: an icon in the macOS menu bar (system tray on Windows and
 * Linux) that says whether the server is running, where to open it, and what's left to set up —
 * creating the first account, a music folder, the optional tools — plus start at login and quit.
 *
 * Desktops without a tray (e.g. GNOME without the AppIndicator extension) get a small status window
 * with the same essentials instead. Servers without a display get neither: see [createIfWanted].
 *
 * Settings made here (music folders, "allow other devices") live in `<data>/desktop.properties`.
 * They never override a flag or RESONA_* variable that was set explicitly.
 */
class DesktopTray private constructor(private val useTray: Boolean) {

    private sealed interface Status {
        data object Starting : Status
        data object Running : Status
        data class Failed(val message: String) : Status
    }

    @Volatile private var status: Status = Status.Starting
    @Volatile private var app: ServerApp? = null
    @Volatile private var setupOpened = false
    private lateinit var config: ServerConfig
    private lateinit var prefs: Prefs
    private lateinit var trayIcon: TrayIcon
    private var window: StatusWindow? = null
    private var lanFromPrefs = false
    @Volatile private var trayReady = false

    fun run(args: Array<String>) {
        val base = try {
            ServerConfig.fromArgs(args)
        } catch (e: IllegalArgumentException) {
            System.err.println(e.message); kotlin.system.exitProcess(2)
        }
        prefs = Prefs(File(base.dataDir, "desktop.properties"))
        startLogFile(base.dataDir)
        // "Allow other devices" switches the bind address, unless --host / RESONA_HOST chose one.
        val hostChosen = args.contains("--host") || !System.getenv("RESONA_HOST").isNullOrBlank()
        lanFromPrefs = !hostChosen && prefs.lan
        config = base.copy(host = if (lanFromPrefs) "0.0.0.0" else base.host)

        // Already running (opened twice, or started at login): just open it.
        if (isResonaListening(config.port)) {
            browse("http://localhost:${config.port}/")
            kotlin.system.exitProcess(0)
        }

        // No usable tray after all (e.g. a CI machine without a menu bar): run as a plain server.
        runCatching { EventQueue.invokeAndWait { if (useTray) installTray() else installWindow() }; trayReady = true }
            .onFailure { System.err.println("No menu bar / tray icon (${it.message}); running without it") }
        val server = ServerApp(config)
        server.listener = object : ServerApp.Listener {
            override fun onListening() {
                status = Status.Running
                refresh()
                // First run: the player opens on "Create your account". No made-up password to hand over.
                if (server.needsSetup && trayReady && !setupOpened) {
                    setupOpened = true
                    browse(localUrl("/"))
                }
            }
        }
        app = server
        thread(name = "resona-tray-refresh", isDaemon = true) {
            while (true) { Thread.sleep(5_000); refresh() }
        }
        // Folders added from the tray before: scanned along with any --scan-root.
        thread(name = "resona-tray-roots", isDaemon = true) {
            while (server.api == null && status == Status.Starting) Thread.sleep(100)
            server.api?.extraScanRoots = prefs.folders.map { ScanRoot.Local(File(it)) }
        }
        try {
            runBlocking { server.start() }
        } catch (t: Throwable) {
            val message = when {
                t is java.net.BindException || t.cause is java.net.BindException ->
                    "Port ${config.port} is already in use by another program"
                else -> t.message ?: t.javaClass.simpleName
            }
            System.err.println("Resona Server could not start: $message")
            if (!trayReady) throw t
            status = Status.Failed(message)
            refresh()
            // Keep the icon so the problem is visible; Quit exits.
            while (true) Thread.sleep(60_000)
        }
    }

    // --- menu -----------------------------------------------------------------------------------

    private val statusItem = MenuItem("Starting Resona Server…").apply { isEnabled = false }
    private val versionItem = MenuItem("Version ${ServerApi.VERSION}").apply { isEnabled = false }
    private val openItem = MenuItem("Open Resona")
    private val dashboardItem = MenuItem("Open Dashboard")
    private val lanItem = CheckboxMenuItem("Allow other devices on my network")
    private val addressItem = MenuItem("")
    private val todo = Menu("To do")
    private val foldersMenu = Menu("Music folders")
    private val libraryItem = MenuItem("Library: —").apply { isEnabled = false }
    private val rescanItem = MenuItem("Rescan library")
    private val loginItem = CheckboxMenuItem("Start at login")
    private val dataItem = MenuItem("Open data folder")
    private val logItem = MenuItem("Open log")
    private val resetItem = MenuItem("Forgot a username or password…")
    private val quitItem = MenuItem("Quit Resona Server")

    private fun installTray() {
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
        val menu = PopupMenu()
        menu.add(statusItem); menu.add(versionItem); menu.addSeparator()
        menu.add(openItem); menu.add(dashboardItem); menu.addSeparator()
        menu.add(todo); menu.add(foldersMenu); menu.add(libraryItem); menu.add(rescanItem); menu.addSeparator()
        menu.add(lanItem); menu.add(addressItem)
        if (LoginItem.supported) menu.add(loginItem)
        menu.add(dataItem); menu.add(logItem); menu.add(resetItem); menu.addSeparator()
        menu.add(quitItem)

        openItem.addActionListener { browse(localUrl("/")) }
        dashboardItem.addActionListener { browse(localUrl("/dashboard")) }
        rescanItem.addActionListener { rescan() }
        lanItem.state = lanFromPrefs
        lanItem.addItemListener {
            prefs.lan = lanItem.state
            prefs.save()
            val restart = JOptionPane.showConfirmDialog(
                null,
                if (lanItem.state) "Phones and other computers on your network will be able to reach Resona after a restart. They still need an account to sign in.\n\nRestart Resona Server now?"
                else "Only this computer will be able to reach Resona after a restart.\n\nRestart Resona Server now?",
                "Resona Server", JOptionPane.YES_NO_OPTION,
            )
            if (restart == JOptionPane.YES_OPTION) restartApp()
        }
        addressItem.addActionListener {
            copy(addressItem.label.substringAfter(": "))
            notify("Resona Server", "Address copied", TrayIcon.MessageType.NONE)
        }
        loginItem.state = LoginItem.enabled
        loginItem.addItemListener {
            runCatching { LoginItem.set(loginItem.state) }
                .onFailure { e -> loginItem.state = LoginItem.enabled; error("Couldn't change Start at login: ${e.message}") }
        }
        dataItem.addActionListener { reveal(config.dataDir) }
        logItem.addActionListener { reveal(logFile(config.dataDir)) }
        resetItem.addActionListener { resetPassword() }
        quitItem.addActionListener { quit() }

        trayIcon = TrayIcon(icon(Status.Starting), "Resona Server", menu).apply { isImageAutoSize = true }
        // Windows/Linux: a left click opens the player.
        trayIcon.addActionListener { if (status == Status.Running) browse(localUrl("/")) }
        SystemTray.getSystemTray().add(trayIcon)
        refreshMenu()
    }

    private fun refresh() { if (trayReady) EventQueue.invokeLater { runCatching { refreshMenu() } } }

    private fun refreshMenu() {
        val st = status
        statusItem.label = when (st) {
            Status.Starting -> "Starting Resona Server…"
            Status.Running -> "● Resona Server is running"
            is Status.Failed -> "Not running: ${st.message}"
        }
        val running = st == Status.Running
        val needsSetup = running && app?.needsSetup == true
        window?.update(statusItem.label, running, needsSetup)
        if (!useTray) return
        trayIcon.image = icon(st)
        trayIcon.toolTip = "Resona Server — " + when (st) {
            Status.Starting -> "starting"
            Status.Running -> "running on port ${config.port}"
            is Status.Failed -> "not running"
        }
        openItem.isEnabled = running
        dashboardItem.isEnabled = running
        rescanItem.isEnabled = running
        resetItem.isEnabled = running

        val lanAddress = if (config.host == "0.0.0.0" || config.host == "::") lanAddress() else null
        addressItem.label = when {
            lanAddress != null -> "Other devices: http://$lanAddress:${config.port}"
            config.host != "127.0.0.1" && config.host != "localhost" -> "Address: http://${config.host}:${config.port}"
            else -> "Address: http://localhost:${config.port}"
        }

        val api = app?.api
        libraryItem.label = when {
            api == null -> "Library: —"
            api.scanState.running -> "Library: scanning…"
            api.scanState.lastTrackCount != null -> "Library: ${"%,d".format(api.scanState.lastTrackCount)} songs and videos"
            else -> "Library: not scanned yet"
        }

        // Folders submenu: each folder (reveal), add, remove.
        foldersMenu.removeAll()
        val fromFlags = config.scanRoots.filterIsInstance<ScanRoot.Local>().map { it.path.path }
        for (f in fromFlags) foldersMenu.add(MenuItem("$f (from settings)").apply { addActionListener { reveal(File(f)) } })
        for (f in prefs.folders) {
            val sub = Menu(f)
            sub.add(MenuItem("Show in ${fileManager()}").apply { addActionListener { reveal(File(f)) } })
            sub.add(MenuItem("Remove from Resona").apply { addActionListener { removeFolder(f) } })
            foldersMenu.add(sub)
        }
        if (fromFlags.isNotEmpty() || prefs.folders.isNotEmpty()) foldersMenu.addSeparator()
        foldersMenu.add(MenuItem("Add music folder…").apply { addActionListener { addFolder() } })

        // What's left to set up.
        todo.removeAll()
        val tasks = mutableListOf<MenuItem>()
        if (st is Status.Failed) tasks += MenuItem("Fix: ${st.message} — open log").apply { addActionListener { reveal(logFile(config.dataDir)) } }
        if (st == Status.Starting) tasks += MenuItem("Wait for the server to start").apply { isEnabled = false }
        if (needsSetup) {
            tasks += MenuItem("Create your admin account…").apply { addActionListener { browse(localUrl("/")) } }
        }
        if (config.scanRoots.isEmpty() && prefs.folders.isEmpty()) {
            tasks += MenuItem("Add your music folder…").apply { addActionListener { addFolder() } }
        }
        if (running && api != null) {
            val tools = runCatching { api.tools.statuses() }.getOrNull().orEmpty()
            tools.firstOrNull { it.tool == ToolManager.Tool.FFMPEG && !it.available }?.let {
                tasks += MenuItem("Install ffmpeg (video thumbnails, MP3 from links)…").apply { addActionListener { browse(localUrl("/dashboard#/settings")) } }
            }
            tools.firstOrNull { it.tool == ToolManager.Tool.YT_DLP && !it.available }?.let {
                tasks += MenuItem("Install yt-dlp (import from YouTube and other sites)…").apply { addActionListener { browse(localUrl("/dashboard#/settings")) } }
            }
        }
        if (!lanItem.state && config.host == "127.0.0.1") {
            tasks += MenuItem("Use Resona on your phone: allow other devices").apply {
                addActionListener { lanItem.state = true; lanItem.dispatchEvent(java.awt.event.ItemEvent(lanItem, java.awt.event.ItemEvent.ITEM_STATE_CHANGED, lanItem, java.awt.event.ItemEvent.SELECTED)) }
            }
        }
        if (tasks.isEmpty()) todo.add(MenuItem("All set — nothing left to do").apply { isEnabled = false })
        else tasks.forEach { todo.add(it) }
        todo.label = if (tasks.isEmpty() || st == Status.Starting) "To do" else "To do (${tasks.size})"
    }

    // --- actions --------------------------------------------------------------------------------

    private fun addFolder() {
        val dir = chooseFolder() ?: return
        if (!dir.isDirectory) { error("That isn't a folder."); return }
        if (dir.path in prefs.folders) return
        prefs.folders = prefs.folders + dir.path
        prefs.save()
        app?.api?.extraScanRoots = prefs.folders.map { ScanRoot.Local(File(it)) }
        refresh()
        rescan()
        notify("Resona Server", "Scanning ${dir.name}…", TrayIcon.MessageType.NONE)
    }

    private fun removeFolder(path: String) {
        prefs.folders = prefs.folders - path
        prefs.save()
        app?.api?.extraScanRoots = prefs.folders.map { ScanRoot.Local(File(it)) }
        refresh()
        rescan()
    }

    private fun chooseFolder(): File? {
        if (isMac) {
            System.setProperty("apple.awt.fileDialogForDirectories", "true")
            try {
                val dialog = FileDialog(null as Frame?, "Choose a music folder", FileDialog.LOAD)
                dialog.directory = File(System.getProperty("user.home"), "Music").takeIf { it.isDirectory }?.path
                dialog.isVisible = true
                val name = dialog.file ?: return null
                return File(dialog.directory, name)
            } finally {
                System.setProperty("apple.awt.fileDialogForDirectories", "false")
            }
        }
        val chooser = javax.swing.JFileChooser(File(System.getProperty("user.home"), "Music").takeIf { it.isDirectory })
        chooser.fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
        chooser.dialogTitle = "Choose a music folder"
        return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    private fun rescan() {
        val api = app?.api ?: return
        if (api.scanState.running) return
        thread(name = "resona-tray-scan", isDaemon = true) {
            runCatching { runBlocking { api.scanLibrary("desktop app") } }
                .onFailure { System.err.println("scan failed: ${it.message}") }
            refresh()
        }
        refresh()
    }

    /**
     * Forgotten username or password: a one-time code, opened in the browser, where the accounts are
     * listed and a new password can be set. Only possible from this computer's menu.
     */
    private fun resetPassword() {
        val server = app ?: return
        if (server.needsSetup) { browse(localUrl("/")); return }
        val code = server.recoveryCode()
        browse(localUrl("/#/recover/$code"))
        notify("Resona Server", "Choose the account and a new password in the browser. The link works once, for 30 minutes.", TrayIcon.MessageType.NONE)
    }

    /** No tray on this desktop: a small window with the essentials. Closing it quits the server. */
    private fun installWindow() {
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
        window = StatusWindow(
            title = "Resona Server",
            icon = icon(Status.Running),
            onOpen = { browse(localUrl("/")) },
            onDashboard = { browse(localUrl("/dashboard")) },
            onFolder = { addFolder() },
            onForgot = { resetPassword() },
            onQuit = { quit() },
        )
    }

    private fun notify(title: String, text: String, @Suppress("UNUSED_PARAMETER") type: TrayIcon.MessageType) {
        if (trayReady && useTray) runCatching { trayIcon.displayMessage(title, text, TrayIcon.MessageType.NONE) }
    }

    private fun quit() {
        if (trayReady && useTray) runCatching { SystemTray.getSystemTray().remove(trayIcon) }
        kotlin.system.exitProcess(0)
    }

    private fun restartApp() {
        val appPath = System.getProperty("jpackage.app-path")
        if (appPath == null) { error("Quit and open Resona Server again to apply this."); return }
        val bundle = File(appPath).let { exe -> generateSequence(exe) { it.parentFile }.firstOrNull { it.name.endsWith(".app") } }
        val cmd = when {
            isMac && bundle != null -> listOf("/bin/sh", "-c", "sleep 1; /usr/bin/open -n \"${bundle.path}\"")
            isWindows -> listOf("cmd", "/c", "timeout /t 2 >nul & start \"\" \"$appPath\"")
            else -> listOf("/bin/sh", "-c", "sleep 1; \"$appPath\" >/dev/null 2>&1 &")
        }
        runCatching { ProcessBuilder(cmd).start() }
        quit()
    }

    // --- helpers --------------------------------------------------------------------------------

    private fun localUrl(path: String) = "http://localhost:${config.port}$path"

    private fun browse(url: String) {
        runCatching { Desktop.getDesktop().browse(URI(url)) }
            .onFailure {
                val cmd = if (isMac) listOf("open", url) else if (isWindows) listOf("cmd", "/c", "start", url) else listOf("xdg-open", url)
                runCatching { ProcessBuilder(cmd).start() }
            }
    }

    private fun reveal(file: File) {
        val target = if (file.exists()) file else file.parentFile ?: file
        runCatching {
            when {
                isMac -> ProcessBuilder(listOfNotNull("open", if (target.isFile) "-R" else null, target.path)).start()
                isWindows -> ProcessBuilder("explorer", if (target.isFile) "/select,${target.path}" else target.path).start()
                else -> ProcessBuilder("xdg-open", if (target.isFile) target.parent else target.path).start()
            }
        }
    }

    private fun fileManager() = if (isMac) "Finder" else if (isWindows) "Explorer" else "Files"

    private fun copy(text: String) {
        runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
    }

    private fun error(message: String) = thread(isDaemon = true) {
        JOptionPane.showMessageDialog(null, message, "Resona Server", JOptionPane.WARNING_MESSAGE)
    }

    companion object {
        private val os = System.getProperty("os.name").orEmpty().lowercase()
        internal val isMac = os.contains("mac")
        internal val isWindows = os.contains("windows")

        /**
         * The desktop face when started from a desktop installer (jpackage sets `jpackage.app-path`)
         * or with `--tray`, and there is a display: a tray icon where the OS has one, otherwise a
         * small status window. No display (a server over SSH, a container, a systemd service): null,
         * and Resona runs as a plain server. `--no-tray` turns it off.
         */
        fun createIfWanted(args: Array<String>): DesktopTray? {
            if (args.contains("--no-tray") || args.contains("--help") || args.contains("-h")) return null
            if (System.getProperty("resona.cli") == "true") return null // the Windows command-line launcher
            val wanted = args.contains("--tray") || System.getProperty("jpackage.app-path") != null
            if (!wanted) return null
            if (!hasDisplay()) return null
            val tray = runCatching { SystemTray.isSupported() }.getOrDefault(false)
            if (isMac && tray) System.setProperty("apple.awt.UIElement", "true") // menu bar only, no Dock icon
            return DesktopTray(useTray = tray)
        }

        /** A desktop session: not headless, and on Linux a running X11 or Wayland display. */
        private fun hasDisplay(): Boolean {
            if (!isMac && !isWindows) {
                val env = System.getenv()
                if (env["DISPLAY"].isNullOrBlank() && env["WAYLAND_DISPLAY"].isNullOrBlank()) return false
            }
            return runCatching { !GraphicsEnvironment.isHeadless() }.getOrDefault(false)
        }

        /** True when something answering like Resona already serves [port] on this machine. */
        fun isResonaListening(port: Int): Boolean = runCatching {
            val c = URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection
            c.connectTimeout = 500; c.readTimeout = 1000
            c.inputStream.use { it.readBytes().decodeToString() }.contains("resona-server")
        }.getOrDefault(false)

        /** A private IPv4 address of this machine that phones on the same network can reach. */
        fun lanAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual && !it.name.startsWith("utun") && !it.name.startsWith("docker") }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()

        /**
         * The menu bar icon: the Resona sound bars on a round badge, green when running, amber
         * while starting, grey when stopped. 22 pt with a 44 px copy for Retina screens.
         */
        private fun icon(status: Status): java.awt.Image {
            val (top, bottom) = when (status) {
                Status.Running -> Color(0x5B, 0xF2, 0x9B) to Color(0x0F, 0xA9, 0x68)
                Status.Starting -> Color(0xF5, 0xC8, 0x4C) to Color(0xD9, 0x8E, 0x1F)
                is Status.Failed -> Color(0xA8, 0xB0, 0xAC) to Color(0x6B, 0x73, 0x70)
            }
            fun draw(size: Int): BufferedImage {
                val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
                val g = img.createGraphics()
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
                val pad = size * 0.09
                val d = size - 2 * pad
                g.paint = GradientPaint(0f, 0f, top, size.toFloat(), size.toFloat(), bottom)
                g.fill(Ellipse2D.Double(pad, pad, d, d))
                // Bars from the logo (24-unit grid): x = 4, 8, 12, 16, 20 with these heights.
                val bars = listOf(4.0 to 4.0, 8.0 to 12.0, 12.0 to 6.0, 16.0 to 16.0, 20.0 to 4.0)
                val scale = d * 0.62 / 24.0
                val ox = pad + (d - 24 * scale) / 2
                val oy = pad + (d - 24 * scale) / 2
                g.color = Color(0x07, 0x11, 0x0F)
                g.stroke = BasicStroke((2.6 * scale).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                val path = Path2D.Double()
                for ((x, h) in bars) {
                    path.moveTo(ox + x * scale, oy + (12 - h / 2) * scale)
                    path.lineTo(ox + x * scale, oy + (12 + h / 2) * scale)
                }
                g.draw(path)
                g.dispose()
                return img
            }
            return BaseMultiResolutionImage(draw(22), draw(44))
        }

        private fun logFile(dataDir: File) = File(dataDir, "logs/server.log")

        /** Started from the Finder there is no terminal: copy stdout/stderr to `<data>/logs/server.log`. */
        private fun startLogFile(dataDir: File) {
            runCatching {
                val file = logFile(dataDir)
                file.parentFile.mkdirs()
                if (file.length() > 5L * 1024 * 1024) file.renameTo(File(file.parentFile, "server.log.1"))
                val out = FileOutputStream(file, true)
                val filtered = object : OutputStream() {
                    override fun write(b: Int) = synchronized(out) { out.write(b); if (b == '\n'.code) out.flush() }
                }
                System.setOut(PrintStream(Tee(System.out, filtered), true))
                System.setErr(PrintStream(Tee(System.err, filtered), true))
            }
        }

        private class Tee(private val a: OutputStream, private val b: OutputStream) : OutputStream() {
            override fun write(x: Int) { a.write(x); b.write(x) }
            override fun write(buf: ByteArray, off: Int, len: Int) { a.write(buf, off, len); for (i in off until off + len) b.write(buf[i].toInt()) }
            override fun flush() { a.flush(); b.flush() }
        }

        @Suppress("unused") private val keepAwt = AWTEvent::class // make sure AWT is linked in
    }

    /** `<data>/desktop.properties`: music folders and the "other devices" switch. */
    private class Prefs(private val file: File) {
        private val props = Properties().apply { runCatching { file.inputStream().use { load(it) } } }
        var folders: List<String>
            get() = props.getProperty("folders").orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }
            set(v) { props.setProperty("folders", v.joinToString(File.pathSeparator)) }
        var lan: Boolean
            get() = props.getProperty("lan") == "true"
            set(v) { props.setProperty("lan", v.toString()) }
        fun save() {
            file.parentFile.mkdirs()
            file.outputStream().use { props.store(it, "Resona Server desktop settings") }
        }
    }
}

/**
 * Start at login: a LaunchAgent on macOS, an autostart entry on Linux desktops, the per-user `Run`
 * key on Windows (no admin rights needed).
 */
internal object LoginItem {
    private val appPath: String? get() = System.getProperty("jpackage.app-path")
    private val home = File(System.getProperty("user.home"))
    private const val RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private val file: File? get() = when {
        DesktopTray.isMac -> File(home, "Library/LaunchAgents/app.resona.server.plist")
        !DesktopTray.isWindows -> File(home, ".config/autostart/resona-server.desktop")
        else -> null
    }
    val supported: Boolean get() = appPath != null && (file != null || DesktopTray.isWindows)
    val enabled: Boolean get() = if (DesktopTray.isWindows) reg("query", RUN_KEY, "/v", "Resona Server") == 0 else file?.exists() == true

    private fun reg(vararg args: String): Int = runCatching {
        val p = ProcessBuilder(listOf("reg") + args).redirectErrorStream(true).start()
        p.inputStream.readAllBytes()
        p.waitFor()
    }.getOrDefault(1)

    fun set(on: Boolean) {
        if (DesktopTray.isWindows) {
            val exe = appPath ?: return
            val code = if (on) reg("add", RUN_KEY, "/v", "Resona Server", "/t", "REG_SZ", "/d", "\"$exe\"", "/f")
            else reg("delete", RUN_KEY, "/v", "Resona Server", "/f")
            check(code == 0) { "the Windows registry refused the change" }
            return
        }
        val f = file ?: return
        val exe = appPath ?: return
        if (!on) { f.delete(); return }
        f.parentFile.mkdirs()
        val xml = exe.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        f.writeText(
            if (DesktopTray.isMac) """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0">
                <dict>
                  <key>Label</key><string>app.resona.server</string>
                  <key>ProgramArguments</key><array><string>$xml</string></array>
                  <key>RunAtLoad</key><true/>
                  <key>ProcessType</key><string>Interactive</string>
                </dict>
                </plist>
            """.trimIndent() + "\n"
            else """
                [Desktop Entry]
                Type=Application
                Name=Resona Server
                Exec="$exe"
                X-GNOME-Autostart-enabled=true
            """.trimIndent() + "\n",
        )
    }
}
