// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.math.pow
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The FPA10 beside an ARM3, which gives it its instructions. */
class Fpa10Test {
    private val bus = TestBus()
    private val fpa = Fpa10()
    private val cpu = Arm3(bus, processorMHz = 24, memoryMHz = 12, fpa)

    init {
        run(WFC, r0 = 0)
    }

    /** Puts [instructions] at [address], each with the condition "always", which [FpaOperation.instruction] leaves out. */
    private fun program(address: Int, vararg instructions: Int, bus: TestBus = this.bus) =
        bus.poke(address, *IntArray(instructions.size) { instructions[it] or AL })

    /** Runs [instructions] with R0 as given and R1 at [DATA]; returns how the last went. */
    private fun run(vararg instructions: Int, r0: Int = 0, mode: Int = Arm2.SVC, cpu: Arm3 = this.cpu): ArmStep {
        program(START, *instructions)
        cpu.loadState(List(15) { if (it == 0) r0 else if (it == 1) DATA else 0 }, START, mode or Arm2.I_BIT or Arm2.F_BIT)
        repeat(instructions.size) { cpu.step() }
        return cpu.lastStep
    }

    private fun load(register: Int, value: Double) {
        pokeDouble(DATA, value)
        assertEquals(ArmStep.INSTRUCTION, run(LDFD or (register shl 12)))
    }

    private fun pokeDouble(address: Int, value: Double) =
        bus.poke(address, (value.toRawBits() ushr 32).toInt(), value.toRawBits().toInt())

    private fun stored(register: Int): Double {
        assertEquals(ArmStep.INSTRUCTION, run(STFD or (register shl 12)))
        return Double.fromBits((bus.readWord(DATA).toLong() shl 32) or (bus.readWord(DATA + 4).toLong() and 0xFFFFFFFFL))
    }

    private fun storedSingle(register: Int): Float {
        assertEquals(ArmStep.INSTRUCTION, run(STFS or (register shl 12)))
        return Float.fromBits(bus.readWord(DATA))
    }

    private fun status(): Int {
        run(RFS)
        return cpu.register(0)
    }

    /** The control register, which reading it also makes ready for more. */
    private fun control(): Int {
        run(RFC)
        return cpu.register(0)
    }

    // ---------------------------------------------------------------- arithmetic

    /** F0 := F1 [operation] F2, as the host does it on the same numbers. */
    private fun agreesWithTheHost(operation: FpaOperation, compute: (Double, Double) -> Double) {
        val random = Random(1)
        repeat(300) {
            val a = (random.nextDouble() + 0.5) * 2.0.pow(random.nextInt(-40, 40)) * (if (random.nextBoolean()) 1 else -1)
            val near = a * (1 + random.nextDouble() * 2.0.pow(-random.nextInt(50)))
            val b = if (random.nextBoolean()) near else (random.nextDouble() + 0.5) * 2.0.pow(random.nextInt(-40, 40))
            load(1, a)
            load(2, b)
            run(operation.instruction or D or fd(0) or fn(1) or 2)
            val expected = compute(a, b)
            assertEquals(expected.toRawBits(), stored(0).toRawBits(), "$a ${operation.name}D $b")
            // From singles, the double's rounding can't show in the single result.
            val single = compute(a.toFloat().toDouble(), b.toFloat().toDouble()).toFloat()
            load(1, a.toFloat().toDouble())
            load(2, b.toFloat().toDouble())
            run(operation.instruction or fd(0) or fn(1) or 2)
            assertEquals(single.toRawBits(), storedSingle(0).toRawBits(), "$a ${operation.name}S $b")
        }
    }

    @Test
    fun adds() = agreesWithTheHost(FpaOperation.ADF) { a, b -> a + b }

    @Test
    fun subtracts() = agreesWithTheHost(FpaOperation.SUF) { a, b -> a - b }

