// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import slop.debugger.DebugSession
import slop.debugger.DebugSnapshot
import slop.debugger.DebugStop
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The debugger's session driven by an ARM2 on 64 KiB of RAM. The session's own tests, with a 6502, are in :debugger. */
class ArmDebugSessionTest {
    private val memory = IntArray(0x4000)
    private val cpu = Arm2(object : ArmBus {
        override fun readWord(address: Int) = memory[(address and 0xFFFF) ushr 2]
        override fun readByte(address: Int) = (readWord(address) ushr ((address and 3) * 8)) and 0xFF
        override fun writeWord(address: Int, value: Int) { memory[(address and 0xFFFF) ushr 2] = value }
        override fun writeByte(address: Int, value: Int) {}
        override var privileged = true
    })
    private val session = DebugSession(Debugger { memory[(it and 0xFFFF) ushr 2] }) { cpu ->
        val copy = memory.copyOf()
        Arm2View(cpu) { copy[(it and 0xFFFF) ushr 2] }
    }
    private val queue = ArrayDeque<() -> Unit>()
    private var paused = false
    private var wasPaused = false
    private val target = session.target(post = { queue += it }, cpu = { cpu }, setPaused = { paused = it })
    private val snapshots = mutableListOf<DebugSnapshot>()

    init {
        // &8000: ADD R1,R1,#1 / BL &9000 / B &8000;  &9000: ADD R2,R2,#1 / MOV PC,R14
        listOf(0xE2811001, 0xEB0003FD, 0xEAFFFFFC).forEachIndexed { i, w -> memory[(0x8000 shr 2) + i] = w.toInt() }
        listOf(0xE2822001, 0xE1A0F00E).forEachIndexed { i, w -> memory[(0x9000 shr 2) + i] = w.toInt() }
        cpu.loadState(List(15) { 0 }, 0x8000, Arm2.SVC or Arm2.I_BIT or Arm2.F_BIT)
        target.watch { snapshots += it }
    }

    /** Passes of a machine loop, as in DebugSession's documentation. */
    private fun loop(passes: Int = 3) = repeat(passes) {
        while (queue.isNotEmpty()) queue.removeFirst()()
        if (paused != wasPaused) {
            wasPaused = paused
            session.pausedChanged(paused)
        }
        session.tick(cpu, paused, 0)
        if (!paused) {
            for (n in 0 until 10) {
                if (session.shouldStop(cpu)) {
                    paused = true
                    return@repeat
                }
                cpu.step()
                session.stepped(cpu)
            }
        }
    }

    @Test
    fun breakpointStopsAndSaysWhy() {
        target.setBreakpoint(0x9000, true)
        loop()
        val last = snapshots.last()
        assertTrue(last.paused)
        assertEquals("Breakpoint at &9000", last.stopReason)
        assertEquals(DebugStop.BREAKPOINT, last.stop)
        assertEquals(0x9000, last.cpu.pc)
        assertEquals(listOf(0x9000), last.breakpoints)
        assertEquals(listOf(0x9000, 0x8004), last.cpu.callStack(limit = 32))
    }

    @Test
    fun snapshotsKeepTheMemoryTheyWereMadeWith() {
        target.debugPause()
        loop()
        memory[0x9000 shr 2] = 0
        assertEquals(0x82, snapshots.last().cpu.peek(0x9002))
    }

    @Test
    fun stepsAndContinues() {
        target.setBreakpoint(0x9000, true)
        loop()
        target.debugStepOut()
        loop()
        assertEquals(0x8008, cpu.pc)
        assertEquals("Stepped", snapshots.last().stopReason)
        target.debugStepInto()
        loop()
        assertEquals(0x8000, cpu.pc)
        target.debugStepOver()
        loop()
        target.setBreakpoint(0x9000, false)
        target.debugStepOver() // BL &9000, run whole
        loop()
        assertEquals(0x8008, cpu.pc)
        assertEquals(2, cpu.register(2)) // Once in the step out, once now
        target.setBreakpoint(0x9000, true)
        target.debugContinue()
        loop()
        assertEquals("Breakpoint at &9000", snapshots.last().stopReason)
        target.debugRunTo(0x8008)
        loop()
        assertEquals("Ran to &8008", snapshots.last().stopReason)
    }
}
