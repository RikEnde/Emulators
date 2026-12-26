// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

import appleiislop.cpu.Cpu6502
import appleiislop.cpu.StateReader
import appleiislop.cpu.StateWriter

/**
 * One Apple II of the given [model], as just switched on. UI, file loading and
 * real-time pacing live outside.
 *
 * It has 48 KiB of RAM on the main board, BASIC and the monitor in ROM, a
 * Language Card in slot 0 for 16 KiB more, and, given its ROM, a Disk II
 * interface in slot 6 with two drives. At power-on the Autostart ROM looks for
 * a disk interface from slot 7 down and boots from the first it finds; with
 * none, it starts BASIC. The Apple II's own monitor just waits at its `*`
 * prompt: `C600G` or `6` CTRL+P boots the disk, CTRL+B starts Integer BASIC.
 *
 * The IIe has the Language Card's 16 KiB on its main board, and the extended
 * 80-column card's auxiliary 64 KiB in its auxiliary slot, managed by its
 * [mmu]. Its ROM is 16 KiB, with the 80-column firmware.
 *
 * The cassette interface connects to a manually operated recorder.
 * No interrupts are wired: the 6502's IRQ and NMI only go to the
 * slots, and no card here uses them.
 */
class Apple2Machine(
    val model: Apple2Model,
    rom: ByteArray,
    characterRom: ByteArray,
    diskRom: ByteArray? = null,
) {
    /** An Apple II Plus. */
    constructor(rom: ByteArray, characterRom: ByteArray, diskRom: ByteArray? = null) :
        this(Apple2Model.APPLE_II_PLUS, rom, characterRom, diskRom)

    val ram = ByteArray(0xC000)
    val clock = Apple2Clock()
    val keyboard = Keyboard()
    val speaker = Speaker()
    val gameIo = GameIo(clock)
    private val auxRam = if (model.isIie) ByteArray(0xC000) else null
    val video = Video(ram, characterRom, auxRam)
    val cassette = Cassette()
    val languageCard = LanguageCard()

    /** The IIe's memory management, and its auxiliary 64 KiB. */
    val mmu: IieMmu? = if (model.isIie) IieMmu(video, languageCard, auxRam!!) else null
    val switches = SoftSwitches(keyboard, speaker, video, gameIo, cassette, mmu)
    val bus = Apple2MemoryBus(ram, rom, clock, switches, languageCard, mmu)
    val cpu = Cpu6502(bus, cmos = model.cmos)

    /** The Disk II interface in slot 6; present only with its ROM. */
    val disk: DiskII? = diskRom?.let { DiskII(it, clock) }

    init {
        // The IIe powers on with AN3 set: no double graphics.
        if (mmu != null) video.annunciators[3] = true
        bus.attach(DISK_SLOT, disk)
        clock.onTick = ::tick
        cpu.reset()
    }

    /**
     * Press RESET. It resets the CPU and the cards in the slots; RAM, the soft
     * switches and the Language Card stay as they are, and the monitor ROM puts
     * the display back in text mode. On the IIe the memory switches and the
     * Language Card go back to how they power on, and AN3 is set again.
     */
    fun reset() {
        disk?.reset()
        mmu?.let {
            it.reset()
            languageCard.reset()
            video.doubleRes = false
            video.annunciators[3] = true
        }
        cpu.reset()
    }

    /** Execute one CPU instruction; return the elapsed machine ticks. */
    fun step(): Int {
        val before = clock.ticks
        cpu.step()
        return (clock.ticks - before).toInt()
    }

    /** Run until at least [count] ticks have elapsed; stops at an instruction boundary. */
    fun runForTicks(count: Long) {
        require(count >= 0)
        val start = clock.ticks
        while (clock.ticks - start < count) step()
    }

    fun runForSeconds(seconds: Double) = runForTicks((seconds * Apple2Clock.TICKS_PER_SECOND).toLong())

    /**
     * Everything that changes as the machine runs, as bytes: give them to
     * [restoreState] on a machine of the same [model], with or without the
     * Disk II as this one, to carry on exactly here. The ROMs and the media
     * (tape and disks) are not in it: [Apple2Snapshot] keeps the media. Keys
     * held now are not kept.
     */
    fun saveState(): ByteArray {
        val out = StateWriter()
        out.string(model.shortName)
        out.boolean(disk != null)
        cpu.saveState(out)
        out.bytes(ram)
        out.long(clock.ticks)
        keyboard.save(out)
        speaker.save(out)
        gameIo.save(out)
        video.save(out)
        cassette.save(out)
        languageCard.save(out)
        mmu?.save(out)
        disk?.save(out)
        return out.toByteArray()
    }

    /**
     * Carries on from [state], which [saveState] made on a machine like this
     * one. The media must already be in.
     * @throws IllegalArgumentException if [state] is from another model or
     * disk interface, or damaged; the machine is then in no fit state to run.
     */
    fun restoreState(state: ByteArray) {
        val input = StateReader(state)
        val saved = input.string()
        require(saved == model.shortName) { "The saved state is for the ${Apple2Model.named(saved)?.title ?: saved}, not the ${model.title}" }
        val savedDisk = input.boolean()
        require(savedDisk == (disk != null)) {
            if (savedDisk) "The saved state is for an ${model.title} with the Disk II interface"
            else "The saved state is for an ${model.title} without the Disk II interface"
        }
        cpu.restoreState(input)
        input.bytes().also { require(it.size == ram.size) { "The save state is damaged" } }.copyInto(ram)
        clock.restore(input.long())
        keyboard.restore(input)
        speaker.restore(input)
        gameIo.restore(input)
        video.restore(input)
        cassette.restore(input)
        languageCard.restore(input)
        mmu?.restore(input)
        disk?.restore(input)
        require(input.atEnd) { "The save state is damaged" }
    }

    /** Text page 1 as 24 lines of characters. */
    fun textLines(): List<String> = video.textLines()

    @Suppress("UNUSED_PARAMETER")
    private fun tick(ticks: Long) {
        video.tick()
        speaker.tick()
        cassette.tick()
    }

    companion object {
        /** The slot the Disk II interface usually goes in. */
        const val DISK_SLOT = 6
    }
}
