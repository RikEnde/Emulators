// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.math.pow

/**
 * The FPA10, the floating point accelerator that an [Arm3] can have as its
 * coprocessors 1 and 2. It has eight registers, F0-F7, of a sign, a 15-bit
 * exponent and a 64-bit mantissa, whose top bit is the 1 before the point.
 *
 * It does the common part of the ARM's floating point instructions
 * ([FpaOperation.inHardware]) on common numbers: normalised ones and zeros. The
 * rest it leaves to support code, in RISC OS a FPEmulator module of version 4
 * or later, by making the ARM take the undefined instruction trap. The control
 * register (FPCR) then says why:
 *
 * - SB: the instruction that trapped is the one to do. It isn't one of the
 *   FPA10's, or it stores a number that the format in memory has no normal
 *   form for.
 * - AB: an arithmetic instruction couldn't be done, and the rest of the
 *   register holds which. An operand was an infinity, a NaN or denormalised,
 *   or the divisor was 0. With RE as well, the sum was done and rounded, but
 *   the exponent doesn't fit the precision, or the program wants to hear of
 *   inexact results: the result is in its register with the low 15 bits of its
 *   exponent, and EO is the 16th, IE says it was rounded and RU which way.
 *
 * The ARM doesn't wait for arithmetic, so it has gone on when AB is set, and
 * the trap comes at its next floating point instruction, which the support code
 * runs again. With SO set in the status register (FPSR) the ARM does wait, and
 * the arithmetic instruction itself traps.
 *
 * This follows the FPA10 Data Sheet (GEC Plessey, 1993), and what FPEmulator
 * 4.39 does with the registers. Four things the data sheet leaves open:
 * - Its words for SFM and LFM are the exponent with the sign in bit 31 and,
 *   in bit 30, whether the number is an uncommon one; then the mantissa.
 * - URD may give an "abnormal" number for NRM to put right; here it is always normal.
 * - FML is only for single precision operands. Here it takes the top 32 bits of
 *   longer ones, as FPEmulator's does.
 * - The real chip's double and extended precision products can be 1 or 2 out in
 *   the last place. Here they are exact.
 *
 * Times are in the ARM's clocks. An arithmetic instruction occupies the
 * arithmetic unit and its result is ready some time later; instructions that
 * need either wait, and others go on meanwhile.
 */
class Fpa10 {
    /** Each register's sign (bit 31), whether it is uncommon (bit 30) and exponent (bits 14-0), as SFM stores them. */
    private val heads = IntArray(8)
    private val mantissas = LongArray(8)

    /** FPSR's bits 0-23; the others are the system ID. */
    private var statusBits = 0
    private var control = RESET_CONTROL

    /** The time, when the arithmetic unit can take another instruction, and when each register has its value. */
    private var now = 0L
    private var unitFree = 0L
    private val ready = LongArray(8)

    /** Clocks the ARM waits in the instruction under way. */
    private var stall = 0

    /** What [receive] has for the ARM. */
    var received = 0
        private set

    /** The floating point status register. */
    val status: Int get() = SYSTEM_ID or statusBits

    /** The two operands, and the result of [roundAt]. */
    private var headA = 0
    private var mantissaA = 0L
    private var headB = 0
    private var mantissaB = 0L
    private var rounded = 0L
    private var carried = false

    /** Which way [roundAt] went: 1 up, -1 down (in size), 0 if there was nothing to round. */
    private var direction = 0

    /** The reset line, which leaves FPSR and the registers as they are. */
    fun reset() {
        control = RESET_CONTROL
        now = 0
        unitFree = 0
        ready.fill(0)
        stall = 0
    }

    /** Time goes on by [clocks]. */
    fun advance(clocks: Int) {
        now += clocks
    }

    /** How long the instruction just done kept the ARM waiting, beyond its own clocks. */
    fun takeStall(): Int = stall.also { stall = 0 }

    // ---------------------------------------------------------------- instructions

