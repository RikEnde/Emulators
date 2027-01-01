// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import slop.cpu.Arm2
import slop.cpu.Arm250
import slop.cpu.Arm3
import slop.cpu.Fpa10
import slop.cpu.StateReader
import slop.cpu.StateWriter

/**
 * One Archimedes of [model]: an ARM2 at 8 MHz, an ARM250 at 12 or an ARM3 at
 * 25 to 33, with MEMC, IOC and VIDC, [ramSize] bytes of RAM (the model's own unless
 * given), the OS in [rom], the keyboard and mouse, the PCF8583 clock with its CMOS RAM
 * ([cmos], 256 bytes, or blank), and the model's disc controllers. With [fpa]
 * it has an FPA10 in its socket. UI, file loading and real-time pacing live outside.
 *
 * Wiring, after MAME's `aa310.cpp`:
 * - IOC's IRQ and FIQ outputs drive the ARM's; VIDC's flyback is IOC's IR
 *   input, MEMC's sound interrupt its IL1.
 * - IOC control lines 0 and 1 are the I2C bus's data and clock.
 * - On the ARM2 models and the A540 peripheral bank 1 is the 1772 disc controller
 *   and bank 5 the latches; on the A4x0/1, bank 5 at speed 1 is the HD63463 hard disc
 *   controller, whose interrupt and data request are IOC's IL3 and IL4.
 * - On the later models bank 5 is the IOEB, and the 82C711 with the disc
 *   controllers is on IOC's bus where IOC itself isn't selected.
 * - The expansion card slots are empty.
 */
