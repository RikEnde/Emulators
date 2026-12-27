// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.desktop

import appleiislop.apple2.Apple2Labels
import appleiislop.apple2.Apple2Machine
import appleiislop.apple2.Apple2Model
import appleiislop.apple2.Apple2Snapshot
import appleiislop.apple2.Disk
import appleiislop.apple2.KeyboardText
import appleiislop.apple2.Tape
import slop.dap.DapServer
import slop.debugger.DebuggerWindow
import appleiislop.host.BOOT_FRAMES
import appleiislop.host.EditorHost
import appleiislop.host.Emulator
import appleiislop.host.Floppy
import appleiislop.host.Options
import appleiislop.host.Roms
import appleiislop.host.SOURCE_BOOT_FRAMES
import appleiislop.host.StateFile
import appleiislop.host.TapeFile
import appleiislop.host.defaultDiskDirectory
import appleiislop.host.defaultStateDirectory
import appleiislop.host.defaultTapeDirectory
import appleiislop.host.isBundled
import appleiislop.host.saveDirectory
import java.awt.BorderLayout
import java.awt.Desktop
import java.awt.FileDialog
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
import javax.swing.AbstractAction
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
import javax.swing.WindowConstants
import kotlin.system.exitProcess

/** The emulator window: the picture, the keyboard and the menus. */
class EmulatorWindow(private val roms: Roms, private val options: Options) : Emulator.Listener {
    /** The model running now. */
    @Volatile private var model = options.model

    /** The machine running now has the Disk II interface. */
    private var diskInterface = roms.hasDisk
    private val emulator = Emulator(machineMaker(model, diskInterface), options.sound, this)
    private val frame = JFrame()
    private val screen = ScreenPanel(emulator)
    private val isMac = System.getProperty("os.name").startsWith("Mac")
    private val pauseItem = JCheckBoxMenuItem("Pause")
    private val capsLockItem = JCheckBoxMenuItem("Caps Lock", true)
    private lateinit var diskMenu: JMenu
    private val modelItems = HashMap<Apple2Model, JRadioButtonMenuItem>()
    private var tapeName: String? = null
    private var displayedTapeStatus = ""
    private val diskNames = arrayOfNulls<String>(2)
    private val writeProtectItems = Array(2) { JCheckBoxMenuItem("Write Protect") }
    @Volatile private var diskMotor = false

    /** Save the machine on quitting, to carry on from next time; off after Delete Resume State. */
    private var saveOnQuit = true

    /** Where Save State As and Load State last looked. */
    private var stateDirectory: File? = null
    private val debuggerWindow by lazy {
        DebuggerWindow(emulator.debugTarget, "AppleIIslop Debugger", Apple2Labels.names, configureFrame = AppIcon::install)
    }