    /** Whether the FPA10 takes [instruction]. If not, the ARM traps, and the control register says why. */
    fun accepts(instruction: Int, privileged: Boolean): Boolean {
        val operation = FpaOperation.decode(instruction)
        val controls = operation == FpaOperation.WFC || operation == FpaOperation.RFC
        if (controls && privileged) return true
        if (control and (DISABLED or ARITHMETIC_BOUNCE) != 0) return false
        val packed = operation?.kind == FpaKind.TRANSFER && instruction and Y != 0 && instruction and X != 0
        if (operation != null && operation.inHardware && !controls && !packed) return true
        control = control or STORE_BOUNCE
        return false
    }

    /** How many words LDF, STF, LFM or SFM moves. */
    fun words(instruction: Int): Int {
        val size = (if (instruction and Y != 0) 2 else 0) or (if (instruction and X != 0) 1 else 0)
        return if (instruction and COPROCESSOR_2 != 0) 3 * (if (size == 0) 4 else size) else size + 1
    }

    /** LDF or LFM: takes its [words] of [values]. */
    fun load(instruction: Int, values: IntArray) {
        val first = (instruction ushr 12) and 7
        if (instruction and COPROCESSOR_2 != 0) {
            for (i in 0 until words(instruction) / 3) {
                val register = (first + i) and 7
                heads[register] = values[3 * i] and (SIGN or UNCOMMON or EXPONENT)
                mantissas[register] = long(values[3 * i + 1], values[3 * i + 2])
                ready[register] = now + stall + 3 * i + 5
            }
            return
        }
        waitUntil(ready[first])
        val head = values[0]
        val exponent: Int
        val mantissa: Long
        val uncommon: Boolean
        when (words(instruction)) {
            1 -> {
                val biased = (head ushr 23) and 0xFF
                val zero = head shl 1 == 0
                exponent = if (zero) 0 else biased + (BIAS - 127)
                mantissa = if (zero) 0 else TOP or (head.toLong() and 0x7FFFFF shl 40)
                uncommon = !zero && (biased == 0 || biased == 0xFF)
            }
            2 -> {
                val biased = (head ushr 20) and 0x7FF
                val zero = head shl 1 == 0 && values[1] == 0
                exponent = if (zero) 0 else biased + (BIAS - 1023)
                mantissa = if (zero) 0 else TOP or (long(head and 0xFFFFF, values[1]) shl 11)
                uncommon = !zero && (biased == 0 || biased == 0x7FF)
            }
            else -> {
                exponent = head and EXPONENT
                mantissa = long(values[1], values[2])
                uncommon = (exponent != 0 || mantissa != 0L) && (exponent == EXPONENT || mantissa >= 0)
            }
        }
        set(first, head and SIGN or (if (uncommon) UNCOMMON else 0), exponent, mantissa)
        ready[first] = now + stall + words(instruction) + 2
    }

    /** STF or SFM: puts its [words] in [values], or returns false if the ARM must trap instead. */
    fun store(instruction: Int, values: IntArray): Boolean {
        val first = (instruction ushr 12) and 7
        if (instruction and COPROCESSOR_2 != 0) {
            for (i in 0 until words(instruction) / 3) {
                val register = (first + i) and 7
                waitUntil(ready[register])
                values[3 * i] = heads[register]
                values[3 * i + 1] = (mantissas[register] ushr 32).toInt()
                values[3 * i + 2] = mantissas[register].toInt()
            }
            return true
        }
        waitUntil(ready[first])
        val head = heads[first]
        val mantissa = mantissas[first]
        if (head and UNCOMMON != 0) return storeBounce()
        val sign = head and SIGN
        val precision = FpaPrecision.entries[words(instruction) - 1]
        if (precision == FpaPrecision.EXTENDED) {
            values[0] = head
            values[1] = (mantissa ushr 32).toInt()
            values[2] = mantissa.toInt()
            return true
        }
        if (mantissa == 0L) {
            values[0] = sign
            values[1] = 0
            return true
        }
        roundAt(mantissa, 0, 64 - precision.bits, sign != 0, NEAREST)
        val exponent = head and EXPONENT
        if (carried || exponent !in precision.exponents) return storeBounce()
        if (direction != 0 && !inexact()) return storeBounce()
        val biased = exponent - BIAS + precision.bias
        val fraction = rounded and TOP.inv()
        if (precision == FpaPrecision.SINGLE) {
            values[0] = sign or (biased shl 23) or (fraction ushr 40).toInt()
        } else {
            values[0] = sign or (biased shl 20) or (fraction ushr 43).toInt()
            values[1] = (fraction ushr 11).toInt()
        }
        return true
    }