class ArcMachine(
    rom: ByteArray,
    val model: ArcModel,
    cmos: ByteArray? = null,
    val ramSize: Int = model.ramSize,
    val fpa: Boolean = false,
) {
    init {
        require(ramSize in model.ramSizes) { "The ${model.title} can't have ${ramSize / 1024} KiB of RAM" }
        require(!fpa || model.takesFpa) { "The ${model.title} has no place for an FPA10" }
    }

    val clock = ArcClock()
    val keyboard = Keyboard()
    val cmos = Pcf8583(cmos)
    val memc = Memc(ramSize, rom, clock, severalMemcs = model == ArcModel.A540 || ramSize > Memc.RAM_PER_MEMC)
    val ioc = Ioc(clock, keyboard, this.cmos)
    val vidc = Vidc(clock, memc, ioc)
    val cpu: Arm2 = when (model.cpu) {
        ArcCpu.ARM2 -> Arm2(memc)
        ArcCpu.ARM250 -> Arm250(memc)
        ArcCpu.ARM3 -> Arm3(memc, processorMHz = model.megahertz, memoryMHz = 12, fpa = if (fpa) Fpa10() else null)
    }
    private val board = if (model.hasIoeb) IoebBoard() else LatchBoard()
    val fdc: FloppyController get() = board.fdc
    val hdc: HardDiscController? get() = board.hdc

    init {
        memc.ioc = ioc
        memc.vidc = vidc
        powerOn()
    }

    /** The chips around IOC, wired to it: the disc controllers and what goes with them. */
    private abstract class Board {
        abstract val fdc: FloppyController
        abstract val hdc: HardDiscController?
        abstract fun save(out: StateWriter)
        abstract fun restore(input: StateReader)
    }

    /** The chips of the ARM2 models and the A540. */
    private inner class LatchBoard : Board() {
        override val fdc = Wd1772(clock, ioc)
        override val hdc = if (model.hardDiscInterface == HardDiscInterface.ST506) Hd63463(ioc) else null
        private val latches = Latches(vidc.takeIf { model == ArcModel.A540 })

        init {
            ioc.attach(1, fdc)
            ioc.attach(5, latches)
            hdc?.let { ioc.attach(5, it, speed = 1) }
            latches.onLatchA = { fdc.selectDrive(it) }
            latches.onLatchB = { fdc.controlLatch(it) }
        }

        override fun save(out: StateWriter) {
            latches.save(out)
            fdc.save(out)
            hdc?.save(out)
        }

        override fun restore(input: StateReader) {
            latches.restore(input)
            fdc.restore(input)
            hdc?.restore(input)
        }
    }

    /** The chips of the A5000s and the ARM250 models. */
    private inner class IoebBoard : Board() {
        override val fdc = Fdc765(clock, ioc)
        override val hdc = if (model.hardDiscInterface == HardDiscInterface.IDE) Ide(ioc) else null
        private val superIo = SuperIo(fdc, hdc)
        private val ioeb = Ioeb(vidc, joystickPorts = model == ArcModel.A3010)

        init {
            ioc.attach(5, ioeb)
            ioc.direct = superIo
        }

        override fun save(out: StateWriter) {
            ioeb.save(out)
            superIo.save(out)
            fdc.save(out)
            hdc?.save(out)
        }

        override fun restore(input: StateReader) {
            ioeb.restore(input)
            superIo.restore(input)
            fdc.restore(input)
            hdc?.restore(input)
        }
    }

    private fun powerOn() {
        memc.reset()
        ioc.reset()
        cpu.reset()
        update()
    }

    /**
     * Press reset: the ARM restarts and MEMC maps the ROM at 0 again. IOC keeps
     * its state, and its power-on bit stays clear, so RISC OS knows it isn't a
     * cold start.
     */
    fun reset() {
        memc.reset()
        cpu.reset()
    }

    /** Execute one CPU instruction or exception entry; return the elapsed ticks. */
    fun step(): Int {
        cpu.irqLine = ioc.irq
        cpu.fiqLine = ioc.fiq
        val clocks = cpu.step()
        // Counting from power-on, so that what one step leaves of a tick goes to the next.
        val total = cpu.totalCycles
        val ticks = (ArcClock.ticksIn(total, model.megahertz) - ArcClock.ticksIn(total - clocks, model.megahertz)).toInt()
        clock.ticks += ticks
        if (clock.ticks >= clock.nextEvent) update()
        return ticks
    }

    /** Let every chip catch up with the clock, and find when they next need to. */
    fun update() {
        clock.nextEvent = Long.MAX_VALUE
        ioc.update()
        vidc.update()
        fdc.update()
    }

    /** The keyboard has something new to say: let IOC hear it. */
    fun keyboardChanged() = ioc.startReceiving()

    /** Run until at least [count] ticks have elapsed; stops at an instruction boundary. */
    fun runForTicks(count: Long) {
        val end = clock.ticks + count
        while (clock.ticks < end) step()
    }

    fun runForSeconds(seconds: Double) = runForTicks((seconds * ArcClock.TICKS_PER_SECOND).toLong())

    /**
     * Everything that changes as the machine runs, to give to [restoreState]
     * on a machine with the same RAM and chips to carry on exactly here. The
     * ROM and the discs are not in it: [ArcSnapshot] keeps the discs. Call
     * [finishDiscCommand] first, as a floppy command under way can't be kept.
     */
    fun saveState(): ByteArray {
        val out = StateWriter()
        out.int(ramSize)
        out.byte(chips)
        cpu.saveState(out)
        out.long(clock.ticks)
        memc.save(out)
        ioc.save(out)
        vidc.save(out)
        keyboard.save(out)
        cmos.save(out)
        board.save(out)
        return out.toByteArray()
    }

    /** In a save state, which chips it is for: bit 0 a hard disc controller, bits 1-6 the CPU, bit 7 an FPA10. */
    private val chips: Int
        get() = (if (hdc != null) HARD_DISC_CHIP else 0) or (model.cpu.ordinal shl CPU_SHIFT) or (if (fpa) FPA_CHIP else 0)

    /**
     * Carries on from [state], which [saveState] made on a machine like this
     * one. The discs must already be in.
     * @throws IllegalArgumentException if [state] is from a machine with other
     * RAM or controllers, or damaged; the machine is then in no fit state to run.
     */
    fun restoreState(state: ByteArray) {
        val input = StateReader(state)
        val savedRam = input.int()
        require(savedRam == ramSize) { "The saved state is for a machine with ${savedRam / 1024} KiB of RAM, not ${ramSize / 1024} KiB" }
        val savedChips = input.byte()
        val savedCpu = requireNotNull(ArcCpu.entries.getOrNull((savedChips and FPA_CHIP.inv()) ushr CPU_SHIFT)) { "The save state is damaged" }
        require(savedCpu == model.cpu) { "The saved state is for a machine with an ${savedCpu.title}" }
        require((savedChips xor chips) and FPA_CHIP == 0) {
            "The saved state is for a machine " + (if (fpa) "without" else "with") + " an FPA10"
        }
        require(savedChips == chips) {
            "The saved state is for a machine " + (if (savedChips and HARD_DISC_CHIP != 0) "with" else "without") + " a hard disc controller"
        }
        cpu.restoreState(input)
        clock.ticks = input.long()
        memc.restore(input)
        ioc.restore(input)
        vidc.restore(input)
        keyboard.restore(input)
        cmos.restore(input)
        board.restore(input)
        require(input.atEnd) { "The save state is damaged" }
        update()
    }

    /**
     * Runs on until the floppy controller is between commands, for at most
     * [limitTicks]: a command waiting on an empty drive never ends. One still
     * running then is saved as having failed.
     */
    fun finishDiscCommand(limitTicks: Long = 2 * ArcClock.TICKS_PER_SECOND) {
        val start = clock.ticks
        while (fdc.commandRunning && clock.ticks - start < limitTicks) step()
    }

    companion object {
        private const val HARD_DISC_CHIP = 1
        private const val CPU_SHIFT = 1
        private const val FPA_CHIP = 0x80

        /** Whether [state], from [saveState], is of a machine with an FPA10. */
        internal fun hasFpa(state: ByteArray): Boolean {
            val input = StateReader(state)
            input.int()
            return input.byte() and FPA_CHIP != 0
        }
    }
}

