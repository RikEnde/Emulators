// SPDX-License-Identifier: BSD-3-Clause

package spectrum.desktop

import slop.debugger.DebuggerWindow
import spectrum.Key
import spectrum.KeyStroke
import spectrum.SpectrumLabels
import spectrum.Ula
import spectrum.host.Emulator
import spectrum.host.Options
import java.awt.BorderLayout
import java.awt.Desktop
import java.awt.desktop.QuitStrategy
import java.awt.event.ActionEvent
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.event.InputEvent
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.AbstractAction
import javax.swing.ButtonGroup
import javax.swing.JCheckBoxMenuItem
import javax.swing.JDialog
import javax.swing.JFrame
import javax.swing.JMenu
import javax.swing.JMenuBar
import javax.swing.JMenuItem
import javax.swing.JOptionPane
import javax.swing.JRadioButtonMenuItem
import javax.swing.KeyStroke as HostKeyStroke
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import kotlin.system.exitProcess

/** The emulator window: the picture, the keyboard and the menus. */
class EmulatorWindow(rom: ByteArray, private val options: Options) : Emulator.Listener {
    private val emulator = Emulator(rom, this)
    private val frame = JFrame()
    private val screen = ScreenPanel(emulator)
    private val isMac = System.getProperty("os.name").startsWith("Mac")
    private val pauseItem = JCheckBoxMenuItem("Pause")
    private val debuggerWindow by lazy {
        DebuggerWindow(emulator.debugTarget, "ZX Spectrum Debugger", SpectrumLabels.names, memoryAddress = Ula.SCREEN)
    }

    /** Beside the emulator, not over it: it can stay open while typing. */
    private val keyboardWindow by lazy {
        JDialog(frame, "The Spectrum's keyboard", false).apply {
            contentPane.add(KeyboardPicture(), BorderLayout.CENTER)
            pack()
            setLocationRelativeTo(frame)
        }
    }