    /** An arithmetic instruction. Returns false if the ARM must trap on it, which only happens in synchronous operation. */
    fun operate(instruction: Int): Boolean {
        val operation = FpaOperation.decode(instruction)!!
        val precision = FpaOperation.precision(instruction)!!
        val monadic = operation.kind == FpaKind.MONADIC
        val n = (instruction ushr 16) and 7
        val destination = (instruction ushr 12) and 7
        var start = unitFree
        if (!monadic) start = maxOf(start, ready[n])
        if (instruction and CONSTANT == 0) start = maxOf(start, ready[instruction and 7])
        waitUntil(start)
        operandB(instruction)
        if (!monadic) {
            headA = heads[n]
            mantissaA = mantissas[n]
        }
        val divides = operation in DIVISIONS
        when {
            headB and UNCOMMON != 0 || !monadic && headA and UNCOMMON != 0 -> bounce(instruction, destination, 0)
            divides && (if (operation in REVERSED) mantissaA else mantissaB) == 0L -> bounce(instruction, destination, 0)
            else -> arithmetic(operation, instruction, destination, precision)
        }
        val throughput = when {
            divides -> divisionClocks(precision)
            operation == FpaOperation.MUF -> 8
            operation == FpaOperation.FML -> 5
            operation in SIMPLE -> 1
            else -> 2
        }
        val latency = throughput + (if (throughput == 2) 2 else 1)
        occupy(throughput, latency, destination)
        return !bouncedNow()
    }

    /** FLT, WFS or WFC: takes [value] from the ARM. Returns false if the ARM must trap on it. */
    fun send(instruction: Int, value: Int): Boolean {
        when (FpaOperation.decode(instruction)) {
            FpaOperation.WFS -> {
                waitUntilIdle()
                statusBits = value and STATUS_BITS
            }
            FpaOperation.WFC -> {
                waitUntilIdle()
                control = control and BOUNCE_BITS.inv() or (value and BOUNCE_BITS)
            }
            else -> {
                waitUntil(unitFree)
                val destination = (instruction ushr 16) and 7
                val sign = value and SIGN
                val size = if (value < 0) -value.toLong() else value.toLong()
                val shift = size.countLeadingZeroBits()
                if (size == 0L) {
                    set(destination, 0, 0, 0)
                } else {
                    finish(instruction, destination, sign, BIAS + 63 - shift, size shl shift, 0, FpaOperation.precision(instruction)!!)
                }
                occupy(6, 8, destination)
                return !bouncedNow()
            }
        }
        return true
    }

    /** FIX, RFS, RFC or a compare: puts what the ARM gets in [received]. Returns false if the ARM must trap on it. */
    fun receive(instruction: Int): Boolean {
        val operation = FpaOperation.decode(instruction)!!
        when (operation.kind) {
            FpaKind.STATUS -> {
                waitUntilIdle()
                if (operation == FpaOperation.RFS) {
                    received = status
                } else {
                    received = control
                    control = control and BOUNCE_BITS.inv()
                }
                return true
            }
            FpaKind.FIX -> {
                waitUntil(maxOf(unitFree, ready[instruction and 7]))
                stall += 5
                operandB(instruction)
                if (headB and UNCOMMON == 0 && fix(roundingOf(instruction))) return true
            }
            else -> {
                val n = (instruction ushr 16) and 7
                val m = if (instruction and CONSTANT == 0) ready[instruction and 7] else 0
                waitUntil(maxOf(unitFree, ready[n], m))
                stall += 2
                operandB(instruction)
                headA = heads[n]
                mantissaA = mantissas[n]
                if ((headA or headB) and UNCOMMON == 0) {
                    if (operation == FpaOperation.CNF || operation == FpaOperation.CNFE) headB = headB xor SIGN
                    received = compare()
                    return true
                }
            }
        }
        // The ARM is waiting for the answer, so this one is never late.
        bounce(instruction, (instruction ushr 12) and 7, 0)
        return false
    }

