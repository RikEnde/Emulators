// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import slop.cpu.Z80Flag.CARRY
import slop.cpu.Z80Flag.HALF_CARRY
import slop.cpu.Z80Flag.PARITY
import slop.cpu.Z80Flag.SIGN
import slop.cpu.Z80Flag.SUBTRACT
import slop.cpu.Z80Flag.X
import slop.cpu.Z80Flag.Y
import slop.cpu.Z80Flag.ZERO
import slop.cpu.Z80Operand.*
import slop.cpu.Z80Operation.*

/**
 * Zilog's NMOS Z80, executing one whole instruction (or interrupt) at a time.
 *
 * It looks each opcode up in [Z80InstructionSet] and acts on the names it finds
 * there. All opcodes execute, including the undocumented ones, with the
 * undocumented flags X and Y and the hidden registers WZ and Q that they depend on.
 *
 * The [bus] hears about every clock cycle, in order. Wait states belong to the
 * machine. This is not a pin-level model: WAIT and BUSRQ are the machine's to
 * model by taking longer over a bus call, and interrupts are only looked at
 * between instructions, as on the real chip.
 */
class Z80(private val bus: Z80Bus) {
    var a = 0xFF
        private set
    var f = 0xFF
        private set
    var b = 0
        private set
    var c = 0
        private set
    var d = 0
        private set
    var e = 0
        private set
    var h = 0
        private set
    var l = 0
        private set
    var ix = 0
        private set
    var iy = 0
        private set
    var sp = 0xFFFF
        private set
    var pc = 0
        private set

    /** The high half of the table of interrupt routines, in mode 2. */
    var i = 0
        private set

    /** The refresh counter: the low 7 bits count opcode fetches. */
    var r = 0
        private set
    var interruptMode = 0
        private set

    /** Maskable interrupts are enabled. */
    var iff1 = false
        private set

    /** Remembers [iff1] during an NMI, for `RETN` to put back. */
    var iff2 = false
        private set

    // The second register set, which EX AF,AF' and EXX swap in.
    private var af2 = 0
    private var bc2 = 0
    private var de2 = 0
    private var hl2 = 0

    private var wz = 0
    private var q = 0

    /** Clock cycles since construction, without any wait states the machine adds. */
    var totalCycles = 0L
        private set

    /**
     * True after `HALT`, until an interrupt or [reset]. The PC is already past
     * the `HALT`. Each [step] is a four-cycle fetch, so the machine's clock and
     * the refresh keep running.
     */
    var halted = false
        private set

    /** What the last [step] did. */
    var lastStep = Z80Step.INSTRUCTION
        private set

    /** The INT input. It is level-sensitive: the machine must release it itself. */
    var interruptLine = false

    private var nmiPending = false

    /** The last instruction was `EI`: the next one runs before any interrupt. */
    private var afterEi = false

    /** The last instruction was `LD A,I` or `LD A,R`: see [interrupt]. */
    private var afterLoadIff = false

    /** A DD or FD already fetched, that starts the next instruction; otherwise 0. */
    private var pendingPrefix = 0

    /** What H, L and HL mean in this instruction: 0, or the prefix DD for IX, or FD for IY. */
    private var index = 0

    /** Q as the previous instruction left it. */
    private var previousQ = 0

    /** What the address bus still shows between accesses. */
    private var busAddress = 0

    private var bc: Int
        get() = (b shl 8) or c
        set(value) { b = (value shr 8) and 0xFF; c = value and 0xFF }
    private var de: Int
        get() = (d shl 8) or e
        set(value) { d = (value shr 8) and 0xFF; e = value and 0xFF }
    private var hl: Int
        get() = (h shl 8) or l
        set(value) { h = (value shr 8) and 0xFF; l = value and 0xFF }
    private var af: Int
        get() = (a shl 8) or f
        set(value) { a = (value shr 8) and 0xFF; f = value and 0xFF }

    /** HL, or the index register that a prefix put in its place. */
    private var indexedHl: Int
        get() = when (index) { 0 -> hl; IX_PREFIX -> ix; else -> iy }
        set(value) = when (index) { 0 -> hl = value; IX_PREFIX -> ix = value and 0xFFFF; else -> iy = value and 0xFFFF }

    /** Call once per active NMI edge. Several before the CPU gets to it count as one. */
    fun requestNmi() {
        nmiPending = true
    }

    fun state(): Z80State = Z80State(
        af, bc, de, hl, ix, iy, sp, pc, af2, bc2, de2, hl2, i, r, interruptMode, iff1, iff2, wz, q,
    )

