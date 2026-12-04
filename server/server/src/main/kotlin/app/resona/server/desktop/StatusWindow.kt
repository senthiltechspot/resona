package app.resona.server.desktop

import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.GridLayout
import java.awt.Image
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.SwingUtilities
import javax.swing.WindowConstants

/**
 * For desktops without a system tray (GNOME without the AppIndicator extension, some Wayland
 * sessions): a small window that says whether Resona Server is running and opens it. Minimising
 * keeps the server running; closing asks before stopping it.
 */
internal class StatusWindow(
    title: String,
    icon: Image,
    onOpen: () -> Unit,
    onDashboard: () -> Unit,
    onFolder: () -> Unit,
    onForgot: () -> Unit,
    private val onQuit: () -> Unit,
) {
    private val frame = JFrame(title)
    private val status = JLabel("Starting Resona Server…")
    private val hint = JLabel(" ")
    private val open = JButton("Open Resona").apply { addActionListener { onOpen() } }
    private val dashboard = JButton("Dashboard").apply { addActionListener { onDashboard() } }
    private val folder = JButton("Add music folder…").apply { addActionListener { onFolder() } }
    private val forgot = JButton("Forgot password…").apply { addActionListener { onForgot() } }

    init {
        val buttons = JPanel(GridLayout(2, 2, 8, 8)).apply { add(open); add(dashboard); add(folder); add(forgot) }
        val text = JPanel(GridLayout(2, 1)).apply { add(status); add(hint) }
        val quit = JPanel(FlowLayout(FlowLayout.RIGHT, 0, 0)).apply {
            add(JButton("Quit Resona Server").apply { addActionListener { confirmQuit() } })
        }
        frame.contentPane = JPanel(BorderLayout(0, 12)).apply {
            border = BorderFactory.createEmptyBorder(16, 16, 16, 16)
            add(text, BorderLayout.NORTH); add(buttons, BorderLayout.CENTER); add(quit, BorderLayout.SOUTH)
        }
        frame.iconImage = icon
        frame.defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent) = confirmQuit()
        })
        frame.pack()
        frame.setLocationRelativeTo(null)
        frame.isVisible = true
        update(status.text, running = false, needsSetup = false)
    }

    fun update(statusText: String, running: Boolean, needsSetup: Boolean) = SwingUtilities.invokeLater {
        status.text = statusText
        hint.text = if (needsSetup) "Next: create your admin account in the browser." else "Minimise this window; Resona keeps running."
        open.text = if (needsSetup) "Create account" else "Open Resona"
        listOf(open, dashboard, forgot).forEach { it.isEnabled = running }
        forgot.isEnabled = running && !needsSetup
    }

    private fun confirmQuit() {
        val answer = JOptionPane.showConfirmDialog(
            frame, "Stop Resona Server? Phones and browsers won't be able to play until you open it again.",
            "Quit Resona Server", JOptionPane.OK_CANCEL_OPTION,
        )
        if (answer == JOptionPane.OK_OPTION) onQuit()
    }
}
