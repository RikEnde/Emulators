// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TypistTest {
    @Test
    fun typesOnAMachineWhoseClockIsBehindTheLastOnes() {
        val old = ArcMachine(loadRom(), ArcModel.A310)
        old.runForSeconds(1.0)
        val typist = Typist()
        typist.enqueue("A")
        typist.update(old)
        assertTrue(old.keyboard.isHeld(ArcKey.A))
        typist.cancel(old)
        assertFalse(old.keyboard.isHeld(ArcKey.A))

        val fresh = ArcMachine(loadRom(), ArcModel.A310)
        typist.enqueue("B")
        typist.update(fresh)
        assertTrue(fresh.keyboard.isHeld(ArcKey.B))
    }

    @Test
    fun onlyPastedTextIsPasting() {
        val typist = Typist()
        typist.enqueue("A")
        assertFalse(typist.pasting)
        typist.cancel(ArcMachine(loadRom(), ArcModel.A310))
        typist.enqueue("A", pasted = true)
        assertTrue(typist.pasting)
    }
}