    /**
     * Sets the registers, for a debugger, a test or a snapshot file. Takes no
     * cycles. The CPU is no longer halted and has no NMI pending; the interrupt
     * line and the cycle count stay as they are.
     */
    fun loadState(state: Z80State) {
        af = state.af
        bc = state.bc
        de = state.de
        hl = state.hl
        ix = state.ix
        iy = state.iy
        sp = state.sp
        pc = state.pc
        af2 = state.af2
        bc2 = state.bc2
        de2 = state.de2
        hl2 = state.hl2
        i = state.i
        r = state.r
        interruptMode = state.interruptMode
        iff1 = state.iff1
        iff2 = state.iff2
        wz = state.wz
        q = state.q
        halted = false
        clearPending()
    }

    /** Writes everything [restoreState] needs to carry on exactly where this CPU is. */
    fun saveState(out: StateWriter) {
        for (word in intArrayOf(af, bc, de, hl, ix, iy, sp, pc, af2, bc2, de2, hl2, wz, busAddress)) out.int(word)
        for (byte in intArrayOf(i, r, q, pendingPrefix)) out.int(byte)
        out.int(interruptMode)
        out.int(lastStep.ordinal)
        for (flag in booleanArrayOf(iff1, iff2, halted, interruptLine, nmiPending, afterEi, afterLoadIff)) {
            out.boolean(flag)
        }
        out.long(totalCycles)
    }

    /** Puts back what [saveState] wrote. */
    fun restoreState(input: StateReader) {
        af = input.int(0..0xFFFF)
        bc = input.int(0..0xFFFF)
        de = input.int(0..0xFFFF)
        hl = input.int(0..0xFFFF)
        ix = input.int(0..0xFFFF)
        iy = input.int(0..0xFFFF)
        sp = input.int(0..0xFFFF)
        pc = input.int(0..0xFFFF)
        af2 = input.int(0..0xFFFF)
        bc2 = input.int(0..0xFFFF)
        de2 = input.int(0..0xFFFF)
        hl2 = input.int(0..0xFFFF)
        wz = input.int(0..0xFFFF)
        busAddress = input.int(0..0xFFFF)
        i = input.int(0..0xFF)
        r = input.int(0..0xFF)
        q = input.int(0..0xFF)
        pendingPrefix = input.int(0..0xFF)
        require(pendingPrefix == 0 || isIndexPrefix(pendingPrefix)) { "The save state is damaged" }
        interruptMode = input.int(0..2)
        lastStep = Z80Step.entries[input.int(Z80Step.entries.indices)]
        iff1 = input.boolean()
        iff2 = input.boolean()
        halted = input.boolean()
        interruptLine = input.boolean()
        nmiPending = input.boolean()
        afterEi = input.boolean()
        afterLoadIff = input.boolean()
        totalCycles = input.long()
    }

    /**
     * The RESET input, held for its minimum of three cycles. It leaves the other
     * registers alone, as on the chip; their values at power on are only a
     * convenience. Returns the number of cycles.
     */
    fun reset(): Int {
        af = 0xFFFF
        sp = 0xFFFF
        pc = 0
        i = 0
        r = 0
        interruptMode = 0
        iff1 = false
        iff2 = false
        wz = 0
        q = 0
        halted = false
        clearPending()
        idle(3)
        return 3
    }

    private fun clearPending() {
        nmiPending = false
        afterEi = false
        afterLoadIff = false
        pendingPrefix = 0
    }

    /** Runs one instruction or takes one interrupt, and returns the number of cycles it took. */
    fun step(): Int {
        val start = totalCycles
        val interruptsHeldOff = afterEi
        val iffWasLoaded = afterLoadIff
        afterEi = false
        afterLoadIff = false
        previousQ = q
        q = 0
        if (pendingPrefix != 0) {
            lastStep = Z80Step.INSTRUCTION
            index = pendingPrefix
            pendingPrefix = 0
            executeIndexed()
        } else if (nmiPending) {
            lastStep = Z80Step.NMI
            nonMaskableInterrupt()
        } else if (interruptLine && iff1 && !interruptsHeldOff) {
            lastStep = Z80Step.INTERRUPT
            interrupt(iffWasLoaded)
        } else if (halted) {
            lastStep = Z80Step.HALTED
            fetchFrom(pc)
        } else {
            lastStep = Z80Step.INSTRUCTION
            index = 0
            val opcode = fetchOpcode()
            if (isIndexPrefix(opcode)) {
                index = opcode
                executeIndexed()
            } else {
                execute(opcode)
            }
        }
        return (totalCycles - start).toInt()
    }

