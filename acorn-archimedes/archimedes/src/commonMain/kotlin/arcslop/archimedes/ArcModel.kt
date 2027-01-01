// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

/**
 * The Archimedes models with an ARM2, ARM3 or ARM250.
 *
 * The ARM2 ones share the chips (ARM2 at 8 MHz, MEMC, IOC, VIDC, the 1772
 * floppy controller) and differ in RAM, and in whether the ST506 hard disc
 * controller is on the main board and a drive fitted.
 *
 * The A540 of 1990 is an ARM2 machine's board with an ARM3, at 26 MHz, and
 * with MEMC and memory at 12. Each 4MB of its RAM has a MEMC of its own, up to
 * 16MB. Its hard disc was a SCSI one on an expansion card, whose driver is in
 * the card's own ROM; there is no card here, and so no hard disc.
 *
 * The A5000 of 1991 has an ARM3 at 25 MHz, with an IOEB and an 82C711 for the
 * floppy and IDE discs. The first ones had the 82C710 instead; RISC OS 3.11
 * takes either. The A5000 Alpha of 1993 runs at 33 MHz. A board with two MEMCs
 * took them to 8MB.
 *
 * The A3010, A3020 and A4000 of 1992 have the same I/O chips, and ARM, MEMC,
 * IOC and VIDC on one chip, the ARM250, at 12 MHz. The A3010 has joystick
 * ports and no IDE; the A4000 is an A3020 in another case.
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
    /** A hard disc came fitted (to most, for those with IDE): drive :4 is there. */
    val hardDisc: Boolean,
    val cpu: ArcCpu = ArcCpu.ARM2,
    /** The CPU's clock. */
    val megahertz: Int = 8,
    /** It has the later I/O chips, an IOEB and an 82C711, in place of the latches and the 1772. */
    val hasIoeb: Boolean = false,
    private val maximumRam: Int = 0x400000,
) {
    A305("A305", 0x80000, null, false),
    A310("A310", 0x100000, null, false),
    A440("A440", 0x400000, HardDiscInterface.ST506, true),
    A3000("A3000", 0x100000, null, false),
    A410_1("A410/1", 0x100000, HardDiscInterface.ST506, false),
    A420_1("A420/1", 0x200000, HardDiscInterface.ST506, true),
    A440_1("A440/1", 0x400000, HardDiscInterface.ST506, true),
    A540("A540", 0x400000, null, false, ArcCpu.ARM3, 26, maximumRam = 0x1000000),
    A5000("A5000", 0x200000, HardDiscInterface.IDE, true, ArcCpu.ARM3, 25, hasIoeb = true, maximumRam = 0x800000),
    A5000_ALPHA("A5000 Alpha", 0x400000, HardDiscInterface.IDE, true, ArcCpu.ARM3, 33, hasIoeb = true, maximumRam = 0x800000),
    A3010("A3010", 0x100000, null, false, ArcCpu.ARM250, 12, hasIoeb = true),
    A3020("A3020", 0x200000, HardDiscInterface.IDE, true, ArcCpu.ARM250, 12, hasIoeb = true),
    A4000("A4000", 0x200000, HardDiscInterface.IDE, true, ArcCpu.ARM250, 12, hasIoeb = true),
    ;

    /** The amounts of RAM it could be given. The A540 has 4MB on its main board. */
    val ramSizes: List<Int>
        get() = Memc.RAM_SIZES.filter { it <= maximumRam && (this != A540 || it >= Memc.RAM_PER_MEMC) }

    /**
     * It has a socket that takes an FPA10. The A5000 Alpha is left out: Acorn's
     * instructions keep the chip, made for 26 MHz, from anything faster.
     */
    val takesFpa: Boolean get() = cpu == ArcCpu.ARM3 && megahertz <= 26

    companion object {
        val DEFAULT = A440_1

        /** The model called [name], as `A440/1`, `a440-1`, `440/1` or `a5000-alpha`; or null. */
        fun named(name: String): ArcModel? {
            fun key(text: String) = text.uppercase().removePrefix("A").replace(Regex("[-_ ]"), "/")
            return entries.firstOrNull { key(it.title) == key(name) }
        }
    }
}

/** The processors. A save state holds the ordinal. */
enum class ArcCpu(val title: String) { ARM2("ARM2"), ARM250("ARM250"), ARM3("ARM3") }
