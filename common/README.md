# Common modules

What the [Electron](../acorn-electron/README.md), [BBC Micro](../bbc-micro/README.md),
[Commodore 64](../commodore-64/README.md), [Apple II](../appleII/README.md),
[Archimedes](../acorn-archimedes/README.md) and [ZX Spectrum](../zx-spectrum/README.md)
emulators share:

- `cpu:core`: what every CPU needs whatever its family: the reader and writer of
  save states, and what the `debugger` asks of a CPU.
- `cpu:6502`: a standalone NMOS 6502 and 65C12, all 256 opcodes, with a disassembler
  and the core of a debugger.
- `cpu:arm`: a standalone ARM2, ARM250 and ARM3, with the same, and the FPA10
  floating point chip. Only the Archimedes uses it.
- `cpu:z80`: a standalone Z80, with the same. Only the Spectrum uses it.
- `debugger`: a Swing debugger window for a machine with any of these CPUs.
- `dap`: a Debug Adapter Protocol server, so editors can debug programs on any
  machine the `debugger` can.
- `devkit`: cross-development: a BBC BASIC tokeniser, a 6502 assembler in the
  syntax of BASIC's inline assembler, and a writer for UEF tapes. Only the
  Electron and BBC Micro use it; the Commodore 64, Apple II, Archimedes and
  Spectrum have devkits of their own, for their BASIC, assembler syntax, and
  disks or tapes.

This is a Gradle build of its own. Each emulator has `includeBuild("../common")`
in its settings and depends on `slop:debugger`, `slop:dap`, its CPU (`slop:6502`,
`slop:arm` for the Archimedes or `slop:z80` for the Spectrum) and, for the Electron and BBC Micro, `slop:devkit`.
Gradle builds those from the source here, so a change
shows up in the next build of each emulator, with nothing to publish.

```sh
../gradlew jvmTest
```

The `devkit` tests read the BASIC II ROM in `../acorn-electron/roms`.

The CPU modules all use the package `slop.cpu`, and `cpu:6502` and `cpu:arm` both
have a `Debugger`, a `Disassembler` and a `DisassembledInstruction`, so a program
can use only one of the two. The names in `cpu:z80` all start with `Z80`, so it
goes together with either.

## CPU core module

The production code is in `cpu/core/src/commonMain/kotlin/slop/cpu`.

- `StateData.kt`: `StateWriter` and `StateReader`, which write and read the values
  of a save state in order. The CPUs and the machines build their save states on
  them.
- `CpuDebugger.kt`: breakpoints and stepping, which each CPU's `Debugger` does its
  own way. It never runs the CPU: the machine's loop asks `shouldStop(cpu)` before
  each step and calls `stepped(cpu)` after, so timing and interrupt lines stay the
  machine's business. `active` is false with no breakpoints and no step under way,
  so the loop can skip both calls.
- `CpuView.kt`: a CPU and its memory at one moment, as the debugger window and an
  editor show them: registers, stack, code, calls.
- `CpuKind.kt`: what the debugger needs to know before that: the CPU's name, how
  wide its addresses are, and how much room its registers and code take.

To debug another CPU, its module implements the first two and makes a `CpuKind`;
`debugger` and `dap` need no changes.

## 6502 module

The production code is in `cpu/6502/src/commonMain/kotlin/slop/cpu`.

- `MemoryBus.kt`: the boundary between the CPU and the machine.
- `CpuState.kt`: validated register values for inspection and initialization.
- `StatusFlag.kt`: named processor-status bits.
- `Instruction.kt`: instruction and addressing-mode names.
- `InstructionSet.kt`: explicit lookup table for all 256 opcodes, with the 105
  undocumented ones in a separate, marked section.
- `Cpu6502.kt`: instruction execution, address calculation, arithmetic, stack,
  and interrupt handling. Each instruction emits its actual read/write sequence;
  cycle counts are derived from those accesses rather than a separate table.
  `lastStep` (`StepKind.kt`) says whether the last step ran an instruction, took
  an IRQ or NMI, or idled halted.