    /**
     * The instruction after a DD or FD, with [index] set. If that is another DD
     * or FD, the first one did nothing, and the second starts a new step: a run
     * of them has no limit. No interrupt can come between them. A prefix sets no
     * flags, which [q] shows to an `SCF` or `CCF` after it.
     */
    private fun executeIndexed() {
        previousQ = 0
        val opcode = fetchOpcode()
        if (isIndexPrefix(opcode)) pendingPrefix = opcode else execute(opcode)
    }

    private fun nonMaskableInterrupt() {
        nmiPending = false
        halted = false
        iff1 = false
        fetchFrom(pc) // The CPU fetches an instruction and ignores it.
        idle(1)
        push(pc)
        jump(0x0066)
    }

    /**
     * An interrupt right after `LD A,I` or `LD A,R` ([iffWasLoaded]) clears the
     * parity flag, which should have said that interrupts were enabled: a bug in
     * the NMOS chip.
     */
    private fun interrupt(iffWasLoaded: Boolean) {
        halted = false
        iff1 = false
        iff2 = false
        if (iffWasLoaded) f = f and PARITY.inv()
        val refresh = nextRefresh()
        val vector = bus.acknowledgeInterrupt(refresh)
        totalCycles += 6
        busAddress = refresh
        when (interruptMode) {
            // The device supplies an instruction. In practice it is an RST; the
            // operands of a longer one would come from memory here.
            0 -> {
                index = 0
                execute(vector)
            }
            1 -> call(0x38)
            else -> {
                idle(1)
                push(pc)
                jump(readWord((i shl 8) or vector))
            }
        }
    }

    // Bus accesses. Each counts its own cycles.

    private fun nextRefresh(): Int {
        val refresh = (i shl 8) or r
        r = (r and 0x80) or ((r + 1) and 0x7F)
        return refresh
    }

    private fun fetchFrom(address: Int): Int {
        val refresh = nextRefresh()
        val opcode = bus.fetch(address, refresh)
        totalCycles += 4
        busAddress = refresh
        return opcode
    }

    private fun fetchOpcode(): Int = fetchFrom(pc).also { pc = (pc + 1) and 0xFFFF }

    private fun read(address: Int): Int {
        busAddress = address
        totalCycles += 3
        return bus.read(address)
    }

    private fun write(address: Int, value: Int) {
        busAddress = address
        totalCycles += 3
        bus.write(address, value)
    }

    private fun input(port: Int): Int {
        busAddress = port
        totalCycles += 4
        return bus.input(port)
    }

    private fun output(port: Int, value: Int) {
        busAddress = port
        totalCycles += 4
        bus.output(port, value)
    }

    private fun idle(cycles: Int) {
        totalCycles += cycles
        bus.idle(busAddress, cycles)
    }

    private fun operand(): Int = read(pc).also { pc = (pc + 1) and 0xFFFF }

    private fun operandWord(): Int {
        val low = operand()
        return low or (operand() shl 8)
    }

    private fun readWord(address: Int): Int {
        val low = read(address)
        return low or (read((address + 1) and 0xFFFF) shl 8)
    }

    private fun writeWord(address: Int, value: Int) {
        write(address, value and 0xFF)
        write((address + 1) and 0xFFFF, value shr 8)
    }

    private fun push(value: Int) {
        sp = (sp - 1) and 0xFFFF
        write(sp, value shr 8)
        sp = (sp - 1) and 0xFFFF
        write(sp, value and 0xFF)
    }

    private fun pop(): Int {
        val value = readWord(sp)
        sp = (sp + 2) and 0xFFFF
        return value
    }

    private fun jump(address: Int) {
        pc = address
        wz = address
    }

    private fun jumpRelative(displacement: Int) {
        idle(5)
        jump((pc + displacement.toByte()) and 0xFFFF)
    }

    private fun call(address: Int) {
        idle(1)
        push(pc)
        jump(address)
    }

    /** The address of `(HL)`, or of `(IX+d)`: then this reads d and takes five cycles to add it. */
    private fun operandAddress(): Int {
        if (index == 0) return hl
        wz = (indexedHl + operand().toByte()) and 0xFFFF
        idle(5)
        return wz
    }

    // Operands. With a prefix, HL, H and L here are IX or IY and its halves.

    private fun register(name: Z80Operand): Int = when (name) {
        A -> a
        B -> b
        C -> c
        D -> d
        E -> e
        H -> indexedHl shr 8
        L -> indexedHl and 0xFF
        else -> error("$name is not an 8-bit register")
    }