    @Test
    fun subtractsInReverse() = agreesWithTheHost(FpaOperation.RSF) { a, b -> b - a }

    @Test
    fun multiplies() = agreesWithTheHost(FpaOperation.MUF) { a, b -> a * b }

    @Test
    fun divides() = agreesWithTheHost(FpaOperation.DVF) { a, b -> a / b }

    @Test
    fun dividesInReverse() = agreesWithTheHost(FpaOperation.RDF) { a, b -> b / a }

    @Test
    fun theFastOnesDoTheSameOnSingles() {
        load(1, 3.0)
        load(2, 0.1f.toDouble())
        for ((fast, expected) in listOf(
            FpaOperation.FML to 3f * 0.1f, FpaOperation.FDV to 3f / 0.1f, FpaOperation.FRD to 0.1f / 3f,
        )) {
            run(fast.instruction or fn(1) or 2)
            assertEquals(expected, storedSingle(0), fast.name)
        }
    }

    @Test
    fun copiesNegatesAndRounds() {
        load(1, -2.5)
        fun result(operation: FpaOperation, rounding: Int = NEAREST): Double {
            run(operation.instruction or D or rounding or 1)
            return stored(0)
        }
        assertEquals(-2.5, result(FpaOperation.MVF))
        assertEquals(2.5, result(FpaOperation.MNF))
        assertEquals(2.5, result(FpaOperation.ABS))
        assertEquals(listOf(-2.0, -2.0, -3.0, -2.0), listOf(NEAREST, UP, DOWN, ZERO).map { result(FpaOperation.URD, it) })
        assertEquals(-2.5, result(FpaOperation.NRM))
    }

    @Test
    fun hasConstants() {
        val values = (0..7).map {
            run(FpaOperation.MVF.instruction or 8 or it)
            stored(0)
        }
        assertEquals(FpaOperation.CONSTANTS.map { it.toDouble() }, values)
    }

    @Test
    fun roundsAsTheInstructionSays() {
        // 1/3 and -1/3 as singles: one of the two next to them.
        val third = 1f / 3f // above 1/3
        val below = Float.fromBits(third.toRawBits() - 1)
        for ((numerator, expected) in listOf(1.0 to listOf(third, third, below, below), -1.0 to listOf(-third, -below, -third, -below))) {
            load(1, numerator)
            val results = listOf(NEAREST, UP, DOWN, ZERO).map {
                run(FpaOperation.DVF.instruction or fn(1) or it or 8 or 3)
                storedSingle(0)
            }
            assertEquals(expected, results)
        }
    }

    @Test
    fun aTieGoesToTheEvenOne() {
        // 1 + 2^-24 is halfway between two singles, and so is 1 + 3 * 2^-24.
        for ((sum, expected) in listOf(1.0 + 2.0.pow(-24) to 1.0, 1.0 + 3 * 2.0.pow(-24) to 1.0 + 2.0.pow(-22))) {
            load(1, sum)
            run(FpaOperation.MVF.instruction or 1)
            assertEquals(expected, stored(0))
        }
    }

    @Test
    fun aDifferenceOfNothingIsPlusZeroUnlessRoundingDown() {
        load(1, 1.0)
        for ((rounding, sign) in listOf(NEAREST to 0, UP to 0, ZERO to 0, DOWN to -1)) {
            run(FpaOperation.SUF.instruction or D or fn(1) or rounding or 1)
            assertEquals((if (sign < 0) -0.0 else 0.0).toRawBits(), stored(0).toRawBits(), "rounding $rounding")
        }
    }

    @Test
    fun convertsFromIntegers() {
        for (value in listOf(0, 1, -1, 1234567, Int.MAX_VALUE, Int.MIN_VALUE)) {
            run(FpaOperation.FLT.instruction or D or fn(0), r0 = value)
            assertEquals(value.toDouble(), stored(0))
        }
        run(FpaOperation.FLT.instruction or fn(0), r0 = Int.MAX_VALUE)
        assertEquals(2147483648.0, stored(0), "a single has no room for it")
    }