    fun show() {
        frame.defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosed(e: WindowEvent) {
                emulator.stop()
                exitProcess(0)
            }
        })
        // Quitting from the menu bar or the Dock closes the window too.
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_QUIT_STRATEGY)) {
            Desktop.getDesktop().setQuitStrategy(QuitStrategy.CLOSE_ALL_WINDOWS)
        }
        frame.jMenuBar = createMenuBar()
        frame.contentPane.add(screen, BorderLayout.CENTER)
        screen.scale = options.scale
        screen.addKeyListener(keyListener)
        screen.addFocusListener(object : FocusAdapter() {
            // Keys released while another window has focus never reach us.
            override fun focusLost(e: FocusEvent) = emulator.releaseAll()
        })
        updateTitle()
        frame.pack()
        frame.setLocationRelativeTo(null)
        frame.isVisible = true
        screen.requestFocusInWindow()
        for (address in options.breakpoints) emulator.debugTarget.setBreakpoint(address, true)
        options.typeText?.let(emulator::type)
        emulator.start()
    }

    override fun frameReady() = screen.repaint()

    override fun stopped(error: Throwable) = SwingUtilities.invokeLater {
        JOptionPane.showMessageDialog(
            frame,
            "The emulator stopped:\n${error.message ?: error}\n\nUse Machine > Power Cycle to restart.",
            "ZX Spectrum",
            JOptionPane.ERROR_MESSAGE,
        )
    }

    override fun pausedChanged(paused: Boolean) = SwingUtilities.invokeLater {
        pauseItem.isSelected = paused
        updateTitle()
    }

    override fun debuggerStopped() = SwingUtilities.invokeLater { debuggerWindow.show() }

    private val keyListener = object : KeyAdapter() {
        override fun keyPressed(e: KeyEvent) {
            if (isShortcut(e)) return
            e.consume()
            val shift = KeyMapping.shift(e.keyCode)
            val strokes = KeyMapping.strokes(e.keyCode, e.keyChar, e.isControlDown, e.isAltDown || e.isAltGraphDown)
            when {
                shift != null -> emulator.shift(shift, down = true)
                e.keyCode == KeyEvent.VK_CAPS_LOCK -> emulator.tap(KeyMapping.CAPS_LOCK)
                strokes.isNotEmpty() -> emulator.keyDown(e.keyCode, strokes)
            }
            if (options.logKeys) {
                val keys = if (shift != null) shift.name else strokes.joinToString(", then ") { it.keys.joinToString(" + ") }
                println("pressed ${KeyEvent.getKeyText(e.keyCode)} -> ${keys.ifEmpty { "nothing" }}")
            }
        }

        override fun keyReleased(e: KeyEvent) {
            val shift = KeyMapping.shift(e.keyCode)
            when {
                shift != null -> emulator.shift(shift, down = false)
                // A Mac says "pressed" when Caps Lock goes on and "released" when it goes off.
                e.keyCode == KeyEvent.VK_CAPS_LOCK -> if (isMac) emulator.tap(KeyMapping.CAPS_LOCK)
                else -> emulator.keyUp(e.keyCode)
            }
            e.consume()
        }
    }

    private fun createMenuBar() = JMenuBar().apply {
        add(JMenu("Machine").apply {
            pauseItem.accelerator = shortcut(KeyEvent.VK_P)
            pauseItem.addActionListener { emulator.paused = pauseItem.isSelected }
            add(pauseItem)
            add(item("Power Cycle") { emulator.powerCycle() })
            if (!isMac) {
                addSeparator()
                add(item("Quit") { frame.dispose() })
            }
        })
        add(JMenu("Keys").apply {
            add(item("BREAK (Esc)") { emulator.tap(KeyStroke(Key.CAPS_SHIFT, Key.SPACE)) })
            add(item("Extended Mode (Tab)") { emulator.tap(KeyStroke.EXTENDED_MODE) })
            addSeparator()
            add(item("EDIT (F1)") { emulator.tap(KeyStroke(Key.CAPS_SHIFT, Key.DIGIT_1)) })
            add(item("CAPS LOCK (F2)") { emulator.tap(KeyMapping.CAPS_LOCK) })
            add(item("TRUE VIDEO (F3)") { emulator.tap(KeyStroke(Key.CAPS_SHIFT, Key.DIGIT_3)) })
            add(item("INV. VIDEO (F4)") { emulator.tap(KeyStroke(Key.CAPS_SHIFT, Key.DIGIT_4)) })
            add(item("GRAPHICS (F9)") { emulator.tap(KeyStroke(Key.CAPS_SHIFT, Key.DIGIT_9)) })
        })
        add(JMenu("Debug").apply {
            add(item("Debugger...", shortcut(KeyEvent.VK_B)) { debuggerWindow.show() })
            add(item("Break into Debugger") {
                emulator.paused = true
                debuggerWindow.show()
            })
        })
        add(JMenu("View").apply {
            val group = ButtonGroup()
            for (scale in 1..4) {
                val choice = JRadioButtonMenuItem("${scale}x", scale == options.scale)
                choice.accelerator = shortcut(KeyEvent.VK_0 + scale)
                choice.addActionListener {
                    screen.scale = scale
                    frame.pack()
                }
                group.add(choice)
                add(choice)
            }
        })
        add(JMenu("Help").apply {
            add(item("Keyboard", shortcut(KeyEvent.VK_K)) { keyboardWindow.isVisible = true })
        })
    }

    private fun item(title: String, key: HostKeyStroke? = null, action: () -> Unit) =
        JMenuItem(object : AbstractAction(title) {
            override fun actionPerformed(e: ActionEvent) = action()
        }).apply { accelerator = key }

    /** Command on macOS. Ctrl+Shift elsewhere, as plain Ctrl is SYMBOL SHIFT. */
    private fun shortcut(keyCode: Int): HostKeyStroke = HostKeyStroke.getKeyStroke(
        keyCode,
        if (isMac) InputEvent.META_DOWN_MASK else InputEvent.CTRL_DOWN_MASK or InputEvent.SHIFT_DOWN_MASK,
    )

    /** For the menu bar, not the Spectrum. */
    private fun isShortcut(e: KeyEvent): Boolean =
        e.isMetaDown || (!isMac && e.isControlDown && e.isShiftDown && KeyMapping.shift(e.keyCode) == null)

    private fun updateTitle() {
        frame.title = "ZX Spectrum" + if (emulator.paused) "  (paused)" else ""
    }
}
