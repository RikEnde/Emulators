// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Z80DebuggerTest {
    private val bus = Z80TestBus()
    private val cpu = Z80(bus)
    private val debugger = Z80Debugger { bus.memory[it] }

    /**
     * $8000  CALL $9000
     * $8003  LD A,1
     * $8005  JR $8005
     * $9000  INC B
     * $9001  CALL $9100
     * $9004  RET
     * $9100  INC C
     * $9101  RET Z      (never)
     * $9102  RET
     * $0038  PUSH AF; CALL $0040; POP AF; EI; RET    an interrupt routine without RETI
     * $0040  INC D; RET
     */
    init {
        bus.poke(0x8000, 0xCD, 0x00, 0x90, 0x3E, 0x01, 0x18, 0xFE)
        bus.poke(0x9000, 0x04, 0xCD, 0x00, 0x91, 0xC9)
        bus.poke(0x9100, 0x0C, 0xC8, 0xC9)
        bus.poke(0x0038, 0xF5, 0xCD, 0x40, 0x00, 0xF1, 0xFB, 0xC9)
        bus.poke(0x0040, 0x14, 0xC9)
        start(0x8000)
    }

    private fun start(pc: Int, interrupts: Boolean = false) = cpu.loadState(
        Z80State(af = 0, pc = pc, sp = 0xFF00, interruptMode = 1, iff1 = interrupts, iff2 = interrupts),
    )

    /** Runs as the machine would, up to [limit] steps; returns the PC it stopped at, or -1. */
    private fun run(limit: Int = 1000, beforeStep: (Int) -> Unit = {}): Int {
        repeat(limit) { n ->
            if (debugger.active && debugger.shouldStop(cpu)) return cpu.pc
            beforeStep(n)
            cpu.step()
            if (debugger.active) debugger.stepped(cpu)
        }
        return -1
    }

    /** An interrupt before step [at]. */
    private fun interrupt(at: Int): (Int) -> Unit = { n -> cpu.interruptLine = n == at }

    @Test fun stopsBeforeABreakpointAndContinuesPastIt() {
        debugger.setBreakpoint(0x8005) // It jumps to itself.
        assertEquals(0x8005, run())
        assertEquals(StopReason.BREAKPOINT, debugger.stopReason)
        assertEquals("Breakpoint at \$8005", debugger.describeStop(cpu))
        val cycles = cpu.totalCycles
        debugger.resume()
        assertEquals(0x8005, run())
        assertEquals(cycles + 12, cpu.totalCycles) // Once round the loop.
    }

    @Test fun noBreakpointsMeansNothingToCheck() {
        assertFalse(debugger.active)
        assertTrue(debugger.toggleBreakpoint(0x1234))
        assertTrue(debugger.active)
        assertEquals(listOf(0x1234), debugger.breakpoints)
        assertFalse(debugger.toggleBreakpoint(0x1234))
        assertFalse(debugger.active)
        debugger.setBreakpoint(1)
        debugger.setBreakpoint(1)
        debugger.clearBreakpoints()
        assertFalse(debugger.active)
    }

    @Test fun stepIntoFollowsTheCall() {
        debugger.stepInto()
        assertEquals(0x9000, run())
        assertEquals(StopReason.STEP, debugger.stopReason)
        debugger.stepInto()
        assertEquals(0x9001, run())
        assertFalse(debugger.active)
    }

    @Test fun stepOverRunsTheWholeCall() {
        debugger.stepOver(cpu)
        assertEquals(0x8003, run())
        assertEquals(0x0101, cpu.state().bc)
        debugger.stepOver(cpu) // Not a call: one instruction.
        assertEquals(0x8005, run())
    }

    @Test fun stepOverPassesACallThatIsNotTaken() {
        bus.poke(0x8000, 0xCC) // CALL Z
        debugger.stepOver(cpu)
        assertEquals(0x8003, run())
        assertEquals(0, cpu.b)
    }

    @Test fun stepOverStillStopsAtABreakpointInsideTheCall() {
        debugger.setBreakpoint(0x9100)
        debugger.stepOver(cpu)
        assertEquals(0x9100, run())
        assertEquals(StopReason.BREAKPOINT, debugger.stopReason)
    }

    @Test fun stepOverWaitsForTheSameStackLevel() {
        // A routine that calls itself once: INC B; BIT 1,B; CALL Z,$A000; RET
        bus.poke(0xA000, 0x04, 0xCB, 0x48, 0xCC, 0x00, 0xA0, 0xC9)
        start(0xA003)
        cpu.loadState(cpu.state().copy(af = Z80Flag.ZERO))
        debugger.stepOver(cpu)
        assertEquals(0xA006, run())
        assertEquals(0xFF00, cpu.sp)
        assertEquals(2, cpu.b)
    }

    @Test fun stepOverStopsWhereARoutineReturnsPastItsData() {
        // RST $28 with two bytes of data after it, which the routine skips: POP HL; INC HL; INC HL; PUSH HL; RET
        bus.poke(0x8000, 0xEF, 0x12, 0x34, 0x00)
        bus.poke(0x0028, 0xE1, 0x23, 0x23, 0xE5, 0xC9)
        debugger.stepOver(cpu)
        assertEquals(0x8003, run())
        assertEquals("Stepped", debugger.describeStop(cpu))
    }

    @Test fun stepOverRunsARepeatingInstructionToItsEnd() {
        bus.poke(0x8000, 0xED, 0xB0) // LDIR
        cpu.loadState(cpu.state().copy(hl = 0x8000, de = 0xC000, bc = 100, iff1 = true))
        debugger.stepInto()
        assertEquals(0x8000, run())
        assertEquals(99, cpu.state().bc)
        debugger.stepOver(cpu)
        assertEquals(0x8002, run(beforeStep = interrupt(at = 50)))
        assertEquals(0, cpu.state().bc)
        assertEquals(1, cpu.d - 0xC0, "The interrupt routine ran, and added 1 to D")
    }

    @Test fun stepOverSkipsAnInterrupt() {
        start(0x8003, interrupts = true)
        debugger.stepOver(cpu)
        assertEquals(0x8005, run(beforeStep = interrupt(at = 0)))
        assertEquals(1, cpu.d)
        assertEquals(1, cpu.a)

        // Just before a CALL, the interrupt returns to the CALL, not from it.
        start(0x8000, interrupts = true)
        debugger.stepOver(cpu)
        assertEquals(0x8003, run(beforeStep = interrupt(at = 0)))
        assertEquals(1, cpu.d)
        assertEquals(1, cpu.b)
    }

    @Test fun stepIntoStopsInAnInterruptRoutineAndStepOutLeavesIt() {
        start(0x8003, interrupts = true)
        debugger.stepInto()
        assertEquals(0x0038, run(beforeStep = interrupt(at = 0)))
        assertEquals("Stepped into the interrupt routine", debugger.describeStop(cpu))
        debugger.stepOut(cpu)
        assertEquals(0x8003, run())
        assertEquals(1, cpu.d)
    }

    @Test fun stepsWaitForTheInterruptAfterAHalt() {
        bus.poke(0x8003, 0x76)
        start(0x8003, interrupts = true)
        debugger.stepOver(cpu)
        assertEquals(0x8004, run(beforeStep = interrupt(at = 100)))
        assertFalse(cpu.halted)
        assertEquals(1, cpu.d)

        start(0x8003, interrupts = true)
        debugger.setBreakpoint(0x8004) // Not until the HALT is over.
        debugger.stepInto()
        assertEquals(0x0038, run(beforeStep = interrupt(at = 100)))
        debugger.resume()
        assertEquals(0x8004, run())
    }

    @Test fun stepsDoNotWaitForAHaltWithInterruptsOff() {
        bus.poke(0x8003, 0x76)
        for (step in listOf<() -> Unit>(debugger::stepInto, { debugger.stepOver(cpu) }, { debugger.stepOut(cpu) })) {
            start(0x8003)
            step()
            assertEquals(0x8004, run())
            assertTrue(cpu.halted)
        }
    }

    @Test fun stepOutReturnsToTheCaller() {
        debugger.runTo(0x9100)
        assertEquals(0x9100, run())
        assertEquals("Ran to \$9100", debugger.describeStop(cpu))
        debugger.stepOut(cpu)
        assertEquals(0x9004, run()) // Not at the RET Z, which doesn't return.
        debugger.stepOut(cpu)
        assertEquals(0x8003, run())
    }

    @Test fun stepOutCopesWithTheStackWrapping() {
        bus.poke(0xFFFE, 0x03, 0x80) // Returns to $8003, and leaves SP at 0.
        start(0x9004)
        cpu.loadState(cpu.state().copy(sp = 0xFFFE))
        debugger.stepOut(cpu)
        assertEquals(0x8003, run())
    }
}