    // ---------------------------------------------------------------- arithmetic

    private fun arithmetic(operation: FpaOperation, instruction: Int, destination: Int, precision: FpaPrecision) {
        quotientBits = 64
        when (operation) {
            FpaOperation.ADF -> add(instruction, destination, precision)
            FpaOperation.SUF -> {
                headB = headB xor SIGN
                add(instruction, destination, precision)
            }
            FpaOperation.RSF -> {
                headA = headA xor SIGN
                add(instruction, destination, precision)
            }
            FpaOperation.MUF -> multiply(instruction, destination, precision)
            FpaOperation.FML -> {
                mantissaA = mantissaA and LOW_WORD.inv()
                mantissaB = mantissaB and LOW_WORD.inv()
                multiply(instruction, destination, precision)
            }
            FpaOperation.DVF, FpaOperation.FDV -> divide(instruction, destination, precision)
            FpaOperation.RDF, FpaOperation.FRD -> {
                val head = headA
                val mantissa = mantissaA
                headA = headB
                mantissaA = mantissaB
                headB = head
                mantissaB = mantissa
                divide(instruction, destination, precision)
            }
            FpaOperation.URD -> roundToInteger(instruction, destination, precision)
            else -> {
                val sign = when (operation) {
                    FpaOperation.MNF -> headB xor SIGN
                    FpaOperation.ABS -> 0
                    else -> headB
                } and SIGN
                finish(instruction, destination, sign, headB and EXPONENT, mantissaB, 0, precision)
            }
        }
    }

    private fun add(instruction: Int, destination: Int, precision: FpaPrecision) {
        if (mantissaA == 0L || mantissaB == 0L) {
            val head = if (mantissaA == 0L) headB else headA
            val bothZero = mantissaA or mantissaB == 0L
            val sign = if (bothZero && (headA xor headB) < 0) signOfNothing(instruction) else head and SIGN
            finish(instruction, destination, sign, head and EXPONENT, mantissaA or mantissaB, 0, precision)
            return
        }
        // Put the larger in A.
        val difference = (headA and EXPONENT) - (headB and EXPONENT)
        if (difference < 0 || difference == 0 && isBelow(mantissaA, mantissaB)) {
            val head = headA
            val mantissa = mantissaA
            headA = headB
            mantissaA = mantissaB
            headB = head
            mantissaB = mantissa
        }
        val shift = if (difference < 0) -difference else difference
        // B shifted down, to 128 bits; any bits below those only say that they were there.
        var high = if (shift < 64) mantissaB ushr shift else 0
        var low = when {
            shift == 0 -> 0
            shift < 64 -> mantissaB shl (64 - shift)
            shift == 64 -> mantissaB
            shift < 128 -> (mantissaB ushr (shift - 64)) or (if (mantissaB shl (128 - shift) != 0L) 1 else 0)
            else -> 1
        }
        var exponent = headA and EXPONENT
        val sign = headA and SIGN
        if ((headA xor headB) >= 0) {
            high += mantissaA
            if (isBelow(high, mantissaA)) {
                low = (low ushr 1) or (low and 1) or (high shl 63)
                high = (high ushr 1) or TOP
                exponent++
            }
        } else {
            high = mantissaA - high - (if (low != 0L) 1 else 0)
            low = -low
            if (high or low == 0L) {
                finish(instruction, destination, signOfNothing(instruction), 0, 0, 0, precision)
                return
            }
            if (high == 0L) {
                high = low
                low = 0
                exponent -= 64
            }
            val zeros = high.countLeadingZeroBits()
            if (zeros > 0) {
                high = (high shl zeros) or (low ushr (64 - zeros))
                low = low shl zeros
                exponent -= zeros
            }
        }
        finish(instruction, destination, sign, exponent, high, low, precision)
    }

