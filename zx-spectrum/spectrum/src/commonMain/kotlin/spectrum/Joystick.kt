// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/** What a joystick does. The order is that of a Kempston interface's bits, from bit 0. */
enum class JoystickMove { RIGHT, LEFT, DOWN, UP, FIRE }

/**
 * The interfaces that joysticks came with. A Spectrum has no socket for one, so
 * games let the player choose. All but Kempston's press keys, given here in the
 * order of [JoystickMove].
 */
enum class JoystickType(val title: String, internal val keys: String?) {
    /** Port $1F has a bit for each move. */
    KEMPSTON("Kempston", null),

    /** The two sockets of Sinclair's Interface 2. */
    SINCLAIR_1("Sinclair 1", "76890"),
    SINCLAIR_2("Sinclair 2", "21345"),

    /** The keys with the arrows, and 0 to fire. Protek and AGF made these. */
    CURSOR("Cursor", "85670"),
}

/** A joystick, with the interface it is on. */
class Joystick {
    /** Null for no joystick. */
    var type: JoystickType? = null
        set(value) {
            releaseAll()
            field = value
        }

    /** The keys it holds down. The person can hold the same ones, so these are apart from theirs. */
    internal val keys = KeyboardMatrix()

    /** What port $1F reads: a 1 for each move. */
    internal var port = 0
        private set

    fun set(move: JoystickMove, down: Boolean) {
        val type = type ?: return
        val key = type.keys?.let { Key.of(it[move.ordinal])!! }
        when {
            key == null -> port = if (down) port or (1 shl move.ordinal) else port and (1 shl move.ordinal).inv()
            down -> keys.press(key)
            else -> keys.release(key)
        }
    }

    fun releaseAll() {
        port = 0
        keys.releaseAll()
    }
}
