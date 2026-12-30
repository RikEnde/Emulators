// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

/**
 * What RISC OS 3.11 keeps where in the PCF8583's 256 bytes, as far as
 * the emulator needs to know: found by configuring RISC OS and watching the bytes
 * change.
 */
object Cmos {
    /**
     * Bits 0-2: floppy drives; bits 3-5: ST506 hard discs; bits 6-7: IDE ones
     * (`*Configure Floppies`, `*Configure HardDiscs`, `*Configure IDEDiscs`).
     */
    const val DRIVES = 0xC7

    /** RISC OS checks the configuration with this: the sum of bytes &10-&FF but this one, plus 1. */
    const val CHECKSUM = 0x3F

    fun checksum(data: ByteArray): Int {
        var sum = 1
        for (i in 0x10..0xFF) if (i != CHECKSUM) sum += data[i].toInt() and 0xFF
        return sum and 0xFF
    }

    fun isValid(data: ByteArray): Boolean = data[CHECKSUM].toInt() and 0xFF == checksum(data)

    /** How many hard discs of [kind] are configured. */
    fun hardDiscs(data: ByteArray, kind: HardDiscInterface = HardDiscInterface.ST506): Int = when (kind) {
        HardDiscInterface.ST506 -> (data[DRIVES].toInt() ushr 3) and 7
        HardDiscInterface.IDE -> (data[DRIVES].toInt() ushr 6) and 3
    }

    /** [data] with [count] hard discs of [kind] configured, and the checksum to match. */
    fun withHardDiscs(data: ByteArray, count: Int, kind: HardDiscInterface = HardDiscInterface.ST506): ByteArray {
        require(count in 0..2) { "ADFS takes 0 to 2 hard discs of each kind" }
        val (mask, shift) = if (kind == HardDiscInterface.ST506) 0x38 to 3 else 0xC0 to 6
        val copy = data.copyOf()
        copy[DRIVES] = ((copy[DRIVES].toInt() and mask.inv()) or (count shl shift)).toByte()
        copy[CHECKSUM] = checksum(copy).toByte()
        return copy
    }

    /**
     * [data], from any machine, made to fit [model]: hard discs it has no
     * controller for are taken out, so that RISC OS doesn't look for them,
     * and a model with a hard disc fitted has at least one configured.
     */
    fun fittedTo(data: ByteArray, model: ArcModel): ByteArray {
        var fitted = data
        for (kind in HardDiscInterface.entries) {
            if (kind != model.hardDiscInterface) {
                if (isValid(fitted) && hardDiscs(fitted, kind) > 0) fitted = withHardDiscs(fitted, 0, kind)
            } else if (model.hardDisc && hardDiscs(fitted, kind) == 0) {
                fitted = withHardDiscs(fitted, 1, kind)
            }
        }
        return fitted
    }

    /**
     * RISC OS's default configuration for [model]: what it writes when a
     * machine is switched on with DELETE held, found by doing that on a
     * machine of its own. A model with a hard disc fitted has one configured,
     * as it would have from the factory.
     */
    fun defaults(rom: ByteArray, model: ArcModel): ByteArray {
        val machine = ArcMachine(rom, model)
        machine.keyboard.press(ArcKey.DELETE)
        // RISC OS writes the defaults about six seconds in, over half a second: wait until they stop changing.
        var last = machine.cmos.data.copyOf()
        repeat(80) {
            machine.runForSeconds(0.25)
            val data = machine.cmos.data.copyOf()
            if (isValid(data) && data.drop(0x40).any { it != 0.toByte() } && data.contentEquals(last)) {
                return fittedTo(data, model)
            }
            last = data
        }
        throw IllegalStateException("RISC OS didn't write its default configuration")
    }
}