    private fun setRegister(name: Z80Operand, value: Int) {
        when (name) {
            A -> a = value
            B -> b = value
            C -> c = value
            D -> d = value
            E -> e = value
            H -> indexedHl = (value shl 8) or (indexedHl and 0xFF)
            L -> indexedHl = (indexedHl and 0xFF00) or value
            else -> error("$name is not an 8-bit register")
        }
    }

    private fun pair(name: Z80Operand): Int = when (name) {
        BC -> bc
        DE -> de
        HL -> indexedHl
        SP -> sp
        AF -> af
        else -> error("$name is not a register pair")
    }

    private fun setPair(name: Z80Operand, value: Int) {
        when (name) {
            BC -> bc = value
            DE -> de = value
            HL -> indexedHl = value
            SP -> sp = value and 0xFFFF
            AF -> af = value
            else -> error("$name is not a register pair")
        }
    }

    /** The value of an 8-bit operand: a register, `(HL)` or a byte after the opcode. */
    private fun value(operand: Z80Operand): Int = when (operand) {
        AT_HL -> read(operandAddress())
        N -> operand()
        else -> register(operand)
    }

    /** Whether to jump. Without a condition, always. */
    private fun condition(operand: Z80Operand): Boolean = when (operand) {
        IF_NZ -> f and ZERO == 0
        IF_Z -> f and ZERO != 0
        IF_NC -> f and CARRY == 0
        IF_C -> f and CARRY != 0
        IF_PO -> f and PARITY == 0
        IF_PE -> f and PARITY != 0
        IF_P -> f and SIGN == 0
        IF_M -> f and SIGN != 0
        else -> true
    }

    /** Every instruction that sets flags does it here, so that [q] knows. */
    private fun setFlags(value: Int) {
        f = value
        q = value
    }

    // Instructions.

    /** Looks up the instruction, and the rest of it after a prefix, and runs it. */
    private fun execute(opcode: Int) {
        when (opcode) {
            CB_PREFIX -> if (index == 0) execute(Z80InstructionSet.cb[fetchOpcode()]) else executeIndexedCb()
            ED_PREFIX -> {
                index = 0 // ED cancels a prefix before it.
                Z80InstructionSet.ed[fetchOpcode()]?.let { execute(it) }
            }
            // Null is DD or FD. step() deals with them, so they only get here
            // from an interrupting device in mode 0.
            else -> Z80InstructionSet.main[opcode]?.let { execute(it) }
        }
    }

