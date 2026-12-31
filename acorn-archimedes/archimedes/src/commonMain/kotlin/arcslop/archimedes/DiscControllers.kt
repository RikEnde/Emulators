// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

/** What a machine and its host need of a floppy disc controller, whichever chip it is. */
interface FloppyController {
    /** The discs in drives 0 to 3. */
    val drives: Array<FloppyDisc?>

    /** A drive's motor is on; a host can save changed discs once it stops. */
    val motorOn: Boolean

    /** A command is under way; a save state can't keep one, so it is best to wait for it to end. */
    val commandRunning: Boolean

    /** Catch up with the clock. */
    fun update()
}

/** What a machine and its host need of a hard disc controller. */
interface HardDiscController {
    /** Its two drives: index 0 is ADFS's drive :4. */
    val drives: Array<HardDisc?>
}

/** The kinds of hard disc controller: each formats its discs in sectors of its own size. */
enum class HardDiscInterface(val sectorSize: Int) {
    /** The HD63463 of the A4x0 machines. */
    ST506(256),

    /** The A5000s', A3020's and A4000's, where the controller is on the drive. */
    IDE(512),
}