    /** The sign of a sum of equal numbers of opposite signs. */
    private fun signOfNothing(instruction: Int) = if (roundingOf(instruction) == DOWN) SIGN else 0

    private fun multiply(instruction: Int, destination: Int, precision: FpaPrecision) {
        val sign = (headA xor headB) and SIGN
        var exponent = (headA and EXPONENT) + (headB and EXPONENT) - BIAS + 1
        // The product's 128 bits, from those of the operands' halves.
        val aHigh = mantissaA ushr 32
        val aLow = mantissaA and LOW_WORD
        val bHigh = mantissaB ushr 32
        val bLow = mantissaB and LOW_WORD
        val lows = aLow * bLow
        val middle = aHigh * bLow + (lows ushr 32)
        val other = aLow * bHigh + (middle and LOW_WORD)
        var high = aHigh * bHigh + (middle ushr 32) + (other ushr 32)
        var low = (other shl 32) or (lows and LOW_WORD)
        if (high > 0) {
            high = (high shl 1) or (low ushr 63)
            low = low shl 1
            exponent--
        }
        finish(instruction, destination, sign, exponent, high, low, precision)
    }

    /** How long the last quotient was before it came out, if it did; up to 64 bits. */
    private var quotientBits = 64

    private fun divide(instruction: Int, destination: Int, precision: FpaPrecision) {
        val sign = (headA xor headB) and SIGN
        if (mantissaA == 0L) {
            quotientBits = 1
            finish(instruction, destination, sign, 0, 0, 0, precision)
            return
        }
        var exponent = (headA and EXPONENT) - (headB and EXPONENT) + BIAS
        var remainder = mantissaA
        // The remainder has a 65th bit after each doubling.
        var carry = false
        if (isBelow(remainder, mantissaB)) {
            exponent--
            carry = remainder < 0
            remainder = remainder shl 1
        }
        fun bits(count: Int): Long {
            var quotient = 0L
            repeat(count) {
                val fits = carry || !isBelow(remainder, mantissaB)
                if (fits) remainder -= mantissaB
                quotient = (quotient shl 1) or (if (fits) 1 else 0)
                carry = remainder < 0
                remainder = remainder shl 1
            }
            return quotient
        }
        val high = bits(64)
        // One more bit, to round with, and whether anything is left.
        val low = (bits(1) shl 63) or (if (carry || remainder != 0L) 1 else 0)
        if (low == 0L) quotientBits = 64 - high.countTrailingZeroBits()
        finish(instruction, destination, sign, exponent, high, low, precision)
    }

    /** Division makes a bit a clock, and stops early if it comes out. */
    private fun divisionClocks(precision: FpaPrecision): Int = minOf(
        when (precision) {
            FpaPrecision.SINGLE -> 30
            FpaPrecision.DOUBLE -> 58
            FpaPrecision.EXTENDED -> 70
        },
        5 + quotientBits,
    )

    private fun roundToInteger(instruction: Int, destination: Int, precision: FpaPrecision) {
        val sign = headB and SIGN
        val exponent = headB and EXPONENT
        if (mantissaB == 0L || exponent - BIAS >= precision.bits - 1) {
            finish(instruction, destination, sign, exponent, mantissaB, 0, precision)
            return
        }
        val whole = roundWhole(sign != 0, roundingOf(instruction))
        if (direction != 0 && !inexact()) {
            // The support code starts again from the operand.
            bounce(instruction, destination, 0)
        } else if (whole == 0L) {
            set(destination, sign, 0, 0)
        } else {
            val zeros = whole.countLeadingZeroBits()
            set(destination, sign, BIAS + 63 - zeros, whole shl zeros)
        }
    }