    private fun execute(instruction: Z80Instruction) {
        val first = instruction.first
        val second = instruction.second
        when (instruction.operation) {
            LD -> load(first, second)
            PUSH -> {
                idle(1)
                push(pair(first))
            }
            POP -> setPair(first, pop())
            EX -> when (first) {
                AF -> af = af2.also { af2 = af }
                DE -> de = hl.also { hl = de } // Even after a prefix.
                else -> exchangeWithStack()
            }
            EXX -> {
                bc = bc2.also { bc2 = bc }
                de = de2.also { de2 = de }
                hl = hl2.also { hl2 = hl }
            }

            ADD -> if (first == HL) addToHl(pair(second)) else add(value(second), 0)
            ADC -> if (first == HL) addToHlWithCarry(pair(second)) else add(value(second), f and CARRY)
            SUB -> a = subtract(value(first), 0)
            SBC -> if (first == HL) subtractFromHlWithCarry(pair(second)) else a = subtract(value(second), f and CARRY)
            CP -> compare(value(first))
            AND -> {
                a = a and value(first)
                setFlags(logicFlags[a] or HALF_CARRY)
            }
            XOR -> {
                a = a xor value(first)
                setFlags(logicFlags[a])
            }
            OR -> {
                a = a or value(first)
                setFlags(logicFlags[a])
            }
            INC -> when (first) {
                BC, DE, HL, SP -> {
                    idle(2)
                    setPair(first, pair(first) + 1)
                }
                else -> modify(first) { increment(it) }
            }
            DEC -> when (first) {
                BC, DE, HL, SP -> {
                    idle(2)
                    setPair(first, pair(first) - 1)
                }
                else -> modify(first) { decrement(it) }
            }
            DAA -> decimalAdjust()
            CPL -> {
                a = a xor 0xFF
                setFlags((f and (SIGN or ZERO or PARITY or CARRY)) or HALF_CARRY or SUBTRACT or (a and (X or Y)))
            }
            NEG -> {
                val value = a
                a = 0
                a = subtract(value, 0)
            }
            SCF -> setFlags((f and (SIGN or ZERO or PARITY)) or carryOperationXy() or CARRY)
            CCF -> setFlags(
                (f and (SIGN or ZERO or PARITY)) or carryOperationXy() or
                    (if (f and CARRY != 0) HALF_CARRY else CARRY),
            )

            RLCA -> rotateAccumulator(RLC)
            RRCA -> rotateAccumulator(RRC)
            RLA -> rotateAccumulator(RL)
            RRA -> rotateAccumulator(RR)
            RLC, RRC, RL, RR, SLA, SRA, SLL, SRL, RES, SET -> modify(first) { shiftOrChangeBit(instruction, it) }
            BIT -> if (first == AT_HL) {
                val value = read(hl)
                idle(1)
                testBit(instruction.number, value, wz shr 8)
            } else {
                testBit(instruction.number, register(first), register(first))
            }
            RLD -> rotateDigits { memory ->
                val result = ((memory shl 4) and 0xF0) or (a and 0xF)
                a = (a and 0xF0) or (memory shr 4)
                result
            }
            RRD -> rotateDigits { memory ->
                val result = ((a and 0xF) shl 4) or (memory shr 4)
                a = (a and 0xF0) or (memory and 0xF)
                result
            }

            JP -> if (first == HL) {
                pc = indexedHl
            } else {
                wz = operandWord()
                if (condition(first)) pc = wz
            }
            JR -> {
                val displacement = operand()
                if (condition(first)) jumpRelative(displacement)
            }
            DJNZ -> {
                idle(1)
                val displacement = operand()
                b = (b - 1) and 0xFF
                if (b != 0) jumpRelative(displacement)
            }
            CALL -> {
                wz = operandWord()
                if (condition(first)) call(wz)
            }
            RET -> {
                if (first != NONE) idle(1)
                if (condition(first)) jump(pop())
            }
            // The same for the CPU, but some devices look out for a RETI.
            RETN, RETI -> {
                iff1 = iff2
                jump(pop())
            }
            RST -> call(instruction.number)

            IN -> if (second == AT_N) {
                val port = (a shl 8) or operand()
                wz = (port + 1) and 0xFFFF
                a = input(port)
            } else {
                wz = (bc + 1) and 0xFFFF
                val value = input(bc)
                setFlags((f and CARRY) or logicFlags[value])
                if (first != F) setRegister(first, value)
            }
            OUT -> if (first == AT_N) {
                val port = (a shl 8) or operand()
                wz = (a shl 8) or ((port + 1) and 0xFF)
                output(port, a)
            } else {
                wz = (bc + 1) and 0xFFFF
                output(bc, if (second == NONE) 0 else register(second))
            }
            DI -> {
                iff1 = false
                iff2 = false
            }
            EI -> {
                iff1 = true
                iff2 = true
                afterEi = true
            }
            IM -> interruptMode = instruction.number
            HALT -> halted = true
            NOP -> Unit

            LDI -> copyBlock(1, repeats = false)
            LDD -> copyBlock(-1, repeats = false)
            LDIR -> copyBlock(1, repeats = true)
            LDDR -> copyBlock(-1, repeats = true)
            CPI -> compareBlock(1, repeats = false)
            CPD -> compareBlock(-1, repeats = false)
            CPIR -> compareBlock(1, repeats = true)
            CPDR -> compareBlock(-1, repeats = true)
            INI -> inputBlock(1, repeats = false)
            IND -> inputBlock(-1, repeats = false)
            INIR -> inputBlock(1, repeats = true)
            INDR -> inputBlock(-1, repeats = true)
            OUTI -> outputBlock(1, repeats = false)
            OUTD -> outputBlock(-1, repeats = false)
            OTIR -> outputBlock(1, repeats = true)
            OTDR -> outputBlock(-1, repeats = true)
        }
    }

    /**
     * After DD CB or FD CB, the displacement comes before the opcode, and every
     * instruction works on `(IX+d)`. Undocumented: if the opcode names a register,
     * the result goes there as well.
     */
    private fun executeIndexedCb() {
        val address = (indexedHl + operand().toByte()) and 0xFFFF
        wz = address
        val instruction = Z80InstructionSet.cb[operand()]
        idle(2)
        val value = read(address)
        idle(1)
        if (instruction.operation == BIT) {
            testBit(instruction.number, value, address shr 8)
        } else {
            val result = shiftOrChangeBit(instruction, value)
            write(address, result)
            index = 0
            if (instruction.first != AT_HL) setRegister(instruction.first, result)
        }
    }