- `Disassembler.kt`: a listing of any range of memory, read through a
  side-effect-free `peek`, with undocumented opcodes marked and optional names
  for addresses; for the NMOS 6502, or the 65C12 with `cmos = true`.
- `Debugger.kt`: breakpoints, step into, over and out, and run to an address.
- `Cpu6502View.kt`: the registers, stack, code and calls for the debugger.

### Connecting a machine

Implement `MemoryBus` to route reads and writes to RAM, ROM, or hardware:

```kotlin
import slop.cpu.Cpu6502
import slop.cpu.MemoryBus

val memory = ByteArray(65536)
val bus = object : MemoryBus {
    override fun read(address: Int): Int = memory[address].toInt() and 0xFF

    override fun write(address: Int, value: Int) {
        memory[address] = value.toByte()
    }
}

// A tiny program: LDA #$42; STA $80; JMP $0204.
memory[0x0200] = 0xA9.toByte()
memory[0x0201] = 0x42
memory[0x0202] = 0x85.toByte()
memory[0x0203] = 0x80.toByte()
memory[0x0204] = 0x4C
memory[0x0205] = 0x04
memory[0x0206] = 0x02
memory[0xFFFC] = 0x00
memory[0xFFFD] = 0x02

val cpu = Cpu6502(bus)
cpu.reset() // Seven bus cycles; loads PC from $FFFC/$FFFD.
cpu.step()  // LDA: two cycles.
cpu.step()  // STA: three cycles. memory[$80] is now $42.
```

`step()` completes one instruction, or services one interrupt, and returns its
CPU cycle count. `totalCycles` accumulates bus cycles, including reset. It is not
reset by `reset()` or `loadState()`.

Every bus call represents a CPU cycle, including dummy reads and the original-
value write of an NMOS read-modify-write instruction. The machine can advance
its hardware clock in those calls and account for contention separately. The
CPU itself performs no sleeping, pacing, allocation of machine memory, or
host I/O. Bus callbacks must not re-enter the CPU or throw.

Registers are readable but not directly mutable. `state()` returns their values;
`loadState()` validates and loads them without accessing memory. It clears pending
NMI and resamples I, preserves the IRQ input and cycle count, and is intended for
tests/debuggers. It is not an exact whole-machine save-state facility:
`saveState()` and `restoreState()` are, keeping the interrupt pipeline and the
cycle count too.

### Implemented behavior

- All 256 NMOS 6502 opcodes: the 151 documented ones and the 105 undocumented
  ones (see below), with their addressing modes and bus cycles.
- Binary and NMOS decimal ADC/SBC, including NMOS flag behavior.
- Zero-page, stack, and 16-bit address wrapping; indirect JMP page-wrap quirk.
- Page-crossing cycles, taken-branch cycles, dummy accesses, and RMW double writes.
- Reset, BRK, IRQ, NMI, RTI, and the status-byte conventions for stack operations.
- IRQ-mask delay after CLI, SEI, and PLP; immediate mask restoration after RTI.
- The SO input (`setOverflow()`), which sets V, for the C64's 1541 disk drive.
- With `cmos = true`, the Master's 65C12 (`InstructionSet.cmos`), whose
  instructions are also those of the enhanced Apple IIe's 65C02: BRA, PHX,
  PHY, PLX, PLY, STZ, TRB, TSB, INC A, DEC A, the new BIT modes, `(zp)`
  addressing and `JMP (abs,X)`; valid N and Z in decimal mode, with its extra
  cycle; D cleared by interrupts and BRK; `JMP (abs)` without the page-wrap bug;
  shifts and rotates with absolute X a cycle shorter without a page crossing;
  dummy reads where the NMOS chip writes twice or reads the wrong page; and
  every other opcode a NOP of the 65C02's length and timing. It has no Rockwell
  bit instructions, WAI or STP, as on the 65C12.

IRQ is level-sensitive: set `irqAsserted` and leave it set until its source is
cleared. `requestNmi()` represents one active NMI edge and latches a pending
request. At a step boundary, pending NMI wins over eligible IRQ. Reset clears
pending NMI but leaves the externally driven IRQ level alone.

