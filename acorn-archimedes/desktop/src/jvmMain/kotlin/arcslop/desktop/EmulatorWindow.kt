// SPDX-License-Identifier: BSD-3-Clause

package arcslop.desktop

import arcslop.archimedes.ArcKey
import arcslop.archimedes.ArcModel
import arcslop.archimedes.ArcSnapshot
import arcslop.archimedes.FloppyDisc
import arcslop.archimedes.HardDisc
import arcslop.archimedes.HardDiscInterface
import slop.dap.DapServer
import slop.debugger.DebuggerWindow
import arcslop.devkit.BuildError
import arcslop.host.EditorHost
import arcslop.host.Emulator
import arcslop.host.HardDiscFile
import arcslop.host.Options
import arcslop.host.ProgramDisc
import arcslop.host.Roms
import arcslop.host.StateFile
import arcslop.host.debuggerLabels
import arcslop.host.defaultDiscDirectory
import arcslop.host.defaultProgramDirectory
import arcslop.host.defaultStateDirectory
import arcslop.host.resolveBreakpoints
import java.awt.BorderLayout
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.desktop.QuitStrategy
import java.awt.event.ActionEvent
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.event.InputEvent
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.io.IOException
import javax.swing.ButtonGroup
import javax.swing.JCheckBoxMenuItem
import javax.swing.JFrame
import javax.swing.JMenu
import javax.swing.JMenuBar
import javax.swing.JMenuItem
import javax.swing.JOptionPane
import javax.swing.JRadioButtonMenuItem
import javax.swing.KeyStroke
import javax.swing.SwingUtilities
import javax.swing.Timer

/** The main window: the picture, the menus, and the host keyboard and mouse. */
class EmulatorWindow(private val roms: Roms, private val options: Options) {
    private val frame = JFrame(TITLE)
    private val emulator: Emulator
    private val panel: ScreenPanel
    private val discNames = arrayOfNulls<String>(2)
    private val writeProtectItems = arrayOfNulls<JCheckBoxMenuItem>(2)
    @Volatile private var leds = 0
    @Volatile private var discMotor = false
    @Volatile private var paused = false
    private val pauseItem = JCheckBoxMenuItem("Pause")
    /** For games that read the mouse's movement: see [ScreenPanel.captureMouse]. */
    private val captureItem = JCheckBoxMenuItem("Capture Mouse")
    /** The model running now; --ram and --fpa only apply to the one it started as. */
    @Volatile private var model = options.model
    private var ramSize = options.ramSize
    private var fpa = options.fpa
    /** The hard disc for each kind of controller, once a model has needed it; null if it couldn't be loaded. */
    private val hardDiscs = HashMap<HardDiscInterface, HardDisc?>()
    private val modelItems = HashMap<ArcModel, JRadioButtonMenuItem>()

    /** Save the machine on quitting, to carry on from next time; off after Delete Resume State. */
    private var saveOnQuit = true

    /** Where Save State As and Load State last looked. */
    private var stateDirectory: File? = null
    private val shortcut = Toolkit.getDefaultToolkit().menuShortcutKeyMaskEx
    private val isMac = System.getProperty("os.name").lowercase().startsWith("mac")
    private val debuggerWindowLazy = lazy {
        // Applications run at &8000.
        DebuggerWindow(emulator.debugTarget, "Acorn Archimedes Debugger", labels, memoryAddress = 0x8000, AppIcon::install)
    }
    private val debuggerWindow by debuggerWindowLazy

    /** Names for the debugger: the vectors and chips, and the labels of the program run last. */
    @Volatile private var labels: Map<Int, String> = debuggerLabels()