    /** Changes a register, or the byte at `(HL)` or `(IX+d)`. */
    private inline fun modify(operand: Z80Operand, operation: (Int) -> Int) {
        if (operand == AT_HL) {
            val address = operandAddress()
            val value = read(address)
            idle(1)
            write(address, operation(value))
        } else {
            setRegister(operand, operation(register(operand)))
        }
    }

    // Loads.

    private fun load(to: Z80Operand, from: Z80Operand) {
        when (to) {
            AT_HL -> storeAtHl(from)
            AT_BC, AT_DE -> storeAccumulator(if (to == AT_BC) bc else de)
            AT_NN -> if (from == A) {
                storeAccumulator(operandWord())
            } else {
                val address = operandWord()
                wz = (address + 1) and 0xFFFF
                writeWord(address, pair(from))
            }
            BC, DE, HL, SP -> loadPair(to, from)
            I -> {
                idle(1)
                i = a
            }
            R -> {
                idle(1)
                r = a
            }
            else -> loadRegister(to, from)
        }
    }

    private fun loadRegister(to: Z80Operand, from: Z80Operand) {
        when (from) {
            AT_HL -> {
                val value = read(operandAddress())
                index = 0 // Beside (IX+d), H and L are themselves.
                setRegister(to, value)
            }
            AT_BC, AT_DE, AT_NN -> { // Only for A.
                val address = when (from) {
                    AT_BC -> bc
                    AT_DE -> de
                    else -> operandWord()
                }
                wz = (address + 1) and 0xFFFF
                a = read(address)
            }
            I, R -> loadAccumulatorWithIff(if (from == I) i else r)
            else -> setRegister(to, value(from))
        }
    }

    private fun loadPair(to: Z80Operand, from: Z80Operand) {
        when (from) {
            NN -> setPair(to, operandWord())
            AT_NN -> {
                val address = operandWord()
                wz = (address + 1) and 0xFFFF
                setPair(to, readWord(address))
            }
            else -> { // LD SP,HL
                idle(2)
                setPair(to, pair(from))
            }
        }
    }

    private fun storeAtHl(from: Z80Operand) {
        if (from == N && index != 0) {
            // The CPU reads the value while it adds the displacement.
            wz = (indexedHl + operand().toByte()) and 0xFFFF
            val value = operand()
            idle(2)
            write(wz, value)
        } else {
            val address = operandAddress()
            index = 0 // Beside (IX+d), H and L are themselves.
            write(address, value(from))
        }
    }

    private fun storeAccumulator(address: Int) {
        wz = (a shl 8) or ((address + 1) and 0xFF)
        write(address, a)
    }

    /** `LD A,I` and `LD A,R`, which show in P whether interrupts are enabled. */
    private fun loadAccumulatorWithIff(value: Int) {
        idle(1)
        a = value
        setFlags((f and CARRY) or resultFlags[value] or (if (iff2) PARITY else 0))
        afterLoadIff = true
    }

    /** `EX (SP),HL` */
    private fun exchangeWithStack() {
        val value = readWord(sp)
        idle(1)
        write((sp + 1) and 0xFFFF, indexedHl shr 8)
        write(sp, indexedHl and 0xFF)
        idle(2)
        indexedHl = value
        wz = value
    }

    // Arithmetic and logic.

    private fun add(value: Int, carry: Int) {
        val sum = a + value + carry
        val result = sum and 0xFF
        setFlags(
            resultFlags[result] or (sum shr 8) or ((a xor value xor result) and HALF_CARRY) or
                overflow((a xor result) and (value xor result)),
        )
        a = result
    }

    /** Sets the flags for A - [value] - [carry], and returns the difference. */
    private fun subtract(value: Int, carry: Int): Int {
        val difference = a - value - carry
        val result = difference and 0xFF
        setFlags(
            resultFlags[result] or SUBTRACT or ((difference shr 8) and CARRY) or
                ((a xor value xor result) and HALF_CARRY) or overflow((a xor value) and (a xor result)),
        )
        return result
    }

    /** A subtraction for its flags alone. X and Y come from [value] this time. */
    private fun compare(value: Int) {
        subtract(value, 0)
        setFlags((f and (X or Y).inv()) or (value and (X or Y)))
    }

    /** The overflow flag, from bit 7 of [signs]. */
    private fun overflow(signs: Int) = (signs and 0x80) shr 5