    @Test
    fun convertsToIntegers() {
        val roundings = listOf(NEAREST, UP, DOWN, ZERO)
        for ((value, expected) in listOf(
            0.0 to listOf(0, 0, 0, 0),
            0.2 to listOf(0, 1, 0, 0),
            2.5 to listOf(2, 3, 2, 2),
            3.5 to listOf(4, 4, 3, 3),
            -0.7 to listOf(-1, 0, -1, 0),
            -2.5 to listOf(-2, -2, -3, -2),
            2147483647.0 to List(4) { Int.MAX_VALUE },
            -2147483648.0 to List(4) { Int.MIN_VALUE },
        )) {
            load(1, value)
            val results = roundings.map {
                assertEquals(ArmStep.INSTRUCTION, run(FpaOperation.FIX.instruction or it or 1))
                cpu.register(0)
            }
            assertEquals(expected, results, "$value")
        }
    }

    @Test
    fun compares() {
        val flags = Arm2.N_BIT or Arm2.Z_BIT or Arm2.C_BIT or Arm2.V_BIT
        fun compare(operation: FpaOperation, a: Double, b: Double): Int {
            load(1, a)
            load(2, b)
            run(operation.instruction or fn(1) or 2)
            return cpu.psr and flags
        }
        val less = Arm2.N_BIT
        val equal = Arm2.Z_BIT or Arm2.C_BIT
        val greater = Arm2.C_BIT
        for ((a, b, expected) in listOf(
            Triple(1.0, 2.0, less), Triple(2.0, 1.0, greater), Triple(1.5, 1.5, equal), Triple(-1.0, 1.0, less),
            Triple(-1.0, -2.0, greater), Triple(0.0, -0.0, equal), Triple(0.0, -1e-30, greater), Triple(0.0, 1e-30, less),
        )) {
            assertEquals(expected, compare(FpaOperation.CMF, a, b), "$a with $b")
            assertEquals(expected, compare(FpaOperation.CNFE, a, -b), "$a with -$b")
        }
    }

    @Test
    fun saysWhenAResultWasRounded() {
        run(WFS)
        run(FpaOperation.MVF.instruction or 8 or 1, FpaOperation.DVF.instruction or fn(0) or fd(1) or 8 or 2)
        assertEquals(0x81000000.toInt(), status(), "1/2 is exact")
        run(FpaOperation.DVF.instruction or fn(0) or fd(1) or 8 or 3)
        assertEquals(0x81000010.toInt(), status(), "1/3 isn't")
        run(WFS, r0 = -1)
        assertEquals(0x811F1F1F.toInt(), status(), "the bits there are")
    }

    // ---------------------------------------------------------------- memory

    @Test
    fun loadsAndStoresEachFormat() {
        run(FpaOperation.MVF.instruction or 8 or 3) // 3
        run(FpaOperation.STF.instruction or PRE_UP or rn(1))
        assertEquals(0x40400000, bus.readWord(DATA))
        run(STFD)
        assertEquals(listOf(0x40080000, 0), listOf(bus.readWord(DATA), bus.readWord(DATA + 4)))
        run(STFE)
        assertEquals(listOf(0x4000, 0xC0000000.toInt(), 0), (0..2).map { bus.readWord(DATA + 4 * it) })
        // As an extended number, every bit counts.
        bus.poke(DATA, 0x80003FFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFE.toInt())
        run(LDFE or fd(3), STFE or fd(3) or 4)
        assertEquals(listOf(0x80003FFF, 0xFFFFFFFF, 0xFFFFFFFE).map { it.toInt() }, (4..6).map { bus.readWord(DATA + 4 * it) })
    }