/**
 * The A3xx's two write-only latches on IOC bank 5. Latch A (`&40`) selects
 * the floppy drive (bits 0-3, active low), the side (bit 4, low for side 1),
 * the motor (bit 5) and IN USE (bit 6). Latch B (`&18`) holds the 1772's
 * density (bit 1) and reset (bit 3, low resets), and the printer strobe.
 *
 * The A540 has a latch C (`&48`) as well, for [vidc]: its clock (bits 0-1),
 * 24, 25.175 or 36 MHz, and the polarity of the syncs (bits 2-3), which a
 * picture here doesn't depend on. The other machines have no [vidc] to give.
 *
 * Reading the bank gives what MAME's A310 gives: 0 at the latches and IOEB, &0F
 * at the monitor type, &FF elsewhere.
 */
class Latches(private val vidc: Vidc? = null) : IocPeripheral {
    var latchA = 0xFF
        private set
    var latchB = 0xFF
        private set
    private var latchC = 0
    var onLatchA: ((Int) -> Unit)? = null
    var onLatchB: ((Int) -> Unit)? = null

    internal fun save(out: StateWriter) {
        out.int(latchA)
        out.int(latchB)
        if (vidc != null) out.int(latchC)
    }

    /** Puts the latches back without telling the 1772, which restores its own view of them. */
    internal fun restore(input: StateReader) {
        latchA = input.int(0..0xFF)
        latchB = input.int(0..0xFF)
        if (vidc != null) setLatchC(input.int(0..0xFF))
    }

    private fun setLatchC(value: Int) {
        latchC = value
        vidc?.clockKHz = Vidc.CLOCKS_KHZ[value and 3]
    }

    override fun read(offset: Int): Int = when (offset and 0xFC) {
        0x18, 0x40, 0x50 -> 0
        0x70 -> 0x0F
        0x78 -> 0xFF
        else -> 0xFFFF
    }

    override fun write(offset: Int, value: Int) {
        when (offset and 0xFC) {
            0x40 -> {
                latchA = value and 0xFF
                onLatchA?.invoke(latchA)
            }
            0x18 -> {
                latchB = value and 0xFF
                onLatchB?.invoke(latchB)
            }
            0x48 -> setLatchC(value and 0xFF)
        }
    }
}