    /** B, which is less than 2^63, rounded to a whole number, without its sign. */
    private fun roundWhole(negative: Boolean, rounding: Int): Long {
        val power = (headB and EXPONENT) - BIAS
        if (mantissaB == 0L) {
            direction = 0
            return 0
        }
        if (power >= -1) {
            val drop = 63 - power
            roundAt(mantissaB, 0, drop, negative, rounding)
            return when {
                carried -> 1L shl (power + 1)
                drop == 64 -> 0
                else -> rounded ushr drop
            }
        }
        // Less than a half.
        roundAt(0, 1, 64, negative, rounding)
        return if (carried) 1 else 0
    }

    /** B to a whole number in [received]; false if it is too large, or inexact and that should trap. */
    private fun fix(rounding: Int): Boolean {
        val negative = headB < 0
        if ((headB and EXPONENT) - BIAS > 31) return false
        val whole = roundWhole(negative, rounding)
        if (whole > (if (negative) 0x80000000L else 0x7FFFFFFFL)) return false
        if (direction != 0 && !inexact()) return false
        received = (if (negative) -whole else whole).toInt()
        return true
    }

    /** A compared with B, as the ARM's flags. Common numbers are never unordered, so V is always clear. */
    private fun compare(): Int {
        if (mantissaA or mantissaB == 0L) return Arm2.Z_BIT or Arm2.C_BIT
        val signA = if (mantissaA == 0L) 0 else if (headA < 0) -1 else 1
        val signB = if (mantissaB == 0L) 0 else if (headB < 0) -1 else 1
        val order = when {
            signA != signB -> signA.compareTo(signB)
            headA and EXPONENT != headB and EXPONENT -> signA * (headA and EXPONENT).compareTo(headB and EXPONENT)
            mantissaA == mantissaB -> 0
            else -> if (isBelow(mantissaA, mantissaB)) -signA else signA
        }
        return when {
            order < 0 -> Arm2.N_BIT
            order == 0 -> Arm2.Z_BIT or Arm2.C_BIT
            else -> Arm2.C_BIT
        }
    }

    /** The last operand: a register, or a constant. */
    private fun operandB(instruction: Int) {
        val m = instruction and 7
        if (instruction and CONSTANT == 0) {
            headB = heads[m]
            mantissaB = mantissas[m]
        } else {
            headB = CONSTANT_HEADS[m]
            mantissaB = CONSTANT_MANTISSAS[m]
        }
    }

    // ---------------------------------------------------------------- results

    /**
     * Rounds a result to [precision] as [instruction] says and puts it in
     * [destination]. The mantissa is [high] and [low], normalised or 0.
     */
    private fun finish(
        instruction: Int,
        destination: Int,
        sign: Int,
        exponent: Int,
        high: Long,
        low: Long,
        precision: FpaPrecision,
    ) {
        if (high == 0L) {
            set(destination, sign, 0, 0)
            return
        }
        roundAt(high, low, 64 - precision.bits, sign != 0, roundingOf(instruction))
        val result = if (carried) exponent + 1 else exponent
        set(destination, sign, result and EXPONENT, rounded)
        if (result in precision.exponents && (direction == 0 || inexact())) return
        bounce(
            instruction,
            destination,
            ROUNDING_EXCEPTION or
                (if (direction != 0) INEXACT else 0) or
                (if (direction > 0) ROUNDED_UP else 0) or
                (if (result and 0x8000 != 0) EXPONENT_OVERFLOW else 0),
        )
    }