    init {
        emulator = Emulator(
            newMachine = machineMaker(model, ramSize, fpa),
            cmosFile = options.cmosFile,
            soundEnabled = options.sound,
            hardDisc = hardDiscFor(model),
            hardDiscFile = hardDiscFileFor(model),
            listener = object : Emulator.Listener {
                override fun frameReady(frameCount: Long) = panelRepaint()
                override fun stopped(error: Throwable) = SwingUtilities.invokeLater {
                    JOptionPane.showMessageDialog(frame, "The emulator stopped: ${error.message}", TITLE, JOptionPane.ERROR_MESSAGE)
                }
                override fun ledsChanged(leds: Int) {
                    this@EmulatorWindow.leds = leds
                    updateTitle()
                }
                override fun discMotorChanged(on: Boolean) {
                    discMotor = on
                    updateTitle()
                }
                override fun discSaveFailed(drive: Int, file: File, error: IOException) = SwingUtilities.invokeLater {
                    JOptionPane.showMessageDialog(frame, "Couldn't save drive $drive to ${file.path}: ${error.message}", TITLE, JOptionPane.ERROR_MESSAGE)
                }
                override fun debuggerStopped() {
                    // With --debug-port the editor shows the stop.
                    if (options.debugPort == null) SwingUtilities.invokeLater { debuggerWindow.show() }
                }
                override fun pausedChanged(paused: Boolean) {
                    this@EmulatorWindow.paused = paused
                    SwingUtilities.invokeLater { pauseItem.isSelected = paused }
                    updateTitle()
                }
            },
        )
        panel = ScreenPanel(emulator) { captured ->
            SwingUtilities.invokeLater { captureItem.isSelected = captured }
            updateTitle()
        }
        panel.scale = options.scale
        for ((drive, file) in options.discs.withIndex()) if (file != null) insertDisc(drive, file)
        options.run?.let { runProgram(it, options.breakpoints) }
        options.typeText?.let { text ->
            breakpoints(options.breakpoints, emptyMap())?.let { emulator.typeAtCommandLine(text, it) }
        }
        if (options.run == null && options.typeText == null) {
            breakpoints(options.breakpoints, emptyMap())?.forEach { emulator.setBreakpoint(it, true) }
        }
    }

    private fun panelRepaint() = panel.repaint()

    private fun machineMaker(model: ArcModel, ramSize: Int? = null, fpa: Boolean = false) =
        { cmos: ByteArray? -> roms.newMachine(model, ramSize, cmos, fpa) }

    /** The hard disc for [model], loaded from its file the first time a model needs it. */
    private fun hardDiscFor(model: ArcModel): HardDisc? =
        model.hardDiscInterface?.takeIf { options.hasHardDisc(model) }?.let(::loadedHardDisc)

    /** The file [model]'s hard disc is kept in, or null if it takes none. */
    private fun hardDiscFileFor(model: ArcModel): File? = model.hardDiscInterface?.let(options::hardDiscFile)

    /** The hard disc of [kind] from its file, loaded the first time it is needed. */
    private fun loadedHardDisc(kind: HardDiscInterface): HardDisc? {
        if (kind !in hardDiscs) {
            hardDiscs[kind] = try {
                HardDiscFile.load(options.hardDiscFile(kind), kind)
            } catch (e: IOException) {
                JOptionPane.showMessageDialog(null, "No hard disc: ${e.message}", TITLE, JOptionPane.WARNING_MESSAGE)
                null
            }
        }
        return hardDiscs[kind]
    }

    /** Switch off and start again as [newModel], with its own RAM and no FPA10. */
    private fun changeModel(newModel: ArcModel) {
        if (newModel == model && ramSize == null && !fpa) return
        model = newModel
        ramSize = null
        fpa = false
        emulator.changeMachine(machineMaker(newModel), hardDiscFor(newModel), hardDiscFileFor(newModel))
        updateTitle()
    }