    fun show() {
        frame.defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosed(e: WindowEvent) {
                emulator.stop()
                saveResumeState()
                exitProcess(0)
            }
        })
        // Quitting from the menu bar or the Dock closes the window, so the disks and the state are saved.
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_QUIT_STRATEGY)) {
            Desktop.getDesktop().setQuitStrategy(QuitStrategy.CLOSE_ALL_WINDOWS)
        }
        AppIcon.install(frame)
        frame.jMenuBar = createMenuBar()
        frame.contentPane.add(screen, BorderLayout.CENTER)
        screen.scale = options.scale
        screen.addKeyListener(keyListener)
        screen.addFocusListener(object : FocusAdapter() {
            // Keys released while another window has focus never reach us.
            override fun focusLost(e: FocusEvent) = emulator.releaseAll()
        })
        updateDiskMenu()
        updateTitle()
        frame.pack()
        frame.setLocationRelativeTo(null)
        frame.isVisible = true
        screen.requestFocusInWindow()
        emulator.post { it.video.monochrome = options.monochrome }
        for (address in options.breakpoints) emulator.setBreakpoint(address, true)
        options.state?.let { loadState(it) }
        if (options.resumes) resumeFrom(StateFile.resumeFile())
        var run: Floppy? = null
        for ((drive, file) in options.disks.withIndex()) {
            if (file == null) continue
            val floppy = insertDisk(drive, file)
            if (file == options.runFile) run = floppy
        }
        options.tape?.let { if (insertTape(it)) emulator.playTape() }
        run?.let { floppy ->
            try {
                emulator.type(floppy.typing(model), delayFrames = SOURCE_BOOT_FRAMES, iie = model.isIie)
            } catch (e: IOException) {
                JOptionPane.showMessageDialog(frame, e.message, "Run Program", JOptionPane.ERROR_MESSAGE)
            }
        }
        options.typeText?.let { emulator.type(it, delayFrames = if (run == null) BOOT_FRAMES else 0, iie = model.isIie) }
        emulator.start()
        options.debugPort?.let { startDebugServer(it) }
    }

    /** Waits for an editor, and says where on standard output, which tells the editor that it can connect. */
    private fun startDebugServer(port: Int) {
        val host = EditorHost(
            emulator,
            model = { model },
            inserted = { source ->
                SwingUtilities.invokeLater {
                    diskNames[0] = source.name
                    writeProtectItems[0].isSelected = false
                    updateTitle()
                }
            },
            close = { SwingUtilities.invokeLater { frame.dispose() } },
        )
        try {
            val server = DapServer(port, host)
            server.start()
            println("DAP server listening at: 127.0.0.1:${server.port}")
        } catch (e: IOException) {
            System.err.println("Couldn't listen on port $port: ${e.message}")
            JOptionPane.showMessageDialog(frame, "Couldn't listen for an editor on port $port:\n${e.message}", "AppleIIslop", JOptionPane.ERROR_MESSAGE)
        }
    }

    override fun frameReady(frameCount: Long) {
        screen.repaint()
        val status = emulator.tapeStatus
        if (status != displayedTapeStatus) {
            displayedTapeStatus = status
            SwingUtilities.invokeLater { updateTitle() }
        }
    }

    override fun stopped(error: Throwable) {
        SwingUtilities.invokeLater {
            pauseItem.isSelected = true
            updateTitle()
            JOptionPane.showMessageDialog(
                frame,
                "The emulated machine stopped:\n${error.message ?: error}\n\n" +
                    "Use Machine > Power Cycle to restart, or RESET (F12) to reset.",
                "AppleIIslop",
                JOptionPane.ERROR_MESSAGE,
            )
        }
    }

    override fun diskMotorChanged(on: Boolean) {
        diskMotor = on
        SwingUtilities.invokeLater { updateTitle() }
    }

    override fun pausedChanged(paused: Boolean) {
        SwingUtilities.invokeLater {
            pauseItem.isSelected = paused
            updateTitle()
        }
    }

    override fun debuggerStopped() {
        // With --debug-port the editor shows the stop.
        if (options.debugPort == null) SwingUtilities.invokeLater { debuggerWindow.show() }
    }

    override fun diskSaveFailed(drive: Int, file: File, error: IOException) {
        SwingUtilities.invokeLater {
            JOptionPane.showMessageDialog(
                frame,
                "Couldn't save drive ${drive + 1}'s disk to ${file.name}:\n${error.message ?: error}\n\n" +
                    "Changes are no longer saved automatically. Use Disk > Drive ${drive + 1} > Save Disk As to keep them.",
                "AppleIIslop",
                JOptionPane.ERROR_MESSAGE,
            )
        }
    }

    private val keyListener = object : KeyAdapter() {
        override fun keyPressed(e: KeyEvent) {
            if (e.isMetaDown || (e.isControlDown && e.isShiftDown)) return
            val iie = model.isIie
            if (e.keyCode == KeyEvent.VK_F12) { resume(); emulator.pressBreak(); e.consume(); return }
            // The IIe's Apple keys are its push buttons 0 and 1: the left and right Option (Alt) keys.
            if (e.keyCode == KeyEvent.VK_ALT) {
                emulator.setButton(if (e.keyLocation == KeyEvent.KEY_LOCATION_RIGHT) 1 else 0, true)
                e.consume()
                return
            }
            val code = when (e.keyCode) {
                KeyEvent.VK_ENTER -> KeyboardText.RETURN
                KeyEvent.VK_ESCAPE -> KeyboardText.ESCAPE
                KeyEvent.VK_LEFT, KeyEvent.VK_BACK_SPACE -> KeyboardText.LEFT_ARROW
                KeyEvent.VK_DELETE -> if (iie) KeyboardText.DELETE else KeyboardText.LEFT_ARROW
                KeyEvent.VK_RIGHT -> KeyboardText.RIGHT_ARROW
                KeyEvent.VK_UP -> if (iie) KeyboardText.UP_ARROW else null
                KeyEvent.VK_DOWN -> if (iie) KeyboardText.DOWN_ARROW else null
                KeyEvent.VK_TAB -> if (iie) KeyboardText.TAB else null
                else -> if (e.isControlDown) KeyboardText.control(e.keyChar) ?: KeyboardText.control((e.keyCode).toChar()) else null
            }
            if (code != null) { emulator.press(code); e.consume() }
            if (options.logKeys) println("pressed ${e.keyCode} -> $code")
        }

        override fun keyReleased(e: KeyEvent) {
            if (e.keyCode == KeyEvent.VK_ALT) {
                emulator.setButton(if (e.keyLocation == KeyEvent.KEY_LOCATION_RIGHT) 1 else 0, false)
                return
            }
            emulator.keyUp()
        }

        override fun keyTyped(e: KeyEvent) {
            if (e.isMetaDown || e.isControlDown || e.isAltDown) return
            KeyboardText.forCharacter(e.keyChar, model.isIie, capsLockItem.isSelected)
                ?.takeIf { it >= 32 }
                ?.let(emulator::press)
            e.consume()
        }
    }

    private fun createMenuBar() = JMenuBar().apply {
        add(JMenu("Machine").apply {
            pauseItem.accelerator = shortcut(KeyEvent.VK_P)
            pauseItem.addActionListener {
                emulator.paused = pauseItem.isSelected
                updateTitle()
            }
            add(pauseItem)
            add(item("Power Cycle", null) {
                resume()
                emulator.powerCycle()
            })
            add(JMenu("Restart As").apply {
                val group = ButtonGroup()
                for (m in Apple2Model.entries) {
                    val choice = JRadioButtonMenuItem(m.title + if (m == Apple2Model.DEFAULT) " (default)" else "", m == this@EmulatorWindow.model)
                    choice.addActionListener { changeModel(m) }
                    group.add(choice)
                    add(choice)
                    modelItems[m] = choice
                }
            })
            addSeparator()
            add(item("Save State As...", null) { saveStateAs() })
            add(item("Load State...", null) { chooseState() })
            add(item("Delete Resume State...", null) { deleteResumeState() })
            addSeparator()
            add(JCheckBoxMenuItem("Sound", options.sound).apply {
                isEnabled = options.sound
                addActionListener { emulator.volume = if (isSelected) 1f else 0f }
            })
            if (!isMac) {
                addSeparator()
                add(item("Quit", null) { frame.dispose() })
            }
        })
        add(JMenu("Edit").apply {
            add(item("Paste as Typing", shortcut(KeyEvent.VK_V)) { pasteClipboard() })
            add(item("Stop Typing", null) { emulator.cancelTyping() })
        })
        add(createKeysMenu())
        add(JMenu("Tape").apply {
            add(item("Insert Tape...", shortcut(KeyEvent.VK_O)) { chooseTape() })
            add(item("New Blank Tape", null) {
                emulator.insertTape(Tape()); tapeName = BLANK_TAPE; updateTitle()
            })
            add(item("Save Tape As...", shortcut(KeyEvent.VK_S)) { saveTape() })
            addSeparator()
            add(item("Play", null) { emulator.playTape(); screen.requestFocusInWindow() })
            add(item("Record", null) { emulator.recordTape(); screen.requestFocusInWindow() })
            add(item("Stop", null) { emulator.stopTape() })
            add(item("Rewind", null) { emulator.rewindTape() })
            add(item("Eject", null) { emulator.insertTape(null); tapeName = null; updateTitle() })
        })
        diskMenu = JMenu("Disk").apply {
            for (drive in 0..1) add(createDriveMenu(drive))
        }
        add(diskMenu)
        add(JMenu("Debug").apply {
            add(item("Debugger...", shortcut(KeyEvent.VK_B)) { debuggerWindow.show() })
            add(item("Break into Debugger", null) {
                emulator.paused = true
                pauseItem.isSelected = true
                updateTitle()
                debuggerWindow.show()
            })
        })
        add(JMenu("View").apply {
            add(JCheckBoxMenuItem("Green Monitor", options.monochrome).apply {
                addActionListener { val mono = isSelected; emulator.post { it.video.monochrome = mono } }
            })
            val group = ButtonGroup()
            for (scale in 1..2) {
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
            add(item("Keyboard", null) { showKeyboardHelp() })
        })
    }

    /** One of the two Disk II drives. */
    private fun createDriveMenu(drive: Int) = JMenu("Drive ${drive + 1}").apply {
        add(item("Insert Disk...", if (drive == 0) shortcut(KeyEvent.VK_D) else null) { chooseDisk(drive) })
        add(item("New Blank Disk", null) { insertBlank(drive) })
        add(item("Save Disk As...", null) { saveDisk(drive) })
        addSeparator()
        add(writeProtectItems[drive].apply {
            toolTipText = "Writes fail with \"Disk read only\", like a disk with its notch covered"
            addActionListener { emulator.setWriteProtected(drive, isSelected) }
        })
        add(item("Eject", null) {
            emulator.ejectDisk(drive)
            diskNames[drive] = null
            writeProtectItems[drive].isSelected = false
            updateTitle()
        })
    }

    private fun createKeysMenu() = JMenu("Keys").apply {
        add(item("RESET (F12)", null) { resume(); emulator.pressBreak() })
        add(item("ESCAPE", null) { emulator.press(KeyboardText.ESCAPE) })
        add(item("CTRL+C", null) { emulator.press(3) })
        addSeparator()
        add(capsLockItem.apply {
            toolTipText = "The IIe's CAPS LOCK: letters type as capitals. The II and II Plus have only capitals."
            addActionListener {
                emulator.setCapsLock(isSelected)
                updateTitle()
                screen.requestFocusInWindow()
            }
        })
    }

    private fun item(title: String, key: KeyStroke?, action: () -> Unit) =
        JMenuItem(object : AbstractAction(title) {
            override fun actionPerformed(e: ActionEvent) = action()
        }).apply { accelerator = key }

    /** Command on macOS. Ctrl+Shift elsewhere, so plain Ctrl stays the Apple II's. */
    private fun shortcut(keyCode: Int): KeyStroke = KeyStroke.getKeyStroke(
        keyCode,
        if (isMac) InputEvent.META_DOWN_MASK else InputEvent.CTRL_DOWN_MASK or InputEvent.SHIFT_DOWN_MASK,
    )

    private fun resume() {
        emulator.paused = false
        pauseItem.isSelected = false
        updateTitle()
    }

    /** Makes [model] machines, with the Disk II interface if [disk]. */
    private fun machineMaker(model: Apple2Model, disk: Boolean): () -> Apple2Machine = { roms.newMachine(model, disk) }

    /** Switch off and start again as [newModel], with the same tape and disks. */
    private fun changeModel(newModel: Apple2Model) {
        if (newModel == model) return
        try {
            roms.check(newModel)
        } catch (e: IOException) {
            JOptionPane.showMessageDialog(frame, "Can't start an ${newModel.title}:\n${e.message}", "AppleIIslop", JOptionPane.ERROR_MESSAGE)
            modelItems[model]?.isSelected = true
            return
        }
        model = newModel
        diskInterface = roms.hasDisk
        resume()
        emulator.changeMachine(machineMaker(newModel, diskInterface))
        emulator.setCapsLock(capsLockItem.isSelected)
        updateDiskMenu()
        updateTitle()
    }

    private fun updateDiskMenu() {
        diskMenu.isEnabled = diskInterface
        diskMenu.toolTipText = if (diskInterface) null else "No disk interface: put disk2.rom in the ROM directory, and leave out --no-disk"
    }

    private fun updateTitle() {
        frame.title = "AppleIIslop - ${model.title}" +
            (if (model.isIie && capsLockItem.isSelected) "  [CAPS]" else "") +
            diskNames.withIndex().joinToString("") { (drive, name) -> name?.let { "  [${drive + 1}: $it]" } ?: "" } +
            (tapeName?.let { "  [$it: ${emulator.tapeStatus}]" } ?: "") +
            (if (diskMotor) "  [DISK]" else "") +
            (if (emulator.paused) "  (paused)" else "")
    }

    // ---------------------------------------------------------------- save states

    /** The names of the media, so a restored state shows them as they were. */
    private fun stateNotes(): Map<String, String> = buildMap {
        tapeName?.let { put(TAPE_NOTE, it) }
        for (i in 0..1) diskNames[i]?.let { put(diskNote(i), it) }
    }

    /** On quitting: saves the machine to carry on from next time. Its disks stay in their files. */
    private fun saveResumeState() {
        if (!saveOnQuit) return
        val file = StateFile.resumeFile()
        try {
            StateFile.save(emulator.snapshotAfterStop(stateNotes(), embedDisks = false), file)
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
        if (!options.diskInterface && snapshot.diskInterface) return
        restoreSnapshot(snapshot, file.name)
    }

    private fun saveStateAs() {
        val dialog = FileDialog(frame, "Save State As", FileDialog.SAVE)
        dialog.directory = (stateDirectory ?: defaultStateDirectory()).path
        val media = diskNames[0]?.takeIf { !it.startsWith("blank ") } ?: tapeName?.takeIf { it != BLANK_TAPE }
        dialog.file = (media?.substringBeforeLast('.') ?: "appleiislop") + ".${StateFile.EXTENSION}"
        dialog.isVisible = true
        val name = dialog.file
        screen.requestFocusInWindow()
        if (name == null) return
        stateDirectory = File(dialog.directory)
        val file = File(dialog.directory, if (name.contains('.')) name else "$name.${StateFile.EXTENSION}")
        // A named state keeps copies of its disks, so it can be loaded however the disk files change.
        emulator.snapshot(stateNotes(), embedDisks = true) { snapshot ->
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
        val dialog = FileDialog(frame, "Load State", FileDialog.LOAD)
        dialog.directory = (stateDirectory ?: defaultStateDirectory()).path
        dialog.isVisible = true
        val name = dialog.file
        screen.requestFocusInWindow()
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

    /** Swaps the running machine and its media for [snapshot]'s, from the file called [name]. */
    private fun restoreSnapshot(snapshot: Apple2Snapshot, name: String) {
        try {
            roms.check(snapshot.model, snapshot.diskInterface)
        } catch (e: IOException) {
            JOptionPane.showMessageDialog(frame, "Can't carry on from $name on the ${snapshot.model.title}:\n${e.message}", "Load State", JOptionPane.ERROR_MESSAGE)
            return
        }
        emulator.restore(snapshot, machineMaker(snapshot.model, snapshot.diskInterface)) { missing, error ->
            SwingUtilities.invokeLater {
                if (error != null) {
                    JOptionPane.showMessageDialog(frame, "Couldn't carry on from $name:\n${error.message ?: error}", "Load State", JOptionPane.ERROR_MESSAGE)
                    return@invokeLater
                }
                model = snapshot.model
                diskInterface = snapshot.diskInterface
                modelItems[model]?.isSelected = true
                val notes = snapshot.notes
                tapeName = if (snapshot.tape != null) notes[TAPE_NOTE] ?: "tape" else null
                for (i in 0..1) {
                    val inDrive = snapshot.disks[i] != null || notes.containsKey("disk$i.file") && notes["disk$i.file"] !in missing
                    diskNames[i] = if (inDrive) notes[diskNote(i)] ?: "disk" else null
                    writeProtectItems[i].isSelected = inDrive &&
                        (snapshot.disks[i]?.writeProtected ?: (notes["disk$i.protected"] == "true"))
                }
                emulator.setCapsLock(capsLockItem.isSelected)
                updateDiskMenu()
                resume()
                if (missing.isNotEmpty()) {
                    JOptionPane.showMessageDialog(
                        frame,
                        "These disks couldn't be read, so their drives are empty:\n" + missing.joinToString("\n"),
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
            "AppleIIslop saves the machine when you quit, and carries on from there next time.\n" +
                "Delete that saved state? Nothing will be saved when you quit this time,\n" +
                "so AppleIIslop starts afresh next time. States saved with Save State As stay.",
            "Delete Resume State",
            JOptionPane.OK_CANCEL_OPTION,
        )
        screen.requestFocusInWindow()
        if (answer != JOptionPane.OK_OPTION) return
        saveOnQuit = false
        val file = StateFile.resumeFile()
        if (file.exists() && !file.delete()) {
            JOptionPane.showMessageDialog(frame, "Couldn't delete ${file.path}.", "Delete Resume State", JOptionPane.ERROR_MESSAGE)
        }
    }

    // ---------------------------------------------------------------- media

    private fun chooseTape() {
        val dialog = FileDialog(frame, "Insert WAV Tape", FileDialog.LOAD)
        dialog.directory = defaultTapeDirectory().path
        dialog.isVisible = true
        dialog.file?.let { insertTape(File(dialog.directory, it)) }
        screen.requestFocusInWindow()
    }

    private fun insertTape(file: File): Boolean = try {
        emulator.insertTape(TapeFile.load(file))
        tapeName = file.name
        updateTitle()
        true
    } catch (e: IOException) {
        JOptionPane.showMessageDialog(frame, e.message, "Insert Tape", JOptionPane.ERROR_MESSAGE)
        false
    }

    private fun saveTape() {
        val dialog = FileDialog(frame, "Save Tape As WAV", FileDialog.SAVE)
        dialog.directory = saveDirectory(defaultTapeDirectory()).path
        dialog.file = tapeName?.takeIf { it.endsWith(".wav", true) } ?: "tape.wav"
        dialog.isVisible = true
        val name = dialog.file ?: return
        val file = File(dialog.directory, if (name.endsWith(".wav", true)) name else "$name.wav")
        if (isBundled(file)) {
            JOptionPane.showMessageDialog(frame, "Choose a folder outside the application.", "Save Tape", JOptionPane.ERROR_MESSAGE)
            return
        }
        emulator.exportTape { bytes ->
            SwingUtilities.invokeLater {
                try {
                    if (bytes == null) throw IOException("No tape is inserted.")
                    TapeFile.save(bytes, file)
                    tapeName = file.name
                    updateTitle()
                } catch (e: IOException) {
                    JOptionPane.showMessageDialog(frame, e.message, "Save Tape", JOptionPane.ERROR_MESSAGE)
                }
            }
        }
        screen.requestFocusInWindow()
    }

    private fun chooseDisk(drive: Int) {
        val dialog = FileDialog(frame, "Insert Disk in Drive ${drive + 1}", FileDialog.LOAD)
        dialog.directory = defaultDiskDirectory().path
        dialog.isVisible = true
        val name = dialog.file
        if (name != null) insertDisk(drive, File(dialog.directory, name))
        screen.requestFocusInWindow()
    }

    /** Puts [file] in [drive]: a disk image, or a source built onto a disk. Returns it, or null after saying why it couldn't. */
    private fun insertDisk(drive: Int, file: File): Floppy? = try {
        val floppy = Floppy.open(file)
        val disk = floppy.disk
        // A disk inside the app keeps its changes in memory until Save Disk As.
        emulator.insertDisk(drive, disk, file.takeUnless { isBundled(it) || floppy.built })
        diskNames[drive] = file.name
        writeProtectItems[drive].isSelected = disk.writeProtected
        updateTitle()
        floppy
    } catch (e: IOException) {
        JOptionPane.showMessageDialog(frame, "Couldn't load ${file.name}:\n${e.message ?: e}", "Insert Disk", JOptionPane.ERROR_MESSAGE)
        null
    }

    private fun insertBlank(drive: Int) {
        emulator.insertDisk(drive, Disk.blank(), null)
        diskNames[drive] = "blank disk (use INIT in DOS)"
        writeProtectItems[drive].isSelected = false
        updateTitle()
    }

    /** Writes the disk to a file, which then keeps receiving its changes. */
    private fun saveDisk(drive: Int) {
        val dialog = FileDialog(frame, "Save Drive ${drive + 1}'s Disk As", FileDialog.SAVE)
        dialog.directory = saveDirectory(defaultDiskDirectory()).path
        dialog.file = diskNames[drive]?.takeIf { it.endsWith(".dsk") || it.endsWith(".po") || it.endsWith(".nib") } ?: "disk.dsk"
        dialog.isVisible = true
        val name = dialog.file
        if (name == null) {
            screen.requestFocusInWindow()
            return
        }
        val chosen = File(dialog.directory, name)
        if (isBundled(chosen)) {
            JOptionPane.showMessageDialog(frame, "Disks can't be saved inside the app. Choose another folder.", "Save Disk", JOptionPane.ERROR_MESSAGE)
            screen.requestFocusInWindow()
            return
        }
        emulator.saveDiskAs(drive, chosen) { error ->
            SwingUtilities.invokeLater {
                if (error != null) {
                    JOptionPane.showMessageDialog(frame, "Couldn't save ${chosen.name}:\n${error.message ?: error}", "Save Disk", JOptionPane.ERROR_MESSAGE)
                } else {
                    diskNames[drive] = chosen.name
                    updateTitle()
                }
            }
        }
        screen.requestFocusInWindow()
    }

    private fun pasteClipboard() {
        val text = try {
            Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as String
        } catch (e: Exception) {
            return
        }
        resume()
        val skipped = emulator.type(text, iie = model.isIie)
        if (skipped.isNotEmpty()) {
            JOptionPane.showMessageDialog(
                frame,
                "The ${model.title} keyboard can't type these characters, so they were skipped:\n" +
                    skipped.joinToString(" ") { if (it.isWhitespace()) "U+%04X".format(it.code) else it.toString() },
                "Paste as Typing",
                JOptionPane.WARNING_MESSAGE,
            )
        }
    }

    private fun showKeyboardHelp() {
        JOptionPane.showMessageDialog(
            frame,
            """
            RETURN: Enter    RESET: F12    ESC: Escape
            Left arrow / Backspace: erase    Right arrow: copy
            CTRL+letter sends a control code. Edit > Paste as Typing pastes text.

            The II and II Plus type capitals only. The IIe types lower case too
            when Keys > Caps Lock is off, and has Delete, Tab, and up and down
            arrows. Its Open Apple and Solid Apple keys are the left and right
            Option (Alt) keys.

            Machine > Restart As switches between the Apple II, II Plus, IIe and
            enhanced IIe; the tape and disks stay in. The Apple II starts in its
            monitor at the * prompt: CTRL+B starts Integer BASIC, and C600G
            (or 6 CTRL+P) boots the disk in drive 1.

            AppleIIslop saves the machine when you quit and carries on from there
            next time, unless the command line sets the machine up another way.
            Machine > Save State As and Load State keep and load other states.

            Tapes: start with --no-disk to use BASIC's cassette commands.
            Insert a WAV, type LOAD and Return, then Tape > Play. After loading, RUN.
            To save: New Blank Tape, Record, then type SAVE and Return.
            When the BASIC prompt returns: Stop, then Save Tape As.

            With no disk inserted, the Disk II boot ROM waits for a disk.
            Press F12 to enter BASIC, or start with --no-disk.
            Insert a boot disk in drive 1 and Power Cycle to boot it.
            Disk changes are saved back to their image when the motor stops.
            Insert Disk also accepts .bas and .asm sources. --run SOURCE builds and runs one.
            """.trimIndent(),
            "Keyboard",
            JOptionPane.PLAIN_MESSAGE,
        )
    }

    private companion object {
        const val BLANK_TAPE = "blank tape"
        const val TAPE_NOTE = "tape.name"
        fun diskNote(drive: Int) = "disk$drive.name"
    }
}