    /**
     * Rounds [high] and [low] with the last [drop] bits of [high] gone, into
     * [rounded], [direction] and [carried]: that it came to the next power of 2.
     */
    private fun roundAt(high: Long, low: Long, drop: Int, negative: Boolean, rounding: Int) {
        val half: Boolean
        val rest: Boolean
        if (drop == 0) {
            half = low < 0
            rest = low shl 1 != 0L
        } else {
            half = (high ushr (drop - 1)) and 1 != 0L
            rest = low != 0L || high and ((1L shl (drop - 1)) - 1) != 0L
        }
        val kept = when (drop) {
            0 -> high
            64 -> 0
            else -> high ushr drop shl drop
        }
        val odd = drop < 64 && (high ushr drop) and 1 != 0L
        val inexact = half || rest
        val up = inexact && when (rounding) {
            NEAREST -> half && (rest || odd)
            UP -> !negative
            DOWN -> negative
            else -> false
        }
        rounded = kept
        carried = false
        if (up) {
            if (drop < 64) rounded += 1L shl drop
            if (rounded == 0L) {
                rounded = TOP
                carried = true
            }
        }
        direction = if (!inexact) 0 else if (up) 1 else -1
    }

    /** Notes an inexact result in the status register, or returns false if it should trap. */
    private fun inexact(): Boolean {
        if (statusBits and INEXACT_TRAP != 0) return false
        statusBits = statusBits or INEXACT_FLAG
        return true
    }

    private fun set(register: Int, headBits: Int, exponent: Int, mantissa: Long) {
        heads[register] = headBits or exponent
        mantissas[register] = mantissa
    }

    /** Leaves arithmetic [instruction] to the support code. FLT has its destination in another place, which moves here. */
    private fun bounce(instruction: Int, destination: Int, why: Int) {
        control = instruction and OPCODE_FIELDS or (destination shl 12) or ARITHMETIC_BOUNCE or why
    }

    /** Leaves the instruction the ARM is at to the support code. */
    private fun storeBounce(): Boolean {
        control = control or STORE_BOUNCE
        return false
    }

    /** Whether the ARM has to trap on the arithmetic instruction just done: it waits for them only in synchronous operation. */
    private fun bouncedNow() = control and ARITHMETIC_BOUNCE != 0 && statusBits and SYNCHRONOUS != 0

    // ---------------------------------------------------------------- time

    private fun waitUntil(time: Long) {
        if (time > now + stall) stall = (time - now).toInt()
    }

    private fun waitUntilIdle() {
        waitUntil(unitFree)
        for (time in ready) waitUntil(time)
    }

    /** The arithmetic unit is busy for [throughput] clocks, and [destination] has its result after [latency]. */
    private fun occupy(throughput: Int, latency: Int, destination: Int) {
        val start = now + stall
        unitFree = start + throughput
        ready[destination] = start + latency
        if (statusBits and SYNCHRONOUS != 0) waitUntil(start + latency)
    }

    // ---------------------------------------------------------------- inspection

    /** Register F[index] to the nearest a Double can come, for a debugger. */
    fun register(index: Int): Double {
        val head = heads[index]
        val mantissa = mantissas[index]
        val exponent = head and EXPONENT
        val size = when {
            mantissa == 0L && exponent != EXPONENT -> 0.0
            head and UNCOMMON == 0 -> scaled(mantissa, exponent - BIAS - 63)
            // The largest exponent of the format it was loaded from.
            exponent == EXPONENT || mantissa < 0 && exponent >= 0x4000 ->
                if (mantissa shl 1 == 0L) Double.POSITIVE_INFINITY else return Double.NaN
            // Denormalised. From memory in S or D it has a top bit all the same.
            mantissa < 0 -> scaled(mantissa and TOP.inv(), exponent + 1 - BIAS - 63)
            else -> scaled(mantissa, exponent - BIAS - 63)
        }
        return if (head < 0) -size else size
    }

    /** In two steps, as the power alone may be out of a Double's range. */
    private fun scaled(mantissa: Long, power: Int): Double {
        val half = power / 2
        return mantissa.toULong().toDouble() * 2.0.pow(half) * 2.0.pow(power - half)
    }

    // ---------------------------------------------------------------- save states