    private fun increment(value: Int): Int {
        val result = (value + 1) and 0xFF
        setFlags(
            (f and CARRY) or resultFlags[result] or (if (result and 0xF == 0) HALF_CARRY else 0) or
                (if (result == 0x80) PARITY else 0),
        )
        return result
    }

    private fun decrement(value: Int): Int {
        val result = (value - 1) and 0xFF
        setFlags(
            (f and CARRY) or SUBTRACT or resultFlags[result] or (if (result and 0xF == 0xF) HALF_CARRY else 0) or
                (if (result == 0x7F) PARITY else 0),
        )
        return result
    }

    private fun addToHl(value: Int) {
        val before = indexedHl
        val sum = before + value
        wz = (before + 1) and 0xFFFF
        idle(7)
        indexedHl = sum
        setFlags(
            (f and (SIGN or ZERO or PARITY)) or (sum shr 16) or ((sum shr 8) and (X or Y)) or
                (((before xor value xor sum) shr 8) and HALF_CARRY),
        )
    }

    /** Unlike `ADD HL`, `ADC HL` and `SBC HL` set all the flags. */
    private fun addToHlWithCarry(value: Int) {
        val before = hl
        val sum = before + value + (f and CARRY)
        setHlWithFlags(sum, before xor value xor sum, overflow(((before xor sum) and (value xor sum)) shr 8))
    }

    private fun subtractFromHlWithCarry(value: Int) {
        val before = hl
        val difference = before - value - (f and CARRY)
        val overflow = overflow(((before xor value) and (before xor difference)) shr 8)
        setHlWithFlags(difference, before xor value xor difference, overflow or SUBTRACT)
    }

    /** [carries] has the carry into each bit, and [flags] are the ones the caller worked out. */
    private fun setHlWithFlags(result: Int, carries: Int, flags: Int) {
        wz = (hl + 1) and 0xFFFF
        idle(7)
        hl = result
        setFlags(
            flags or ((result shr 8) and (SIGN or X or Y)) or (if (result and 0xFFFF == 0) ZERO else 0) or
                ((carries shr 8) and HALF_CARRY) or ((result shr 16) and CARRY),
        )
    }

    /** X and Y for `SCF` and `CCF`: from A alone if the instruction before set the flags, otherwise from A or F. */
    private fun carryOperationXy() = ((previousQ xor f) or a) and (X or Y)

    private fun decimalAdjust() {
        var correction = 0
        var carry = f and CARRY
        if (f and HALF_CARRY != 0 || a and 0xF > 9) correction = 6
        if (carry != 0 || a > 0x99) {
            correction = correction or 0x60
            carry = CARRY
        }
        val result = (if (f and SUBTRACT != 0) a - correction else a + correction) and 0xFF
        setFlags(logicFlags[result] or (f and SUBTRACT) or carry or ((a xor result) and HALF_CARRY))
        a = result
    }

    // Shifts and single bits.

    /** RLCA and so on: the shifts of the same name, but these leave S, Z and P alone. */
    private fun rotateAccumulator(operation: Z80Operation) {
        val kept = f and (SIGN or ZERO or PARITY)
        a = shift(operation, a)
        setFlags(kept or (f and (X or Y or CARRY)))
    }

    private fun shift(operation: Z80Operation, value: Int): Int {
        val carryIn = f and CARRY
        val result = when (operation) {
            RLC -> (value shl 1) or (value shr 7)
            RRC -> (value shr 1) or (value shl 7)
            RL -> (value shl 1) or carryIn
            RR -> (value shr 1) or (carryIn shl 7)
            SLA -> value shl 1
            SRA -> (value shr 1) or (value and 0x80)
            SLL -> (value shl 1) or 1
            SRL -> value shr 1
            else -> error("$operation is not a shift")
        } and 0xFF
        // The bit that falls out: bit 0 to the right, bit 7 to the left.
        val carry = when (operation) {
            RRC, RR, SRA, SRL -> value and 1
            else -> value shr 7
        }
        setFlags(logicFlags[result] or carry)
        return result
    }

    private fun shiftOrChangeBit(instruction: Z80Instruction, value: Int): Int = when (instruction.operation) {
        RES -> value and (1 shl instruction.number).inv()
        SET -> value or (1 shl instruction.number)
        else -> shift(instruction.operation, value)
    }

    /** `BIT`, which takes X and Y from [xy]. */
    private fun testBit(bit: Int, value: Int, xy: Int) {
        val result = value and (1 shl bit)
        setFlags(
            (f and CARRY) or HALF_CARRY or (result and SIGN) or (if (result == 0) ZERO or PARITY else 0) or
                (xy and (X or Y)),
        )
    }

