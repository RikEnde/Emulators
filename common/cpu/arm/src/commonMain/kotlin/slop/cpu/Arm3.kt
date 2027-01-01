// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/**
 * The ARM3: an ARM2 core with 4 KiB of cache on the chip, so that it can run
 * faster than memory does. The A540 has one at 26 MHz and the A5000 at 25 or
 * 33, with memory at 12.
 *
 * To a program it is an [Arm2] with SWP, and with coprocessor 15 to control the
 * cache. MCR and MRC move its registers from and to the ARM's, outside user
 * mode only. It can have an FPA10 beside it, [fpa], which takes the floating
 * point instructions; every other coprocessor instruction is undefined.
 *
 * | CP15 | Read | Write |
 * |---|---|---|
 * | C0 | `&41560300`: ARM, VLSI, an ARM3 | |
 * | C1 | | Anything: empty the cache |
 * | C2 | Control | Bit 0: cache on; bit 1: one cache for all modes; bit 2: monitor mode |
 * | C3 | Cacheable areas | A bit for each 2 MiB from address 0 up |
 * | C4 | Updateable areas | The same |
 * | C5 | Disruptive areas | The same |
 *
 * Reset turns the cache off. Then the ARM3 runs from memory's clock and takes
 * as long as an ARM2 would. With the cache on, [Arm3Cache] times each access.
 *
 * The registers follow Arculator's `cp15.c`.
 *
 * @param processorMHz the processor's own clock, which [step] counts in.
 * @param memoryMHz the memory controller's.
 */
class Arm3 private constructor(private val cache: Arm3Cache, val fpa: Fpa10?) : Arm2(cache) {
    constructor(bus: ArmBus, processorMHz: Int, memoryMHz: Int, fpa: Fpa10? = null) :
        this(Arm3Cache(bus, processorMHz, memoryMHz), fpa)

    private var control = 0

    /** The words of an LDF, STF, LFM or SFM. */
    private val transferred = IntArray(12)

    /** The cache was on when this step started, so its accesses have been timed. */
    private var timed = false

    val cacheOn: Boolean get() = cache.enabled

    override fun reset() {
        super.reset()
        setControl(0)
        cache.flush()
        fpa?.reset()
    }

    override fun swap(instruction: Int) = swapWithMemory(instruction)

    override fun coprocessor(instruction: Int) {
        val number = (instruction ushr 8) and 0xF
        val isCoprocessorInstruction = (instruction ushr 24) and 0xF in 0xC..0xE
        if (fpa != null && isCoprocessorInstruction && (number == 1 || number == 2)) {
            floatingPoint(instruction, fpa)
            return
        }
        val transfer = instruction and 0x0F000F10 == 0x0E000F10
        if (!transfer || mode == USER) {
            undefined()
            return
        }
        val register = (instruction ushr 16) and 0xF
        if (instruction and LOAD != 0) {
            finishCoprocessorTransfer(instruction, readRegister(register))
        } else {
            writeRegister(register, valueForCoprocessor(instruction))
            finishCoprocessorTransfer(instruction)
        }
    }

    private fun floatingPoint(instruction: Int, fpa: Fpa10) {
        val load = instruction and LOAD != 0
        val done = when {
            !fpa.accepts(instruction, privileged = mode != USER) -> false
            instruction and 0x02000000 == 0 -> {
                val words = fpa.words(instruction)
                // If the FPA can't store the number, nothing goes to memory.
                val ready = load || fpa.store(instruction, transferred)
                // An abort isn't undefined: the ARM has already taken that exception.
                if (ready && transferForCoprocessor(instruction, transferred, words, load) && load) {
                    fpa.load(instruction, transferred)
                }
                ready
            }
            instruction and 0x10 == 0 -> fpa.operate(instruction).also { if (it) finishCoprocessorOperation() }
            load -> fpa.receive(instruction).also { if (it) finishCoprocessorTransfer(instruction, fpa.received) }
            else -> fpa.send(instruction, valueForCoprocessor(instruction)).also {
                if (it) finishCoprocessorTransfer(instruction)
            }
        }
        waitForCoprocessor(fpa.takeStall())
        if (!done) undefined()
    }

    private fun readRegister(register: Int): Int = when (register) {
        0 -> IDENTITY
        2 -> control
        3 -> cache.cacheable
        4 -> cache.updateable
        5 -> cache.disruptive
        else -> 0
    }

    private fun writeRegister(register: Int, value: Int) {
        when (register) {
            1 -> cache.flush()
            2 -> setControl(value)
            3 -> cache.cacheable = value
            4 -> cache.updateable = value
            5 -> cache.disruptive = value
        }
    }

    private fun setControl(value: Int) {
        control = value and 7
        cache.enabled = value and 1 != 0
    }

    /**
     * With the cache on, the sum of the step's accesses, and of the two
     * instructions the pipeline had already fetched if it went elsewhere.
     */
    override fun clocksTaken(start: Int): Int {
        if (timed) {
            cache.internal(internalCycles)
            // An interrupt comes before an instruction, but after its fetch.
            if (lastStep == ArmStep.IRQ || lastStep == ArmStep.FIQ) cache.read(start)
            if (pc != (start + 4) and PC_MASK) {
                cache.read((start + 4) and PC_MASK)
                cache.read((start + 8) and PC_MASK)
            }
        } else {
            cache.uncached(cycles)
        }
        val inStep = timed
        timed = cache.enabled
        val clocks = cache.takeClocks()
        // With the cache off, the FPA goes at memory's pace too.
        fpa?.advance(if (inStep) clocks else cycles)
        return clocks
    }

    override fun saveState(out: StateWriter) {
        super.saveState(out)
        out.int(control)
        cache.save(out)
        fpa?.save(out)
    }

    override fun restoreState(input: StateReader) {
        super.restoreState(input)
        control = input.int(0..7)
        cache.restore(input)
        require(cache.enabled == (control and 1 != 0)) { "The save state is damaged" }
        timed = cache.enabled
        fpa?.restore(input)
    }

    companion object {
        const val IDENTITY = 0x41560300
        private const val LOAD = 1 shl 20
    }
}
