// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

/**
 * The ARM2 and ARM250 Archimedes models.
 *
 * The ARM2 ones share the chips (ARM2 at 8 MHz, MEMC, IOC, VIDC, the 1772
 * floppy controller) and differ in RAM, and in whether the ST506 hard disc
 * controller is on the main board and a drive fitted.
 *
 * The A3010, A3020 and A4000 of 1992 have the first four of those on one chip,
 * the ARM250, at 12 MHz, and an IOEB and an 82C711 for the floppy and IDE
 * discs. The A3010 has joystick ports and no IDE; the A4000 is an A3020 in
 * another case.
 *
 * Every ARM2 model has a MEMC1a: the first A305, A310 and A440 had the
 * MEMC1, which RISC OS 3 doesn't support, and which owners replaced to
 * upgrade. The A440's hard disc interface is modelled as the A440/1's.
 */
enum class ArcModel(
    val title: String,
    val ramSize: Int,
    /** What hard discs it takes, or null for none. */
    val hardDiscInterface: HardDiscInterface?,
    /** A hard disc came fitted (to most, for the A3020 and A4000): drive :4 is there. */
    val hardDisc: Boolean,
    /** It has an ARM250 and the chips around it, not an ARM2. */
    val arm250: Boolean = false,
) {
    A305("A305", 0x80000, null, false),
    A310("A310", 0x100000, null, false),
    A440("A440", 0x400000, HardDiscInterface.ST506, true),
    A3000("A3000", 0x100000, null, false),
    A410_1("A410/1", 0x100000, HardDiscInterface.ST506, false),
    A420_1("A420/1", 0x200000, HardDiscInterface.ST506, true),
    A440_1("A440/1", 0x400000, HardDiscInterface.ST506, true),
    A3010("A3010", 0x100000, null, false, arm250 = true),
    A3020("A3020", 0x200000, HardDiscInterface.IDE, true, arm250 = true),
    A4000("A4000", 0x200000, HardDiscInterface.IDE, true, arm250 = true),
    ;

    companion object {
        val DEFAULT = A440_1

        /** The model called [name], as `A440/1`, `a440-1` or `440/1`; or null. */
        fun named(name: String): ArcModel? {
            fun key(text: String) = text.uppercase().removePrefix("A").replace('-', '/').replace('_', '/')
            return entries.firstOrNull { key(it.title) == key(name) }
        }
    }
}