This is an instruction-stepped CPU with bus-access sequencing, **not a pin-level
6502 model**. IRQ/NMI are serviced at step boundaries. Exact intra-instruction
interrupt polling, branch interrupt-poll quirks, NMI hijacking of BRK/IRQ vectors,
and asynchronous reset are not implemented. RDY stalls are the machine's to
model, by holding up reads on its bus, as the Commodore 64 does. Full timing compatibility
with a machine would require further work around these boundaries.

#### Undocumented opcodes

They run as on a real NMOS 6502, because some software uses them:

- Stable combinations: SLO, RLA, SRE, RRA, DCP, ISC (read-modify-write, then an
  ALU operation), SAX, LAX, ANC, ALR, ARR (including its NMOS decimal-mode
  behavior), SBX, LAS, the `$EB` duplicate of SBC, and 27 NOPs that still perform
  their addressing mode's reads.
- Unstable on real chips: ANE (`$8B`) and LXA (`$AB`) use the magic constant
  `$EE`; SHA, SHX, SHY and TAS AND the value with the base address's high byte + 1,
  and on a page crossing the value also replaces the address's high byte. These
  follow the reference vectors; software relying on them is unreliable on real
  6502s too.
- JAM (12 opcodes) halts the CPU: `halted` becomes true, IRQ and NMI are ignored,
  and each `step()` performs one idle read of `$FFFF` so machine time continues.
  `reset()` restarts it. The desktop apps pause and report a JAM.

Hardware power-on register values
are undefined; the core starts deterministically with zeroed A/X/Y/PC/SP and I
set. The initial reset takes SP from $00 to $FD. Subsequent resets decrement the
current SP by three and preserve A/X/Y and decimal mode.

### Verification

`commonTest` covers reset/interrupt sequences, stack behavior, bus accesses,
address boundaries, flags, and errors. Arithmetic tests exhaust all 131,072
input/carry combinations for each binary ADC and SBC, plus 40,000 valid BCD
addition/subtraction cases.

`jvmTest` additionally runs:

- 60,700 pinned [SingleStepTests](https://github.com/SingleStepTests/65x02)
  cases covering all 256 opcodes, comparing registers, memory, every bus
  address/value/direction, and cycle counts. This includes all 10,000 cases for
  immediate ADC, SBC and ARR, with valid and invalid decimal digits.
- [Klaus Dormann's functional test](https://github.com/Klaus2m5/6502_65C02_functional_tests),
  starting at $0400 and requiring the success loop at $3469, with an instruction
  limit to make failures terminate.
- The same suite's 65C02 extended opcodes test, built without the Rockwell and
  WDC instructions, on the 65C12, to its success loop at $23F0; and Bruce
  Clark's decimal mode test, built for the 65C02.

See `cpu/6502/src/jvmTest/resources/reference/README.md` for provenance and licenses.
These tests establish the CPU behavior above; they do not establish
complete compatibility with a machine or pin-level interrupt accuracy.

## ARM module

The production code is in `cpu/arm/src/commonMain/kotlin/slop/cpu`.

- `ArmBus.kt`: the boundary between the CPU and the machine.
- `ArmInstructionSet.kt`: the ARM2's instructions, and SWP, with their encodings. The CPU,
  debugger and disassembler look up an operation by bits 27-20, with a check
  of the low bits for multiply and reserved encodings. The Archimedes assembler
  takes the same operations by name and fills in the operands.
- `ArmCondition.kt`: the 16 conditions in bits 31-28 and how they test the flags.
- `Arm2.kt`: the ARM2: 26-bit, all four modes and banked registers, MUL/MLA and
  aborts, with S/N/I cycle timing. SWP and coprocessor instructions are undefined.
- `Arm250.kt`: the ARM250's CPU: an `Arm2` that has SWP and SWPB.
- `Arm3.kt`: the ARM3: an `Arm2` that has SWP and SWPB too, and coprocessor 15 to
  control its cache.
- `Arm3Cache.kt`: the ARM3's 4K cache, between the CPU and its bus. It works out
  how long each access takes, with the CPU and memory on different clocks. The
  words themselves always come from memory, so they are never out of date.
- `FpaInstructionSet.kt`: the floating point instructions and their encodings, for
  the FPA10, the disassembler and the Archimedes assembler.
- `Fpa10.kt`: the FPA10, an ARM3's optional floating point coprocessor. It leaves
  some instructions and numbers to support code, as the real chip does, by a trap.
- `Disassembler.kt`: a listing in Acorn's syntax.
- `Debugger.kt`: breakpoints and stepping, for a machine with any of these.
- `Arm2View.kt`: the registers of every mode, stack, code and calls for the
  debugger.

## Z80 module

The production code is in `cpu/z80/src/commonMain/kotlin/slop/cpu`.

- `Z80Bus.kt`: the boundary between the CPU and the machine: memory, the I/O
  ports, and the cycles in between.
- `Z80Instruction.kt`: the names of the operations and operands.
- `Z80InstructionSet.kt`: the table of all opcodes, with one for the CB group and
  one for ED. DD and FD have none: they turn HL into IX or IY in the main table.
- `Z80Opcodes.kt`: the same tables the other way round, for an assembler: every
  form of each instruction and how to encode it.
- `Z80.kt`: the CPU: every opcode of the NMOS Z80, documented or not, interrupt
  modes 0, 1 and 2, NMI and `HALT`.
- `Z80State.kt`: the register values, for inspection and initialization, and
  what a step did.
- `Z80Flag.kt`: the bits of F.
- `Z80Disassembler.kt`: a listing of any range of memory, from the same tables as
  the CPU, with `*` before undocumented instructions and optional names for
  addresses.
- `Z80Debugger.kt`: breakpoints, step into, over and out, and run to an address.
- `Z80View.kt`: the registers, stack, code and calls for the debugger.

`step()` runs one instruction or takes one interrupt and returns the number of
cycles. Each of those cycles is in one of the calls to the bus, with the address
that is on the bus at the time. The Spectrum needs that: its ULA holds the CPU up
according to the address, even in cycles that don't use it. The machine adds such
waits itself, and `totalCycles` leaves them out.

- `interruptLine` is the INT input. It is level-sensitive, so the machine must
  release it. `requestNmi()` is one edge on the NMI input.
- `EI` holds interrupts off for one more instruction.
- `HALT` moves the PC past itself and then runs four-cycle steps until an
  interrupt.
- `LDIR` and the other repeating instructions are one step for each round, as on
  the chip, so interrupts can come in between.
- A DD or FD prefix before another one is a step of its own, after which no
  interrupt is taken.
- In mode 0 the interrupting device can supply any instruction of one byte; the
  operands of a longer one would be read from memory.

Stepping has a few habits of its own:

- Step over runs an `LDIR`, or another repeating instruction, to its end. Step into
  does one round.
- A step on a `HALT` waits for the interrupt, if interrupts are on. Step into
  stops in the interrupt routine, and step over after it.
- Step over stops wherever a routine returns to, even if it isn't the instruction
  after the `CALL` or `RST`: some routines read data there and return past it.

The undocumented parts are there too: the X and Y flags with the hidden registers
WZ (MEMPTR) and Q behind them, the halves of IX and IY, `SLL`, `OUT (C),0`, the DD CB
instructions that also load a register, the flags of an interrupted `LDIR` or
`INIR`, and the NMOS bug that clears P when an interrupt follows `LD A,I`.

`jvmTest` compares registers, memory, ports and the bus in every cycle with cases
from [SingleStepTests](https://github.com/SingleStepTests/z80) for each of 1,604
opcodes; see `cpu/z80/src/jvmTest/resources/reference/README.md`. `commonTest` covers
interrupts and whatever else takes more than one instruction.

Those cases come from another emulator. Frank Cringle's exercisers compare with a
real Z80 instead, `zexdoc` by the documented flags and `zexall` by all of them. They
take about a minute each, so `jvmTest` leaves them out:

```sh
../gradlew -q :cpu:z80:zexdoc
../gradlew -q :cpu:z80:zexall
```

## Debugger module

`debugger/src/jvmMain/kotlin/slop/debugger` is a Swing debugger for any machine.
It depends on `cpu:core` and nothing else, so it knows no CPU itself.

- `DebugSession.kt`: the machine's half, used only on the emulation thread. It
  drives the CPU module's `Debugger`, and has the machine copy the CPU and its
  memory into a `CpuView`, for a `DebugSnapshot`, whenever the machine
  stops or a breakpoint changes, and ten times a second while it runs with a
  window watching. The machine loop calls `shouldStop`/`stepped` around each
  step, and `pausedChanged`/`tick` once per frame.
- `DebugTarget.kt`: what the window asks of the machine. `DebugSession.target`
  makes one from the machine's command queue, so requests from the window's
  thread run on the machine's thread.
- `DebugSnapshot.kt`: the machine as the window shows it.
- `DebuggerWindow.kt`: the window. It draws only from snapshots and sends
  requests through its `DebugTarget`. The machine passes in a title, names for
  addresses, where the memory dump starts, and a hook for the frame (the emulators
  set their icon there).
  An editor's server (`dap`) can watch the same machine at the same time.

Its tests drive a session with a bare `Cpu6502` on RAM and a fake command queue;
`cpu:arm`'s do the same with an `Arm2`.

## DAP module

`dap/src/jvmMain/kotlin/slop/dap` is a Debug Adapter Protocol server for any
machine with a `DebugTarget`. It depends on `debugger` and nothing else.

- `DapServer.kt`: listens on 127.0.0.1, for one editor at a time. It refuses
  anything but the protocol's own headers, so a web page can't send it requests.
- `DapSession.kt`: answers the editor's requests and turns snapshots into its
  events, on a thread of its own.
- `DapHost.kt`: what the emulator provides: building and running a source, and
  its line table, and how it writes hex (`&2000` or `$2000`). Each emulator's is
  `EditorHost.kt` in its `host`.
- `Json.kt`: a small JSON reader and writer.

Each emulator's `host` tests play an editor's part over a socket, debugging
`greeting.asm` (`hello.asm` on the Archimedes) on the real ROMs.

## Devkit module

`devkit/src/commonMain/kotlin/slop/devkit` builds programs for the BBC Micro and
Electron on the host. It depends on `cpu:6502`, for the opcode table, and nothing else.

- `BasicTokeniser.kt`, `BasicKeywords.kt`: turn BASIC source into the
  tokenised program BASIC II keeps at PAGE. The tokeniser follows BASIC II's
  own, rule for rule: which words become tokens (`PRINTX` is `PRINT X`, `TOP`
  is `TO P`, `COUNTER` stays a name), the pseudo-variables' second tokens at the start of a statement
  (`TIME=0`), and line numbers after `GOTO` and friends encoded behind &8D.
  Lines without numbers are numbered in tens.
- `Assembler.kt`, `Expression.kt`: a two-pass 6502 assembler in the syntax of
  BASIC's `[ ... ]`: `.label`, `&` hex, `P%`, `EQUB`/`EQUW`/`EQUD`/`EQUS`, `\`
  and `;` comments, and BASIC expressions with `DIV`, `MOD`, `AND`, `ASC`,
  `CHR$` and the rest. It looks up opcodes in the `cpu:6502` module's `Opcodes`,
  the same table the CPU and the disassembler use. An `Assembly` also has the
  source line of each instruction, for debuggers.
- `CassetteFile.kt`, `UefWriter.kt`: files in the cassette filing system's
  format (256-byte blocks with CRCs, load and exec addresses), written as UEF.
- `Devkit.kt` (JVM): builds `.bas` and `.asm` files, and the `devkit` command
  line behind the Electron's and BBC Micro's `:host:devkit` and `:host:buildPrograms`.

In both emulators' `host`, `Cassette.kt` builds a source onto a tape for Insert
Tape, `--tape` and `--run`, and knows what to type to run it.

The tests check the keyword table against the one in the BASIC ROM, every
documented opcode against the disassembler, and the CRC against Acorn's own
cassettes. The tests in each `host` type a program into BASIC on the real ROMs
and compare what it stores with the tokeniser's output byte for byte, and load
and run BASIC and machine code from the devkit's tapes.

## License

BSD 3-Clause, like the emulators; see [LICENSE](LICENSE). The test fixtures have
their own licences; see [NOTICE](NOTICE).