    @Test
    fun movesTheBaseRegister() {
        val stfs = FpaOperation.STF.instruction or rn(1)
        run(stfs or PRE_UP or WRITE_BACK or 3)
        assertEquals(DATA + 12, cpu.register(1), "[R1,#12]!")
        run(stfs or WRITE_BACK or 2)
        assertEquals(DATA - 8, cpu.register(1), "[R1],#-8")
        run(stfs or PRE_UP or 3)
        assertEquals(DATA, cpu.register(1), "[R1,#12]")
    }

    @Test
    fun savesSeveralRegistersInItsOwnFormat() {
        val values = listOf(1.0 / 3, -0.0, 1e300, -5.0)
        // F6, F7, F0 and F1; a count of 4 is 0. They go 32 bytes on, clear of what load() uses.
        for ((i, value) in values.withIndex()) load((6 + i) and 7, value)
        bus.writes.clear()
        run(FpaOperation.SFM.instruction or PRE_UP or rn(1) or fd(6) or 8)
        assertEquals((0..11).map { DATA + 32 + 4 * it }, bus.writes.map { it.first })
        for (i in values.indices) load((6 + i) and 7, 7.0)
        run(FpaOperation.LFM.instruction or PRE_UP or rn(1) or fd(2) or 8)
        assertEquals(values.map { it.toRawBits() }, (2..5).map { stored(it).toRawBits() })
    }

    @Test
    fun savesNumbersItCantUse() {
        // An infinity: SFM and LFM take it as it is, and STF leaves it to the support code.
        bus.poke(DATA, 0x7F800000)
        run(FpaOperation.LDF.instruction or PRE_UP or rn(1))
        assertEquals(ArmStep.INSTRUCTION, run(SFM_ONE, LFM_ONE or fd(1), SFM_ONE or fd(1) or 3))
        assertEquals((0..2).map { bus.readWord(DATA + 4 * it) }, (3..5).map { bus.readWord(DATA + 4 * it) })
        assertEquals(Double.POSITIVE_INFINITY, fpa.register(1))
        assertEquals(ArmStep.UNDEFINED, run(STFE))
    }

    @Test
    fun anAbortedLoadLeavesTheRegister() {
        val bus = TestBus(abortFrom = 0xA000)
        val fpa = Fpa10()
        val cpu = Arm3(bus, processorMHz = 24, memoryMHz = 12, fpa)
        program(START, WFC, FpaOperation.MVF.instruction or 8 or 5, LDFD, bus = bus)
        // The first word is there, the second isn't.
        cpu.loadState(List(15) { if (it == 1) 0x9FFC else 0 }, START, Arm2.SVC or Arm2.I_BIT)
        repeat(3) { cpu.step() }
        assertEquals(ArmStep.DATA_ABORT, cpu.lastStep)
        assertEquals(5.0, fpa.register(0))
    }

    // ---------------------------------------------------------------- traps

    @Test
    fun startsDisabled() {
        cpu.reset()
        assertEquals(ArmStep.UNDEFINED, run(FpaOperation.MVF.instruction or 8))
        assertEquals(0xD00, control(), "why: it is disabled")
    }

    @Test
    fun onlyTheSystemControlsIt() {
        assertEquals(ArmStep.UNDEFINED, run(RFC, mode = Arm2.USER))
        control()
        assertEquals(ArmStep.INSTRUCTION, run(RFS, mode = Arm2.USER))
    }

    @Test
    fun withoutOneTheInstructionsAreUndefined() {
        val cpu = Arm3(bus, processorMHz = 24, memoryMHz = 12)
        assertNull(cpu.fpa)
        for (instruction in listOf(LDFD, FpaOperation.ADF.instruction, RFS, WFC, SFM_ONE)) {
            assertEquals(ArmStep.UNDEFINED, run(instruction, cpu = cpu))
        }
    }

