// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/**
 * Presses the Spectrum's keys, for a person at another keyboard or to type a
 * text ([type]). Call [onFrame] before each frame.
 *
 * What it is asked waits in a queue, because the ROM only looks at the keyboard
 * once a frame and would miss a key that goes too soon. It also takes a key that
 * comes back within five frames for one that never went, so the second L of
 * HELLO has to wait a moment. That is only done while the ROM is running: in a
 * game a delay is worse.
 *
 * One stroke is down at a time, and a new one replaces it.
 */
class Typist {
    private sealed interface Event {
        data class Shift(val key: Key, val down: Boolean) : Event
        data class Down(val source: Int, val stroke: KeyStroke) : Event
        data class Up(val source: Int) : Event
    }

    private val events = ArrayDeque<Event>()

    /** The shifts the person holds. */
    private val shifts = mutableSetOf<Key>()

    /** The keys this has down in the matrix. */
    private val pressed = mutableSetOf<Key>()
    private var source: Int? = null
    private var stroke: KeyStroke? = null
    private var waitFrames = 0

    /** The keys last let go, and for how long the ROM will still think they are down. */
    private var released = emptySet<Key>()
    private var forgetFrames = 0

    /** Something is still to be typed or let go. */
    val busy: Boolean get() = events.isNotEmpty() || source == TEXT || waitFrames > 0

    /** The person presses or lets go of CAPS SHIFT or SYMBOL SHIFT. */
    fun shift(key: Key, down: Boolean) {
        require(key.isShift)
        events += Event.Shift(key, down)
    }

    /** The person presses their key [source], which stands for [strokes], one after another; the last stays down until [keyUp]. */
    fun keyDown(source: Int, strokes: List<KeyStroke>) {
        for ((n, stroke) in strokes.withIndex()) {
            if (n > 0) events += Event.Up(source)
            events += Event.Down(source, stroke)
        }
    }

    fun keyUp(source: Int) { events += Event.Up(source) }

    /** Presses and lets go of [stroke], as for a menu. */
    fun tap(stroke: KeyStroke) {
        events += Event.Down(MENU, stroke)
        events += Event.Up(MENU)
    }

    /**
     * Types [text], each key once BASIC's editor is waiting for it, so what
     * follows a RUN waits until the program has ended or asks for input. If the
     * editor never comes back, the rest isn't typed. Returns the characters the
     * Spectrum doesn't have, which are left out.
     */
    fun type(text: String): Set<Char> {
        val skipped = mutableSetOf<Char>()
        for (char in text.replace("\r\n", "\n")) {
            val strokes = KeyStroke.forCharacter(char)
            if (strokes.isEmpty()) skipped += char
            for (stroke in strokes) {
                events += Event.Down(TEXT, stroke)
                events += Event.Up(TEXT)
            }
        }
        return skipped
    }

    /** Lets go of the person's keys, for when it isn't known any more what they hold. A text goes on. */
    fun releaseHeld(keyboard: KeyboardMatrix) {
        events.removeAll {
            when (it) {
                is Event.Shift -> true
                is Event.Down -> it.source >= 0
                is Event.Up -> it.source >= 0
            }
        }
        shifts.clear()
        if ((source ?: TEXT) >= 0) release(keyboard) else apply(keyboard)
    }

    /** Lets go of everything and forgets the rest. */
    fun cancel(keyboard: KeyboardMatrix) {
        events.clear()
        shifts.clear()
        source = null
        stroke = null
        waitFrames = 0
        apply(keyboard)
    }

    fun onFrame(machine: SpectrumMachine) {
        if (forgetFrames > 0) forgetFrames--
        if (waitFrames > 0 && --waitFrames > 0) return
        while (waitFrames == 0) {
            val done = when (val event = events.firstOrNull() ?: return) {
                is Event.Shift -> {
                    if (event.down) shifts += event.key else shifts -= event.key
                    apply(machine.keyboard)
                    true
                }
                is Event.Down -> down(machine, event)
                is Event.Up -> {
                    if (event.source == source) release(machine.keyboard)
                    true
                }
            }
            if (!done) return
            events.removeFirst()
        }
    }

    /** False if the key must wait. */
    private fun down(machine: SpectrumMachine, event: Event.Down): Boolean {
        // A held key repeats on the host. The ROM repeats it by itself.
        if (event.source == source) return true
        if (event.source == TEXT && !editorWaits(machine)) return false
        val keys = event.stroke.keys.filterNot { it.isShift }
        // Two of the host's keys can share a Spectrum key, such as 2 and @.
        if (keys.any { it in stroke?.keys.orEmpty() }) {
            release(machine.keyboard)
            return false
        }
        val romRuns = machine.cpu.pc < SpectrumMachine.ROM_SIZE
        if (romRuns && forgetFrames > 0 && keys.any { it in released }) return false
        source = event.source
        stroke = event.stroke
        apply(machine.keyboard)
        waitFrames = HOLD_FRAMES
        return true
    }

    private fun release(keyboard: KeyboardMatrix) {
        released = stroke?.keys.orEmpty()
        forgetFrames = FORGET_FRAMES
        source = null
        stroke = null
        apply(keyboard)
        waitFrames = RELEASE_FRAMES
    }

    private fun apply(keyboard: KeyboardMatrix) {
        val now = stroke
        val wanted = when {
            now == null -> shifts
            now.exact -> now.keys
            else -> now.keys + shifts
        }
        (pressed - wanted).forEach(keyboard::release)
        (wanted - pressed).forEach(keyboard::press)
        pressed.clear()
        pressed += wanted
    }

    /** The ROM's editor is running, for a line of BASIC or INPUT, and has taken the last key. */
    private fun editorWaits(machine: SpectrumMachine): Boolean =
        machine.peekWord(machine.peekWord(ERR_SP)) == ED_ERROR && machine.peek(FLAGS) and NEW_KEY == 0

    private companion object {
        const val HOLD_FRAMES = 2
        const val RELEASE_FRAMES = 1
        const val FORGET_FRAMES = 6

        /** Sources of strokes that aren't one of the host's keys, whose codes aren't negative. */
        const val TEXT = -1
        const val MENU = -2

        /** The system variable that points to where the ROM goes on an error; in the editor that is ED-ERROR. */
        const val ERR_SP = 0x5C3D
        const val ED_ERROR = 0x107F

        /** The system variable with a bit that says there is a new key. */
        const val FLAGS = 0x5C3B
        const val NEW_KEY = 0x20
    }
}