    fun show() {
        // Quitting from the menu bar or the Dock closes the window, so the discs and the state are saved.
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_QUIT_STRATEGY)) {
            Desktop.getDesktop().setQuitStrategy(QuitStrategy.CLOSE_ALL_WINDOWS)
        }
        AppIcon.install(frame)
        frame.defaultCloseOperation = JFrame.DO_NOTHING_ON_CLOSE
        frame.jMenuBar = menus()
        frame.contentPane.add(panel, BorderLayout.CENTER)
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent) = quit()
            override fun windowDeactivated(e: WindowEvent) {
                panel.releaseMouse()
                emulator.releaseAll()
            }
        })
        panel.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) = key(e, down = true)
            override fun keyReleased(e: KeyEvent) = key(e, down = false)
        })
        panel.addFocusListener(object : FocusAdapter() {
            override fun focusLost(e: FocusEvent) = emulator.releaseAll()
        })
        frame.pack()
        frame.setLocationRelativeTo(null)
        frame.isVisible = true
        panel.requestFocusInWindow()
        options.state?.let { loadState(it) }
        if (options.resumes) resumeFrom(StateFile.resumeFile())
        emulator.start()
        updateTitle()
        // Repaint even when no frames come, such as while paused.
        Timer(200) { panel.repaint() }.start()
        options.debugPort?.let { startDebugServer(it) }
    }

    /** Waits for an editor, and says where on standard output, which tells the editor that it can connect. */
    private fun startDebugServer(port: Int) {
        val host = EditorHost(
            emulator,
            started = { source, built ->
                SwingUtilities.invokeLater {
                    labels = debuggerLabels(built.labels)
                    if (debuggerWindowLazy.isInitialized()) debuggerWindow.labels = labels
                    discNames[0] = source.name
                    writeProtectItems[0]?.isSelected = false
                    updateTitle()
                }
            },
            close = { SwingUtilities.invokeLater { quit() } },
        )
        try {
            val server = DapServer(port, host)
            server.start()
            println("DAP server listening at: 127.0.0.1:${server.port}")
        } catch (e: IOException) {
            System.err.println("Couldn't listen on port $port: ${e.message}")
            JOptionPane.showMessageDialog(frame, "Couldn't listen for an editor on port $port:\n${e.message}", TITLE, JOptionPane.ERROR_MESSAGE)
        }
    }

    private fun key(e: KeyEvent, down: Boolean) {
        // Leave menu shortcuts (Cmd on a Mac) to the menus.
        if (isMac && e.modifiersEx and InputEvent.META_DOWN_MASK != 0) return
        if (e.keyCode == KeyEvent.VK_META) return
        val key = KeyMapping.map(e) ?: return
        e.consume()
        if (down) emulator.press(key) else emulator.release(key)
    }

    private fun menus(): JMenuBar {
        val bar = JMenuBar()
        val machine = JMenu("Machine")
        pauseItem.accelerator = KeyStroke.getKeyStroke(KeyEvent.VK_P, if (isMac) shortcut else shortcut or InputEvent.SHIFT_DOWN_MASK)
        pauseItem.addActionListener { emulator.paused = pauseItem.isSelected }
        machine.add(pauseItem)
        machine.add(item("Reset", KeyStroke.getKeyStroke(KeyEvent.VK_R, shortcut or InputEvent.SHIFT_DOWN_MASK)) { emulator.reset() })
        machine.add(item("Power Cycle") { emulator.powerCycle() })
        val models = JMenu("Restart As")
        val group = ButtonGroup()
        for (m in ArcModel.entries) {
            val modelItem = JRadioButtonMenuItem(m.title + if (m == ArcModel.DEFAULT) " (default)" else "", m == model)
            modelItem.addActionListener { changeModel(m) }
            modelItems[m] = modelItem
            group.add(modelItem)
            models.add(modelItem)
        }
        machine.add(models)
        machine.addSeparator()
        machine.add(item("Save State As...") { saveStateAs() })
        machine.add(item("Load State...") { chooseState() })
        machine.add(item("Delete Resume State...") { deleteResumeState() })
        machine.addSeparator()
        captureItem.accelerator = KeyStroke.getKeyStroke(KeyEvent.VK_M, if (isMac) shortcut else shortcut or InputEvent.SHIFT_DOWN_MASK)
        captureItem.addActionListener { if (captureItem.isSelected) panel.captureMouse() else panel.releaseMouse() }
        machine.add(captureItem)
        val sound = JCheckBoxMenuItem("Sound", options.sound)
        sound.isEnabled = options.sound
        sound.addActionListener { emulator.volume = if (sound.isSelected) 1f else 0f }
        machine.add(sound)
        if (!isMac) {
            machine.addSeparator()
            machine.add(item("Quit") { quit() })
        }
        bar.add(machine)

        val edit = JMenu("Edit")
        edit.add(item("Paste as Typing", KeyStroke.getKeyStroke(KeyEvent.VK_V, shortcut)) { pasteAsTyping() })
        bar.add(edit)

        val discs = JMenu("Disc")
        discs.add(item("Run Program...", KeyStroke.getKeyStroke(KeyEvent.VK_R, shortcut)) { chooseProgram() })
        discs.addSeparator()
        for (drive in 0..1) {
            val menu = JMenu("Drive $drive")
            menu.add(item("Insert Disc...", if (drive == 0) KeyStroke.getKeyStroke(KeyEvent.VK_D, shortcut) else null) { chooseDisc(drive) })
            menu.add(item("New Blank Disc") {
                emulator.insertDisc(drive, FloppyDisc.blank(), null)
                discNames[drive] = "blank"
                updateTitle()
            })
            menu.add(item("Eject") {
                emulator.ejectDisc(drive)
                discNames[drive] = null
                updateTitle()
            })
            menu.add(item("Save Disc As...") { saveDiscAs(drive) })
            val protect = JCheckBoxMenuItem("Write Protect")
            protect.addActionListener { emulator.setWriteProtected(drive, protect.isSelected) }
            writeProtectItems[drive] = protect
            menu.add(protect)
            discs.add(menu)
        }
        bar.add(discs)

        val debug = JMenu("Debug")
        // Cmd+D is Insert Disc, so the debugger has B.
        debug.add(item("Debugger...", KeyStroke.getKeyStroke(KeyEvent.VK_B, if (isMac) shortcut else shortcut or InputEvent.SHIFT_DOWN_MASK)) {
            debuggerWindow.show()
        })
        debug.add(item("Break into Debugger") {
            emulator.debugTarget.debugPause()
            debuggerWindow.show()
        })
        bar.add(debug)

        val keys = JMenu("Keys")
        for (key in listOf(ArcKey.BREAK, ArcKey.PRINT, ArcKey.SCROLL_LOCK, ArcKey.INSERT, ArcKey.COPY, ArcKey.F11, ArcKey.F12)) {
            keys.add(item(key.label) { tap(key) })
        }
        keys.add(item("Ctrl+Break") { tap(ArcKey.CTRL, ArcKey.BREAK) })
        bar.add(keys)

        val view = JMenu("View")
        for (scale in listOf(1.0, 1.5, 2.0)) {
            view.add(item("Size ×${if (scale % 1.0 == 0.0) scale.toInt().toString() else scale.toString()}") {
                panel.scale = scale
                frame.pack()
            })
        }
        bar.add(view)
        return bar
    }

    /** Press [keys] together for a moment, for keys a host keyboard lacks. */
    private fun tap(vararg keys: ArcKey) {
        for (key in keys) emulator.press(key)
        Timer(100) { for (key in keys.reversed()) emulator.release(key) }.apply {
            isRepeats = false
            start()
        }
    }

    private fun item(name: String, accelerator: KeyStroke? = null, action: (ActionEvent) -> Unit): JMenuItem {
        val item = JMenuItem(name)
        if (accelerator != null) item.accelerator = accelerator
        item.addActionListener(action)
        return item
    }

    private fun chooseDisc(drive: Int) {
        val dialog = FileDialog(frame as Frame, "Insert a disc in drive $drive", FileDialog.LOAD)
        dialog.directory = defaultDiscDirectory().path
        dialog.isVisible = true
        val name = dialog.file ?: return
        insertDisc(drive, File(dialog.directory, name))
    }

    /** Types the clipboard's text; characters the Archimedes can't type are skipped. */
    private fun pasteAsTyping() {
        val text = try {
            Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
        } catch (e: Exception) {
            null
        } ?: return
        emulator.type(text, pasted = true)
    }

    private fun chooseProgram() {
        val dialog = FileDialog(frame as Frame, "Run a BASIC or assembler source", FileDialog.LOAD)
        dialog.directory = defaultProgramDirectory().path
        dialog.isVisible = true
        val name = dialog.file ?: return
        runProgram(File(dialog.directory, name))
    }

    /** The addresses of `--break` [texts], or null after telling the user one is wrong. */
    private fun breakpoints(texts: List<String>, programLabels: Map<String, Int>): List<Int>? = try {
        resolveBreakpoints(texts, programLabels)
    } catch (e: IllegalArgumentException) {
        JOptionPane.showMessageDialog(frame, e.message, TITLE, JOptionPane.ERROR_MESSAGE)
        null
    }

    /**
     * Builds [file] onto a disc in drive 0, and runs it from the command line,
     * stopping at [breakTexts] (hex, or the program's labels).
     */
    private fun runProgram(file: File, breakTexts: List<String> = emptyList()) {
        try {
            val built = ProgramDisc.build(file)
            val breakpoints = breakpoints(breakTexts, built.labels) ?: return
            labels = debuggerLabels(built.labels)
            if (debuggerWindowLazy.isInitialized()) debuggerWindow.labels = labels
            emulator.insertDisc(0, built.disc, null)
            discNames[0] = file.name
            writeProtectItems[0]?.isSelected = false
            updateTitle()
            emulator.typeAtCommandLine(built.program.runCommand + "\n", breakpoints)
        } catch (e: BuildError) {
            JOptionPane.showMessageDialog(frame, e.message, TITLE, JOptionPane.ERROR_MESSAGE)
        }
    }

    private fun insertDisc(drive: Int, file: File) {
        if (ProgramDisc.isSource(file)) {
            try {
                emulator.insertDisc(drive, ProgramDisc.build(file).disc, null)
                discNames[drive] = file.name
                writeProtectItems[drive]?.isSelected = false
                updateTitle()
            } catch (e: BuildError) {
                JOptionPane.showMessageDialog(frame, e.message, TITLE, JOptionPane.ERROR_MESSAGE)
            }
            return
        }
        try {
            val disc = FloppyDisc.fromImage(file.readBytes())
            val writable = file.canWrite()
            disc.writeProtected = !writable
            emulator.insertDisc(drive, disc, if (writable) file else null)
            discNames[drive] = file.name
            writeProtectItems[drive]?.isSelected = !writable
            updateTitle()
        } catch (e: Exception) {
            JOptionPane.showMessageDialog(frame, "Couldn't load ${file.name}: ${e.message}", TITLE, JOptionPane.ERROR_MESSAGE)
        }
    }

    private fun saveDiscAs(drive: Int) {
        val dialog = FileDialog(frame as Frame, "Save drive $drive as", FileDialog.SAVE)
        dialog.directory = defaultDiscDirectory().path
        dialog.file = "disc.adf"
        dialog.isVisible = true
        val name = dialog.file ?: return
        val file = File(dialog.directory, name)
        emulator.saveDiscAs(drive, file) { error ->
            SwingUtilities.invokeLater {
                if (error != null) {
                    JOptionPane.showMessageDialog(frame, "Couldn't save: ${error.message}", TITLE, JOptionPane.ERROR_MESSAGE)
                } else {
                    discNames[drive] = file.name
                    updateTitle()
                }
            }
        }
    }

    private fun updateTitle() = SwingUtilities.invokeLater {
        val parts = mutableListOf(TITLE, model.title)
        for (drive in 0..1) discNames[drive]?.let { parts += ":$drive $it" }
        if (leds and 1 != 0) parts += "[CAPS]"
        if (discMotor) parts += "[DISC]"
        if (paused) parts += "[PAUSED]"
        if (panel.captured) parts += "(${if (isMac) "Cmd+M" else "Ctrl+Shift+M"} releases the mouse)"
        frame.title = parts.joinToString(" ")
    }

    private fun quit() {
        emulator.stop()
        saveResumeState()
        frame.dispose()
        System.exit(0)
    }

    /** The names of the discs, so a restored state shows them as they were. */
    private fun stateNotes(): Map<String, String> = buildMap {
        for (drive in 0..1) discNames[drive]?.let { put(discNote(drive), it) }
    }

    /** On quitting: saves the machine to carry on from next time. Its discs stay in their files. */
    private fun saveResumeState() {
        if (!saveOnQuit) return
        val file = StateFile.resumeFile()
        try {
            StateFile.save(emulator.snapshotAfterStop(model, stateNotes(), embedDiscs = false), file)
        } catch (e: Exception) {
            System.err.println("Couldn't save the state to resume from in ${file.path}: ${e.message ?: e}")
        }
    }

    /**
     * At start: carries on from [file], if there is one and it fits the
     * options. A state that can't be read is left, to be replaced on quitting.
     */
    private fun resumeFrom(file: File) {
        if (!file.isFile) return
        val snapshot = try {
            StateFile.load(file)
        } catch (e: IOException) {
            System.err.println("Starting afresh: couldn't resume from ${file.path}: ${e.message ?: e}")
            return
        }
        if (options.modelChosen && snapshot.model != options.model) return
        if (options.ramSize != null && snapshot.ramSize != options.ramSize) return
        // As with the RAM, a machine that had one resumes with it even if --fpa isn't given again.
        if (options.fpa && !snapshot.fpa) return
        // FileCore keeps the hard disc's free space map in RAM: only carry on with the disc it was saved with.
        val hardDiscNote = snapshot.notes[Emulator.HARD_DISC_NOTE]
        if (hardDiscNote != null) {
            if (hardDiscNote != hardDiscFileFor(snapshot.model)?.absolutePath) return
            // --hd's disc is for the options' own model.
            if (options.hardDiscGiven != null && snapshot.model.hardDiscInterface != options.model.hardDiscInterface) return
        }
        restoreSnapshot(snapshot, file.name)
    }

    private fun saveStateAs() {
        val dialog = FileDialog(frame as Frame, "Save State As", FileDialog.SAVE)
        dialog.directory = (stateDirectory ?: defaultStateDirectory()).path
        dialog.file = (discNames[0]?.takeIf { it != "blank" }?.substringBeforeLast('.') ?: "acorn-archimedes") + ".${StateFile.EXTENSION}"
        dialog.isVisible = true
        val name = dialog.file
        panel.requestFocusInWindow()
        if (name == null) return
        stateDirectory = File(dialog.directory)
        val file = File(dialog.directory, if (name.contains('.')) name else "$name.${StateFile.EXTENSION}")
        // A named state keeps copies of its discs, so it can be loaded however the disc files change.
        emulator.snapshot(model, stateNotes(), embedDiscs = true) { snapshot ->
            SwingUtilities.invokeLater {
                try {
                    StateFile.save(snapshot, file)
                } catch (e: IOException) {
                    JOptionPane.showMessageDialog(frame, "Couldn't save ${file.name}:\n${e.message ?: e}", "Save State As", JOptionPane.ERROR_MESSAGE)
                }
            }
        }
    }

    private fun chooseState() {
        val dialog = FileDialog(frame as Frame, "Load State", FileDialog.LOAD)
        dialog.directory = (stateDirectory ?: defaultStateDirectory()).path
        dialog.isVisible = true
        val name = dialog.file
        panel.requestFocusInWindow()
        if (name == null) return
        stateDirectory = File(dialog.directory)
        loadState(File(dialog.directory, name))
    }

    private fun loadState(file: File) {
        val snapshot = try {
            StateFile.load(file)
        } catch (e: IOException) {
            JOptionPane.showMessageDialog(frame, "Couldn't load ${file.name}:\n${e.message ?: e}", "Load State", JOptionPane.ERROR_MESSAGE)
            return
        }
        restoreSnapshot(snapshot, file.name)
    }

    /**
     * Swaps the running machine and its discs for [snapshot]'s, from the file
     * called [name]. A hard disc in the snapshot replaces the one in its file,
     * after asking: RISC OS keeps the disc's free space map in RAM, so the
     * machine can only carry on with the disc as it was.
     */
    private fun restoreSnapshot(snapshot: ArcSnapshot, name: String) {
        val hardDiscFile = hardDiscFileFor(snapshot.model)
        val hardDisc = when {
            snapshot.hardDisc != null -> {
                val answer = JOptionPane.showConfirmDialog(
                    frame,
                    "$name has its own copy of the hard disc, which the machine needs to carry on.\n" +
                        "Loading it replaces the hard disc" + (hardDiscFile?.let { " in ${it.path}" } ?: "") + ".",
                    "Load State",
                    JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.WARNING_MESSAGE,
                )
                panel.requestFocusInWindow()
                if (answer != JOptionPane.OK_OPTION) return
                snapshot.hardDisc
            }
            snapshot.notes.containsKey(Emulator.HARD_DISC_NOTE) -> snapshot.model.hardDiscInterface?.let(::loadedHardDisc)
            else -> null
        }
        val ram = snapshot.ramSize.takeIf { it != snapshot.model.ramSize }
        emulator.restore(snapshot, machineMaker(snapshot.model, ram, snapshot.fpa), hardDisc, hardDiscFile) { missing, error ->
            SwingUtilities.invokeLater {
                if (error != null) {
                    JOptionPane.showMessageDialog(frame, "Couldn't carry on from $name:\n${error.message ?: error}", "Load State", JOptionPane.ERROR_MESSAGE)
                    return@invokeLater
                }
                emulator.releaseAll()
                model = snapshot.model
                ramSize = ram
                fpa = snapshot.fpa
                snapshot.model.hardDiscInterface?.let { kind -> snapshot.hardDisc?.let { hardDiscs[kind] = it } }
                modelItems[model]?.isSelected = true
                val notes = snapshot.notes
                for (drive in 0..1) {
                    val inDrive = snapshot.floppies[drive] != null ||
                        notes.containsKey("disc$drive.file") && notes["disc$drive.file"] !in missing
                    discNames[drive] = if (inDrive) notes[discNote(drive)] ?: "disc" else null
                    writeProtectItems[drive]?.isSelected = inDrive &&
                        (snapshot.floppies[drive]?.writeProtected ?: (notes["disc$drive.protected"] == "true"))
                }
                updateTitle()
                if (missing.isNotEmpty()) {
                    JOptionPane.showMessageDialog(
                        frame,
                        "These discs couldn't be read, so their drives are empty:\n" + missing.joinToString("\n"),
                        "Load State",
                        JOptionPane.WARNING_MESSAGE,
                    )
                }
            }
        }
    }

    private fun deleteResumeState() {
        val answer = JOptionPane.showConfirmDialog(
            frame,
            "The emulator saves the machine when you quit, and carries on from there next time.\n" +
                "Delete that saved state? Nothing will be saved when you quit this time,\n" +
                "so the emulator starts afresh next time. States saved with Save State As stay.",
            "Delete Resume State",
            JOptionPane.OK_CANCEL_OPTION,
        )
        panel.requestFocusInWindow()
        if (answer != JOptionPane.OK_OPTION) return
        saveOnQuit = false
        val file = StateFile.resumeFile()
        if (file.exists() && !file.delete()) {
            JOptionPane.showMessageDialog(frame, "Couldn't delete ${file.path}.", "Delete Resume State", JOptionPane.ERROR_MESSAGE)
        }
    }

    companion object {
        const val TITLE = "Acorn Archimedes"
        private fun discNote(drive: Int) = "disc$drive.name"
    }
}