    @Test
    fun leavesOtherInstructionsToTheSupportCode() {
        for (operation in FpaOperation.entries.filter { !it.inHardware }) {
            assertEquals(ArmStep.UNDEFINED, run(operation.instruction), operation.name)
            assertEquals(START + 4, cpu.register(14) and Arm2.PC_MASK, "back to the next one")
            assertEquals(SB, control() and WHY, operation.name)
        }
        assertEquals(ArmStep.UNDEFINED, run(LDFD or LDFE), "packed decimal")
        assertEquals(SB, control() and WHY)
    }

    @Test
    fun aFailedSumTrapsAtTheNextFloatingPointInstruction() {
        load(1, 1.0)
        val divide = FpaOperation.DVF.instruction or D or DOWN or fd(3) or fn(1) or 8 // by 0
        assertEquals(ArmStep.INSTRUCTION, run(divide, NOP, NOP))
        assertEquals(ArmStep.UNDEFINED, run(RFS))
        val control = control()
        assertEquals(AB, control and WHY)
        assertEquals(divide and 0x00FFF0FF, control and 0x00FFF0FF, "which it was")
        assertEquals(ArmStep.INSTRUCTION, run(RFS))
    }

    @Test
    fun inSynchronousOperationItTrapsAtOnce() {
        load(1, 1.0)
        run(WFS, r0 = 1 shl 10)
        assertEquals(ArmStep.UNDEFINED, run(FpaOperation.DVF.instruction or fn(1) or 8))
        assertEquals(AB, control() and WHY)
    }

    @Test
    fun aResultOutOfRangeIsThereForTheSupportCode() {
        load(1, 3e38)
        run(FpaOperation.ADF.instruction or fd(2) or fn(1) or 1) // too large for a single
        val control = control()
        assertEquals(AB or RE, control and WHY)
        assertEquals(6e38, fpa.register(2), 1e32)
    }

    @Test
    fun fixesAndComparesTrapThemselves() {
        load(1, 3e9)
        assertEquals(ArmStep.UNDEFINED, run(FpaOperation.FIX.instruction or 1), "too large")
        assertEquals(AB, control() and WHY)
        load(1, Double.NaN)
        assertEquals(ArmStep.UNDEFINED, run(FpaOperation.CMF.instruction or fn(1) or 1), "unordered")
        assertEquals(AB, control() and WHY)
    }

    @Test
    fun storesOutOfRangeTrapAndWriteNothing() {
        load(1, 1e100)
        bus.writes.clear()
        assertEquals(ArmStep.UNDEFINED, run(STFS or fd(1)))
        assertEquals(SB, control() and WHY)
        assertTrue(bus.writes.none { it.first == DATA })
        assertEquals(1e100, stored(1))
    }

    @Test
    fun aProgramCanAskToHearOfInexactResults() {
        load(1, 1.0)
        run(WFS, r0 = 1 shl 20)
        run(FpaOperation.DVF.instruction or fn(1) or 8 or 3)
        val control = control()
        assertEquals(AB or RE, control and WHY)
        assertNotEquals(0, control and (1 shl 28), "IE")
        run(WFS)
    }

    // ---------------------------------------------------------------- time

    @Test
    fun theArmGoesOnDuringASum() {
        val divide = FpaOperation.DVF.instruction or E or fd(2) or fn(1) or 8 or 3
        load(1, 1.0)
        val alone = clocks(divide)
        assertEquals(2, alone, "one memory clock")
        assertEquals(alone * 11, clocks(divide, *IntArray(10) { NOP }))
        val wait = clocks(divide, FpaOperation.ADF.instruction or fn(2) or 8)
        assertTrue(wait > 70, "the next sum waits for the division: $wait")
        val load = clocks(divide, LDFD or fd(5))
        assertTrue(load < 20, "a load of another register doesn't: $load")
        assertTrue(clocks(divide, STFD or fd(2)) > 70, "but a store of the result does")
    }