    /** `RLD` and `RRD`: moves decimal digits, four bits each, between A and `(HL)`. */
    private inline fun rotateDigits(operation: (Int) -> Int) {
        val value = read(hl)
        idle(4)
        wz = (hl + 1) and 0xFFFF
        write(hl, operation(value))
        setFlags((f and CARRY) or logicFlags[a])
    }

    // One round of a block, up through memory with [step] 1 or down with -1. To
    // repeat, the CPU goes back to the instruction, so interrupts can come in between.

    private fun copyBlock(step: Int, repeats: Boolean) {
        val value = read(hl)
        write(de, value)
        idle(2)
        hl += step
        de += step
        bc -= 1
        setFlags((f and (SIGN or ZERO or CARRY)) or blockXy(value + a) or (if (bc != 0) PARITY else 0))
        if (repeats && bc != 0) repeatBlockInstruction()
    }

    private fun compareBlock(step: Int, repeats: Boolean) {
        val value = read(hl)
        idle(5)
        val result = (a - value) and 0xFF
        val halfCarry = (a xor value xor result) and HALF_CARRY
        hl += step
        bc -= 1
        wz = (wz + step) and 0xFFFF
        setFlags(
            (f and CARRY) or SUBTRACT or halfCarry or (resultFlags[result] and (SIGN or ZERO)) or
                blockXy(result - (halfCarry shr 4)) or (if (bc != 0) PARITY else 0),
        )
        if (repeats && bc != 0 && result != 0) repeatBlockInstruction()
    }

    private fun inputBlock(step: Int, repeats: Boolean) {
        idle(1)
        val value = input(bc)
        wz = (bc + step) and 0xFFFF
        b = (b - 1) and 0xFF
        write(hl, value)
        hl += step
        setBlockIoFlags(value, value + ((c + step) and 0xFF))
        if (repeats && b != 0) repeatBlockIo(value)
    }

    private fun outputBlock(step: Int, repeats: Boolean) {
        idle(1)
        val value = read(hl)
        b = (b - 1) and 0xFF
        wz = (bc + step) and 0xFFFF
        output(bc, value)
        hl += step
        setBlockIoFlags(value, value + l)
        if (repeats && b != 0) repeatBlockIo(value)
    }

    /** Undocumented: X is bit 3 of [value], but Y is bit 1. */
    private fun blockXy(value: Int) = (value and X) or ((value shl 4) and Y)

    /** Undocumented apart from Z. [sum] is the byte and an address, added for no useful reason. */
    private fun setBlockIoFlags(value: Int, sum: Int) {
        setFlags(
            resultFlags[b] or ((value shr 6) and SUBTRACT) or (if (sum > 0xFF) HALF_CARRY or CARRY else 0) or
                (logicFlags[(sum and 7) xor b] and PARITY),
        )
    }

    /** Goes back to the instruction. Undocumented: X and Y then come from the PC. */
    private fun repeatBlockInstruction() {
        idle(5)
        pc = (pc - 2) and 0xFFFF
        wz = (pc + 1) and 0xFFFF
        setFlags((f and (X or Y).inv()) or ((pc shr 8) and (X or Y)))
    }

    /** As [repeatBlockInstruction], and H and P change once more, by what the CPU would do to B next. */
    private fun repeatBlockIo(value: Int) {
        repeatBlockInstruction()
        var flags = f
        val adjusted = when {
            f and CARRY == 0 -> b
            value and 0x80 != 0 -> b - 1
            else -> b + 1
        }
        if (f and CARRY != 0) {
            val halfCarry = (b and 0xF) == if (value and 0x80 != 0) 0 else 0xF
            flags = (flags and HALF_CARRY.inv()) or if (halfCarry) HALF_CARRY else 0
        }
        if (logicFlags[adjusted and 7] and PARITY == 0) flags = flags xor PARITY
        setFlags(flags)
    }

    private companion object {
        const val CB_PREFIX = 0xCB
        const val ED_PREFIX = 0xED
        const val IX_PREFIX = 0xDD

        fun isIndexPrefix(opcode: Int) = opcode or 0x20 == 0xFD

        /** S, Z, Y and X for each result. */
        val resultFlags = IntArray(256) { (it and (SIGN or Y or X)) or if (it == 0) ZERO else 0 }

        /** [resultFlags] with P set for an even number of ones. */
        val logicFlags = IntArray(256) { resultFlags[it] or if (it.countOneBits() % 2 == 0) PARITY else 0 }
    }
}