    fun save(out: StateWriter) {
        out.ints(heads)
        for (mantissa in mantissas) out.long(mantissa)
        out.int(statusBits)
        out.int(control)
        out.long(unitFree - now)
        for (time in ready) out.long(time - now)
    }

    fun restore(input: StateReader) {
        val saved = input.ints()
        require(saved.size == heads.size) { "The save state is damaged" }
        for (i in heads.indices) heads[i] = saved[i] and (SIGN or UNCOMMON or EXPONENT)
        for (i in mantissas.indices) mantissas[i] = input.long()
        statusBits = input.int() and STATUS_BITS
        control = input.int()
        now = 0
        unitFree = input.long()
        for (i in ready.indices) ready[i] = input.long()
        require(unitFree <= MAX_WAIT && ready.all { it <= MAX_WAIT }) { "The save state is damaged" }
        stall = 0
    }

    companion object {
        /** FPSR's top byte: an FPA, in hardware. */
        const val SYSTEM_ID = 0x81000000.toInt()

        /** FPSR's bits that are there: the trap enables, the system control bits and the flags. */
        private const val STATUS_BITS = 0x1F1F1F
        private const val INEXACT_TRAP = 1 shl 20
        private const val SYNCHRONOUS = 1 shl 10
        private const val INEXACT_FLAG = 1 shl 4

        // FPCR.
        private const val ROUNDED_UP = 1 shl 31
        private const val INEXACT = 1 shl 28
        private const val EXPONENT_OVERFLOW = 1 shl 26
        private const val STORE_BOUNCE = 1 shl 11
        private const val ARITHMETIC_BOUNCE = 1 shl 10
        private const val ROUNDING_EXCEPTION = 1 shl 9
        private const val DISABLED = 1 shl 8

        /** The bits that WFC writes, and RFC clears. */
        private const val BOUNCE_BITS = STORE_BOUNCE or ARITHMETIC_BOUNCE or DISABLED
        private const val RESET_CONTROL = BOUNCE_BITS

        /** The parts of an instruction that FPCR keeps where they are. */
        private const val OPCODE_FIELDS = 0xFF80FF

        // Instructions.
        private const val Y = 1 shl 22
        private const val X = 1 shl 15
        private const val COPROCESSOR_2 = 1 shl 9
        private const val CONSTANT = 1 shl 3

        private const val NEAREST = 0
        private const val UP = 1
        private const val DOWN = 2

        private fun roundingOf(instruction: Int) = (instruction ushr 5) and 3

        // Registers.
        private const val SIGN = Int.MIN_VALUE
        private const val UNCOMMON = 1 shl 30
        private const val EXPONENT = 0x7FFF
        private const val BIAS = 16383
        private const val TOP = Long.MIN_VALUE
        private const val LOW_WORD = 0xFFFFFFFFL

        /** 0, 1, 2, 3, 4, 5, 0.5 and 10. */
        private val CONSTANT_HEADS = intArrayOf(0, BIAS, BIAS + 1, BIAS + 1, BIAS + 2, BIAS + 2, BIAS - 1, BIAS + 3)
        private val CONSTANT_MANTISSAS = longArrayOf(0, 0x8, 0x8, 0xC, 0x8, 0xA, 0x8, 0xA).also {
            for (i in it.indices) it[i] = it[i] shl 60
        }

        private val DIVISIONS = setOf(FpaOperation.DVF, FpaOperation.RDF, FpaOperation.FDV, FpaOperation.FRD)
        private val REVERSED = setOf(FpaOperation.RDF, FpaOperation.FRD)
        private val SIMPLE = setOf(FpaOperation.MVF, FpaOperation.MNF, FpaOperation.ABS)

        /** Longer than anything takes. */
        private const val MAX_WAIT = 1000L

        private fun long(high: Int, low: Int) = (high.toLong() shl 32) or (low.toLong() and LOW_WORD)

        /** Whether [a] is less than [b], both unsigned. */
        private fun isBelow(a: Long, b: Long) = (a xor TOP) < (b xor TOP)
    }
}