    @Test
    fun divisionStopsEarlyWhenItComesOut() {
        load(1, 1.0)
        val divide = FpaOperation.DVF.instruction or E or fn(1) or 8
        assertTrue(clocks(divide or 2, RFS) < 30, "1/2")
        assertTrue(clocks(divide or 3, RFS) > 70, "1/3")
    }

    /** How long [instructions] take, after enough others for the FPA to have finished. */
    private fun clocks(vararg instructions: Int): Int {
        run(*IntArray(100) { NOP })
        run(NOP)
        program(START + 4, *instructions)
        return instructions.sumOf { cpu.step() }
    }

    // ---------------------------------------------------------------- the rest

    @Test
    fun aRestoredFpaCarriesOn() {
        load(1, 10.0)
        run(FpaOperation.DVF.instruction or E or fd(2) or fn(1) or 8 or 3)
        val saved = StateWriter().also { cpu.saveState(it) }.toByteArray()
        val copy = Arm3(bus, processorMHz = 24, memoryMHz = 12, Fpa10())
        val input = StateReader(saved)
        copy.restoreState(input)
        assertTrue(input.atEnd)
        program(START + 4, FpaOperation.MUF.instruction or E or fd(3) or fn(2) or 8 or 7, STFE or fd(3))
        assertEquals(List(2) { cpu.step() }, List(2) { copy.step() })
        assertEquals(cpu.fpa!!.register(3), copy.fpa!!.register(3))
        assertContentEquals(
            StateWriter().also { cpu.saveState(it) }.toByteArray(),
            StateWriter().also { copy.saveState(it) }.toByteArray(),
        )
    }

    @Test
    fun theDebuggerSeesTheRegisters() {
        for (value in listOf(0.0, 1.5, -1e300, 4.9e-324, 1e-310, Double.NEGATIVE_INFINITY, Double.NaN)) {
            load(4, value)
            assertEquals(value, fpa.register(4))
        }
        load(3, 0.25)
        val text = Arm2View(cpu) { bus.readWord(it) }.registerText
        assertTrue("F3  0.25" in text, text)
        assertTrue("FPSR 81" in text, text)
    }

    private companion object {
        const val START = 0x8000
        const val DATA = 0x9000
        const val NOP = 0xE1A00000.toInt()

        // Rounding, bits 6 and 5.
        const val NEAREST = 0
        const val UP = 1 shl 5
        const val DOWN = 2 shl 5
        const val ZERO = 3 shl 5

        // Precision; S is 0.
        const val D = 1 shl 7
        const val E = 1 shl 19

        /** `[Rn,#n]`. */
        const val PRE_UP = 3 shl 23
        const val WRITE_BACK = 1 shl 21

        // The control register's reasons.
        const val SB = 1 shl 11
        const val AB = 1 shl 10
        const val RE = 1 shl 9
        const val WHY = SB or AB or RE

        const val AL = 0xE0000000.toInt()

        fun fd(register: Int) = register shl 12
        fun fn(register: Int) = register shl 16
        fun rn(register: Int) = register shl 16

        // Bits 22 and 15 are the size: S, D, E and P, or how many registers.
        val STFS = FpaOperation.STF.instruction or PRE_UP or rn(1)
        val STFD = STFS or (1 shl 15)
        val STFE = STFS or (1 shl 22)
        val LDFD = FpaOperation.LDF.instruction or PRE_UP or rn(1) or (1 shl 15)
        val LDFE = FpaOperation.LDF.instruction or PRE_UP or rn(1) or (1 shl 22)
        val SFM_ONE = FpaOperation.SFM.instruction or PRE_UP or rn(1) or (1 shl 15)
        val LFM_ONE = FpaOperation.LFM.instruction or PRE_UP or rn(1) or (1 shl 15)

        val WFS = FpaOperation.WFS.instruction
        val RFS = FpaOperation.RFS.instruction
        val WFC = FpaOperation.WFC.instruction
        val RFC = FpaOperation.RFC.instruction
    }
}
